package uk.nathanwhite.betasapiens.domain

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * One course as drawn in the day column: minutes are clipped to the displayed day so a course
 * crossing midnight stays inside its column, and [column]/[columnCount] describe how overlapping
 * courses share the available width.
 */
data class CourseSlot(
    val course: Course,
    val startMinute: Int,
    val endMinute: Int,
    val column: Int,
    val columnCount: Int,
    val continuesBefore: Boolean = false,
    val continuesAfter: Boolean = false,
) {
    val durationMinutes: Int get() = endMinute - startMinute
}

/** Pure geometry for the school calendar: no Android or Compose dependency. */
object TimetableLayout {
    const val MINUTES_PER_DAY = 24 * 60

    /** A slot shorter than this would draw as an unreadable sliver, so it is padded for layout only. */
    private const val MIN_SLOT_MINUTES = 10

    fun startOfWeek(anchor: LocalDate, firstDay: DayOfWeek): LocalDate {
        val shift = (anchor.dayOfWeek.value - firstDay.value + 7) % 7
        return anchor.minusDays(shift.toLong())
    }

    /**
     * The seven days of [anchor]'s week, or the five school days when weekends are hidden.
     * Hiding the weekend never hides a day that carries courses: [datesWithCourses] keeps
     * a Saturday practical or a Sunday catch-up visible.
     */
    fun weekDays(
        anchor: LocalDate,
        firstDay: DayOfWeek,
        showWeekend: Boolean,
        datesWithCourses: Set<LocalDate> = emptySet(),
    ): List<LocalDate> {
        val start = startOfWeek(anchor, firstDay)
        val all = (0L until 7L).map(start::plusDays)
        if (showWeekend) return all
        return all.filter { date ->
            date.dayOfWeek !in WEEKEND || date in datesWithCourses || date == anchor
        }
    }

    fun dayBounds(day: LocalDate, zone: ZoneId): LongRange {
        val start = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        return start until end
    }

    fun dateOf(epochMillis: Long, zone: ZoneId): LocalDate =
        Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDate()

    /** Courses touching [day], positioned and clipped, ordered by start time then subject. */
    fun slotsForDay(courses: List<Course>, day: LocalDate, zone: ZoneId): List<CourseSlot> {
        val bounds = dayBounds(day, zone)
        val dayStart = bounds.first
        val dayEnd = bounds.last + 1
        val visible = courses
            .filter { it.startAt < dayEnd && it.endAt > dayStart || (it.startAt == it.endAt && it.startAt in dayStart until dayEnd) }
            .sortedWith(compareBy({ it.startAt }, { it.endAt }, { it.subject }, { it.id }))
        if (visible.isEmpty()) return emptyList()
        val raw = visible.map { course ->
            val clippedStart = course.startAt.coerceIn(dayStart, dayEnd)
            val clippedEnd = course.endAt.coerceIn(dayStart, dayEnd)
            val startMinute = ((clippedStart - dayStart) / 60_000L).toInt().coerceIn(0, MINUTES_PER_DAY)
            val rawEnd = ((clippedEnd - dayStart) / 60_000L).toInt().coerceIn(0, MINUTES_PER_DAY)
            val endMinute = maxOf(rawEnd, minOf(startMinute + MIN_SLOT_MINUTES, MINUTES_PER_DAY))
            CourseSlot(
                course = course,
                startMinute = startMinute,
                endMinute = endMinute,
                column = 0,
                columnCount = 1,
                continuesBefore = course.startAt < dayStart,
                continuesAfter = course.endAt > dayEnd,
            )
        }
        return assignColumns(raw)
    }

    /**
     * Greedy calendar packing: consecutive overlapping slots form a cluster, every slot in a
     * cluster takes the first free column, and the whole cluster shares the widest column count
     * so two overlapping courses never draw on top of each other.
     */
    private fun assignColumns(slots: List<CourseSlot>): List<CourseSlot> {
        val positioned = mutableListOf<CourseSlot>()
        var cluster = mutableListOf<CourseSlot>()
        var clusterEnd = Int.MIN_VALUE
        val columnEnds = mutableListOf<Int>()

        fun flush() {
            if (cluster.isEmpty()) return
            val count = columnEnds.size.coerceAtLeast(1)
            positioned += cluster.map { it.copy(columnCount = count) }
            cluster = mutableListOf()
            columnEnds.clear()
            clusterEnd = Int.MIN_VALUE
        }

        for (slot in slots) {
            if (slot.startMinute >= clusterEnd) flush()
            val free = columnEnds.indexOfFirst { it <= slot.startMinute }
            val column = if (free >= 0) free else columnEnds.size
            if (free >= 0) columnEnds[free] = slot.endMinute else columnEnds += slot.endMinute
            cluster += slot.copy(column = column)
            clusterEnd = maxOf(clusterEnd, slot.endMinute)
        }
        flush()
        return positioned.sortedWith(compareBy({ it.startMinute }, { it.column }))
    }

    /**
     * Hours actually drawn. The configured window is the baseline; with [autoFit] a real course
     * starting at 07:00 or ending at 20:00 widens it instead of being cut off.
     */
    fun visibleHours(slots: List<CourseSlot>, preferredStart: Int, preferredEnd: Int, autoFit: Boolean): IntRange {
        var start = preferredStart.coerceIn(0, 23)
        var end = preferredEnd.coerceIn(start + 1, 24)
        if (autoFit && slots.isNotEmpty()) {
            val earliest = slots.minOf { it.startMinute } / 60
            val latest = ceilHour(slots.maxOf { it.endMinute })
            start = minOf(start, earliest).coerceIn(0, 23)
            end = maxOf(end, latest).coerceIn(start + 1, 24)
        }
        return start until end
    }

    private fun ceilHour(minute: Int): Int = ((minute + 59) / 60).coerceIn(0, 24)

    /** Distinct dates carrying at least one course, used to keep busy weekends visible. */
    fun datesWithCourses(courses: List<Course>, zone: ZoneId): Set<LocalDate> =
        courses.mapTo(mutableSetOf()) { dateOf(it.startAt, zone) }

    /** First date at or after [from] that has a course, for "aller au prochain cours". */
    fun nextDateWithCourse(courses: List<Course>, from: LocalDate, zone: ZoneId): LocalDate? =
        courses.map { dateOf(it.startAt, zone) }.filter { !it.isBefore(from) }.minOrNull()

    private val WEEKEND = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)
}
