package uk.nathanwhite.betasapiens.notifications

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.nathanwhite.betasapiens.domain.Homework
import uk.nathanwhite.betasapiens.domain.HomeworkStatus

class BetaNotificationPolicyTest {
    @Test
    fun `silent interval crossing midnight includes late night and early morning`() {
        assertTrue(BetaSilentHours(22 * 60, 7 * 60).contains(23 * 60))
        assertTrue(BetaSilentHours(22 * 60, 7 * 60).contains(6 * 60 + 59))
        assertFalse(BetaSilentHours(22 * 60, 7 * 60).contains(12 * 60))
    }

    @Test
    fun `silent interval with same boundaries is disabled`() {
        assertFalse(BetaSilentHours(0, 0).contains(0))
        assertFalse(BetaSilentHours(0, 0).contains(720))
    }

    @Test
    fun `homework reminders exclude completed ignored and expired work`() {
        val now = 1_000L
        val todo = Homework("one", "Maths", 2_000L, HomeworkStatus.TODO)
        assertTrue(BetaNotificationPolicy.shouldRemind(todo, now))
        assertFalse(BetaNotificationPolicy.shouldRemind(todo.copy(status = HomeworkStatus.DONE), now))
        assertFalse(BetaNotificationPolicy.shouldRemind(todo.copy(status = HomeworkStatus.IGNORED), now))
        assertFalse(BetaNotificationPolicy.shouldRemind(todo.copy(dueAt = now), now))
    }

    @Test
    fun `deduplication key changes when notification content changes`() {
        val first = BetaNotificationPolicy.deduplicationKey("course-1", "Room B12")
        val duplicate = BetaNotificationPolicy.deduplicationKey("course-1", "Room B12")
        val update = BetaNotificationPolicy.deduplicationKey("course-1", "Room C03")

        assertTrue(first == duplicate)
        assertFalse(first == update)
    }
}
