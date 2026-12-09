package dev.opencover.phone

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import dev.opencover.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class RotationPairReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val code = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(CODE)?.toString()?.trim()
            ?: return
        if (code.length != 6 || code.any { it !in '0'..'9' }) {
            prompt(context, "Nhập đúng sáu chữ số đang hiện trong Cài đặt Android.")
            return
        }
        val pending = goAsync()
        CoroutineScope(Dispatchers.Main).launch {
            try {
                val result = RotationActivation.pair(context, code)
                val manager = context.getSystemService(NotificationManager::class.java)
                manager.notify(NOTIFICATION, notification(context, result).setTimeoutAfter(30000).build())
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val CHANNEL = "rotation_pairing"
        private const val NOTIFICATION = 4561
        private const val CODE = "pairing_code"

        internal fun prompt(context: Context, hint: String = "Mở mục Ghép đôi thiết bị bằng mã, rồi nhập mã ở đây.") {
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "Ghép đôi OpenCover", NotificationManager.IMPORTANCE_HIGH))
            val reply = PendingIntent.getBroadcast(context, 0, Intent(context, RotationPairReceiver::class.java),
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_CANCEL_CURRENT)
            val action = Notification.Action.Builder(null as Icon?, "Nhập mã", reply)
                .addRemoteInput(RemoteInput.Builder(CODE).setLabel("Mã sáu số").build()).build()
            manager.notify(NOTIFICATION, notification(context, hint).addAction(action).setTimeoutAfter(120000).build())
        }

        private fun notification(context: Context, hint: String) = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_phone_mode)
            .setContentTitle("Ghép đôi OpenCover").setContentText(hint)
            .setStyle(Notification.BigTextStyle().bigText(hint)).setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_SECRET)
    }
}
