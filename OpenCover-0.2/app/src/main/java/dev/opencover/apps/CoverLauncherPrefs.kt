package dev.opencover.apps

import android.content.Context

/** The cover Home can launch apps directly through Samsung, without a shell service. */
object CoverLauncherPrefs {
    private const val KEY = "standalone"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("cover_launcher", Context.MODE_PRIVATE)

    fun standalone(ctx: Context) = prefs(ctx).getBoolean(KEY, true)

    fun setStandalone(ctx: Context, enabled: Boolean) {
        prefs(ctx).edit().putBoolean(KEY, enabled).apply()
    }
}
