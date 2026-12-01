package dev.opencover.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val CoverAccent = Color(0xFFB3F2D8)
internal val CoverMuted = Color(0xFFBAC6D3)
internal val CoverStroke = Color(0x307D9CAF)
internal val CoverSurface = Color(0xDA121D2C)
internal val CoverBackdrop = Brush.linearGradient(
    listOf(Color(0xFF102C37), Color(0xFF151D30), Color(0xFF342A46)),
)
internal val CoverPanelVeil = Brush.linearGradient(
    listOf(Color(0xC3132C39), Color(0xE6121B2F), Color(0xC3342948)),
)
private val ToolbarBackdrop = Brush.horizontalGradient(listOf(Color(0xF0142E3A), Color(0xEB1A2336)))
internal val CoverToolbarHeight = 56.dp

internal enum class CoverTab(val title: String, val icon: ImageVector) {
    HOME("Trang chủ", Icons.Filled.Home),
    APPS("Ứng dụng", Icons.Filled.Apps),
    NOTIFICATIONS("Thông báo", Icons.Filled.Notifications),
    CONTROLS("Điều khiển", Icons.Filled.Tune),
    MEDIA("Trình phát", Icons.Filled.MusicNote),
}

@Composable
internal fun CoverToolbar(selected: CoverTab, onSelect: (CoverTab) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.background(ToolbarBackdrop).padding(horizontal = 12.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            selected.title, Modifier.weight(1f), color = Color.White, fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        val shape = RoundedCornerShape(24.dp)
        Row(Modifier.clip(shape).background(CoverSurface).border(1.dp, CoverStroke, shape).padding(2.dp)) {
            for (tab in CoverTab.entries) {
                val active = tab == selected
                Box(
                    Modifier.size(42.dp).clip(CircleShape)
                        .background(if (active) CoverAccent else Color.Transparent)
                        .selectable(active, role = Role.Tab, onClick = { onSelect(tab) }),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(tab.icon, tab.title, tint = if (active) Color(0xFF0F2B25) else CoverMuted, modifier = Modifier.size(19.dp))
                }
            }
        }
    }
}
