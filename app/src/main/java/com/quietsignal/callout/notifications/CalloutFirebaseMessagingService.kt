package com.quietsignal.callout.notifications

import android.content.Context
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.quietsignal.callout.CalloutApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Event-driven push delivery. Android/network conditions can still delay delivery. */
class CalloutFirebaseMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        super.onNewToken(token)
        registerToken(applicationContext, token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val id = message.data["calloutId"].orEmpty()
        if (id.isNotBlank()) CalloutNotifier.showNewCallout(applicationContext, id)
    }

    companion object {
        fun refreshToken(context: Context) {
            try {
                val app = FirebaseApp.initializeApp(context) ?: return
                FirebaseMessaging.getInstance(app).token
                    .addOnSuccessListener { registerToken(context.applicationContext, it) }
                    .addOnFailureListener { Log.w("CalloutFCM", "Unable to obtain push token", it) }
            } catch (e: Exception) {
                Log.i("CalloutFCM", "Firebase setup is not complete yet", e)
            }
        }

        private fun registerToken(context: Context, token: String) {
            val prefs = context.getSharedPreferences(CalloutNotificationWorker.PREFS, Context.MODE_PRIVATE)
            val memberId = prefs.getString(CalloutNotificationWorker.KEY_MEMBER_ID, null) ?: return
            val deviceToken = prefs.getString(CalloutNotificationWorker.KEY_DEVICE_TOKEN, null) ?: return
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    CalloutApi().get("registerFcmToken", mapOf("memberId" to memberId, "deviceToken" to deviceToken, "fcmToken" to token))
                    prefs.edit().putBoolean("fcm_token_registered", true).putLong("fcm_last_registered", System.currentTimeMillis()).apply()
                } catch (e: Exception) {
                    prefs.edit().putBoolean("fcm_token_registered", false).apply()
                    Log.w("CalloutFCM", "FCM token registration failed", e)
                }
            }
        }
    }
}