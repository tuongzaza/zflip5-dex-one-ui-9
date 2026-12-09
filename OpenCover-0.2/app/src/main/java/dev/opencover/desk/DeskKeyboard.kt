package dev.opencover.desk

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.view.Gravity
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

internal class DeskKeyboard(private val ctx: Context, private val displayId: Int) {
    private var keyboard: LinearLayout? = null
    private var wm: WindowManager? = null

    fun hide() {
        keyboard?.let { runCatching { wm?.removeView(it) } }
        keyboard = null; wm = null
    }

    fun toggle() {
        if (keyboard != null) { hide(); return }
        val display = ctx.getSystemService(DisplayManager::class.java).getDisplay(displayId) ?: return
        val target = ctx.createWindowContext(display, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, null)
        val manager = target.getSystemService(WindowManager::class.java)
        val board = LinearLayout(target).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(8, 8, 8, 8)
            setBackgroundColor(0xff232739.toInt())
        }
        var upper = false
        val letters = mutableListOf<TextView>()
        fun line(keys: List<String>) {
            val row = LinearLayout(target).apply { gravity = Gravity.CENTER }
            keys.forEach { key ->
                row.addView(TextView(target).apply {
                    text = key; gravity = Gravity.CENTER; setTextColor(Color.WHITE)
                    textSize = 16f; setBackgroundColor(0xff343951.toInt())
                    if (key.length == 1 && key[0] in 'a'..'z') letters.add(this)
                    setOnClickListener {
                        when (key) {
                            "⇧" -> {
                                upper = !upper
                                letters.forEach { it.text = if (upper) it.text.toString().uppercase() else it.text.toString().lowercase() }
                            }
                            "⌫" -> Desk.keyboardKey("Backspace")
                            "Enter" -> Desk.keyboardKey("Enter")
                            "Dấu cách" -> Desk.keyboardKey(" ")
                            else -> Desk.keyboardKey(if (upper) key.uppercase() else key)
                        }
                    }
                }, LinearLayout.LayoutParams(if (key == "Dấu cách") 136 else 46, 40).apply { setMargins(2, 2, 2, 2) })
            }
            board.addView(row)
        }
        listOf("1234567890", "qwertyuiop", "asdfghjkl", "zxcvbnm").forEach { line(it.map(Char::toString)) }
        line(listOf("⇧", ",", "Dấu cách", ".", "⌫", "Enter"))
        runCatching {
            manager.addView(board, WindowManager.LayoutParams(-2, -2, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT).apply {
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL; y = Desk.TASKBAR_HEIGHT
            })
            keyboard = board; wm = manager
        }
    }
}
