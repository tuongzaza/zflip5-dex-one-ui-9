package dev.opencover.ui

import android.os.UserManager
import android.widget.Toast
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import dev.opencover.apps.AppLauncher
import dev.opencover.apps.AppRepository
import dev.opencover.apps.CoverAllowList

@Composable
internal fun CoverAppSettings(back: () -> Unit) {
    val ctx = LocalContext.current
    val entries by CoverAllowList.listedApps.collectAsState()
    val users = ctx.getSystemService(UserManager::class.java)
    val apps = remember { AppRepository(ctx).load().distinctBy { it.pkg to it.user }.sortedBy { it.label.lowercase() } }
    var query by remember { mutableStateOf("") }
    var all by remember { mutableStateOf(CoverAllowList.allowAll(ctx)) }
    val ready = entries != null && CoverAllowList.granted(ctx)
    fun message(text: String) = Toast.makeText(ctx, text, Toast.LENGTH_LONG).show()
    SettingsPage("Ứng dụng trên màn hình ngoài", back) {
        Group {
            if (!ready) Note("Mở Launcher Widget trong MultiStar và cấp quyền cài đặt bảo mật cho OpenCover.")
            else {
                SwitchRow("Cho mọi ứng dụng", "Tự thêm ứng dụng mới vào danh sách MultiStar.", all) {
                    all = it; CoverAllowList.setAllowAll(ctx, it)
                }
                TextButton(onClick = {
                    if (CoverAllowList.restore(ctx)) all = false
                    else message("Chưa có bản sao danh sách MultiStar.")
                }) { Text("Khôi phục danh sách đã lưu") }
            }
            OutlinedTextField(query, { query = it }, singleLine = true, label = { Text("Tìm ứng dụng") })
        }
        Group {
            apps.filter { it.label.contains(query, ignoreCase = true) }.forEach { app ->
                val user = users.getUserForSerialNumber(app.user)
                if (user != null) {
                    val allowed = entries?.let { CoverAllowList.contains(it, app.pkg, user) } == true
                    SwitchRow(app.label, "", allowed) { on ->
                        if (ready) {
                            if (all && !on) { all = false; CoverAllowList.setAllowAll(ctx, false) }
                            if (!CoverAllowList.setAllowed(ctx, app.pkg, user, on)) message("Không cập nhật được MultiStar.")
                        }
                    }
                    if (allowed) TextButton(onClick = { AppLauncher.launch(ctx, app.pkg, app.activity, app.user) }) { Text("Mở ${app.label}") }
                }
            }
        }
    }
}
