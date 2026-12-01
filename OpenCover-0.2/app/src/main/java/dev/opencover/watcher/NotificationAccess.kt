package dev.opencover.watcher

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.UserManager
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.opencover.apps.AppLauncher
import dev.opencover.notify.Banner
import dev.opencover.call.CallStore
import dev.opencover.edge.EdgeLight
import dev.opencover.notify.NotificationStore
import dev.opencover.notify.toNote

/** Feeds the notifications page and pop-up banner. */
class NotificationAccess : NotificationListenerService() {
    override fun onListenerConnected() {
        instance = this
        NotificationStore.reset()
        activeNotifications?.forEach { add(it, currentRanking, banner = false) } // reconnect: no pop-ups
        connected = true
    }

    override fun onListenerDisconnected() = clearConnection()

    override fun onDestroy() {
        clearConnection()
        super.onDestroy()
    }

    private fun clearConnection() {
        if (instance !== this) return
        connected = false
        instance = null
        NotificationStore.reset()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification, rankingMap: RankingMap) =
        add(sbn, rankingMap, banner = true)

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        CallStore.removed(this, sbn.key)
        NotificationStore.removed(sbn.key)
        Banner.removed(sbn.key)
    }

    private fun add(sbn: StatusBarNotification, ranking: RankingMap, banner: Boolean) {
        if (banner) CallStore.posted(this, sbn) // calls get the cover call screen
        val r = Ranking()
        // Respect Do Not Disturb: it suppresses peeking without lowering importance.
        val alerting = ranking.getRanking(sbn.key, r) && r.importance >= NotificationManager.IMPORTANCE_DEFAULT &&
            r.matchesInterruptionFilter() && r.suppressedVisualEffects and NotificationManager.Policy.SUPPRESSED_EFFECT_PEEK == 0
        val serial = getSystemService(UserManager::class.java).getSerialNumberForUser(sbn.user)
        val note = sbn.toNote(serial, alerting)
        if (NotificationStore.posted(this, sbn, note) && banner) {
            Banner.show(this, note)
            EdgeLight.notified(this, note.pkg)
        }
    }

    companion object {
        var instance: NotificationAccess? = null
            private set
        var connected by mutableStateOf(false)
            private set

        fun reconnect(ctx: Context) {
            requestRebind(ComponentName(ctx, NotificationAccess::class.java))
        }

        fun openSettings(ctx: Context) {
            val component = ComponentName(ctx, NotificationAccess::class.java)
            val details = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component.flattenToString())
            if (runCatching { AppLauncher.start(ctx, details) }.isSuccess) return
            runCatching { AppLauncher.start(ctx, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
                .onFailure { Toast.makeText(ctx, "Không mở được quyền truy cập thông báo", Toast.LENGTH_SHORT).show() }
        }
    }
}
