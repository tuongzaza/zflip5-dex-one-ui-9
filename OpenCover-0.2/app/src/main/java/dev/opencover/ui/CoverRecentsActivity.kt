package dev.opencover.ui

import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Process
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import dev.opencover.COVER_DISPLAY
import dev.opencover.apps.AppEntry
import dev.opencover.apps.AppLauncher
import dev.opencover.apps.AppRepository
import dev.opencover.phone.RotationBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Cover app switcher when the system overview service is unavailable. */
class CoverRecentsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (display?.displayId != COVER_DISPLAY || isLocked(this)) {
            finish()
            return
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val repo = AppRepository(this)
        val packages = recentPackages.toList()
        var apps by mutableStateOf<List<AppEntry>?>(null)
        lifecycleScope.launch {
            apps = withContext(Dispatchers.IO) {
                val owner = repo.serial(Process.myUserHandle())
                val installed = repo.load().filter { it.user == owner }.associateBy { it.pkg }
                packages.mapNotNull(installed::get)
            }
        }
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Box(Modifier.fillMaxSize().background(CoverBackdrop)) {
                    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.displayCutout)
                        .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 36.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Gần đây", color = Color.White, fontSize = 18.sp)
                        val entries = apps.orEmpty()
                        if (apps != null && entries.isEmpty()) {
                            Text("Chưa có ứng dụng mở trên màn hình ngoài", color = CoverMuted)
                        }
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(76.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(entries, key = { it.pkg }) { app ->
                                AppIcon(app.label, repo.icon(app.pkg, app.activity, app.user),
                                    Modifier.fillMaxWidth().background(CoverSurface, RoundedCornerShape(12.dp))
                                        .clickable { switchTo(app) }, iconSize = 38.dp)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun switchTo(app: AppEntry) {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(ComponentName(app.pkg, app.activity))
            .addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        runCatching { AppLauncher.startApp(this, intent) }.onSuccess { finish() }.onFailure {
            Toast.makeText(this, "Không mở được ${app.label}", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onResume() {
        super.onResume()
        showing = !isFinishing
    }

    override fun onPause() {
        showing = false
        super.onPause()
    }

    companion object {
        // Accessed on the main thread, from accessibility window events and the switcher.
        private val recentPackages = ArrayDeque<String>()
        internal var showing = false
            private set

        internal fun record(pkg: String) {
            recentPackages.remove(pkg)
            recentPackages.addFirst(pkg)
            if (recentPackages.size > 32) recentPackages.removeLast()
        }

        private fun isLocked(ctx: Context) = ctx.getSystemService(KeyguardManager::class.java).isKeyguardLocked

        internal fun open(ctx: Context) {
            if (isLocked(ctx)) return
            val intent = Intent(ctx, CoverRecentsActivity::class.java)
            val backend = RotationBridge.service.value
            if (backend == null) {
                AppLauncher.start(ctx, intent, animate = false)
                return
            }
            Thread({
                if (!runCatching { backend.openCoverRecents() }.getOrDefault(false)) {
                    ctx.mainExecutor.execute {
                        if (!isLocked(ctx)) AppLauncher.start(ctx, intent, animate = false)
                    }
                }
            }, "cover-recents").start()
        }
    }
}
