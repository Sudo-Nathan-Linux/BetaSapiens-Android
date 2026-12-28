package uk.nathanwhite.betasapiens.notifications

import uk.nathanwhite.betasapiens.domain.ChangeType
import uk.nathanwhite.betasapiens.domain.Homework
import uk.nathanwhite.betasapiens.domain.HomeworkStatus
import java.security.MessageDigest

/** Minute-of-day quiet interval. Equal boundaries disable quiet hours. */
data class BetaSilentHours(val startMinute: Int = 22 * 60, val endMinute: Int = 7 * 60) {
    init {
        require(startMinute in 0..1439 && endMinute in 0..1439)
    }

    fun contains(minuteOfDay: Int): Boolean {
        require(minuteOfDay in 0..1439)
        if (startMinute == endMinute) return false
        return if (startMinute < endMinute) {
            minuteOfDay in startMinute until endMinute
        } else {
            minuteOfDay >= startMinute || minuteOfDay < endMinute
        }
    }
}

object BetaNotificationPolicy {
    private val importantTypes = setOf(
        ChangeType.GRADE_ADDED, ChangeType.HOMEWORK_ADDED, ChangeType.HOMEWORK_DUE_CHANGED,
        ChangeType.COURSE_CANCELLED, ChangeType.TIME_CHANGED, ChangeType.ROOM_CHANGED,
    )
    private val gradeEdits = setOf(ChangeType.GRADE_MODIFIED, ChangeType.GRADE_REMOVED)
    private val homeworkEdits = setOf(ChangeType.HOMEWORK_MODIFIED, ChangeType.HOMEWORK_ATTACHMENT_ADDED)

    fun categoryFor(type: ChangeType): String = when (type) {
        ChangeType.GRADE_ADDED, ChangeType.GRADE_MODIFIED, ChangeType.GRADE_REMOVED -> "grades"
        ChangeType.HOMEWORK_ADDED, ChangeType.HOMEWORK_MODIFIED,
        ChangeType.HOMEWORK_DUE_CHANGED, ChangeType.HOMEWORK_ATTACHMENT_ADDED -> "homework"
        else -> "timetable"
    }

    /** Preference-aware decision for a detected change; deduplication happens elsewhere and is untouched. */
    fun shouldNotifyChange(type: ChangeType, prefs: BetaNotificationPreferences): Boolean {
        if (categoryFor(type) !in prefs.categories) return false
        if (prefs.importantOnly && type !in importantTypes) return false
        if (!prefs.gradeModifications && type in gradeEdits) return false
        if (!prefs.homeworkModifications && type in homeworkEdits) return false
        return true
    }

    /** Android O+ channels own fine-grained sound settings; both toggles off means a fully silent delivery. */
    fun silentDelivery(prefs: BetaNotificationPreferences): Boolean = !prefs.sound && !prefs.vibration

    fun shouldRemind(homework: Homework, now: Long): Boolean =
        homework.status != HomeworkStatus.DONE &&
            homework.status != HomeworkStatus.IGNORED &&
            homework.dueAt > now

    fun deduplicationKey(stableId: String, content: String): String {
        val bytes = MessageDigest.getInstance("SHA-256")
            .digest("$stableId\u0000$content".toByteArray(Charsets.UTF_8))
        return bytes.take(12).joinToString("") { "%02x".format(it) }
    }
}
