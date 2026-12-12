package com.quietsignal.callout.notifications

import android.content.Context
import android.util.Log
import android.Manifest
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.Looper
import android.os.Vibrator
import android.os.VibrationEffect
import android.os.Build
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

    private fun flashCameraThreeTimes() {
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return
        val cameraManager = getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val cameraId = cameraManager.cameraIdList.firstOrNull { id ->
            cameraManager.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: return
        val handler = Handler(Looper.getMainLooper())
        val pattern = longArrayOf(0, 120, 120, 120, 120, 120, 400)
        val startedAt = System.currentTimeMillis()
        pattern.forEachIndexed { index, duration ->
            handler.postDelayed({
                try { cameraManager.setTorchMode(cameraId, index % 2 == 1) } catch (_: Exception) { }
            }, pattern.take(index).sum())
        }
        handler.postDelayed({
            try { cameraManager.setTorchMode(cameraId, false) } catch (_: Exception) { }
        }, 1000)
    }

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        registerToken(applicationContext, token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val id = message.data["calloutId"].orEmpty()
        if (id.isNotBlank()) {
            CalloutNotifier.showNewCallout(applicationContext, id)
            flashCameraThreeTimes()
        }
    }

    companion object {
        fun refreshToken(context: Context) {
            try {
                val app = FirebaseApp.initializeApp(context) ?: return
                FirebaseMessaging.getInstance().token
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