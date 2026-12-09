package dev.opencover.apps

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.LauncherApps
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.os.UserManager
import android.provider.Settings
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Samsung only lets apps on Good Lock MultiStar's cover list open on the cover (without Shizuku, anything else gets
 * "Open phone to continue"). The system reads that list in plain text from slot 26 of the secure setting
 * `multistar_setting_repository` ("pkg,userId;..."), which OpenCover can write. Every launchable app is added, at
 * start and as apps are installed.
 */
object CoverAllowList {
    private const val KEY = "multistar_setting_repository"
    private const val RECENTS = "com.sec.android.app.launcher"
    private const val AOD_SETTINGS = "com.samsung.android.app.aodservice"

    private val handler = Handler(Looper.getMainLooper())
    private val apps = MutableStateFlow<Set<String>?>(null)
    val listedApps = apps.asStateFlow()

    /**
     * Fills the list now, or, without the secure settings permission yet (it's granted over adb, which no callback
     * reports), checks every 5 s and fills it the moment the permission arrives.
     */
    fun start(ctx: Context) {
        val app = ctx.applicationContext
        if (granted(app)) {
            Thread { sync(app) }.start()
        } else handler.postDelayed({ start(app) }, 5_000)
    }

    fun granted(ctx: Context) =
        ctx.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("cover-apps", Context.MODE_PRIVATE)
    fun allowAll(ctx: Context) = prefs(ctx).getBoolean("all", true)

    @Synchronized fun setAllowAll(ctx: Context, enabled: Boolean) {
        prefs(ctx).edit().putBoolean("all", enabled).apply()
        if (enabled) sync(ctx)
    }

    @Synchronized fun setAllowed(ctx: Context, pkg: String, user: UserHandle, enabled: Boolean): Boolean {
        if (!granted(ctx)) return false
        val entry = "$pkg,${userId(user)}"
        val repo = Settings.Secure.getString(ctx.contentResolver, KEY) ?: return false
        val list = coverList(repo) ?: return false
        return put(ctx, repo, list, if (enabled) list + entry else list - entry)
    }

    @Synchronized fun restore(ctx: Context): Boolean {
        if (!granted(ctx)) return false
        val repo = Settings.Secure.getString(ctx.contentResolver, KEY) ?: return false
        val current = coverList(repo) ?: return false
        val original = prefs(ctx).getString("original", null) ?: return false
        prefs(ctx).edit().putBoolean("all", false).apply()
        return put(ctx, repo, current, original.split(';').filter { it.isNotEmpty() })
    }

    private fun put(ctx: Context, repo: String, current: List<String>, entries: List<String>): Boolean {
        if (!prefs(ctx).contains("original")) prefs(ctx).edit().putString("original", current.joinToString(";")).apply()
        val slots = repo.split('/').toMutableList()
        val next = entries.distinct()
        if (next == current) return true
        slots[25] = next.joinToString(";").ifEmpty { "0" }
        return runCatching { Settings.Secure.putString(ctx.contentResolver, KEY, slots.joinToString("/")) }
            .getOrDefault(false).also { if (it) apps.value = next.toSet() }
    }

    /** Adds every launchable app, for every profile. */
    @Synchronized fun sync(ctx: Context) {
        if (!allowAll(ctx) || !granted(ctx)) return
        val launcher = ctx.getSystemService(LauncherApps::class.java)
        val entries = ctx.getSystemService(UserManager::class.java).userProfiles.flatMap { user ->
            launcher.getActivityList(null, user).map { "${it.componentName.packageName},${userId(user)}" }
        }
        // Samsung's launcher too (on the cover it shows One UI's recents, which the navigation bar opens), and its AOD
        // settings (the setup checklist opens them).
        add(ctx, entries + "$RECENTS,0" + "$AOD_SETTINGS,0")
    }

    /**
     * Keeps the list up to date while OpenCover runs: new apps are added as they install, and MultiStar rewriting the
     * setting from its own copy (it does at boot, after OpenCover has started) puts them back a moment later.
     */
    fun watch(ctx: Context) {
        val app = ctx.applicationContext
        val again = Runnable { if (granted(app)) Thread { sync(app) }.start() }
        fun refresh() {
            apps.value = runCatching { Settings.Secure.getString(app.contentResolver, KEY) }
                .getOrNull()?.let(::coverList)?.toSet()
        }
        app.contentResolver.registerContentObserver(Settings.Secure.getUriFor(KEY), false, object : ContentObserver(handler) {
            // After a short wait, so MultiStar's own writes are done; a rewrite that leaves nothing missing writes nothing.
            override fun onChange(selfChange: Boolean) {
                refresh()
                handler.removeCallbacks(again)
                handler.postDelayed(again, 2_000)
            }
        })
        refresh()
        app.getSystemService(LauncherApps::class.java).registerCallback(object : LauncherApps.Callback() {
            override fun onPackageAdded(pkg: String, user: UserHandle) { add(app, listOf("$pkg,${userId(user)}")) }
            override fun onPackageRemoved(pkg: String, user: UserHandle) {}
            override fun onPackageChanged(pkg: String, user: UserHandle) {}
            override fun onPackagesAvailable(pkgs: Array<out String>, user: UserHandle, replacing: Boolean) {}
            override fun onPackagesUnavailable(pkgs: Array<out String>, user: UserHandle, replacing: Boolean) {}
        }, Handler(Looper.getMainLooper()))
    }

    @Synchronized private fun add(ctx: Context, entries: List<String>) {
        if (!allowAll(ctx) || !granted(ctx)) return
        val now = Settings.Secure.getString(ctx.contentResolver, KEY) ?: return
        val current = coverList(now) ?: return
        if (!put(ctx, now, current, current + entries)) Log.w("CoverAllowList", "couldn't write the cover list")
    }

    // UserHandle's id is hidden API; its toString is "UserHandle{<id>}".
    private fun userId(user: UserHandle) = user.toString().substringAfter('{').substringBefore('}')

    fun contains(entries: Set<String>, pkg: String, user: UserHandle) = "$pkg,${userId(user)}" in entries
}

/** Null for an unknown repository format, empty for a configured launcher with nothing selected. */
internal fun coverList(repo: String): List<String>? {
    val slot = repo.split('/').getOrNull(25) ?: return null
    return slot.split(';').filter { it.isNotEmpty() && it != "0" }
        .takeIf { entries -> entries.all { it.contains(',') } }
}

/**
 * [repo] with [entries] ("pkg,userId") added to its cover-app slot; null when there is nothing to add or the setting
 * isn't laid out as expected (MultiStar never set up, or a format this doesn't know), so it's left alone.
 */
fun withCoverApps(repo: String, entries: List<String>): String? {
    val list = coverList(repo) ?: return null
    val slots = repo.split('/').toMutableList()
    val missing = entries.distinct().filter { it !in list }
    if (missing.isEmpty()) return null
    slots[25] = (list + missing).joinToString(";")
    return slots.joinToString("/")
}
