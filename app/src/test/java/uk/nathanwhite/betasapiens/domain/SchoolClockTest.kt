package uk.nathanwhite.betasapiens.domain

import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SchoolClockTest {
    private val zone = ZoneId.of("Europe/Paris")

    private fun at(hour: Int, minute: Int, second: Int = 0, nano: Int = 0) =
        ZonedDateTime.of(2024, 8, 22, hour, minute, second, nano, zone)

    @Test fun midnightDelayCoversTheRestOfTheDay() {
        assertEquals(60 * 60 * 1000L, SchoolClock.millisUntilNextMidnight(at(23, 0)))
        assertEquals(16 * 60 * 60 * 1000L, SchoolClock.millisUntilNextMidnight(at(8, 0)))
    }

    /** Both tickers must stay strictly positive so the refresh loop can never spin. */
    @Test fun delaysNeverCollapseToZero() {
        assertTrue(SchoolClock.millisUntilNextMidnight(at(0, 0)) > 0)
        assertTrue(SchoolClock.millisUntilNextMinute(at(12, 30)) > 0)
    }

    /**
     * 27 October 2024 is a 25-hour day in Paris. Counting a fixed 24 h would refresh the planner an
     * hour before the date actually changes.
     */
    @Test fun midnightDelayFollowsDaylightSavingChanges() {
        val duringLongDay = ZonedDateTime.of(2024, 10, 27, 0, 30, 0, 0, zone)
        assertEquals((24 * 60 + 30) * 60 * 1000L, SchoolClock.millisUntilNextMidnight(duringLongDay))
    }

    @Test fun minuteDelayLandsOnTheNextMinuteBoundary() {
        assertEquals(30_000L, SchoolClock.millisUntilNextMinute(at(9, 15, 30)))
        assertEquals(60_000L, SchoolClock.millisUntilNextMinute(at(9, 15, 0)))
    }

    @Test fun minuteOfDayCountsFromLocalMidnight() {
        assertEquals(0, SchoolClock.minuteOfDay(at(0, 0)))
        assertEquals(8 * 60 + 30, SchoolClock.minuteOfDay(at(8, 30)))
        assertEquals(23 * 60 + 59, SchoolClock.minuteOfDay(at(23, 59, 59)))
    }
}
