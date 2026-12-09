package dev.opencover.desk

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import dev.opencover.apps.AppRepository
import dev.opencover.phone.RotationBridge
import dev.opencover.ui.CoverRotationSetup
import dev.opencover.ui.Group
import dev.opencover.ui.NavRow
import dev.opencover.ui.Note
import dev.opencover.ui.SettingsPage
import dev.opencover.ui.SwitchRow
import dev.opencover.watcher.CoverAccessibility

class DeskSettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { DeskSettings(intent.getBooleanExtra("help", false)) { finish() } } }
    }

    companion object {
        internal fun show(ctx: Context, help: Boolean = false) {
            val display = Desk.displayId.takeIf { it >= 0 } ?: return
            val (w, h) = Desk.deskSize
            val options = ActivityOptions.makeBasic().setLaunchDisplayId(display)
                .setLaunchBounds(android.graphics.Rect(w / 12, h / 16, w * 3 / 5, h - Desk.TASKBAR_HEIGHT - 24))
            val intent = Intent(ctx, DeskSettingsActivity::class.java).putExtra("help", help).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { (CoverAccessibility.instance ?: ctx).startActivity(intent, options.toBundle()) }
        }
    }
}

@Composable
internal fun DeskSettings(showHelp: Boolean = false, back: () -> Unit) {
    val ctx = LocalContext.current
    val sharing by Desk.sharing.collectAsState()
    val bridge by RotationBridge.service.collectAsState()
    val monitor = Desk.monitor(ctx)
    val prefs = remember(monitor?.displayId) { DeskPreferences(ctx, monitor) }
    var page by remember { mutableStateOf(0) }
    var help by remember { mutableStateOf(showHelp) }
    if (page == 1) return CoverRotationSetup { page = 0 }
    if (page == 2) return DeskAppSettings(prefs) { page = 0 }
    var auto by remember { mutableStateOf(Desk.wanted(ctx)) }
    var floating by remember { mutableStateOf(prefs.floating) }
    var blackout by remember { mutableStateOf(prefs.autoBlackout) }
    var portrait by remember(prefs) { mutableStateOf(prefs.portrait) }
    var resolution by remember(prefs) { mutableStateOf(prefs.resolution) }
    var aspect by remember(prefs) { mutableStateOf(prefs.aspect) }
    var scale by remember(prefs) { mutableStateOf(prefs.scale) }
    var pointer by remember(prefs) { mutableStateOf(prefs.pointer) }
    fun message(text: String) = Toast.makeText(ctx, text, Toast.LENGTH_LONG).show()
    SettingsPage("OpenCover Desk", back) {
        Group("Kết nối") {
            Note(monitor?.let { "${it.name} · ${it.mode.physicalWidth} × ${it.mode.physicalHeight}" } ?: "Chưa kết nối màn hình rời")
            NavRow(null, "Dịch vụ OpenCover", if (bridge != null || Desk.available()) "Sẵn sàng" else "Ghép đôi qua Gỡ lỗi không dây") { page = 1 }
            SwitchRow("Tự mở khi cắm màn hình", "", auto) {
                auto = it; Desk.setWanted(ctx, it)
                if (it) CoverAccessibility.instance?.let(Desk::displaysChanged)
            }
            if (monitor != null && Desk.displayId < 0) TextButton(onClick = {
                message(CoverAccessibility.instance?.let { Desk.start(it) } ?: "Bật Trợ năng cho OpenCover trước.")
            }) { Text("Mở Desk") }
            if (Desk.displayId >= 0) TextButton(onClick = { Desk.stop() }) { Text("Đóng phiên Desk") }
        }
        Group("Phát không dây") {
            SwitchRow("Phát Desk qua Wi‑Fi", "Mở địa chỉ trên trình duyệt của thiết bị cùng mạng.", sharing != null) { enable ->
                val access = CoverAccessibility.instance
                if (!enable) Desk.endSharing()
                else if (access == null) message("Bật Trợ năng cho OpenCover trước.")
                else Desk.share(access)?.let(::message)
            }
            sharing?.let { (url, pin) ->
                if (ctx.display?.displayId == Desk.displayId) Note("Địa chỉ và mã hiển thị trên điện thoại.")
                else {
                    Note("$url · Mã $pin")
                    TextButton(onClick = {
                        ctx.getSystemService(android.content.ClipboardManager::class.java)
                            .setPrimaryClip(android.content.ClipData.newPlainText("OpenCover Desk", url))
                    }) { Text("Sao chép địa chỉ") }
                }
            }
            NavRow(null, "Chiếu lên TV", "Mở danh sách thiết bị chiếu của Android") {
                runCatching { ctx.startActivity(Intent(Settings.ACTION_CAST_SETTINGS)) }
                    .onFailure { message("Mở Smart View trong Cài đặt nhanh Samsung.") }
            }
            NavRow(null, "Cách kết nối", null) { help = true }
        }
        Group("Cửa sổ và màn hình") {
            if (Desk.displayId >= 0 && sharing == null) NavRow(null, "Xem màn hình trong trên Desk", "Yêu cầu xác nhận chia sẻ màn hình của Android") {
                dev.opencover.mirror.ConsentActivity.openOnDesk(ctx)
            }
            SwitchRow("Cửa sổ nổi", "", floating) { floating = it; prefs.floating = it }
            SwitchRow("Làm đen màn hình điện thoại", "Tự làm đen sau 5 giây. Chạm để hiện lại.", blackout) {
                blackout = it; prefs.autoBlackout = it
            }
            NavRow(null, "Ứng dụng trên Desk", "Đổi cỡ theo từng ứng dụng") { page = 2 }
            Note("Hồ sơ · ${monitor?.name ?: "Wi‑Fi"}. Áp dụng ở phiên Desk tiếp theo.")
            SwitchRow("Bố cục dọc", "", portrait) { portrait = it; prefs.portrait = it }
            Choices("Độ phân giải", listOf(0, 1280, 1600, 1920, 2560), resolution, { if (it == 0) "Tự động" else "$it px" }) {
                resolution = it; prefs.resolution = it
            }
            Choices("Tỷ lệ", listOf("auto", "16:9", "16:10", "4:3"), aspect, { if (it == "auto") "Theo màn hình" else it }) {
                aspect = it; prefs.aspect = it
            }
            Choices("Cỡ giao diện và chữ", listOf(75, 100, 125, 150), scale, { "$it%" }) { scale = it; prefs.scale = it }
            Choices("Cỡ con trỏ", listOf(75, 100, 125, 150, 175), pointer, { "$it%" }) { pointer = it; prefs.pointer = it }
        }
    }
    if (help) AlertDialog(onDismissRequest = { help = false }, title = { Text("Kết nối với OpenCover Desk") },
        text = { Text("USB‑C hoặc HDMI: cắm màn hình và bật Tự mở khi cắm màn hình.\n\nTV Miracast: chọn TV qua Chiếu lên TV hoặc Smart View.\n\nTrình duyệt: nối hai thiết bị vào cùng Wi‑Fi, bật Phát Desk qua Wi‑Fi, rồi mở địa chỉ và nhập mã sáu số.") },
        confirmButton = { TextButton(onClick = { help = false }) { Text("Xong") } })
}

