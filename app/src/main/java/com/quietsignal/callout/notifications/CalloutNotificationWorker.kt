package com.quietsignal256.callout.notifications

import android.content.Context
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Free Google Apps Script / Google Sheets polling worker.
 *
 * Required SharedPreferences:
 * - callout_api_url: deployed Apps Script web-app URL
 * - member_id: member ID returned by claimInvite
 * - device_token: locally generated random device token
 */
class CalloutNotificationWorker(
    appContext: Context,
    params: WorkerParameters
) : Worker(appContext, params) {

    override fun doWork(): Result {
        val prefs = applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val endpoint = prefs.getString(KEY_API_URL, null) ?: return Result.failure()
        val memberId = prefs.getString(KEY_MEMBER_ID, null) ?: return Result.success()
        val deviceToken = prefs.getString(KEY_DEVICE_TOKEN, null) ?: return Result.success()

        return try {
            val url = URL(endpoint + "?action=poll&memberId=" +
                encode(memberId) + "&deviceToken=" + encode(deviceToken))
            val connection = (url.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                requestMethod = "GET"
                connectTimeout = 15000
                readTimeout = 20000
            }
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            connection.disconnect()

            val root = JSONObject(body)
            if (!root.optBoolean("ok")) return Result.retry()
            val callouts = root.getJSONObject("data").optJSONArray("callouts")
                ?: return Result.success()

            val notified = prefs.getStringSet(KEY_NOTIFIED_IDS, emptySet())?.toMutableSet()
                ?: mutableSetOf()

            for (i in 0 until callouts.length()) {
                val callout = callouts.getJSONObject(i)
                val id = callout.optString("calloutId")
                if (id.isNotBlank() && !notified.contains(id)) {
                    CalloutNotifier.showNewCallout(applicationContext, id)
                    notified.add(id)
                }
            }

            prefs.edit().putStringSet(KEY_NOTIFIED_IDS, notified).apply()
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    private fun encode(value: String): String =
        java.net.URLEncoder.encode(value, Charsets.UTF_8.name())

    companion object {
        const val PREFS = "callout_notification_state"
        const val KEY_API_URL = "callout_api_url"
        const val KEY_MEMBER_ID = "member_id"
        const val KEY_DEVICE_TOKEN = "device_token"
        const val KEY_NOTIFIED_IDS = "notified_callout_ids"
    }
}
