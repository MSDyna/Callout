package com.quietsignal.callout.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.quietsignal.callout.MainActivity

/**
 * Posts a generic alert. Mission type and meeting address are intentionally
 * omitted from the lock-screen notification.
 */
object CalloutNotifier {
    // Use exactly one permanent channel for each alert type. Android owns
    // channel sound settings after creation; users change those in system settings.
    const val CHANNEL_ID = "callout_alerts"
    const val WARNO_CHANNEL_ID = "callout_warno_reminders"

    fun channelId(context: Context): String = CHANNEL_ID

    fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java)
        // Remove channels created by earlier versions that appended a sound hash.
        manager.notificationChannels
            .filter { it.id.startsWith("callout_alerts_v") && it.id != CHANNEL_ID }
            .forEach { manager.deleteNotificationChannel(it.id) }

        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val prefs = context.getSharedPreferences("callout_notification_state", Context.MODE_PRIVATE)
        val customSound = prefs.getString("alert_tone_uri", null)?.takeIf { it.isNotBlank() }
        val sound = customSound?.let { android.net.Uri.parse(it) }
            ?: android.net.Uri.parse("android.resource://${context.packageName}/${com.quietsignal.callout.R.raw.police_search_warrant}")
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Callout alerts",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Alerts when a new team callout is available"
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 180, 100, 180, 100, 180)
            setShowBadge(true)
            setBypassDnd(manager.isNotificationPolicyAccessGranted)
            setSound(sound, android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build())
        }
        manager.createNotificationChannel(channel)
    }

    // WARNO reminders have one permanent channel, independent of callout alerts.
    fun warnoChannelId(context: Context): String = WARNO_CHANNEL_ID

    fun createWarnoChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.notificationChannels
            .filter { it.id.startsWith("callout_warno_reminders_") && it.id != WARNO_CHANNEL_ID }
            .forEach { manager.deleteNotificationChannel(it.id) }

        if (manager.getNotificationChannel(WARNO_CHANNEL_ID) != null) return
        val prefs = context.getSharedPreferences("callout_notification_state", Context.MODE_PRIVATE)
        val customSound = prefs.getString("warno_tone_uri", null)?.takeIf { it.isNotBlank() }
        val sound = customSound?.let { android.net.Uri.parse(it) }
            ?: android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_ALARM)
        val channel = NotificationChannel(
            WARNO_CHANNEL_ID,
            "WARNO reminders",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Scheduled reminders for acknowledged WARNOs"
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 300, 150, 300, 150, 500)
            setShowBadge(true)
            setSound(sound, android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_ALARM)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build())
        }
        manager.createNotificationChannel(channel)
    }

    fun cancelCallout(context: Context, calloutId: String) {
        NotificationManagerCompat.from(context).cancel(calloutId.hashCode())
    }

    fun showNewCallout(context: Context, calloutId: String) {
        createChannel(context)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            putExtra("callout_id", calloutId)
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            calloutId.hashCode(),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, channelId(context))
            .setSmallIcon(context.applicationInfo.icon)
            .setContentTitle("New team callout")
            .setContentText("Open Callout to review and respond.")
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .setVibrate(longArrayOf(0, 180, 100, 180, 100, 180))
            .build()

        // Stable ID means repeat background checks update rather than duplicate
        // the same callout notification.
        NotificationManagerCompat.from(context)
            .notify(calloutId.hashCode(), notification)
    }
}
