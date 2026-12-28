package uk.nathanwhite.betasapiens.domain

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeworkTrackingTest {
    @Test fun stepsMoveTheProgressButNeverFinishTheHomework() {
        assertEquals(HomeworkTrackingState(HomeworkStatus.TODO, 0), HomeworkTracking.afterSteps(HomeworkStatus.TODO, 0, 3))
        assertEquals(HomeworkTrackingState(HomeworkStatus.STARTED, 33), HomeworkTracking.afterSteps(HomeworkStatus.TODO, 1, 3))
        assertEquals(HomeworkTrackingState(HomeworkStatus.STARTED, 99), HomeworkTracking.afterSteps(HomeworkStatus.STARTED, 3, 3))
        assertEquals("removing the last step", HomeworkTrackingState(HomeworkStatus.STARTED, 0), HomeworkTracking.afterSteps(HomeworkStatus.STARTED, 0, 0))
    }

    @Test fun finishedWorkStaysFinishedWhateverHappensToItsSteps() {
        assertEquals(HomeworkTrackingState(HomeworkStatus.DONE, 100), HomeworkTracking.afterSteps(HomeworkStatus.DONE, 0, 2))
        assertEquals(HomeworkTrackingState(HomeworkStatus.IGNORED, 0), HomeworkTracking.afterSteps(HomeworkStatus.IGNORED, 1, 2))
    }

    @Test fun blankStepsAreRefusedAndLongOnesBounded() {
        assertNull(HomeworkTracking.stepTitle("   "))
        assertEquals("Lire", HomeworkTracking.stepTitle("  Lire "))
        assertEquals(HomeworkTracking.MAX_STEP_CHARS, HomeworkTracking.stepTitle("x".repeat(500))!!.length)
    }

    @Test fun theHomeListKeepsOnlyTheNextUnfinishedWork() {
        val zone = ZoneId.of("Europe/Paris")
        val today = LocalDate.of(2026, 12, 7)
        fun item(id: String, day: Long, status: HomeworkStatus = HomeworkStatus.TODO) = PlannerHomework(
            id, "Devoir $id", "", "Maths", today.plusDays(day).atTime(8, 0).atZone(zone).toInstant().toEpochMilli(), status,
        )
        val items = listOf(
            item("later", 9), item("late", -1), item("done", 0, HomeworkStatus.DONE), item("today", 0),
            item("ignored", 1, HomeworkStatus.IGNORED), item("tomorrow", 1, HomeworkStatus.STARTED),
        )
        assertEquals(listOf("today", "tomorrow"), HomeworkFiltering.nextDue(items, today, zone, 2).map { it.id })
        assertEquals(listOf("today", "tomorrow", "later"), HomeworkFiltering.nextDue(items, today, zone, 10).map { it.id })
    }

    // --- Quiet refresh when the app opens -----------------------------------------------------

    private val now = 1_796_000_000_000L
    private val minute = 60_000L

    @Test fun openingTheAppRefreshesOldDataOnly() {
        assertTrue("never synced", SyncFreshness.shouldRefresh(true, null, null, now))
        assertTrue(SyncFreshness.shouldRefresh(true, now - 24 * 60 * minute, null, now))
        assertFalse(SyncFreshness.shouldRefresh(true, now - 10 * minute, null, now))
        assertFalse("automatic sync turned off", SyncFreshness.shouldRefresh(false, null, null, now))
    }

    @Test fun aRecentAttemptIsNotRepeatedEvenIfItFailed() {
        val old = now - 24 * 60 * minute
        assertFalse(SyncFreshness.shouldRefresh(true, old, now - minute, now))
        assertTrue(SyncFreshness.shouldRefresh(true, old, now - 16 * minute, now))
        assertTrue("a clock moved backwards does not freeze the data", SyncFreshness.shouldRefresh(true, now + 60 * minute, null, now))
    }
}
