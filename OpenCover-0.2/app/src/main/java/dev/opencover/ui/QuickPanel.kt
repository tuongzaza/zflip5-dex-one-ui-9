package dev.opencover.ui

import android.app.Activity
import android.view.WindowInsetsController
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.opencover.apps.CoverLauncherPrefs
import dev.opencover.nav.NavBar
import dev.opencover.quick.COLS
import dev.opencover.quick.Need
import dev.opencover.quick.PAGE_SIZE
import dev.opencover.quick.QuickPrefs
import dev.opencover.quick.QuickState
import dev.opencover.phone.RotationBridge
import dev.opencover.quick.ROWS
import dev.opencover.quick.Ringer
import dev.opencover.quick.Tile
import dev.opencover.quick.dropIndex
import dev.opencover.quick.hiddenTiles
import dev.opencover.quick.inEditMode
import dev.opencover.quick.moved
import dev.opencover.quick.pageCount
import dev.opencover.quick.settingsAction
import dev.opencover.quick.usable
import dev.opencover.apps.AppLauncher
import android.content.Intent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Swipe-down quick settings. Hold a tile for its settings page; the pencil edits tiles; swipe up or Back closes (Shell). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickPanel(onSettings: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    val standalone = CoverLauncherPrefs.standalone(ctx)
    val panel = remember { Any() }
    LifecycleResumeEffect(panel) {
        val controller = (ctx as? Activity)?.window?.insetsController
        val previousBehavior = controller?.systemBarsBehavior
        val navigationBars = android.view.WindowInsets.Type.navigationBars()
        NavBar.setQuickPanelVisible(panel, true)
        controller?.apply {
            systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(navigationBars)
        }
        onPauseOrDispose {
            controller?.apply {
                show(navigationBars)
                if (previousBehavior != null) systemBarsBehavior = previousBehavior
            }
            NavBar.setQuickPanelVisible(panel, false)
        }
    }
    DisposableEffect(Unit) {
        QuickState.start(ctx)
        onDispose { QuickState.stop(ctx) }
    }
    val v = QuickState.version // read so every change recomposes
    var tiles by remember { mutableStateOf(QuickPrefs.tiles(ctx)) }
    var editRequested by remember { mutableStateOf(false) }
    val editing = inEditMode(editRequested, tiles.size)
    var hint by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(hint) { if (hint != null) { delay(2500); hint = null } }
    BackHandler(enabled = editRequested) { editRequested = false } // with no tiles Back still closes the panel
    val scope = rememberCoroutineScope()
    fun save(t: List<Tile>) { tiles = t; QuickPrefs.setTiles(ctx, t) }
    val rotationService by RotationBridge.service.collectAsState()
    val has = remember(v, rotationService) { QuickState.granted(ctx) }
    val hidden = hiddenTiles(tiles)

    fun openSettings(t: Tile) {
        val page = settingsAction(t)
        if (page == null) hint = "${t.label} has no settings page"
        else runCatching {
            if (standalone) AppLauncher.startApp(ctx, Intent(page)) else AppLauncher.start(ctx, Intent(page))
        }.onFailure { hint = "Couldn't open ${t.label} settings" }
    }

    fun tap(t: Tile) {
        // Shizuku commands block; everything else touches main-thread APIs (window, camera).
        if (t.need == Need.SHIZUKU) scope.launch {
            val h = withContext(Dispatchers.IO) { QuickState.toggle(ctx, t) }
            if (h != null) hint = h
        } else QuickState.toggle(ctx, t)?.let { hint = it }
    }

    val pages = pageCount(tiles.size, editing, hidden.size)
    val pager = rememberPagerState { pages }
    val onAddPage = editing && hidden.isNotEmpty() && pager.currentPage == pages - 1

    Column(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.displayCutout)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        val shape = RoundedCornerShape(17.dp)
        Row(
            Modifier.fillMaxWidth().background(CoverSurface, shape).border(1.dp, CoverStroke, shape).padding(horizontal = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (editing) {
                Text("Chỉnh ô điều khiển", color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f))
                if (hidden.isNotEmpty() && !onAddPage) TextButton(onClick = { scope.launch { pager.animateScrollToPage(pages - 1) } }) { Text("Thêm") }
                TextButton(onClick = { editRequested = false }) { Text("Xong") }
            } else {
                Icon(Icons.Filled.BrightnessMedium, "Độ sáng", tint = CoverAccent, modifier = Modifier.size(20.dp))
                // Real cover brightness needs Shizuku; without it the slider dims only OpenCover.
                val cover = Need.SHIZUKU in has
                var level by remember { mutableFloatStateOf(0.5f) }
                LaunchedEffect(cover) {
                    if (!cover) return@LaunchedEffect
                    (ctx as? Activity)?.window?.let { w -> w.attributes = w.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE } }
                    withContext(Dispatchers.IO) { QuickState.brightness() }?.let { level = it }
                }
                Slider(
                    value = level, modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                    thumb = { Box(Modifier.size(15.dp).background(CoverAccent, CircleShape)) },
                    track = { state ->
                        Box(Modifier.fillMaxWidth().height(7.dp).background(CoverStroke, CircleShape)) {
                            Box(Modifier.fillMaxWidth(state.value).fillMaxHeight().background(CoverAccent, CircleShape))
                        }
                    },
                    onValueChange = {
                        level = it
                        if (!cover) (ctx as? Activity)?.window?.let { w -> w.attributes = w.attributes.apply { screenBrightness = it.coerceAtLeast(0.02f) } }
                    },
                    onValueChangeFinished = { if (cover) scope.launch(Dispatchers.IO) { QuickState.setBrightness(level) } },
                )
                Text("${remember(v) { QuickState.battery(ctx) }}%", color = CoverAccent, fontSize = 12.sp)
                if (onSettings != null) IconButton(onClick = onSettings) {
                    Icon(Icons.Filled.Settings, "Cài đặt OpenCover", tint = CoverMuted)
                }
                IconButton(onClick = { editRequested = true }) { Icon(Icons.Filled.Edit, "Chỉnh ô điều khiển", tint = CoverMuted) }
            }
        }

        if (!editing && dev.opencover.desk.Desk.running) {
            TextButton(onClick = { dev.opencover.desk.Desk.restCover() }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.PhonelinkErase, contentDescription = null)
                Text("Tắt màn hình điện thoại", modifier = Modifier.padding(start = 8.dp))
            }
        }
        HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth()) { page ->
            val addPage = editing && hidden.isNotEmpty() && page == pages - 1
            val list = if (addPage) hidden.take(PAGE_SIZE) else tiles.drop(page * PAGE_SIZE).take(PAGE_SIZE)
            var cell by remember { mutableStateOf(IntSize.Zero) }
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceEvenly) {
                for (row in 0 until ROWS) Row(Modifier.fillMaxWidth()) {
                    for (col in 0 until COLS) Box(
                        Modifier.weight(1f).onSizeChanged { cell = it },
                        contentAlignment = Alignment.Center,
                    ) {
                        val t = list.getOrNull(row * COLS + col) ?: return@Box
                        val index = page * PAGE_SIZE + row * COLS + col
                        when {
                            addPage -> TileButton(t, on = false, enabled = true, badge = "+", onTap = { save(tiles + t) })
                            editing -> {
                                var drag by remember(t) { mutableStateOf(Offset.Zero) }
                                Box(
                                    Modifier.graphicsLayer { translationX = drag.x; translationY = drag.y }
                                        .pointerInput(t, tiles) {
                                            detectDragGesturesAfterLongPress(
                                                onDragEnd = {
                                                    val to = dropIndex(index, (drag.x / cell.width).roundToInt(), (drag.y / cell.height).roundToInt(), tiles.size)
                                                    if (to != index) save(tiles.moved(index, to))
                                                    drag = Offset.Zero
                                                },
                                                onDragCancel = { drag = Offset.Zero },
                                            ) { c, amount -> c.consume(); drag += amount }
                                        },
                                ) { TileButton(t, on = false, enabled = true, badge = "-", onTap = { save(tiles - t) }) }
                            }
                            else -> {
                                val canToggle = usable(t.need, has)
                                val settingsFallback = standalone && !canToggle && settingsAction(t) != null
                                TileButton(
                                    t, on = canToggle && remember(v) { QuickState.isOn(ctx, t) } == true,
                                    enabled = canToggle || settingsFallback,
                                    label = if (t == Tile.SOUND) remember(v) { QuickState.ringer(ctx) }.label() else t.label,
                                    icon = if (t == Tile.SOUND) remember(v) { QuickState.ringer(ctx) }.icon() else t.icon(),
                                    onTap = { if (settingsFallback) openSettings(t) else tap(t) },
                                    onLongPress = { openSettings(t) },
                                )
                            }
                        }
                    }
                }
            }
        }
        // Page dots; in edit mode the last one is the "+" page of hidden tiles.
        if (pages > 1) Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            for (i in 0 until pages) {
                val color = if (i == pager.currentPage) CoverAccent else CoverStroke
                if (editing && hidden.isNotEmpty() && i == pages - 1) Text("+", color = color, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 4.dp))
                else Box(Modifier.padding(horizontal = 4.dp).size(6.dp).background(color, CircleShape))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            Text(hint ?: when { onAddPage -> "Chạm vào ô để thêm"; editing -> "Chạm để bỏ, nhấn giữ rồi kéo để đổi chỗ"; else -> "" },
                color = Color.LightGray, fontSize = 12.sp)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TileButton(
    t: Tile,
    on: Boolean,
    enabled: Boolean,
    onTap: () -> Unit,
    label: String = t.label,
    icon: ImageVector = t.icon(),
    badge: String? = null,
    onLongPress: (() -> Unit)? = null, // null in edit mode, so the drag-to-move gesture gets the long press
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box {
            val shape = RoundedCornerShape(17.dp)
            Box(
                Modifier.size(54.dp).clip(shape).background(if (on) CoverAccent else CoverSurface)
                    .border(1.dp, if (on) Color.Transparent else CoverStroke, shape)
                    .then(if (onLongPress != null) Modifier.combinedClickable(onClick = onTap, onLongClick = onLongPress) else Modifier.clickable(onClick = onTap)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, label, tint = when { on -> Color(0xFF13362D); enabled -> Color.White; else -> CoverMuted.copy(alpha = 0.55f) })
            }
            if (badge != null) Box(
                Modifier.align(Alignment.TopEnd).size(20.dp).background(Color(0xFF7A1F1F), CircleShape),
                contentAlignment = Alignment.Center,
            ) { Text(badge, color = Color.White, fontSize = 14.sp) }
        }
        Text(label, color = if (enabled) Color.White else CoverMuted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun Tile.icon(): ImageVector = when (this) {
    Tile.WALLPAPER -> Icons.Filled.Wallpaper
    Tile.PHONE_MODE -> Icons.Filled.TouchApp
    Tile.INNER_TOUCH -> Icons.Filled.TouchApp
    Tile.WIFI -> Icons.Filled.Wifi
    Tile.BLUETOOTH -> Icons.Filled.Bluetooth
    Tile.FLASHLIGHT -> Icons.Filled.FlashlightOn
    Tile.ROTATION -> Icons.Filled.ScreenRotation
    Tile.SOUND -> Icons.AutoMirrored.Filled.VolumeUp
    Tile.DND -> Icons.Filled.DoNotDisturbOn
    Tile.BATTERY_SAVER -> Icons.Filled.BatterySaver
    Tile.LOCATION -> Icons.Filled.LocationOn
    Tile.MOBILE_DATA -> Icons.Filled.SignalCellularAlt
    Tile.AIRPLANE -> Icons.Filled.AirplanemodeActive
    Tile.NFC -> Icons.Filled.Nfc
    Tile.DARK_MODE -> Icons.Filled.DarkMode
    Tile.KEEP_AWAKE -> Icons.Filled.Coffee
    Tile.MIRROR -> Icons.Filled.ScreenShare
    Tile.HOTSPOT -> Icons.Filled.WifiTethering
}

private fun Ringer.label() = when (this) { Ringer.RING -> "Đổ chuông"; Ringer.VIBRATE -> "Rung"; Ringer.MUTE -> "Im lặng" }
private fun Ringer.icon() = when (this) { Ringer.RING -> Icons.AutoMirrored.Filled.VolumeUp; Ringer.VIBRATE -> Icons.Filled.Vibration; Ringer.MUTE -> Icons.AutoMirrored.Filled.VolumeOff }
