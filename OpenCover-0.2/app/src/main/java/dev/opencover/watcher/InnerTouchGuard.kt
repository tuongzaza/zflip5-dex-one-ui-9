package dev.opencover.watcher

import android.app.KeyguardManager
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** An opt-in touch shield on the inner display, with a hardware-key exit even if the panel is damaged. */
internal object InnerTouchGuard {
    private val requested = MutableStateFlow(false)
    val enabled = requested.asStateFlow()
    private val handler = Handler(Looper.getMainLooper())
    private var layer: View? = null
    private var manager: WindowManager? = null
    private var up = false
    private var down = false
    private val unlock = Runnable { set(false) }

    fun set(on: Boolean) {
        val service = CoverAccessibility.instance
        requested.value = on && service != null
        if (!requested.value) {
            up = false; down = false
            handler.removeCallbacks(unlock)
        }
        service?.refreshScope()
        sync(service)
    }

    fun sync(service: CoverAccessibility?) {
        val main = service?.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
        if (!requested.value || service == null || main?.state != Display.STATE_ON || service.getSystemService(KeyguardManager::class.java).isKeyguardLocked) {
            layer?.let { runCatching { manager?.removeView(it) } }
            layer = null; manager = null
            return
        }
        if (layer != null) return
        val ctx = service.createWindowContext(main, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, null)
        val view = View(ctx).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            setOnTouchListener { _, _ -> true }
        }
        runCatching {
            val wm = ctx.getSystemService(WindowManager::class.java)
            wm.addView(view, WindowManager.LayoutParams(-1, -1, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT).apply {
                title = "OpenCover inner touch guard"; fitInsetsTypes = 0
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            })
            layer = view; manager = wm
        }
    }

    fun key(event: KeyEvent): Boolean {
        if (!requested.value || event.keyCode !in setOf(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN)) return false
        if (event.repeatCount != 0) return up && down
        if (event.keyCode == KeyEvent.KEYCODE_VOLUME_UP) up = event.action == KeyEvent.ACTION_DOWN
        else down = event.action == KeyEvent.ACTION_DOWN
        handler.removeCallbacks(unlock)
        if (up && down) handler.postDelayed(unlock, 3_000)
        return up && down
    }
}
