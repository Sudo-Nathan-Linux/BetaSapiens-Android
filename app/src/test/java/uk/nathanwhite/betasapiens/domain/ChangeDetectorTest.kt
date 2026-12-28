package uk.nathanwhite.betasapiens.domain

import org.junit.Assert.*
import org.junit.Test

class ChangeDetectorTest {
    @Test fun detectsNewAndModifiedGrades() {
        val before = listOf(Grade("g1", "maths", 12.0, 20.0, 1.0, "T1", 1L))
        val after = listOf(
            Grade("g1", "maths", 14.0, 20.0, 1.0, "T1", 1L),
            Grade("g2", "maths", 16.0, 20.0, 1.0, "T1", 2L)
        )
        val changes = ChangeDetector.grades(before, after)
        assertEquals(setOf(ChangeType.GRADE_MODIFIED, ChangeType.GRADE_ADDED), changes.map { it.type }.toSet())
        assertEquals(2, changes.map { it.stableId }.distinct().size)
    }

    @Test fun detectsRoomChangeAndCancellation() {
        val before = listOf(
            Course("c1", "Maths", 100L, 200L, "A1", "Mme A", false),
            Course("c2", "Physique", 300L, 400L, "B2", "M. B", false)
        )
        val after = listOf(
            before[0].copy(room = "C3"),
            before[1].copy(cancelled = true)
        )
        val changes = ChangeDetector.timetable(before, after, detectedAt = 500L)
        assertTrue(changes.any { it.type == ChangeType.ROOM_CHANGED && it.oldValue == "A1" && it.newValue == "C3" })
        assertTrue(changes.any { it.type == ChangeType.COURSE_CANCELLED })
    }

    @Test fun detectsHomeworkDueDateAndAttachmentChanges() {
        val before = listOf(HomeworkSnapshot("h1", 100L, "old", 0))
        val after = listOf(HomeworkSnapshot("h1", 200L, "new", 1))
        val changes = ChangeDetector.homework(before, after, 300L)
        assertTrue(changes.any { it.type == ChangeType.HOMEWORK_DUE_CHANGED })
        assertTrue(changes.any { it.type == ChangeType.HOMEWORK_ATTACHMENT_ADDED })
        assertTrue(changes.map { it.stableId }.distinct().size == changes.size)
    }

    @Test fun notificationDeduplicatorKeepsStableEventsOnlyOnce() {
        val change = DetectedChange("grade:g1:added", ChangeType.GRADE_ADDED, "", "16", 1L)
        val deduplicator = NotificationDeduplicator(setOf(change.stableId))
        assertFalse(deduplicator.shouldNotify(change))
        assertTrue(deduplicator.shouldNotify(change.copy(stableId = "grade:g2:added")))
        assertFalse(deduplicator.shouldNotify(change.copy(stableId = "grade:g2:added")))
    }

    @Test fun completedOrIgnoredHomeworkNeverProducesReminder() {
        assertFalse(ReminderRules.shouldRemind(Homework("h1", "Maths", 100L, HomeworkStatus.DONE), 50L))
        assertFalse(ReminderRules.shouldRemind(Homework("h2", "Maths", 100L, HomeworkStatus.IGNORED), 50L))
        assertTrue(ReminderRules.shouldRemind(Homework("h3", "Maths", 100L, HomeworkStatus.TODO), 50L))
    }
}
