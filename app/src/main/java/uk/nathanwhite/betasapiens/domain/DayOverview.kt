package uk.nathanwhite.betasapiens.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** What the home screen says about the school day at one precise instant. */
data class DayOverview(
    val current: Course?,
    val next: Course?,
    /** Elapsed share of [current], 0 when there is none. */
    val progress: Float,
    /** Courses still to start today, [next] included. */
    val remainingToday: Int,
    /** Cancelled courses of today that have not ended yet. */
    val cancelledToday: Int,
) {
    companion object {
        fun at(courses: List<Course>, now: Long, zone: ZoneId): DayOverview {
            val today = dateOf(now, zone)
            val active = courses.filter { !it.cancelled }
            // Overlapping courses: the one ending first is the one the student leaves first.
            val current = active.filter { it.startAt <= now && it.endAt > now }.minByOrNull { it.endAt }
            val upcoming = active.filter { it.startAt > now }
            val duration = current?.let { it.endAt - it.startAt } ?: 0L
            return DayOverview(
                current = current,
                next = upcoming.minWithOrNull(compareBy({ it.startAt }, { it.endAt }, { it.id })),
                progress = if (current == null || duration <= 0L) 0f else ((now - current.startAt).toFloat() / duration).coerceIn(0f, 1f),
                remainingToday = upcoming.count { dateOf(it.startAt, zone) == today },
                cancelledToday = courses.count { it.cancelled && it.endAt > now && dateOf(it.startAt, zone) == today },
            )
        }

        private fun dateOf(at: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()

        private val hour = DateTimeFormatter.ofPattern("HH:mm", Locale.FRANCE)
        private val day = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.FRENCH)

        /** "dans 25 min", "à 14:00", "demain à 08:00", "lundi 11 janvier à 08:00". */
        fun startLabel(startAt: Long, now: Long, zone: ZoneId): String {
            val start = Instant.ofEpochMilli(startAt).atZone(zone)
            // Rounded up: "dans 1 min" until the course has really started.
            val minutes = (startAt - now + 59_999L) / 60_000L
            val days = ChronoUnit.DAYS.between(dateOf(now, zone), start.toLocalDate())
            return when {
                minutes in 0L..59L -> "dans $minutes min"
                days == 0L -> "à ${start.format(hour)}"
                days == 1L -> "demain à ${start.format(hour)}"
                else -> "${start.format(day)} à ${start.format(hour)}"
            }
        }
    }
}
