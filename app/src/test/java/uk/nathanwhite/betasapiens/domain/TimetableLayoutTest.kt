package uk.nathanwhite.betasapiens.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimetableLayoutTest {
    private val zone = ZoneId.of("Europe/Paris")
    private val thursday = LocalDate.of(2024, 8, 22)

    private fun at(date: LocalDate, hour: Int, minute: Int = 0): Long =
        date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    private fun course(
        id: String,
        subject: String = "Maths",
        date: LocalDate = thursday,
        fromHour: Int = 8,
        fromMinute: Int = 0,
        toHour: Int = 9,
        toMinute: Int = 0,
        cancelled: Boolean = false,
    ) = Course(id, subject, at(date, fromHour, fromMinute), at(date, toHour, toMinute), "A12", "M. Durand", cancelled)

    @Test fun startOfWeekFollowsTheConfiguredFirstDay() {
        assertEquals(LocalDate.of(2024, 8, 19), TimetableLayout.startOfWeek(thursday, DayOfWeek.MONDAY))
        assertEquals(LocalDate.of(2024, 8, 18), TimetableLayout.startOfWeek(thursday, DayOfWeek.SUNDAY))
        assertEquals(LocalDate.of(2024, 8, 17), TimetableLayout.startOfWeek(thursday, DayOfWeek.SATURDAY))
    }

    @Test fun weekDaysHidesTheEmptyWeekendButKeepsABusyOne() {
        val hidden = TimetableLayout.weekDays(thursday, DayOfWeek.MONDAY, showWeekend = false)
        assertEquals(5, hidden.size)
        assertEquals(LocalDate.of(2024, 8, 19), hidden.first())
        assertEquals(LocalDate.of(2024, 8, 23), hidden.last())

        val busySaturday = LocalDate.of(2024, 8, 24)
        val kept = TimetableLayout.weekDays(thursday, DayOfWeek.MONDAY, showWeekend = false, setOf(busySaturday))
        assertTrue(busySaturday in kept)
        assertFalse(LocalDate.of(2024, 8, 25) in kept)

        assertEquals(7, TimetableLayout.weekDays(thursday, DayOfWeek.MONDAY, showWeekend = true).size)
    }

    @Test fun weekDaysAlwaysKeepsTheDayBeingConsulted() {
        val saturday = LocalDate.of(2024, 8, 24)
        val days = TimetableLayout.weekDays(saturday, DayOfWeek.MONDAY, showWeekend = false)
        assertTrue(saturday in days)
    }

    @Test fun nonOverlappingCoursesKeepTheFullColumnWidth() {
        val slots = TimetableLayout.slotsForDay(
            listOf(
                course("a", fromHour = 8, toHour = 9),
                course("b", fromHour = 10, toHour = 11),
            ),
            thursday,
            zone,
        )
        assertEquals(2, slots.size)
        assertTrue(slots.all { it.columnCount == 1 && it.column == 0 })
        assertEquals(8 * 60, slots.first().startMinute)
        assertEquals(9 * 60, slots.first().endMinute)
    }

    @Test fun overlappingCoursesShareTheWidthInsteadOfHidingEachOther() {
        val slots = TimetableLayout.slotsForDay(
            listOf(
                course("a", subject = "Maths", fromHour = 8, toHour = 10),
                course("b", subject = "Physique", fromHour = 9, toHour = 11),
            ),
            thursday,
            zone,
        )
        assertEquals(2, slots.size)
        assertTrue(slots.all { it.columnCount == 2 })
        assertEquals(listOf(0, 1), slots.map { it.column })
    }

    @Test fun threeSimultaneousCoursesTakeThreeColumns() {
        val slots = TimetableLayout.slotsForDay(
            listOf(
                course("a", fromHour = 8, toHour = 10),
                course("b", fromHour = 8, toHour = 10),
                course("c", fromHour = 8, toHour = 10),
            ),
            thursday,
            zone,
        )
        assertEquals(setOf(3), slots.map { it.columnCount }.toSet())
        assertEquals(setOf(0, 1, 2), slots.map { it.column }.toSet())
    }

    @Test fun aFreedColumnIsReusedByTheNextOverlappingCourse() {
        val slots = TimetableLayout.slotsForDay(
            listOf(
                course("a", fromHour = 8, toHour = 9),
                course("b", fromHour = 8, toHour = 11),
                course("c", fromHour = 9, toHour = 10),
            ),
            thursday,
            zone,
        )
        // a and c never overlap, so c reuses a's column and the cluster stays two columns wide.
        assertEquals(setOf(2), slots.map { it.columnCount }.toSet())
        assertEquals(0, slots.first { it.course.id == "c" }.column)
    }

    @Test fun aLongCourseKeepsItsRealDuration() {
        val slots = TimetableLayout.slotsForDay(listOf(course("a", fromHour = 8, toHour = 17)), thursday, zone)
        assertEquals(9 * 60, slots.single().durationMinutes)
    }

    @Test fun aCourseCrossingMidnightIsClippedToEachDay() {
        val overnight = Course(
            "night", "Voyage scolaire",
            at(thursday, 22, 0),
            at(thursday.plusDays(1), 6, 0),
            null, null, false,
        )
        val first = TimetableLayout.slotsForDay(listOf(overnight), thursday, zone).single()
        assertEquals(22 * 60, first.startMinute)
        assertEquals(TimetableLayout.MINUTES_PER_DAY, first.endMinute)
        assertTrue(first.continuesAfter)
        assertFalse(first.continuesBefore)

        val second = TimetableLayout.slotsForDay(listOf(overnight), thursday.plusDays(1), zone).single()
        assertEquals(0, second.startMinute)
        assertEquals(6 * 60, second.endMinute)
        assertTrue(second.continuesBefore)
    }

    @Test fun aDayWithoutCoursesProducesNoSlots() {
        val slots = TimetableLayout.slotsForDay(listOf(course("a")), thursday.plusDays(1), zone)
        assertTrue(slots.isEmpty())
    }

    @Test fun aZeroLengthCourseStillGetsAReadableSlot() {
        val slots = TimetableLayout.slotsForDay(
            listOf(course("a", fromHour = 8, fromMinute = 0, toHour = 8, toMinute = 0)),
            thursday,
            zone,
        )
        assertTrue(slots.single().durationMinutes > 0)
    }

    @Test fun visibleHoursWidenForCoursesOutsideTheConfiguredWindow() {
        val slots = TimetableLayout.slotsForDay(
            listOf(course("a", fromHour = 7, toHour = 8), course("b", fromHour = 18, toHour = 19, fromMinute = 0)),
            thursday,
            zone,
        )
        val fitted = TimetableLayout.visibleHours(slots, preferredStart = 8, preferredEnd = 18, autoFit = true)
        assertEquals(7, fitted.first)
        assertEquals(18, fitted.last)

        val clamped = TimetableLayout.visibleHours(slots, preferredStart = 8, preferredEnd = 18, autoFit = false)
        assertEquals(8, clamped.first)
        assertEquals(17, clamped.last)
    }

    @Test fun visibleHoursNeverCollapseToNothing() {
        val window = TimetableLayout.visibleHours(emptyList(), preferredStart = 20, preferredEnd = 4, autoFit = false)
        assertTrue(window.last >= window.first)
    }

    @Test fun nextDateWithCourseSkipsEmptyDays() {
        val courses = listOf(course("a", date = thursday.plusDays(3)))
        assertEquals(thursday.plusDays(3), TimetableLayout.nextDateWithCourse(courses, thursday, zone))
        assertEquals(null, TimetableLayout.nextDateWithCourse(courses, thursday.plusDays(9), zone))
    }
}
