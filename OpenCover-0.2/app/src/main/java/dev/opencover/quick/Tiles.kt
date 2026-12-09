package dev.opencover.quick

import android.content.Context
import android.provider.Settings
import kotlin.math.max

/** What a tile needs before it can switch. LATER: not working yet, shown grey. */
enum class Need { NONE, SHIZUKU, COVER_ROTATION, SECURE_SETTINGS, NOTIFICATION_ACCESS, LATER }

/** Declaration order is the default order. Ids (names) are saved, so never rename one. */
enum class Tile(val label: String, val need: Need) {
    WALLPAPER("Hình nền", Need.NONE),
    PHONE_MODE("Chế độ điện thoại", Need.NONE),
    WIFI("Wi-Fi", Need.SHIZUKU),
    BLUETOOTH("Bluetooth", Need.SHIZUKU),
    FLASHLIGHT("Đèn pin", Need.NONE),
    ROTATION("Tự xoay", Need.COVER_ROTATION),
    SOUND("Âm thanh", Need.NONE),
    DND("Không làm phiền", Need.NOTIFICATION_ACCESS),
    BATTERY_SAVER("Tiết kiệm pin", Need.SECURE_SETTINGS), // "low_power", which OpenCover may write
    LOCATION("Vị trí", Need.SECURE_SETTINGS),
    MOBILE_DATA("Dữ liệu di động", Need.SHIZUKU),
    AIRPLANE("Máy bay", Need.SHIZUKU),
    NFC("NFC", Need.SHIZUKU),
    DARK_MODE("Giao diện tối", Need.SHIZUKU),
    KEEP_AWAKE("Giữ sáng", Need.NONE),
    MIRROR("Mirror", Need.NONE), // Shizuku adds live touch and hides OpenCover for banking apps; not needed
    HOTSPOT("Điểm phát Wi-Fi", Need.SHIZUKU),
    INNER_TOUCH("Chặn màn hình trong", Need.NONE),
}

const val COLS = 4
const val ROWS = 2
const val PAGE_SIZE = COLS * ROWS

/** Null (never saved) = default. Unknown and repeated ids are dropped; tiles added later start hidden. */
fun parseTiles(saved: String?): List<Tile> =
    saved?.split(',')?.mapNotNull { id -> Tile.entries.find { it.name == id } }?.distinct() ?: Tile.entries.toList()

fun formatTiles(tiles: List<Tile>) = tiles.joinToString(",") { it.name }

fun hiddenTiles(shown: List<Tile>) = Tile.entries - shown.toSet()

fun List<Tile>.moved(from: Int, to: Int): List<Tile> = toMutableList().apply { add(to, removeAt(from)) }

/** Where a tile dragged by [dCols] columns and [dRows] rows lands. Stays on its page and in range. */
fun dropIndex(index: Int, dCols: Int, dRows: Int, size: Int): Int {
    val page = index / PAGE_SIZE
    val col = (index % COLS + dCols).coerceIn(0, COLS - 1)
    val row = (index % PAGE_SIZE / COLS + dRows).coerceIn(0, ROWS - 1)
    return (page * PAGE_SIZE + row * COLS + col).coerceAtMost(size - 1)
}

/** Tile pages, plus the "+" page in edit mode when something is hidden. */
fun pageCount(shown: Int, editing: Boolean, hidden: Int) =
    max(1, (shown + PAGE_SIZE - 1) / PAGE_SIZE) + if (editing && hidden > 0) 1 else 0

enum class Ringer {
    RING, VIBRATE, MUTE;

    /** Mute needs DND access; without it the cycle is Ring, Vibrate. */
    fun next(canMute: Boolean) = when (this) {
        RING -> VIBRATE
        VIBRATE -> if (canMute) MUTE else RING
        MUTE -> RING
    }
}

/** With no tiles left there is nothing to show, so stay in edit mode. */
fun inEditMode(editing: Boolean, shown: Int) = editing || shown == 0

fun usable(need: Need, has: Set<Need>) = need == Need.NONE || need != Need.LATER && need in has

object QuickPrefs {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("quick", Context.MODE_PRIVATE)
    fun tiles(ctx: Context): List<Tile> {
        val p = prefs(ctx)
        val saved = p.getString("tiles", null)
        var tiles = parseTiles(saved)
        if (!p.getBoolean("phone_mode_tile_added", false)) tiles = listOf(Tile.PHONE_MODE) + (tiles - Tile.PHONE_MODE)
        if (!p.getBoolean("wallpaper_tile_added", false)) tiles = listOf(Tile.WALLPAPER) + (tiles - Tile.WALLPAPER)
        if (!p.getBoolean("phone_mode_tile_added", false) || !p.getBoolean("wallpaper_tile_added", false))
            p.edit().putString("tiles", formatTiles(tiles)).putBoolean("phone_mode_tile_added", true)
                .putBoolean("wallpaper_tile_added", true).apply()
        return tiles
    }
    fun setTiles(ctx: Context, tiles: List<Tile>) = prefs(ctx).edit().putString("tiles", formatTiles(tiles)).apply()
}

/** The system settings page a long-press on [tile] opens; null when it has none (OpenCover's own tiles). */
fun settingsAction(tile: Tile): String? = when (tile) {
    Tile.WIFI -> Settings.ACTION_WIFI_SETTINGS
    Tile.BLUETOOTH -> Settings.ACTION_BLUETOOTH_SETTINGS
    Tile.SOUND -> Settings.ACTION_SOUND_SETTINGS
    Tile.DND -> "android.settings.ZEN_MODE_SETTINGS"
    Tile.BATTERY_SAVER -> Settings.ACTION_BATTERY_SAVER_SETTINGS
    Tile.LOCATION -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
    Tile.MOBILE_DATA -> "android.settings.DATA_USAGE_SETTINGS"
    Tile.AIRPLANE -> Settings.ACTION_AIRPLANE_MODE_SETTINGS
    Tile.NFC -> Settings.ACTION_NFC_SETTINGS
    Tile.DARK_MODE -> Settings.ACTION_DISPLAY_SETTINGS
    Tile.HOTSPOT -> "android.settings.TETHER_SETTINGS"
    Tile.FLASHLIGHT, Tile.ROTATION, Tile.KEEP_AWAKE, Tile.MIRROR, Tile.PHONE_MODE, Tile.WALLPAPER, Tile.INNER_TOUCH -> null
}
