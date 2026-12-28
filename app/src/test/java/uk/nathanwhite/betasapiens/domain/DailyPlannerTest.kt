package uk.nathanwhite.betasapiens.domain

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class DailyPlannerTest {
    private val zone = ZoneId.of("Europe/Paris")
    private val day = LocalDate.of(2026, 7, 22)
    private fun at(hour: Int) = day.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()

    @Test fun usesOnlyRealCoursesAndActiveHomework() {
        val courses = listOf(Course("c", "Mathématiques", at(9), at(10), "101", null, false))
        val homework = listOf(
            Homework("todo", "maths — exercices", at(20), HomeworkStatus.TODO),
            Homework("done", "physique — terminé", at(18), HomeworkStatus.DONE),
        )
        val plan = DailyPlanner.build(courses, homework, emptyList(), at(8), zone)
        assertEquals(1, plan.blocks.filterIsInstance<DailyBlock.CourseBlock>().size)
        assertEquals(listOf("todo"), plan.blocks.filterIsInstance<DailyBlock.WorkBlock>().map { it.homeworkId })
        assertFalse(plan.blocks.any { it.title.contains("terminé") })
    }

    /** Regression: work due on a past school date was still scheduled as a block for today. */
    @Test fun pastDueHomeworkIsNotScheduledToday() {
        val homework = listOf(
            Homework("lastWeek", "histoire — exposé", day.minusDays(7).atTime(8, 0).atZone(zone).toInstant().toEpochMilli(), HomeworkStatus.TODO),
            Homework("yesterday", "maths — fiche", day.minusDays(1).atTime(23, 59).atZone(zone).toInstant().toEpochMilli(), HomeworkStatus.STARTED),
            Homework("today", "français — lecture", at(0), HomeworkStatus.TODO),
        )
        val plan = DailyPlanner.build(emptyList(), homework, emptyList(), at(8), zone)
        assertEquals(listOf("today"), plan.blocks.filterIsInstance<DailyBlock.WorkBlock>().map { it.homeworkId })
    }

    @Test fun inventsNothingWhenCacheIsEmpty() {
        val plan = DailyPlanner.build(emptyList(), emptyList(), emptyList(), at(8), zone)
        assertTrue(plan.blocks.isEmpty())
        assertEquals(2, plan.notices.size)
    }
}
