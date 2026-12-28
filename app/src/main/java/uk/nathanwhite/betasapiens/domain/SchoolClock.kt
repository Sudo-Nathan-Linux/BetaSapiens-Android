package uk.nathanwhite.betasapiens.domain

import java.time.Duration
import java.time.ZonedDateTime

/**
 * Time arithmetic for screens that must stay correct while they are left open. The planner is
 * routinely kept in the foreground overnight, and a "today" captured once at composition made the
 * Aujourd'hui button, the highlighted column and the "En retard" labels drift by a full day.
 */
object SchoolClock {
    /** Milliseconds from [now] to the next local midnight, never zero so a caller cannot busy-loop. */
    fun millisUntilNextMidnight(now: ZonedDateTime): Long {
        val midnight = now.toLocalDate().plusDays(1).atStartOfDay(now.zone)
        return Duration.between(now, midnight).toMillis().coerceAtLeast(MIN_DELAY_MS)
    }

    /** Milliseconds from [now] to the start of the next minute, for the current-time line. */
    fun millisUntilNextMinute(now: ZonedDateTime): Long {
        val nextMinute = now.withSecond(0).withNano(0).plusMinutes(1)
        return Duration.between(now, nextMinute).toMillis().coerceAtLeast(MIN_DELAY_MS)
    }

    /** Minutes since local midnight, the unit the calendar grid positions everything in. */
    fun minuteOfDay(now: ZonedDateTime): Int = now.hour * 60 + now.minute

    private const val MIN_DELAY_MS = 1_000L
}
