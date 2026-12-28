package uk.nathanwhite.betasapiens.notifications

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import uk.nathanwhite.betasapiens.MainActivity
import uk.nathanwhite.betasapiens.R

/** Immutable input for a local notification. stableId identifies the underlying school event. */
data class BetaNotificationRequest(
    val stableId: String,
    val channelId: String,
    val title: String,
    val body: String,
    val homeworkId: String? = null,
    val silent: Boolean = false,
)

object BetaLocalNotifications {
    /** Tells MainActivity which event was tapped, so it opens the matching tab. */
    const val EXTRA_STABLE_ID = "beta_notification_stable_id"
    private const val PREFS = "beta_local_notifications"
    private const val SEEN = "seen_content_keys"
    private const val MAX_SEEN_KEYS = 256

    /** Returns false when permission is absent or identical content was already displayed. */
    fun show(context: Context, request: BetaNotificationRequest): Boolean {
        BetaNotificationChannels.create(context)
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false

        val contentKey = BetaNotificationPolicy.deduplicationKey(
            request.stableId,
            "${request.channelId}\u0000${request.title}\u0000${request.body}"
        )
        if (!markUnseen(context, contentKey)) return false

        val notificationId = request.stableId.hashCode() and Int.MAX_VALUE
        val openIntent = PendingIntent.getActivity(
            context,
            notificationId,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(EXTRA_STABLE_ID, request.stableId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(context, request.channelId)
            .setSmallIcon(R.drawable.beta_ic_notification)
            .setContentTitle(request.title)
            .setContentText(request.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(request.body))
            .setContentIntent(openIntent)
            .setAutoCancel(true)
            .setSilent(request.silent)
            .setCategory(
                if (request.channelId == BetaNotificationChannels.HOMEWORK)
                    NotificationCompat.CATEGORY_REMINDER else NotificationCompat.CATEGORY_STATUS
            )

        request.homeworkId?.let { homeworkId ->
            builder.addAction(0, "Terminé", homeworkAction(context, homeworkId, notificationId, BetaHomeworkActionReceiver.DONE))
            builder.addAction(0, "Ignorer", homeworkAction(context, homeworkId, notificationId, BetaHomeworkActionReceiver.IGNORED))
        }

        context.getSystemService(NotificationManager::class.java).notify(notificationId, builder.build())
        return true
    }

    fun clearDeduplicationHistory(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(SEEN).apply()
    }

    @Synchronized
    private fun markUnseen(context: Context, key: String): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val current = prefs.getStringSet(SEEN, emptySet()).orEmpty().toMutableSet()
        if (!current.add(key)) return false
        val bounded = if (current.size <= MAX_SEEN_KEYS) current else current.drop(current.size - MAX_SEEN_KEYS).toSet()
        prefs.edit().putStringSet(SEEN, bounded).apply()
        return true
    }

    private fun homeworkAction(context: Context, homeworkId: String, notificationId: Int, status: String): PendingIntent {
        val intent = Intent(context, BetaHomeworkActionReceiver::class.java).apply {
            action = BetaHomeworkActionReceiver.ACTION
            putExtra(BetaHomeworkActionReceiver.EXTRA_HOMEWORK_ID, homeworkId)
            putExtra(BetaHomeworkActionReceiver.EXTRA_STATUS, status)
            putExtra(BetaHomeworkActionReceiver.EXTRA_NOTIFICATION_ID, notificationId)
        }
        return PendingIntent.getBroadcast(
            context,
            ("$homeworkId:$status").hashCode() and Int.MAX_VALUE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
