package uk.nathanwhite.betasapiens.notifications

import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.nathanwhite.betasapiens.domain.ChangeType
import uk.nathanwhite.betasapiens.domain.Homework
import uk.nathanwhite.betasapiens.domain.HomeworkStatus

private val paris = ZoneId.of("Europe/Paris")

class NotificationPlanningTest {
    private val prefs = BetaNotificationPreferences()

    @Test
    fun `change category mapping covers every type`() {
        assertEquals("grades", BetaNotificationPolicy.categoryFor(ChangeType.GRADE_ADDED))
        assertEquals("homework", BetaNotificationPolicy.categoryFor(ChangeType.HOMEWORK_DUE_CHANGED))
        assertEquals("timetable", BetaNotificationPolicy.categoryFor(ChangeType.COURSE_CANCELLED))
        for (type in ChangeType.entries) {
            assertTrue(BetaNotificationPolicy.categoryFor(type) in setOf("grades", "homework", "timetable"))
        }
    }

    @Test
    fun `disabled category silences its changes`() {
        val without = prefs.copy(categories = prefs.categories - "grades")
        assertFalse(BetaNotificationPolicy.shouldNotifyChange(ChangeType.GRADE_ADDED, without))
        assertTrue(BetaNotificationPolicy.shouldNotifyChange(ChangeType.HOMEWORK_ADDED, without))
    }

    @Test
    fun `important only keeps essential changes`() {
        val strict = prefs.copy(importantOnly = true)
        assertTrue(BetaNotificationPolicy.shouldNotifyChange(ChangeType.GRADE_ADDED, strict))
        assertTrue(BetaNotificationPolicy.shouldNotifyChange(ChangeType.COURSE_CANCELLED, strict))
        assertTrue(BetaNotificationPolicy.shouldNotifyChange(ChangeType.ROOM_CHANGED, strict))
        assertTrue(BetaNotificationPolicy.shouldNotifyChange(ChangeType.HOMEWORK_DUE_CHANGED, strict))
        assertFalse(BetaNotificationPolicy.shouldNotifyChange(ChangeType.GRADE_MODIFIED, strict))
        assertFalse(BetaNotificationPolicy.shouldNotifyChange(ChangeType.HOMEWORK_ATTACHMENT_ADDED, strict))
        assertFalse(BetaNotificationPolicy.shouldNotifyChange(ChangeType.TEACHER_CHANGED, strict))
    }

    @Test
    fun `modification toggles silence edits but keep additions`() {
        val noEdits = prefs.copy(gradeModifications = false, homeworkModifications = false)
        assertTrue(BetaNotificationPolicy.shouldNotifyChange(ChangeType.GRADE_ADDED, noEdits))
        assertFalse(BetaNotificationPolicy.shouldNotifyChange(ChangeType.GRADE_MODIFIED, noEdits))
        assertFalse(BetaNotificationPolicy.shouldNotifyChange(ChangeType.GRADE_REMOVED, noEdits))
        assertTrue(BetaNotificationPolicy.shouldNotifyChange(ChangeType.HOMEWORK_ADDED, noEdits))
        assertFalse(BetaNotificationPolicy.shouldNotifyChange(ChangeType.HOMEWORK_MODIFIED, noEdits))
        assertFalse(BetaNotificationPolicy.shouldNotifyChange(ChangeType.HOMEWORK_ATTACHMENT_ADDED, noEdits))
        assertTrue(BetaNotificationPolicy.shouldNotifyChange(ChangeType.HOMEWORK_DUE_CHANGED, noEdits))
    }

    @Test
    fun `delivery is silent only when sound and vibration are both off`() {
        assertFalse(BetaNotificationPolicy.silentDelivery(prefs))
        assertFalse(BetaNotificationPolicy.silentDelivery(prefs.copy(sound = false)))
        assertFalse(BetaNotificationPolicy.silentDelivery(prefs.copy(vibration = false)))
        assertTrue(BetaNotificationPolicy.silentDelivery(prefs.copy(sound = false, vibration = false)))
    }

    @Test
    fun `sanitized preferences keep only supported reminder delays`() {
        val raw = BetaNotificationPreferences(reminderHours = setOf(1, 3, 12, 24, 48), morningSummaryHour = 40, eveningSummaryHour = -1, quietStartHour = 30, quietEndHour = -2)
        val clean = raw.sanitized()
        assertEquals(setOf(3, 12, 24), clean.reminderHours)
        assertTrue(clean.morningSummaryHour in 0..23)
        assertTrue(clean.eveningSummaryHour in 0..23)
        assertTrue(clean.quietStartHour in 0..23)
        assertTrue(clean.quietEndHour in 0..23)
    }