@Composable
private fun <T> Choices(title: String, options: List<T>, selected: T, label: (T) -> String, change: (T) -> Unit) {
    Note(title)
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        options.forEach { option -> FilterChip(selected = option == selected, onClick = { change(option) }, label = { Text(label(option)) }) }
    }
}

@Composable
private fun DeskAppSettings(prefs: DeskPreferences, back: () -> Unit) {
    val ctx = LocalContext.current
    val apps = remember { AppRepository(ctx).load().distinctBy { it.pkg }.sortedBy { it.label.lowercase() } }
    var query by remember { mutableStateOf("") }
    var all by remember { mutableStateOf(prefs.adaptAll) }
    var selected by remember { mutableStateOf(prefs.adaptedApps) }
    SettingsPage("Ứng dụng trên Desk", back) {
        Group {
            SwitchRow("Cho phép đổi cỡ mọi ứng dụng", "Áp dụng trong phiên Desk.", all) { all = it; prefs.adaptAll = it }
            OutlinedTextField(query, { query = it }, singleLine = true, label = { Text("Tìm ứng dụng") })
            apps.filter { it.label.contains(query, true) }.forEach { app ->
                SwitchRow(app.label, "", all || app.pkg in selected) { on ->
                    if (!all) {
                        selected = if (on) selected + app.pkg else selected - app.pkg
                        prefs.adaptedApps = selected
                    }
                }
            }
        }
    }
}
