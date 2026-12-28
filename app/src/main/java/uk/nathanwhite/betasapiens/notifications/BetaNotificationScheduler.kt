package uk.nathanwhite.betasapiens.notifications

import android.content.Context
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import kotlin.math.max

object BetaNotificationScheduler {
    internal const val REMINDER_WORK_TAG = "beta_scheduled_reminders"
    internal const val SUMMARY_WORK_TAG = "beta_scheduled_summaries"
    private const val PREFS = "beta_notification_settings"
    private const val QUIET_START = "quiet_start_minute"
    private const val QUIET_END = "quiet_end_minute"

    fun setSilentHours(context: Context, hours: BetaSilentHours) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putInt(QUIET_START, hours.startMinute)
            .putInt(QUIET_END, hours.endMinute)
            .apply()
    }

    fun silentHours(context: Context): BetaSilentHours {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return BetaSilentHours(
            prefs.getInt(QUIET_START, 22 * 60),
            prefs.getInt(QUIET_END, 7 * 60)
        )
    }

    fun schedule(context: Context, request: BetaNotificationRequest, desiredAtMillis: Long) {
        val deliverAt = nextAllowedAt(desiredAtMillis, silentHours(context), ZoneId.systemDefault())
        val workData = Data.Builder()
            .putString(BetaNotificationWorker.STABLE_ID, request.stableId)
            .putString(BetaNotificationWorker.CHANNEL_ID, request.channelId)
            .putString(BetaNotificationWorker.TITLE, request.title)
            .putString(BetaNotificationWorker.BODY, request.body)
            .putString(BetaNotificationWorker.HOMEWORK_ID, request.homeworkId)
            .build()
        val builder = OneTimeWorkRequestBuilder<BetaNotificationWorker>()
            .setInputData(workData)
            .setInitialDelay(max(0L, deliverAt - System.currentTimeMillis()), TimeUnit.MILLISECONDS)
        workGroupFor(request.stableId)?.let(builder::addTag)
        val work = builder.build()
        val uniqueKey = BetaNotificationPolicy.deduplicationKey(
            request.stableId,
            "${request.channelId}:${request.title}:${request.body}"
        )
        WorkManager.getInstance(context).enqueueUniqueWork("beta_local_$uniqueKey", ExistingWorkPolicy.KEEP, work)
    }

    fun cancelScheduledGroup(context: Context, tag: String) {
        require(tag == REMINDER_WORK_TAG || tag == SUMMARY_WORK_TAG) { "Unsupported notification work group" }
        WorkManager.getInstance(context).cancelAllWorkByTag(tag)
    }

    internal fun workGroupFor(stableId: String): String? = when {
        stableId.startsWith("reminder:") -> REMINDER_WORK_TAG
        stableId.startsWith("summary:") -> SUMMARY_WORK_TAG
        else -> null
    }

    fun cancel(context: Context, request: BetaNotificationRequest) {
        val uniqueKey = BetaNotificationPolicy.deduplicationKey(
            request.stableId,
            "${request.channelId}:${request.title}:${request.body}"
        )
        WorkManager.getInstance(context).cancelUniqueWork("beta_local_$uniqueKey")
    }

    internal fun nextAllowedAt(epochMillis: Long, quiet: BetaSilentHours, zone: ZoneId): Long {
        val at = Instant.ofEpochMilli(epochMillis).atZone(zone)
        val minute = at.hour * 60 + at.minute
        if (!quiet.contains(minute)) return epochMillis
        val endHour = quiet.endMinute / 60
        val endMinute = quiet.endMinute % 60
        var end = at.toLocalDate().atTime(endHour, endMinute).atZone(zone)
        if (!end.isAfter(at)) end = end.plusDays(1)
        return end.toInstant().toEpochMilli()
    }
}
