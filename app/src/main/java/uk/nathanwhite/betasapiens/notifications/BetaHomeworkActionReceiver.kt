package uk.nathanwhite.betasapiens.notifications

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Handles notification buttons without opening the app. The host must declare this receiver.
 * Status is persisted until the data layer consumes it, and an app-scoped broadcast announces it.
 */
class BetaHomeworkActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        val homeworkId = intent.getStringExtra(EXTRA_HOMEWORK_ID) ?: return
        val status = intent.getStringExtra(EXTRA_STATUS)?.takeIf { it == DONE || it == IGNORED } ?: return

        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(homeworkId, status).apply()
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, -1)
        if (notificationId >= 0) {
            context.getSystemService(NotificationManager::class.java).cancel(notificationId)
        }
        context.sendBroadcast(Intent(STATUS_CHANGED).apply {
            setPackage(context.packageName)
            putExtra(EXTRA_HOMEWORK_ID, homeworkId)
            putExtra(EXTRA_STATUS, status)
        })
    }

    companion object {
        const val ACTION = "uk.nathanwhite.betasapiens.action.BETA_HOMEWORK"
        const val STATUS_CHANGED = "uk.nathanwhite.betasapiens.action.BETA_HOMEWORK_STATUS_CHANGED"
        const val EXTRA_HOMEWORK_ID = "beta_homework_id"
        const val EXTRA_STATUS = "beta_homework_status"
        const val EXTRA_NOTIFICATION_ID = "beta_notification_id"
        const val DONE = "DONE"
        const val IGNORED = "IGNORED"
        private const val PREFS = "beta_pending_homework_actions"

        fun consumePending(context: Context): Map<String, String> {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val result = prefs.all.mapNotNull { (id, value) -> (value as? String)?.let { id to it } }.toMap()
            prefs.edit().clear().apply()
            return result
        }
    }
}
