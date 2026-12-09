package dev.opencover.desk

import android.content.Context
import android.view.Display
import kotlin.math.roundToInt

internal class DeskPreferences(ctx: Context, display: Display?) {
    private val prefs = ctx.getSharedPreferences("desk", Context.MODE_PRIVATE)
    private val profile = display?.let { d ->
        d.deviceProductInfo?.let { product -> "${product.manufacturerPnpId}:${product.productId}:${d.name}" }
            ?: "${d.name}:${d.mode.physicalWidth}x${d.mode.physicalHeight}"
    } ?: "wifi"

    var autoBlackout: Boolean
        get() = prefs.getBoolean("auto_blackout", false)
        set(value) { prefs.edit().putBoolean("auto_blackout", value).apply() }
    var floating: Boolean
        get() = prefs.getBoolean("floating", true)
        set(value) { prefs.edit().putBoolean("floating", value).apply() }
    var adaptAll: Boolean
        get() = prefs.getBoolean("adapt_all", false)
        set(value) { prefs.edit().putBoolean("adapt_all", value).apply() }
    var adaptedApps: Set<String>
        get() = prefs.getStringSet("adapt_apps", emptySet()).orEmpty().toSet()
        set(value) { prefs.edit().putStringSet("adapt_apps", value).apply() }
    var resolution: Int
        get() = prefs.getInt("$profile:resolution", 0)
        set(value) { prefs.edit().putInt("$profile:resolution", value).apply() }
    var aspect: String
        get() = prefs.getString("$profile:aspect", "auto") ?: "auto"
        set(value) { prefs.edit().putString("$profile:aspect", value).apply() }
    var portrait: Boolean
        get() = prefs.getBoolean("$profile:portrait", false)
        set(value) { prefs.edit().putBoolean("$profile:portrait", value).apply() }
    var scale: Int
        get() = prefs.getInt("$profile:scale", 100).coerceIn(75, 150)
        set(value) { prefs.edit().putInt("$profile:scale", value).apply() }
    var pointer: Int
        get() = prefs.getInt("$profile:pointer", 100).coerceIn(75, 175)
        set(value) { prefs.edit().putInt("$profile:pointer", value).apply() }

    fun dimensions(nativeWidth: Int, nativeHeight: Int): Pair<Int, Int> {
        val long = resolution.takeIf { it in setOf(1280, 1600, 1920, 2560) } ?: maxOf(nativeWidth, nativeHeight)
        val ratio = when (aspect) {
            "16:9" -> 16f / 9
            "16:10" -> 16f / 10
            "4:3" -> 4f / 3
            else -> maxOf(nativeWidth, nativeHeight).toFloat() / minOf(nativeWidth, nativeHeight).coerceAtLeast(1)
        }
        val short = ((long / ratio).roundToInt() / 2 * 2).coerceAtLeast(2)
        return if (portrait) short to long else long to short
    }

    fun bounds(pkg: String) = prefs.getString("$profile:window:$pkg", null)
    fun saveBounds(pkg: String, encoded: String) {
        if (bounds(pkg) != encoded) prefs.edit().putString("$profile:window:$pkg", encoded).apply()
    }
}
