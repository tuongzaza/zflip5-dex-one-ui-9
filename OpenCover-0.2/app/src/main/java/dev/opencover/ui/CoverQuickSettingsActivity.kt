package dev.opencover.ui

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.WindowInsets
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import dev.opencover.COVER_DISPLAY
import dev.opencover.apps.AppLauncher

/** A separate task so dismissing the panel reveals the app that was already on the cover. */
class CoverQuickSettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (display?.displayId != COVER_DISPLAY || getSystemService(KeyguardManager::class.java).isKeyguardLocked) {
            finish()
            return
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)).pointerInput(Unit) {
                    var distance = 0f
                    detectVerticalDragGestures(
                        onDragStart = { distance = 0f },
                        onDragEnd = { if (distance <= -40.dp.toPx()) finish() },
                    ) { change, dy ->
                        distance += dy
                        if (distance < 0) change.consume()
                    }
                }) {
                    PanelBackdrop { QuickPanel() }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (!isFinishing) window.insetsController?.hide(WindowInsets.Type.statusBars())
    }

    companion object {
        fun open(ctx: Context) {
            val home = CoverActivity.current
            if (home != null) home.requestQuickSettings()
            else AppLauncher.start(ctx, Intent(ctx, CoverQuickSettingsActivity::class.java), animate = false)
        }
    }
}
