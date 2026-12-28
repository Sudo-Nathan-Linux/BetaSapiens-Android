package uk.nathanwhite.betasapiens.notifications

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

class BetaNotificationWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val stableId = inputData.getString(STABLE_ID) ?: return Result.failure()
        val channelId = inputData.getString(CHANNEL_ID) ?: return Result.failure()
        val title = inputData.getString(TITLE) ?: return Result.failure()
        val body = inputData.getString(BODY) ?: return Result.failure()
        BetaLocalNotifications.show(
            applicationContext,
            BetaNotificationRequest(
                stableId = stableId,
                channelId = channelId,
                title = title,
                body = body,
                homeworkId = inputData.getString(HOMEWORK_ID)
            )
        )
        return Result.success()
    }

    companion object {
        const val STABLE_ID = "stable_id"
        const val CHANNEL_ID = "channel_id"
        const val TITLE = "title"
        const val BODY = "body"
        const val HOMEWORK_ID = "homework_id"
    }
}
