package uk.nathanwhite.betasapiens.notifications

import java.time.Instant
import java.time.ZoneId
import uk.nathanwhite.betasapiens.domain.Homework

data class PlannedReminder(val homeworkId: String, val triggerAt: Long, val delayHours: Int)

/** Pure planner for homework reminders; DONE/IGNORED work never produces a reminder. */
object BetaReminderPlanner {
    fun plan(homework: List<Homework>, prefs: BetaNotificationPreferences, now: Long): List<PlannedReminder> {
        if (!prefs.remindersEnabled || "homework" !in prefs.categories) return emptyList()
        val delays = prefs.sanitized().reminderHours
        return homework.asSequence()
            .filter { BetaNotificationPolicy.shouldRemind(it, now) }
            .flatMap { item ->
                delays.mapNotNull { hours ->
                    val triggerAt = item.dueAt - hours * 3_600_000L
                    if (triggerAt > now) PlannedReminder(item.id, triggerAt, hours) else null
                }
            }
            .sortedBy { it.triggerAt }
            .toList()
    }
}

data class PlannedSummary(val kind: String, val triggerAt: Long)

/** Pure planner for the daily morning/evening summaries. */
object BetaSummaryPlanner {
    const val MORNING = "morning"
    const val EVENING = "evening"

    fun nextOccurrence(now: Long, hour: Int, zone: ZoneId): Long {
        val current = Instant.ofEpochMilli(now).atZone(zone)
        var candidate = current.toLocalDate().atTime(hour.coerceIn(0, 23), 0).atZone(zone)
        if (!candidate.isAfter(current)) candidate = candidate.plusDays(1)
        return candidate.toInstant().toEpochMilli()
    }

    fun plan(prefs: BetaNotificationPreferences, now: Long, zone: ZoneId): List<PlannedSummary> {
        if ("summary" !in prefs.categories) return emptyList()
        val clean = prefs.sanitized()
        return buildList {
            if (clean.morningSummary) add(PlannedSummary(MORNING, nextOccurrence(now, clean.morningSummaryHour, zone)))
            if (clean.eveningSummary) add(PlannedSummary(EVENING, nextOccurrence(now, clean.eveningSummaryHour, zone)))
        }
    }

    fun title(kind: String): String = if (kind == EVENING) "Résumé du soir" else "Résumé du matin"

    /**
     * Deliberately data-free: the body is composed hours before delivery, so quoting counts here
     * would show stale numbers. The content stays identical between syncs, which also lets the
     * scheduler deduplicate the daily work item.
     */
    fun body(kind: String): String =
        if (kind == EVENING) "Fais le point sur les devoirs à rendre demain dans BetaSapiens."
        else "Consulte tes cours et devoirs du jour dans BetaSapiens."
}
