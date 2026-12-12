package com.quietsignal256.callout.notifications

import android.content.Context
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import java.util.concurrent.TimeUnit

/**
 * Battery-conscious fallback notification checker.
 *
 * Expected Firestore document fields:
 * - status: "active"
 * - createdAt: Firestore Timestamp
 * - eligibleMemberIds: array of member IDs
 * - missionType/address: deliberately NOT copied into notification text
 */
class CalloutNotificationWorker(
    appContext: Context,
    params: WorkerParameters
) : Worker(appContext, params) {

    override fun doWork(): Result {
        val prefs = applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val memberId = prefs.getString(KEY_MEMBER_ID, null) ?: return Result.success()
        val lastChecked = prefs.getLong(KEY_LAST_CHECKED, 0L)
        val now = System.currentTimeMillis()

        return try {
            val query = FirebaseFirestore.getInstance()
                .collection("callouts")
                .whereEqualTo("status", "active")
                .whereGreaterThan("createdAt", com.google.firebase.Timestamp(
                    lastChecked / 1000L, ((lastChecked % 1000L) * 1_000_000L).toInt()
                ))
                .orderBy("createdAt", Query.Direction.ASCENDING)

            val snapshot = Tasks.await(query.get(), 20, TimeUnit.SECONDS)
            snapshot.documents.forEach { doc ->
                val eligible = doc.get("eligibleMemberIds") as? List<*> ?: emptyList<Any>()
                if (eligible.contains(memberId)) {
                    CalloutNotifier.showNewCallout(applicationContext, doc.id)
                }
            }

            prefs.edit().putLong(KEY_LAST_CHECKED, now).apply()
            Result.success()
        } catch (_: Exception) {
            // Let WorkManager retry transient connectivity/backend failures.
            Result.retry()
        }
    }

    companion object {
        const val PREFS = "callout_notification_state"
        const val KEY_MEMBER_ID = "member_id"
        const val KEY_LAST_CHECKED = "last_checked_epoch_ms"
    }
}
