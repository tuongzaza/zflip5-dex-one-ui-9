package dev.opencover.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import dev.opencover.phone.RotationActivation
import dev.opencover.phone.RotationBridge
import dev.opencover.phone.RotationPairReceiver
import kotlinx.coroutines.launch

@Composable
internal fun CoverRotationSetup(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val service by RotationBridge.service.collectAsState()
    val status by RotationActivation.status.collectAsState()
    val scope = rememberCoroutineScope()
    var running by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) {
            RotationPairReceiver.prompt(ctx)
            note = null
        } else note = "Cho phép thông báo để nhập mã khi Cài đặt Android đang mở."
    }

    SettingsPage("Khởi động trên điện thoại", onBack) {
        Group("Xoay màn hình ngoài") {
            if (service != null) Note("Dịch vụ xoay đang chạy.")
            Button(enabled = service == null && !running, onClick = {
                note = null
                running = true
                scope.launch {
                    try {
                        RotationActivation.start(ctx)
                    } finally {
                        running = false
                    }
                }
            }) { Text("Khởi động") }
            (note ?: status)?.takeIf { service == null }?.let { Note(it) }
        }
        Group("Ghép đôi lần đầu") {
            Note("Kết nối Wi-Fi và bật Gỡ lỗi không dây. Bấm Ghép đôi, rồi chọn Ghép đôi thiết bị bằng mã trong Cài đặt Android. Nhập mã vào thông báo OpenCover.")
            Button(onClick = {
                if (ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
                    RotationPairReceiver.prompt(ctx)
                    note = null
                } else notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            }) { Text("Ghép đôi") }
            Button(onClick = {
                runCatching { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) }
                    .onFailure { note = "Mở Tùy chọn nhà phát triển trong Cài đặt Samsung." }
            }) { Text("Mở Cài đặt gỡ lỗi") }
        }
    }
}
