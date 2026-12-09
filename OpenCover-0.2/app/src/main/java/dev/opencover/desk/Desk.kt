package dev.opencover.desk

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.IBinder
import android.util.Log
import android.view.Display
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import dev.opencover.BuildConfig
import dev.opencover.COVER_DISPLAY
import dev.opencover.phone.RotationActivation
import dev.opencover.phone.RotationBridge
import dev.opencover.quick.ShizukuShell
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import rikka.shizuku.Shizuku

/**
 * A desktop on an external monitor (proof of concept). Samsung only mirrors the phone on a USB-C monitor, and the
 * monitor can't host apps. OpenCover covers it with its own window, and a trusted display made by [DeskService]
 * (through Shizuku) draws into that window: Samsung starts its DeX desktop there, and apps opened on it run on the
 * monitor while the phone shows something else.
 */
object Desk {
    private const val TAG = "OpenCoverDesk"
    private const val DPI = 160 // a desktop-like density on a 1080p monitor
    private var view: SurfaceView? = null
    private var helper: IDesk? = null
    private var pending: (() -> Unit)? = null // run once the helper is bound
    var displayId = -1; private set
    private var root: android.view.View? = null
    private var cursorView: android.view.View? = null
    private var pointer: DeskPointer? = null
    private var taskbar: DeskTaskbar? = null
    internal const val TASKBAR_HEIGHT = 56
    private var layouts: DeskLayout? = null
    private const val HELPER_VERSION = 23
    private var localHelper = false
    private var activationAt = -30_000L
    @Volatile private var profile: DeskPreferences? = null
    private val observed = mutableSetOf<Int>()
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    // The helper says where the mouse is; the cursor is drawn here, over the desk (the system draws none there).
    private val cursorListener = object : IDeskCursor.Stub() {
        override fun moved(x: Float, y: Float, down: Boolean) = main.post { pointer?.moved(x, y, down) }.let { }
    }

