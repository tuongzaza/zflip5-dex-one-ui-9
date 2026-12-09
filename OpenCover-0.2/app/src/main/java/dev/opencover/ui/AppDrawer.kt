package dev.opencover.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.opencover.apps.AppEntry
import dev.opencover.apps.AppLauncher
import dev.opencover.apps.Sort
import dev.opencover.apps.filterApps
import dev.opencover.apps.letterIndex
import kotlinx.coroutines.launch

@Composable
fun AppDrawer(
    apps: List<AppEntry>,
    icon: (AppEntry) -> ImageBitmap?,
    onLaunch: (AppEntry) -> Unit,
    onAddToHome: (AppEntry) -> Unit,
    onClose: () -> Unit,
    hint: String,
    standalone: Boolean = false,
    listedOnCover: List<AppEntry>? = null,
    onSwipeLeft: (() -> Unit)? = null,
    onSwipeRight: (() -> Unit)? = null,
) {
    var query by remember { mutableStateOf("") }
    var sort by remember { mutableStateOf(Sort.AZ) }
    var grouped by remember { mutableStateOf(false) }
    var onlyListed by remember { mutableStateOf(true) }
    var pendingApp by remember { mutableStateOf<AppEntry?>(null) }
    val listedKeys = remember(listedOnCover) { listedOnCover?.mapTo(mutableSetOf()) { it.key } }
    val source = if (standalone && onlyListed) listedOnCover ?: apps else apps
    val shown = remember(source, query, sort) { filterApps(source, query, sort) }
    val ctx = LocalContext.current
    val sections = remember(shown, grouped, query) {
        if (grouped && query.isBlank()) shown.groupBy { app ->
            val category = runCatching { ctx.packageManager.getApplicationInfo(app.pkg, 0).category }.getOrDefault(-1)
            when (category) {
                0 -> "Trò chơi"
                1, 2, 3 -> "Ảnh, video và nhạc"
                4 -> "Liên lạc và mạng xã hội"
                6 -> "Công việc"
                else -> "Ứng dụng khác"
            }
        }.toSortedMap() else mapOf("" to shown)
    }
    val index = remember(shown, sort, grouped) { if (sort == Sort.AZ && !grouped) letterIndex(shown) else emptyMap() }
    val grid = rememberLazyGridState()
    val goLeft by rememberUpdatedState(onSwipeLeft)
    val goRight by rememberUpdatedState(onSwipeRight)
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    BackHandler(onBack = onClose)
    LaunchedEffect(query, sort, onlyListed, grouped) { if (shown.isNotEmpty()) grid.scrollToItem(0) }

    Column(Modifier.fillMaxSize().padding(start = 10.dp, end = 10.dp, bottom = 22.dp)) {
        Row(Modifier.padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val inputShape = RoundedCornerShape(15.dp)
            BasicTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                modifier = Modifier.weight(1f),
                textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                cursorBrush = SolidColor(CoverAccent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                decorationBox = { field ->
                    Row(
                        Modifier.height(40.dp).fillMaxWidth().background(CoverSurface, inputShape)
                            .border(1.dp, CoverStroke, inputShape).padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Filled.Search, null, tint = CoverMuted, modifier = Modifier.size(18.dp))
                        Box(Modifier.weight(1f)) {
                            if (query.isEmpty()) Text("Tìm ứng dụng", color = CoverMuted, fontSize = 13.sp)
                            field()
                        }
                    }
                },
            )
            DrawerChip(if (grouped) "Nhóm" else if (sort == Sort.AZ) "A–Z" else "Gần đây", active = true) {
                when {
                    grouped -> { grouped = false; sort = Sort.AZ }
                    sort == Sort.AZ -> sort = Sort.RECENT
                    else -> { grouped = true; sort = Sort.AZ }
                }
            }
        }
        if (standalone && listedOnCover != null) {
            Row(Modifier.padding(horizontal = 2.dp, vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DrawerChip("MultiStar", onlyListed) { onlyListed = true }
                DrawerChip("Tất cả", !onlyListed) { onlyListed = false }
            }
        }
        val message = when {
            !standalone -> hint
            listedOnCover == null || onlyListed && listedOnCover.isEmpty() -> "Thêm ứng dụng qua Good Lock → MultiStar."
            shown.isEmpty() -> "Không tìm thấy ứng dụng."
            else -> null
        }
        if (message != null) Text(message, color = CoverMuted, fontSize = 11.sp, modifier = Modifier.padding(4.dp))
        Row(Modifier.weight(1f).pointerInput(onSwipeLeft != null, onSwipeRight != null) {
            if (goLeft == null && goRight == null) return@pointerInput
            var travel = 0f
            val threshold = 40.dp.toPx()
            detectHorizontalDragGestures(
                onDragStart = { travel = 0f },
                onDragEnd = {
                    if (travel <= -threshold) goLeft?.invoke()
                    else if (travel >= threshold) goRight?.invoke()
                },
            ) { change, dx -> travel += dx; change.consume() }
        }) {
            LazyVerticalGrid(
                GridCells.Adaptive(66.dp), state = grid, modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(top = 2.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                sections.forEach { (label, apps) ->
                    if (label.isNotEmpty()) item(key = "group:$label", span = { GridItemSpan(maxLineSpan) }) {
                        Text(label, color = CoverMuted, fontSize = 12.sp, modifier = Modifier.padding(6.dp))
                    }
                    items(apps, key = { it.key }) { e ->
                    AppIcon(e.label, icon(e), Modifier.clip(RoundedCornerShape(12.dp)).combinedClickable(
                        onClick = {
                            if (standalone && listedKeys?.contains(e.key) == false) pendingApp = e
                            else onLaunch(e)
                        },
                        onLongClick = { onAddToHome(e) },
                    ), iconSize = 42.dp)
                    }
                }
            }
            if (index.isNotEmpty()) {
                LazyColumn(Modifier.fillMaxHeight().width(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    items(index.size) { position ->
                        val (letter, i) = index.entries.elementAt(position)
                        Box(Modifier.fillMaxWidth().height(16.dp).clickable { scope.launch { grid.scrollToItem(i) } }, contentAlignment = Alignment.Center) {
                            Text("$letter", color = CoverMuted, fontSize = 9.sp)
                        }
                    }
                }
            }
        }
    }
    pendingApp?.let { app ->
        val ctx = LocalContext.current
        AlertDialog(
            onDismissRequest = { pendingApp = null },
            title = { Text(app.label) },
            text = { Text("Chưa có trong MultiStar. Để thêm, vào I ♡ Galaxy Foldable → Launcher Widget.") },
            confirmButton = {
                TextButton(onClick = { pendingApp = null; AppLauncher.openGoodLock(ctx) }) { Text("Mở Good Lock") }
            },
            dismissButton = {
                TextButton(onClick = { pendingApp = null; onLaunch(app) }) { Text("Thử mở") }
            },
        )
    }
}

@Composable
private fun DrawerChip(label: String, active: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Box(
        Modifier.clip(shape).background(if (active) CoverAccent.copy(alpha = 0.15f) else CoverSurface)
            .border(1.dp, if (active) CoverAccent.copy(alpha = 0.32f) else CoverStroke, shape)
            .selectable(active, role = Role.Button, onClick = onClick).padding(horizontal = 12.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (active) CoverAccent else CoverMuted, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}
