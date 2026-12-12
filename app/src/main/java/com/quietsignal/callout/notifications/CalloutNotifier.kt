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
    // v4 creates a fresh channel so Android does not retain the old channel's sound.
    const val CHANNEL_ID = "callout_alerts_v4"

    fun channelId(context: Context): String {
        val uri = context.getSharedPreferences("callout_notification_state", Context.MODE_PRIVATE)
            .getString("alert_tone_uri", null)
        return CHANNEL_ID + "_" + (uri?.hashCode()?.toUInt()?.toString(16) ?: "default")
    }

    fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val prefs = context.getSharedPreferences("callout_notification_state", Context.MODE_PRIVATE)
            val customSound = prefs.getString("alert_tone_uri", null)?.takeIf { it.isNotBlank() }
            val sound = customSound?.let { android.net.Uri.parse(it) }
                ?: android.net.Uri.parse("android.resource://${context.packageName}/${com.quietsignal.callout.R.raw.police_search_warrant}")
            val channel = NotificationChannel(
                channelId(context),
                "Callout alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Alerts when a new team callout is available"
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 180, 100, 180, 100, 180)
                setShowBadge(true)
                setBypassDnd(context.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted)
                setSound(sound, android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION).setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            }
            context.getSystemService(NotificationManager::class.java)
                .createNotificationChannel(channel)
        }
    }


    // WARNO reminders use a separate Android notification channel and sound preference.
    fun warnoChannelId(context: Context): String {
        val uri = context.getSharedPreferences("callout_notification_state", Context.MODE_PRIVATE)
            .getString("warno_tone_uri", null)
        return "callout_warno_reminders_" + (uri?.hashCode()?.toUInt()?.toString(16) ?: "default")
    }

    fun createWarnoChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val prefs = context.getSharedPreferences("callout_notification_state", Context.MODE_PRIVATE)
            val customSound = prefs.getString("warno_tone_uri", null)?.takeIf { it.isNotBlank() }
            val sound = customSound?.let { android.net.Uri.parse(it) }
                ?: android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_ALARM)
            val channel = NotificationChannel(
                warnoChannelId(context),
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
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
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