    /** The monitor, if one is plugged in: a presentation display that isn't the cover. */
    fun monitor(ctx: Context): Display? = ctx.getSystemService(DisplayManager::class.java)
        .getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).firstOrNull {
            it.displayId != COVER_DISPLAY && it.displayId != Display.DEFAULT_DISPLAY && it.displayId != displayId &&
                it.name !in setOf("OpenCover Desk", "OpenCover-mirror")
        }

    val running get() = view != null || frames != null
    private fun ownHelper() = runCatching { RotationBridge.service.value?.desktop() }.getOrNull()
    fun available() = ownHelper() != null || ShizukuShell.allowed()

    internal fun backendChanged(service: AccessibilityService) {
        if (localHelper && RotationBridge.service.value == null) stop()
        displaysChanged(service)
    }

    private val args by lazy {
        Shizuku.UserServiceArgs(ComponentName(BuildConfig.APPLICATION_ID, DeskService::class.java.name))
            // A running helper of another version is replaced: bump HELPER_VERSION whenever IDesk or DeskService changes.
            .daemon(false).processNameSuffix("desk").debuggable(BuildConfig.DEBUG).version(HELPER_VERSION)
    }
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            helper = IDesk.Stub.asInterface(binder)
            pending?.invoke(); pending = null
        }
        override fun onServiceDisconnected(name: ComponentName?) {
            val disconnected = helper
            main.post {
                if (helper !== disconnected) return@post
                helper = null
                val ctx = service ?: return@post
                if (running) {
                    Log.w(TAG, "desk helper disconnected; rebuilding when Shizuku is available")
                    stop()
                    main.postDelayed({ displaysChanged(ctx) }, 1_500)
                }
            }
        }
    }

    fun wanted(ctx: Context) = ctx.getSharedPreferences("desk", Context.MODE_PRIVATE).getBoolean("on", false)
    fun setWanted(ctx: Context, on: Boolean) = ctx.getSharedPreferences("desk", Context.MODE_PRIVATE).edit().putBoolean("on", on).apply()
    /** The cover goes black while the desk runs (on unless turned off). */
    fun dimCover(ctx: Context) = ctx.getSharedPreferences("desk", Context.MODE_PRIVATE).getBoolean("dim_cover", true)
    fun setDimCover(ctx: Context, on: Boolean) = ctx.getSharedPreferences("desk", Context.MODE_PRIVATE).edit().putBoolean("dim_cover", on).apply()
    private var dim: CoverDim? = null
    /** OpenCover's background behind the desk (on unless turned off). */
    fun wallpaper(ctx: Context) = ctx.getSharedPreferences("desk", Context.MODE_PRIVATE).getBoolean("wallpaper", true)
    fun setWallpaper(ctx: Context, on: Boolean) = ctx.getSharedPreferences("desk", Context.MODE_PRIVATE).edit().putBoolean("wallpaper", on).apply()
    val coverDark get() = dim?.dark == true

    /** The monitor the desk is on, -1 when it isn't running. */
    var monitorId = -1; private set

    /** A display came or went: the desk starts on a monitor plugged in, and stops when it's unplugged. Main thread. */
    fun displaysChanged(service: AccessibilityService) {
        val monitor = monitor(service)
        val deskGone = displayId >= 0 && service.getSystemService(DisplayManager::class.java).getDisplay(displayId) == null
        if (running && (deskGone || view != null && monitor?.displayId != monitorId)) {
            if (deskGone) Log.w(TAG, "desk display disappeared; clearing the stale session")
            stop()
        }
        if (!running && monitor != null && wanted(service)) {
            if (available()) Log.i(TAG, start(service)) else activate(service)
        }
        PhoneModeActivity.moveIfNeeded(service)
    }

    internal fun activate(ctx: Context) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (available() || now - activationAt < 20_000L) return
        activationAt = now
        CoroutineScope(Dispatchers.Main).launch { RotationActivation.start(ctx.applicationContext) }
    }

    /** Covers the monitor and shows the desk there (Samsung's DeX desktop), opening [open] on it if given. */
    fun start(service: AccessibilityService, open: String? = null): String {
        if (running) return "Desk already running"
        if (!available()) { activate(service); return "Khởi động dịch vụ OpenCover để dùng Desk" }
        val monitor = monitor(service) ?: return "No external monitor found"
        val mode = monitor.mode
        val settings = DeskPreferences(service, monitor)
        val (w, h) = settings.dimensions(mode.physicalWidth, mode.physicalHeight)
        DeskBackground.setAspect(service, w.toFloat() / h) // the adjust screen frames this shape
        val wctx = service.createDisplayContext(monitor).createWindowContext(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, null)
        val sv = SurfaceView(wctx)
        val frame = android.widget.FrameLayout(wctx)
        frame.setBackgroundColor(android.graphics.Color.BLACK)
        frame.addView(sv, android.widget.FrameLayout.LayoutParams(-1, -1, android.view.Gravity.CENTER))
        frame.addOnLayoutChangeListener { _, l, t, r, b, _, _, _, _ ->
            val scale = minOf((r - l).toFloat() / w, (b - t).toFloat() / h)
            val lp = sv.layoutParams
            val fw = (w * scale).toInt().coerceAtLeast(1)
            val fh = (h * scale).toInt().coerceAtLeast(1)
            if (lp.width != fw || lp.height != fh) { lp.width = fw; lp.height = fh; sv.layoutParams = lp }
        }
        sv.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                size = w to h
                // OpenCover draws the desk onto the monitor (an animated background goes where the desk shows its key colour).
                val c = DeskCompositor(holder.surface, w, h)
                val target = c.input?.also { compositor = c; showVideo(service, w, h) } ?: holder.surface
                withHelper { make(service, target, w, h, open) }
            }
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}
            override fun surfaceDestroyed(holder: SurfaceHolder) {
                runCatching { helper?.release() }; displayId = -1
                compositor?.release(); compositor = null
            }
        })
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
            PixelFormat.OPAQUE,
        )
        return runCatching {
            val wm = wctx.getSystemService(WindowManager::class.java)
            profile = settings
            this.service = service
            wm.addView(frame, lp); view = sv; root = frame
            // Phone mode stays usable at its normal scale; touchpad is an explicit choice.
            // The cursor in a small window of its own above the desk (the desk's picture would cover a view in its window).
            val arrow = android.widget.ImageView(wctx)
            wm.addView(arrow, WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT).apply { gravity = android.view.Gravity.TOP or android.view.Gravity.START; x = w / 2; y = h / 2 })
            cursorView = arrow
            // The system's pointer images at the desk's density.
            lock = DeskLock(wctx)
            pointer = DeskPointer(arrow, wctx.createConfigurationContext(android.content.res.Configuration().apply { densityDpi = DPI * settings.pointer / 100 })) { x, y ->
                (sv.left + x * sv.width / w) to (sv.top + y * sv.height / h)
            }
            monitorId = monitor.displayId
            // An animated own background whose video isn't made yet (it takes a few seconds): make it, then show it.
            if (wallpaper(service) && DeskBackground.hasOwn(service) && DeskBackground.video(service) == null) Thread {
                DeskBackground.makeVideo(service)
                if (DeskBackground.video(service) != null) main.post { backgroundChanged() }
            }.apply { priority = Thread.MIN_PRIORITY }.start()
            (service as? dev.opencover.watcher.CoverAccessibility)?.refreshScope() // hear the taskbar's Recents button
            "Desk on monitor ${monitor.displayId}"
        }
            .getOrElse { Log.w(TAG, "couldn't cover the monitor", it); "Couldn't cover the monitor: ${it.message}" }
    }

    private fun withHelper(block: () -> Unit) {
        if (helper != null) return block()
        helper = ownHelper()
        if (helper != null) { localHelper = true; block(); return }
        localHelper = false
        pending = block
        runCatching { Shizuku.bindUserService(args, connection) }.onFailure { Log.w(TAG, "couldn't start the desk helper", it) }
    }

    private fun make(ctx: Context, surface: Surface, w: Int, h: Int, open: String?) {
        // Before the display exists, so it starts with it.
        if (view != null) useOurWallpaper(ctx, w, h)
        val settings = profile ?: DeskPreferences(ctx, null)
        val id = runCatching { helper?.create(surface, w, h, DPI * settings.scale / 100, settings.floating, settings.adaptAll) }.getOrNull() ?: -1
        displayId = id
        layouts = if (id >= 0) DeskLayout(w, (h - TASKBAR_HEIGHT).coerceAtLeast(1)) else null
        Log.i(TAG, "desk display $id (${w}x$h)")
        if (id < 0) {
            main.post { if (displayId < 0 && running) stop() }
            return
        }
        if (id >= 0) {
            val ok = runCatching { helper?.startMouse(id, w, h, cursorListener) }.getOrNull() == true
            Log.i(TAG, if (ok) "watching for a desktop mouse" else "mouse watcher unavailable")
            taskbar?.stop()
            taskbar = DeskTaskbar(ctx, id).also { it.start() }
            if (view != null) main.post { if (displayId == id) PhoneModeActivity.open(ctx) }
            if (settings.autoBlackout) main.postDelayed({ if (displayId == id && !locked) restCover() }, 5_000)
            // Gaming mode on plug-in: the game app once the desktop has settled.
            if (DeskGame.auto(ctx) && DeskGame.app(ctx) != null) main.postDelayed({ if (displayId == id) Log.i(TAG, DeskGame.play(ctx)) }, 3_000)
        }
        if (open == null) return
        Thread {
            val out = ShizukuShell.output("sh", "-c",
                "am start --display $id -f 0x18000000 \$(cmd package resolve-activity --brief -c android.intent.category.LAUNCHER $open | tail -1) 2>&1")
            Log.i(TAG, "open $open on $id: $out")
        }.start()
    }

    /**
     * Samsung shows the main screen's home wallpaper behind the desk, but only its own wallpapers (another app's live
     * wallpaper isn't allowed there, and its Fold one draws black). So while the desk runs, the home wallpaper becomes
     * the desk's background ([DeskBackground]) as a picture cropped as chosen; for an animated one, the solid colour
     * [DeskCompositor] swaps for the video (Samsung plays video wallpapers on the lock screen only). The live wallpaper before is put back in [stop]; a picture someone set is left alone,
     * as it couldn't be put back.
     */
    private fun useOurWallpaper(ctx: Context, w: Int, h: Int) {
        background = DeskBackground.picture(ctx, w, h) ?: return // decoded either way, for the lock screen
        if (!wallpaper(ctx)) return restoreWallpaper(ctx)
        val prefs = ctx.getSharedPreferences("desk", Context.MODE_PRIVATE)
        // Read by the helper: apps aren't told which live wallpaper is set.
        val now = runCatching { helper?.wallpaper(MAIN_HOME) }.getOrNull() ?: return
        val saved = prefs.getString("previous_wallpaper", null)
        if (now == IMAGE_WALLPAPER && (saved == null || saved == IMAGE_WALLPAPER)) return
        if (saved == null) prefs.edit().putString("previous_wallpaper", now).apply() // else a crash left ours: keep the saved one
        // Animated: the wallpaper is the key colour the compositor swaps for the video.
        val picture = if (compositor?.animated == true) android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
            .apply { eraseColor(DeskCompositor.KEY) } else background
        runCatching { android.app.WallpaperManager.getInstance(ctx).setBitmap(picture, null, false, MAIN_HOME) }
            .onSuccess { Log.i(TAG, "desk background set (was $now)") }
            .onFailure { Log.w(TAG, "couldn't set the desk background", it) }
    }

    private var compositor: DeskCompositor? = null
    @Volatile private var frames: DeskFrames? = null
    private var lan: DeskLan? = null
    private val sharingInfo = kotlinx.coroutines.flow.MutableStateFlow<Pair<String, String>?>(null)
    internal val sharing: kotlinx.coroutines.flow.StateFlow<Pair<String, String>?> = sharingInfo

    internal fun share(ctx: AccessibilityService): String? {
        if (lan != null) return null
        if (!available()) return "Khởi động dịch vụ OpenCover trước."
        val settings = profile ?: DeskPreferences(ctx, null)
        val wired = view
        val (w, h) = if (wired != null) size else settings.dimensions(1280, 720)
        if (w < 2 || h < 2) return "Desk đang khởi động."
        val keyguard = ctx.getSystemService(android.app.KeyguardManager::class.java)
        return runCatching {
            val target = DeskFrames(w, h, wired)
            val network = try {
                DeskLan(ctx, { target.jpeg.takeIf { !locked && !keyguard.isKeyguardLocked } },
                    { displayId >= 0 && !locked && !keyguard.isKeyguardLocked }, ::browserInput)
            } catch (failure: Exception) {
                target.close()
                throw failure
            }
            frames = target
            lan = network
            sharingInfo.value = network.address to network.pin
            if (wired == null) {
                service = ctx
                profile = settings
                size = w to h
                withHelper { make(ctx, requireNotNull(target.surface), w, h, null) }
                ctx.let { (it as? dev.opencover.watcher.CoverAccessibility)?.refreshScope() }
            }
            null
        }.getOrElse { e -> Log.w(TAG, "couldn't start LAN sharing", e); e.message ?: "Không phát được Desk." }
    }

    internal fun endSharing() {
        if (view == null && frames != null) stop() else stopSharing()
    }

    private fun stopSharing() {
        runCatching { lan?.close() }; lan = null
        runCatching { helper?.browserPointer(0f, 0f, 0, 0f) }
        frames?.close(); frames = null
        sharingInfo.value = null
    }

    private fun browserInput(body: String) {
        if (body.startsWith("k ")) { runCatching { helper?.browserKey(body.substring(2)) }; return }
        val parts = body.split(' ')
        if (parts.size != 5 || parts[0] != "p") return
        val x = parts[1].toFloatOrNull() ?: return
        val y = parts[2].toFloatOrNull() ?: return
        val buttons = parts[3].toIntOrNull() ?: return
        val wheel = parts[4].toFloatOrNull() ?: return
        runCatching { helper?.browserPointer(x, y, buttons, wheel) }
    }

    internal fun keyboardKey(key: String) { runCatching { helper?.browserKey(key) } }

    /** The animated background's video and the part of it shown (fractions), or null for a still one. */
    private fun deskVideo(ctx: Context, w: Int, h: Int): Pair<java.io.File, android.graphics.RectF>? {
        if (!wallpaper(ctx) || DeskGame.playing != null) return null // gaming mode keeps the GPU for the game
        val video = DeskBackground.video(ctx) ?: return null
        val c = runCatching {
            android.media.MediaMetadataRetriever().use { m ->
                m.setDataSource(video.path)
                val vw = m.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)!!.toInt()
                val vh = m.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)!!.toInt()
                DeskBackground.fitted(ctx, vw, vh, w, h)
            }
        }.getOrNull() ?: return null
        return video to android.graphics.RectF(c.x, c.y, c.x + c.w, c.y + c.h)
    }

    /** The desk's background changed: start the desk again so the monitor shows it. */
    fun backgroundChanged() {
        val ctx = service ?: return
        val (w, h) = size
        showVideo(ctx, w, h)
        useOurWallpaper(ctx, w, h)
    }

    /** The compositor shows the animated background's video, or none (a still background, gaming mode). */
    private fun showVideo(ctx: Context, w: Int, h: Int) {
        val c = compositor ?: return
        val video = deskVideo(ctx, w, h)
        Log.i(TAG, "desk background from ${DeskBackground.source(ctx)?.name}, video ${video?.first?.name}")
        c.setVideo(video?.first, video?.second ?: android.graphics.RectF(0f, 0f, 1f, 1f))
    }

    private var size = 0 to 0

    /** The desk's size in pixels (the monitor's). */
    val deskSize get() = size

    /** The desk becomes the focused display. */
    fun focusDesk() { runCatching { helper?.focusDisplay(displayId) } }

    /** Explicit phone-only blackout; ordinary phone mode stays usable until requested again. */
    fun restCover() {
        main.post {
            val ctx = service ?: return@post
            if (!running) return@post
            runCatching {
                dim?.stop()
                dim = CoverDim(ctx, PhoneModeActivity.phoneDisplay(ctx)).also { it.start() }
                focusDesk()
            }.onFailure { Log.w(TAG, "couldn't black out the phone display", it) }
        }
    }

    fun post(block: () -> Unit) { main.post(block) }

    fun phoneTouchpad(ctx: Context) = ctx.getSharedPreferences("desk", Context.MODE_PRIVATE).getBoolean("phone_touchpad", false)
    fun phoneMode(ctx: Context, touchpad: Boolean) {
        runCatching { helper?.touchpad(0f, 0f, 0, 0f) }
        ctx.getSharedPreferences("desk", Context.MODE_PRIVATE).edit().putBoolean("phone_touchpad", touchpad).apply()
    }
    fun touchpad(dx: Float = 0f, dy: Float = 0f, buttons: Int = 0, scroll: Float = 0f) {
        val ctx = service ?: return
        if (phoneTouchpad(ctx) && !locked) runCatching { helper?.touchpad(dx, dy, buttons, scroll) }
    }

    private fun restoreWallpaper(ctx: Context) {
        val prefs = ctx.getSharedPreferences("desk", Context.MODE_PRIVATE)
        val previous = prefs.getString("previous_wallpaper", null) ?: return
        if (runCatching { helper?.setWallpaper(previous, MAIN_HOME) != null }.getOrDefault(false)) prefs.edit().remove("previous_wallpaper").apply()
    }

    /** WallpaperManager's home (1) with Samsung's main-screen flag (4); 16 would be the cover's. */
    private const val MAIN_HOME = 5
    private const val IMAGE_WALLPAPER = "com.android.systemui/com.android.systemui.wallpapers.ImageWallpaper"

    fun stop() {
        val v = view
        val ctx = v?.context ?: service ?: return
        closePrompt?.dismiss(); closePrompt = null
        stopSharing()
        PhoneModeActivity.current?.finish()
        restoreWallpaper(ctx)
        DeskGame.leave(background = false)
        taskbar?.stop(); taskbar = null
        dim?.stop(); dim = null
        lock?.hide(); lock = null; locked = false; background = null; service = null
        runCatching { helper?.release() }
        if (v != null) runCatching { ctx.getSystemService(WindowManager::class.java).removeView(root ?: v) }
        cursorView?.let { c -> runCatching { c.context.getSystemService(WindowManager::class.java).removeView(c) } }
        root = null; cursorView = null; pointer = null
        view = null
        displayId = -1
        layouts = null
        profile = null
        synchronized(observed) { observed.clear() }
        monitorId = -1
        if (!localHelper) runCatching { Shizuku.unbindUserService(args, connection, true) }
        helper = null; pending = null
        localHelper = false
        dev.opencover.watcher.CoverAccessibility.instance?.refreshScope()
    }

    private var lock: DeskLock? = null
    @Volatile private var locked = false

    /** The phone locked or unlocked (the taskbar's poll): the lock screen covers the monitor, the desk takes no input. */
    fun lockChanged(now: Boolean) {
        if (now == locked) return
        locked = now
        runCatching { helper?.setLocked(now) }
        main.post {
            val l = lock ?: return@post
            if (now) l.show(background, deskContext()) else l.hide()
            cursorView?.visibility = if (now) android.view.View.GONE else android.view.View.VISIBLE
        }
    }

    private var service: AccessibilityService? = null

    /** A window context on the desk display, for OpenCover's windows there. */
    private fun deskContext(): Context? {
        val s = service ?: return null
        val d = s.getSystemService(DisplayManager::class.java).getDisplay(displayId) ?: return null
        return s.createDisplayContext(d).createWindowContext(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, null)
    }

    /** OpenCover's background fitted to the monitor, for the lock screen; set with the desk's wallpaper. */
    private var background: android.graphics.Bitmap? = null

    /** Read only a tiny native-caption patch next to our controls, from the surface already on the monitor. */
    internal fun captionColor(caption: DeskLayout.Bounds, color: (Int) -> Unit) {
        val sv = view ?: return
        val (w, h) = size
        if (!sv.isAttachedToWindow || w <= 0 || h <= 0 || sv.width <= 0 || sv.height <= 0 || caption.left < 4) return
        val src = android.graphics.Rect(
            (caption.left - 4) * sv.width / w, (caption.top + 8) * sv.height / h,
            (caption.left - 1) * sv.width / w, (caption.bottom - 8) * sv.height / h)
        if (src.width() <= 0 || src.height() <= 0 || src.top < 0 || src.right > sv.width || src.bottom > sv.height) return
        val patch = android.graphics.Bitmap.createBitmap(3, 24, android.graphics.Bitmap.Config.ARGB_8888)
        runCatching {
            android.view.PixelCopy.request(sv, src, patch, { result ->
                try {
                    if (result == android.view.PixelCopy.SUCCESS) {
                        val pixels = IntArray(72)
                        patch.getPixels(pixels, 0, 3, 0, 0, 3, 24)
                        DeskCaptionPalette.dominant(pixels)?.let(color)
                    }
                } finally { patch.recycle() }
            }, main)
        }.onFailure { patch.recycle(); Log.w(TAG, "couldn't read caption colour", it) }
    }

    /** The desk's windows changed (the taskbar's poll): the pointer resizes on their edges. */
    fun windowsChanged(windows: List<Window>) {
        pointer?.windows = windows
        layouts?.let { layout ->
            layout.retain(windows.map { it.task }.toSet())
            val settings = profile ?: return
            synchronized(observed) {
                observed.retainAll(windows.map { it.task }.toSet())
                windows.filter { it.visible && !it.starting && !it.bounds.isEmpty }.forEach { window ->
                    val bounds = window.layoutBounds()
                    val first = observed.add(window.task)
                    val saved = if (first && settings.floating) layout.decode(settings.bounds(window.pkg)) else null
                    if (first && (settings.adaptAll || window.pkg in settings.adaptedApps))
                        runCatching { helper?.adaptWindow(window.task, displayId) }
                    if (saved != null && saved != bounds && windows.none { it.task != window.task && it.pkg == window.pkg }) {
                        if (runCatching { helper?.resizeTask(window.task, displayId, saved.left, saved.top, saved.right, saved.bottom) }.getOrNull() == true) {
                            layout.observe(window.task, saved)
                            return@forEach
                        }
                    }
                    if (settings.floating && !layout.isMaximized(bounds)) {
                        val fitted = layout.fit(bounds)
                        if (fitted != bounds && window.bounds.width() > 1 && window.bounds.height() > 1)
                            runCatching { helper?.resizeTask(window.task, displayId, fitted.left, fitted.top, fitted.right, fitted.bottom) }
                        layout.observe(window.task, fitted)
                        settings.saveBounds(window.pkg, layout.encode(fitted))
                    }
                }
            }
        }
    }

    /**
     * The mouse went over a view on the desk (the app's hover event): the text beam over a text field. Only the view's
     * type is looked at, never what it shows.
     */
    fun onHover(event: android.view.accessibility.AccessibilityEvent) {
        if (displayId < 0 || event.displayId != displayId) return
        val cls = event.className?.toString().orEmpty()
        pointer?.overText = cls.endsWith("EditText") || cls.endsWith("AutoCompleteTextView")
    }

    /** An app window on the desk. */
    data class Window(val task: Int, val pkg: String, val visible: Boolean, val starting: Boolean = false,
                      val bounds: android.graphics.Rect = android.graphics.Rect(), val focused: Boolean = false)

    /** The desk's app windows, front first, minimized ones included. */
    fun windows(): List<Window> = runCatching { helper?.tasks(displayId) }.getOrNull().orEmpty().mapNotNull { line ->
        val f = line.split(' ').takeIf { it.size == 9 } ?: return@mapNotNull null
        Window(f[0].toInt(), f[1], f[2].toBoolean(), f[3].toBoolean(), android.graphics.Rect(f[4].toInt(), f[5].toInt(), f[6].toInt(), f[7].toInt()), f[8].toBoolean())
    }

    fun show(task: Int) { runCatching { helper?.showTask(task, displayId) } }
    fun close(task: Int) { runCatching { helper?.closeTask(task) } }

    private var closePrompt: android.app.AlertDialog? = null
    internal fun confirmClose(task: Int, after: () -> Unit = {}) {
        if (locked) return
        val ctx = deskContext() ?: return
        closePrompt?.dismiss()
        runCatching {
            val prompt = android.app.AlertDialog.Builder(ctx)
                .setTitle("Đóng cửa sổ?").setMessage("Hãy lưu công việc đang làm trước khi đóng ứng dụng.")
                .setNegativeButton("Hủy", null).setPositiveButton("Đóng") { _, _ -> close(task); after() }.create()
            prompt.window?.setType(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY)
            prompt.setOnDismissListener { if (closePrompt === prompt) closePrompt = null }
            prompt.show()
            closePrompt = prompt
        }.onFailure { Log.w(TAG, "couldn't ask before closing a window", it) }
    }

    private fun Window.layoutBounds() = DeskLayout.Bounds(bounds.left, bounds.top, bounds.right, bounds.bottom)
    internal fun isMaximized(window: Window) = layouts?.isMaximized(window.layoutBounds()) == true

    private fun place(task: Int, b: DeskLayout.Bounds): String? {
        return runCatching {
            val h = helper ?: return "Shizuku chưa sẵn sàng"
            h.showTask(task, displayId)
            if (h.resizeTask(task, displayId, b.left, b.top, b.right, b.bottom)) null else "Không đổi được kích thước cửa sổ"
        }.getOrElse { Log.w(TAG, "couldn't place task $task", it); "Không điều khiển được cửa sổ" }
    }

    internal fun toggleMaximize(task: Int): String? {
        val layout = layouts ?: return "Desktop chưa sẵn sàng"
        val window = windows().firstOrNull { it.task == task } ?: return "Cửa sổ đã đóng"
        return place(task, layout.toggle(task, window.layoutBounds()))
    }
    internal fun minimize(task: Int): String? = runCatching {
        if (helper?.minimizeTask(task, displayId) == true) null else "Không thu nhỏ được cửa sổ"
    }.getOrElse { Log.w(TAG, "couldn't minimize task $task", it); "Không thu nhỏ được cửa sổ" }

    internal fun snap(task: Int, count: Int, index: Int): String? {
        if (count !in 2..3 || index !in 0 until count) return "Vùng cửa sổ không hợp lệ"
        val layout = layouts ?: return "Desktop chưa sẵn sàng"
        return place(task, layout.columns(count)[index])
    }
    internal fun arrange(count: Int): String? {
        if (count !in 2..3) return "Số vùng không hợp lệ"
        val layout = layouts ?: return "Desktop chưa sẵn sàng"
        val tasks = windows().filter { it.pkg != service?.packageName }.take(count)
        if (tasks.size < count) return "Mở ít nhất $count ứng dụng trên desktop"
        val columns = layout.columns(count)
        tasks.forEachIndexed { i, window -> place(window.task, columns[i])?.let { return it } }
        return null
    }

    /**
     * DeX's taskbar Recents button sends the Recents key, which the folded phone ignores (and would show on the phone,
     * not here), so OpenCover answers the button's click with its own switcher on the desk.
     * ponytail: matched by its English label; match the launcher's own string if other languages need it.
     */
    fun onClick(service: Context, event: android.view.accessibility.AccessibilityEvent) {
        if (displayId < 0 || event.displayId != displayId || event.packageName != "com.sec.android.app.launcher") return
        if (event.contentDescription?.toString() != "Recents") return
        openRecents(service)
    }

    internal fun openRecents(service: Context) {
        if (displayId < 0 || locked) return
        // Apps' windows on the desk are freeform and always on top, so Recents is a freeform window too, over the whole desk.
        val size = service.getSystemService(DisplayManager::class.java).getDisplay(displayId)?.mode ?: return
        val options = android.app.ActivityOptions.makeBasic().setLaunchDisplayId(displayId)
            .setLaunchBounds(android.graphics.Rect(0, 0, size.physicalWidth, size.physicalHeight))
        runCatching {
            service.startActivity(android.content.Intent(service, DeskRecentsActivity::class.java)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_NO_ANIMATION), options.toBundle())
        }.onFailure { Log.w(TAG, "couldn't open the desk's recents", it) }
    }
}