    @Test
    fun `reminder planner plans configured delays for active homework only`() {
        val now = ZonedDateTime.of(2026, 3, 2, 8, 0, 0, 0, paris).toInstant().toEpochMilli()
        val due = now + 30 * 3600_000L
        val items = listOf(
            Homework("todo", "Maths", due, HomeworkStatus.TODO),
            Homework("done", "SVT", due, HomeworkStatus.DONE),
            Homework("ignored", "Latin", due, HomeworkStatus.IGNORED),
            Homework("past", "Histoire", now - 1000, HomeworkStatus.TODO),
        )
        val planned = BetaReminderPlanner.plan(items, prefs.copy(reminderHours = setOf(24, 12, 3)), now)
        assertEquals(listOf("todo", "todo", "todo"), planned.map { it.homeworkId })
        assertEquals(listOf(due - 24 * 3600_000L, due - 12 * 3600_000L, due - 3 * 3600_000L), planned.map { it.triggerAt })
        assertTrue(planned.all { it.triggerAt > now })
    }

    @Test
    fun `reminder planner skips elapsed delays and disabled reminders`() {
        val now = 1_000_000_000_000L
        val due = now + 5 * 3600_000L
        val items = listOf(Homework("h", "Maths", due, HomeworkStatus.TODO))
        val planned = BetaReminderPlanner.plan(items, prefs.copy(reminderHours = setOf(24, 12, 3)), now)
        assertEquals(listOf(3), planned.map { it.delayHours })
        assertTrue(BetaReminderPlanner.plan(items, prefs.copy(remindersEnabled = false), now).isEmpty())
        assertTrue(BetaReminderPlanner.plan(items, prefs.copy(categories = prefs.categories - "homework"), now).isEmpty())
    }

    @Test
    fun `scheduled reminder groups can be reconciled without touching immediate change notifications`() {
        assertEquals(BetaNotificationScheduler.REMINDER_WORK_TAG, BetaNotificationScheduler.workGroupFor("reminder:homework-1:24h"))
        assertEquals(BetaNotificationScheduler.SUMMARY_WORK_TAG, BetaNotificationScheduler.workGroupFor("summary:morning:2026-03-03"))
        assertEquals(null, BetaNotificationScheduler.workGroupFor("grade:added:42"))
    }

    @Test
    fun `summary planner returns next morning and evening occurrences`() {
        val now = ZonedDateTime.of(2026, 3, 2, 8, 30, 0, 0, paris).toInstant().toEpochMilli()
        val enabled = prefs.copy(morningSummary = true, morningSummaryHour = 7, eveningSummary = true, eveningSummaryHour = 19)
        val planned = BetaSummaryPlanner.plan(enabled, now, paris)
        assertEquals(2, planned.size)
        val morning = planned.first { it.kind == "morning" }
        val evening = planned.first { it.kind == "evening" }
        // 8h30 is past 7h, so next morning summary is tomorrow.
        assertEquals(ZonedDateTime.of(2026, 3, 3, 7, 0, 0, 0, paris).toInstant().toEpochMilli(), morning.triggerAt)
        assertEquals(ZonedDateTime.of(2026, 3, 2, 19, 0, 0, 0, paris).toInstant().toEpochMilli(), evening.triggerAt)
    }

    @Test
    fun `summary planner respects toggles and category`() {
        val now = Instant.parse("2026-03-02T10:00:00Z").toEpochMilli()
        assertTrue(BetaSummaryPlanner.plan(prefs.copy(morningSummary = false, eveningSummary = false), now, paris).isEmpty())
        val noCategory = prefs.copy(categories = prefs.categories - "summary", morningSummary = true, eveningSummary = true)
        assertTrue(BetaSummaryPlanner.plan(noCategory, now, paris).isEmpty())
        val morningOnly = BetaSummaryPlanner.plan(prefs.copy(morningSummary = true, eveningSummary = false), now, paris)
        assertEquals(listOf("morning"), morningOnly.map { it.kind })
    }

    @Test
    fun `summary texts are stable and distinct per kind`() {
        assertEquals(BetaSummaryPlanner.title(BetaSummaryPlanner.MORNING), BetaSummaryPlanner.title(BetaSummaryPlanner.MORNING))
        assertTrue(BetaSummaryPlanner.title(BetaSummaryPlanner.MORNING) != BetaSummaryPlanner.title(BetaSummaryPlanner.EVENING))
        assertTrue(BetaSummaryPlanner.body(BetaSummaryPlanner.MORNING) != BetaSummaryPlanner.body(BetaSummaryPlanner.EVENING))
        assertTrue(BetaSummaryPlanner.body(BetaSummaryPlanner.MORNING).isNotBlank())
        assertTrue(BetaSummaryPlanner.body(BetaSummaryPlanner.EVENING).isNotBlank())
    }
}
