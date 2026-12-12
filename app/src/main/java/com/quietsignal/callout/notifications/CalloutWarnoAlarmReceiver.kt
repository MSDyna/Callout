package com.quietsignal.callout.notifications

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.quietsignal.callout.MainActivity

/**
 * Delivers a locally scheduled WARNO reminder without opening the Clock app.
 */
class CalloutWarnoAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        CalloutNotifier.createWarnoChannel(context)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val contentIntent = PendingIntent.getActivity(
            context,
            8125,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CalloutNotifier.warnoChannelId(context))
            .setSmallIcon(context.applicationInfo.icon)
            .setContentTitle("WARNO Reminder")
            .setContentText("Your scheduled WARNO reminder.")
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .setVibrate(longArrayOf(0, 300, 150, 300, 150, 500))
            .build()

        NotificationManagerCompat.from(context).notify(8124, notification)
    }
}
