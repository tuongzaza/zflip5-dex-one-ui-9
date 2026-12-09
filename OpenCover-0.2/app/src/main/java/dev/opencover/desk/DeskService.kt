package dev.opencover.desk

import android.content.Context
import android.content.ContextWrapper
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.Binder
import android.os.Parcel
import android.util.Log
import android.view.Surface
import kotlin.system.exitProcess

/**
 * Runs as the shell user through Shizuku (a Shizuku user service), so the display it makes can be trusted: Samsung
 * lets apps run on it and starts its DeX desktop there, which it refuses for a display an app makes. The display draws
 * into the surface OpenCover shows on the monitor.
 */
class DeskService @JvmOverloads constructor(context: Context, private val appUid: Int = -1) : IDesk.Stub() {
    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        if (appUid >= 0 && Binder.getCallingUid() != appUid) throw SecurityException("OpenCover required")
        val token = Binder.clearCallingIdentity()
        return try { super.onTransact(code, data, reply, flags) } finally { Binder.restoreCallingIdentity(token) }
    }
    // Display calls check the caller's package against its user id: present as the shell, which this process is.
    private val shell = object : ContextWrapper(context) {
        override fun getPackageName() = "com.android.shell"
        override fun getOpPackageName() = "com.android.shell"
    }
    private var display: VirtualDisplay? = null

    override fun create(surface: Surface, width: Int, height: Int, dpi: Int, floating: Boolean, adaptAll: Boolean): Int {
        release()
        return runCatching {
            // The public constructor isn't exposed; DisplayManager(Context) is.
            val dm = DisplayManager::class.java.getDeclaredConstructor(Context::class.java).apply { isAccessible = true }.newInstance(shell)
            display = dm.createVirtualDisplay("OpenCover Desk", width, height, dpi, surface, FLAGS)
            display!!.display.displayId.also { id ->
                // Freeform: apps open as windows that move, resize and minimize, as on DeX.
                windowCommand("set-display-windowing-mode", "-d", "$id", if (floating) "5" else "1")
                if (adaptAll) windowCommand("set-ignore-orientation-request", "-d", "$id", "true")
            }
        }.getOrElse { Log.w("OpenCoverDesk", "couldn't make the desk display", it); -1 }
    }

    private val atm by lazy { Class.forName("android.app.ActivityTaskManager").getMethod("getService").invoke(null)!! }

    private fun windowCommand(vararg args: String) = runCatching {
        dev.opencover.quick.await(ProcessBuilder(listOf("/system/bin/cmd", "window") + args).start(), 2)?.exit == 0
    }.getOrDefault(false)

    override fun tasks(displayId: Int): Array<String> = runCatching {
        // IActivityTaskManager.getTasks(maxNum, filterOnlyVisibleRecents, keepIntentExtra, displayId), front first.
        val get = atm.javaClass.methods.first { it.name == "getTasks" && it.parameterTypes.size == 4 }
        @Suppress("UNCHECKED_CAST")
        (get.invoke(atm, 50, false, false, displayId) as List<android.app.ActivityManager.RunningTaskInfo>)
            .filter { t -> runCatching { t.javaClass.getMethod("getActivityType").invoke(t) == 1 }.getOrDefault(true) } // standard apps, not the desktop
            .mapNotNull { t -> t.baseActivity?.let { "${t.taskId} ${it.packageName} ${t.isVisible} ${starting(t)} ${bounds(t)} ${runCatching { t.javaClass.getField("isFocused").getBoolean(t) }.getOrDefault(false)}" } }
            .toTypedArray()
    }.getOrElse { Log.w("OpenCoverDesk", "couldn't list the desk's windows", it); emptyArray() }

    /** Asked to show but not drawn yet: the app is still starting. */
    private fun starting(t: android.app.ActivityManager.RunningTaskInfo) =
        runCatching { t.javaClass.getMethod("isVisibleRequested").invoke(t) == true && !t.isVisible }.getOrDefault(false)

    /** Where the window is on the desk, "left top right bottom". */
    private fun bounds(t: android.app.ActivityManager.RunningTaskInfo): String = runCatching {
        val config = t.javaClass.getField("configuration").get(t) as android.content.res.Configuration
        val wc = config.javaClass.getField("windowConfiguration").get(config)!!
        val r = wc.javaClass.getMethod("getBounds").invoke(wc) as android.graphics.Rect
        "${r.left} ${r.top} ${r.right} ${r.bottom}"
    }.getOrDefault("0 0 0 0")

    override fun showTask(taskId: Int, displayId: Int) {
        val options = android.app.ActivityOptions.makeBasic().setLaunchDisplayId(displayId).toBundle()
        runCatching { atm.javaClass.getMethod("startActivityFromRecents", Int::class.javaPrimitiveType, android.os.Bundle::class.java).invoke(atm, taskId, options) }
            .onFailure { Log.w("OpenCoverDesk", "couldn't show task $taskId", it) }
    }

    private fun ownsTask(taskId: Int, displayId: Int): Boolean =
        mouse?.locked != true && display?.display?.displayId == displayId && tasks(displayId).any { it.substringBefore(' ').toIntOrNull() == taskId }

    override fun resizeTask(taskId: Int, displayId: Int, left: Int, top: Int, right: Int, bottom: Int): Boolean {
        if (!ownsTask(taskId, displayId)) return false
        val mode = display?.display?.mode ?: return false
        if (left < 0 || top < 0 || right <= left || bottom <= top || right > mode.physicalWidth || bottom > mode.physicalHeight) return false
        return runCatching {
            atm.javaClass.getMethod("resizeTask", Int::class.javaPrimitiveType, android.graphics.Rect::class.java, Int::class.javaPrimitiveType)
                .invoke(atm, taskId, android.graphics.Rect(left, top, right, bottom), 2)
            true
        }.getOrElse { Log.w("OpenCoverDesk", "couldn't resize task $taskId", it); false }
    }

    override fun minimizeTask(taskId: Int, displayId: Int): Boolean {
        if (!ownsTask(taskId, displayId)) return false
        return runCatching {
            val type = Class.forName("com.samsung.android.multiwindow.MultiWindowManager")
            type.getMethod("minimizeTaskById", Int::class.javaPrimitiveType).invoke(type.getConstructor().newInstance(), taskId) == true
        }.getOrElse { Log.w("OpenCoverDesk", "couldn't minimize task $taskId", it); false }
    }

    override fun adaptWindow(taskId: Int, displayId: Int): Boolean {
        if (!ownsTask(taskId, displayId)) return false
        return runCatching {
            atm.javaClass.getMethod("setTaskResizeable", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
                .invoke(atm, taskId, 2)
            true
        }.getOrDefault(false)
    }

    // IWallpaperManager straight, so the calls carry the shell's package (WallpaperManager would send OpenCover's).
    private val wallpapers by lazy {
        val binder = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java).invoke(null, "wallpaper") as android.os.IBinder
        Class.forName("android.app.IWallpaperManager\$Stub").getMethod("asInterface", android.os.IBinder::class.java).invoke(null, binder)!!
    }

    override fun wallpaper(which: Int): String? = runCatching {
        val info = wallpapers.javaClass.getMethod("getWallpaperInfoWithFlags", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
            .invoke(wallpapers, which, 0) as android.app.WallpaperInfo?
        info?.component?.flattenToString() ?: IMAGE_WALLPAPER // no live wallpaper: the still one
    }.onFailure { Log.w("OpenCoverDesk", "couldn't read the wallpaper", it) }.getOrNull()

    override fun setWallpaper(component: String, which: Int) {
        val cn = android.content.ComponentName.unflattenFromString(component) ?: return
        runCatching {
            val builder = Class.forName("android.app.wallpaper.WallpaperDescription\$Builder").getConstructor().newInstance()
            builder.javaClass.getMethod("setComponent", android.content.ComponentName::class.java).invoke(builder, cn)
            val desc = builder.javaClass.getMethod("build").invoke(builder)!!
            wallpapers.javaClass.getMethod("setWallpaperComponentChecked", desc.javaClass, String::class.java,
                Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, android.os.Bundle::class.java)
                .invoke(wallpapers, desc, "com.android.shell", which, 0, null)
        }.onFailure { Log.w("OpenCoverDesk", "couldn't set the wallpaper to $component", it) }
    }

    override fun closeTask(taskId: Int) {
        val id = display?.display?.displayId ?: return
        if (!ownsTask(taskId, id)) return
        runCatching { atm.javaClass.getMethod("removeTask", Int::class.javaPrimitiveType).invoke(atm, taskId) }
            .onFailure { Log.w("OpenCoverDesk", "couldn't close task $taskId", it) }
    }

    override fun release() {
        stopMouse()
        display?.release()
        display = null
    }

    private var mouse: DeskMouse? = null
    private var remoteCursor: DeskRemoteCursor? = null

    override fun startMouse(displayId: Int, width: Int, height: Int, cursor: IDeskCursor): Boolean {
        stopMouse()
        val m = DeskMouse(displayId, width, height, cursor) { runCatching { focus(displayId) } }
        mouse = m // keep the pointer available to the phone even without a USB mouse
        deskId = displayId
        runCatching { cursor.moved(width / 2f, height / 2f, false) }
        remoteCursor = DeskRemoteCursor(displayId, width, height, cursor).also { it.start() }
        return m.start()
    }

    private var deskId = -1

    override fun focusDisplay(displayId: Int) {
        runCatching { focus(displayId) }
    }

    override fun setLocked(locked: Boolean) {
        mouse?.locked = locked
        // Unlocking must leave keyboard focus with the phone until the user clicks the desktop.
    }

    override fun touchpad(dx: Float, dy: Float, buttons: Int, scroll: Float) {
        if (deskId < 0 || display == null) return
        mouse?.touchpad(dx, dy, buttons, scroll)
    }

    override fun browserPointer(x: Float, y: Float, buttons: Int, scroll: Float) {
        mouse?.browserPointer(x, y, buttons, scroll)
    }

    override fun browserKey(key: String) {
        mouse?.browserKey(key)
    }

    override fun stopMouse() {
        remoteCursor?.stop(); remoteCursor = null
        mouse?.stop()
        mouse = null
    }

    /** IActivityTaskManager.focusTopTask(displayId): the desk becomes the focused display, so typing goes there. */
    private fun focus(displayId: Int) {
        atm.javaClass.getMethod("focusTopTask", Int::class.javaPrimitiveType).invoke(atm, displayId)
    }

    override fun destroy() {
        release()
        exitProcess(0)
    }

    private companion object {
        const val IMAGE_WALLPAPER = "com.android.systemui/com.android.systemui.wallpapers.ImageWallpaper"
        // DisplayManager.VIRTUAL_DISPLAY_FLAG_*: public, own content only, touch, content destroyed on removal, system
        // decorations (a launcher and taskbar), trusted, own display group, always unlocked, own focus.
        const val FLAGS = 1 or 8 or 64 or 256 or 512 or 1024 or 2048 or 4096 or 16384
    }
}
