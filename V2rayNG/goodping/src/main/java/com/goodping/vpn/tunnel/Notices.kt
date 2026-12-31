package com.goodping.vpn.tunnel

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.annotation.StringRes
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.goodping.vpn.R
import com.goodping.vpn.ui.MainActivity

/** The notifications: that of the connection, and what the user has to know while the app is closed. */
internal class Notices(private val context: Context) {

    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.getSystemService(NotificationManager::class.java).createNotificationChannels(
                listOf(
                    NotificationChannel(CONNECTION, context.getString(R.string.channel_connection), NotificationManager.IMPORTANCE_LOW)
                        .apply { setShowBadge(false) },
                    NotificationChannel(MESSAGES, context.getString(R.string.channel_messages), NotificationManager.IMPORTANCE_DEFAULT),
                )
            )
        }
    }

    fun connection(tunnel: Tunnel): Notification {
        val stop = PendingIntent.getService(
            context, 0, TunnelService.intent(context, TunnelService.STOP), PendingIntent.FLAG_IMMUTABLE
        )
        val status = when (tunnel.status) {
            Status.On -> R.string.on
            Status.Connecting -> R.string.connecting
            Status.Off -> R.string.off
        }
        return NotificationCompat.Builder(context, CONNECTION)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(context.getColor(if (tunnel.status == Status.On) R.color.connected else R.color.accent))
            .setContentTitle(context.getString(status))
            .setContentText(tunnel.name.ifEmpty { context.getString(R.string.app_name) })
            .setContentIntent(openApp())
            .setOngoing(true)
            .setShowWhen(false)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, context.getString(if (tunnel.status == Status.On) R.string.disconnect else R.string.cancel_connecting), stop)
            .build()
    }

    @SuppressLint("MissingPermission") // Without the permission it stays away, and the app says it once it is open.
    fun tell(@StringRes title: Int, @StringRes text: Int) {
        val notification = NotificationCompat.Builder(context, MESSAGES)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(context.getColor(R.color.accent))
            .setContentTitle(context.getString(title))
            .setContentText(context.getString(text))
            .setContentIntent(openApp())
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(MESSAGE_ID, notification)
    }

    fun clearMessage() = NotificationManagerCompat.from(context).cancel(MESSAGE_ID)

    private fun openApp(): PendingIntent {
        val open = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_IMMUTABLE)
    }

    companion object {
        const val CONNECTION_ID = 1
        private const val MESSAGE_ID = 2
        private const val CONNECTION = "connection"
        private const val MESSAGES = "messages"
    }
}
