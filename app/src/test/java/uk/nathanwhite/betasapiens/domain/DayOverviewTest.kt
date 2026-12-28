package uk.nathanwhite.betasapiens.domain

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DayOverviewTest {
    private val zone = ZoneId.of("Europe/Paris")
    private val monday = LocalDate.of(2026, 12, 7)

    private fun at(date: LocalDate, hour: Int, minute: Int = 0) = date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()
    private fun course(id: String, date: LocalDate, from: Int, to: Int, cancelled: Boolean = false) =
        Course(id, "Matière $id", at(date, from), at(date, to), "B12", null, cancelled)

    private val courses = listOf(
        course("a", monday, 8, 10), course("b", monday, 10, 12), course("x", monday, 13, 14, cancelled = true),
        course("c", monday, 14, 15), course("d", monday.plusDays(1), 8, 9),
    )

    @Test fun duringACourseBothTheCurrentAndTheNextOneAreShown() {
        val overview = DayOverview.at(courses, at(monday, 9), zone)
        assertEquals("a", overview.current?.id)
        assertEquals("b", overview.next?.id)
        assertEquals(0.5f, overview.progress, 0.001f)
        assertEquals(2, overview.remainingToday)
        assertEquals(1, overview.cancelledToday)
    }

    /** The course that has just ended is over: the next one takes its place on the same minute. */
    @Test fun aBoundaryBelongsToTheCourseThatStarts() {
        val overview = DayOverview.at(courses, at(monday, 10), zone)
        assertEquals("b", overview.current?.id)
        assertEquals("c", overview.next?.id)
        assertEquals(0f, overview.progress, 0f)
    }

    @Test fun afterTheLastCourseTheNextDayIsAnnouncedWithoutCountingAsToday() {
        val overview = DayOverview.at(courses, at(monday, 18), zone)
        assertNull(overview.current)
        assertEquals("d", overview.next?.id)
        assertEquals(0, overview.remainingToday)
        assertEquals(0, overview.cancelledToday)
    }

    @Test fun cancelledCoursesAreNeverWhereTheStudentShouldGo() {
        val overview = DayOverview.at(courses, at(monday, 13, 30), zone)
        assertNull(overview.current)
        assertEquals("c", overview.next?.id)
    }

    @Test fun anEmptyPlanningStaysEmpty() {
        val overview = DayOverview.at(emptyList(), at(monday, 9), zone)
        assertNull(overview.current)
        assertNull(overview.next)
        assertEquals(0f, overview.progress, 0f)
    }

    @Test fun startLabelsReadLikeSpokenFrench() {
        val now = at(monday, 9)
        assertEquals("dans 25 min", DayOverview.startLabel(at(monday, 9, 25), now, zone))
        assertEquals("dans 1 min", DayOverview.startLabel(now + 1_000L, now, zone))
        assertEquals("à 14:00", DayOverview.startLabel(at(monday, 14), now, zone))
        assertEquals("demain à 08:00", DayOverview.startLabel(at(monday.plusDays(1), 8), now, zone))
        assertEquals("jeudi 10 décembre à 08:00", DayOverview.startLabel(at(monday.plusDays(3), 8), now, zone))
    }
}
