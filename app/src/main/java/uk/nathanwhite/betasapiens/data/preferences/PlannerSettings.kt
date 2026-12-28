package uk.nathanwhite.betasapiens.data.preferences

import java.time.DayOfWeek

/**
 * Pure planner model for the timetable and homework screens: no Android dependency, so every
 * rule stays unit-testable on the JVM exactly like the appearance model.
 */

enum class TimetableView(val key: String, val label: String) {
    WEEK("week", "Semaine"), DAY("day", "Jour");

    companion object { fun fromKey(key: String?): TimetableView = entries.firstOrNull { it.key == key } ?: WEEK }
}

enum class WeekStart(val key: String, val label: String, val dayOfWeek: DayOfWeek) {
    MONDAY("monday", "Lundi", DayOfWeek.MONDAY),
    SATURDAY("saturday", "Samedi", DayOfWeek.SATURDAY),
    SUNDAY("sunday", "Dimanche", DayOfWeek.SUNDAY);

    companion object { fun fromKey(key: String?): WeekStart = entries.firstOrNull { it.key == key } ?: MONDAY }
}

/** Height of one hour in the week grid; the single lever behind "blocs plus grands ou plus denses". */
enum class SlotDensity(val key: String, val label: String, val hourHeightDp: Int) {
    COMPACT("compact", "Compact", 54),
    COMFORTABLE("comfortable", "Confortable", 72),
    SPACIOUS("spacious", "Spacieux", 96);

    companion object { fun fromKey(key: String?): SlotDensity = entries.firstOrNull { it.key == key } ?: COMFORTABLE }
}

enum class HomeworkGrouping(val key: String, val label: String) {
    DATE("date", "Par date"), SUBJECT("subject", "Par matière"), STATUS("status", "Par statut");

    companion object { fun fromKey(key: String?): HomeworkGrouping = entries.firstOrNull { it.key == key } ?: DATE }
}

enum class HomeworkSort(val key: String, val label: String) {
    DUE_DATE("due", "Échéance"),
    SUBJECT("subject", "Matière"),
    TITLE("title", "Titre"),
    RECENT("recent", "Ajout récent");

    companion object { fun fromKey(key: String?): HomeworkSort = entries.firstOrNull { it.key == key } ?: DUE_DATE }
}

/** Card size for the homework blocks, independent from the global appearance density. */
enum class HomeworkCardSize(val key: String, val label: String, val paddingDp: Int, val descriptionLines: Int) {
    COMPACT("compact", "Compactes", 14, 0),
    LARGE("large", "Grandes", 18, 2),
    EXTRA("extra", "Très grandes", 22, 4);

    companion object { fun fromKey(key: String?): HomeworkCardSize = entries.firstOrNull { it.key == key } ?: LARGE }
}

data class PlannerSettings(
    val defaultTimetableView: TimetableView = TimetableView.WEEK,
    val weekStart: WeekStart = WeekStart.MONDAY,
    val showWeekend: Boolean = false,
    val dayStartHour: Int = 8,
    val dayEndHour: Int = 18,
    /** Widens the visible window when a real course falls outside [dayStartHour]..[dayEndHour]. */
    val autoFitHours: Boolean = true,
    val slotDensity: SlotDensity = SlotDensity.COMFORTABLE,
    val showCancelledCourses: Boolean = true,
    val colorBySubject: Boolean = true,
    val showCurrentTimeLine: Boolean = true,
    val homeworkGrouping: HomeworkGrouping = HomeworkGrouping.DATE,
    val homeworkSort: HomeworkSort = HomeworkSort.DUE_DATE,
    val homeworkCardSize: HomeworkCardSize = HomeworkCardSize.LARGE,
    val showHomeworkOnTimetable: Boolean = true,
    val rememberHomeworkFilters: Boolean = false,
) {
    /**
     * Keeps a stored or hand-edited value usable: hours stay inside the day and the window keeps
     * at least one hour so the grid can never collapse to a zero-height row.
     */
    fun sanitized(): PlannerSettings {
        val start = dayStartHour.coerceIn(0, 23)
        val end = dayEndHour.coerceIn(start + 1, 24)
        return copy(dayStartHour = start, dayEndHour = end)
    }

    val visibleHours: Int get() = (dayEndHour - dayStartHour).coerceAtLeast(1)

    companion object {
        fun fromKeys(
            defaultTimetableView: String?, weekStart: String?, showWeekend: Boolean,
            dayStartHour: Int?, dayEndHour: Int?, autoFitHours: Boolean, slotDensity: String?,
            showCancelledCourses: Boolean, colorBySubject: Boolean, showCurrentTimeLine: Boolean,
            homeworkGrouping: String?, homeworkSort: String?, homeworkCardSize: String?,
            showHomeworkOnTimetable: Boolean, rememberHomeworkFilters: Boolean,
        ): PlannerSettings = PlannerSettings(
            defaultTimetableView = TimetableView.fromKey(defaultTimetableView),
            weekStart = WeekStart.fromKey(weekStart),
            showWeekend = showWeekend,
            dayStartHour = dayStartHour ?: 8,
            dayEndHour = dayEndHour ?: 18,
            autoFitHours = autoFitHours,
            slotDensity = SlotDensity.fromKey(slotDensity),
            showCancelledCourses = showCancelledCourses,
            colorBySubject = colorBySubject,
            showCurrentTimeLine = showCurrentTimeLine,
            homeworkGrouping = HomeworkGrouping.fromKey(homeworkGrouping),
            homeworkSort = HomeworkSort.fromKey(homeworkSort),
            homeworkCardSize = HomeworkCardSize.fromKey(homeworkCardSize),
            showHomeworkOnTimetable = showHomeworkOnTimetable,
            rememberHomeworkFilters = rememberHomeworkFilters,
        ).sanitized()
    }
}
