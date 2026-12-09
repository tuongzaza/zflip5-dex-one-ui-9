package dev.opencover.desk

import kotlin.math.roundToInt

/** Pixel geometry and per-task restore history for the desktop work area (taskbar excluded). */
internal class DeskLayout(private val width: Int, private val height: Int) {
    data class Bounds(val left: Int, val top: Int, val right: Int, val bottom: Int)
    private val normal = mutableMapOf<Int, Bounds>()

    init { require(width > 0 && height > 0) }

    fun columns(count: Int): List<Bounds> {
        require(count in 2..3)
        return List(count) { i -> Bounds(width * i / count, 0, width * (i + 1) / count, height) }
    }
    fun isMaximized(b: Bounds) = b.left == 0 && b.top == 0 && b.right == width && b.bottom >= height

    fun fit(b: Bounds): Bounds {
        val w = (b.right - b.left).coerceIn(1, width)
        val h = (b.bottom - b.top).coerceIn(1, height)
        val x = b.left.coerceIn(0, width - w)
        val y = b.top.coerceIn(0, height - h)
        return Bounds(x, y, x + w, y + h)
    }

    fun encode(b: Bounds): String = with(fit(b)) {
        listOf(left.toFloat() / width, top.toFloat() / height, right.toFloat() / width, bottom.toFloat() / height).joinToString(",")
    }

    fun decode(raw: String?): Bounds? {
        val parts = raw?.split(',')?.mapNotNull { it.toFloatOrNull()?.takeIf { n -> n in 0f..1f } } ?: return null
        if (parts.size != 4 || parts[0] >= parts[2] || parts[1] >= parts[3]) return null
        return fit(Bounds((parts[0] * width).roundToInt(), (parts[1] * height).roundToInt(),
            (parts[2] * width).roundToInt(), (parts[3] * height).roundToInt()))
    }

    @Synchronized fun observe(task: Int, b: Bounds) {
        if (b.right > b.left && b.bottom > b.top && !isMaximized(b)) normal[task] = b
    }
    @Synchronized fun toggle(task: Int, current: Bounds): Bounds {
        if (!isMaximized(current)) {
            observe(task, current)
            return Bounds(0, 0, width, height)
        }
        val b = normal[task] ?: Bounds(width / 6, height / 8, width - width / 6, height - height / 8)
        return fit(b)
    }
    @Synchronized fun retain(tasks: Set<Int>) { normal.keys.retainAll(tasks) }
}
