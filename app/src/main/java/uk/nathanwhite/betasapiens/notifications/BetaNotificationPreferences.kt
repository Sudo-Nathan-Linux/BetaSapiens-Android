package uk.nathanwhite.betasapiens.notifications

/** Pure, validated notification preferences shared by the policy engine, planners and the UI. */
data class BetaNotificationPreferences(
    val categories: Set<String> = DEFAULT_CATEGORIES,
    val gradeModifications: Boolean = true,
    val homeworkModifications: Boolean = true,
    val remindersEnabled: Boolean = true,
    val reminderHours: Set<Int> = setOf(24),
    val quietEnabled: Boolean = true,
    val quietStartHour: Int = 22,
    val quietEndHour: Int = 7,
    val morningSummary: Boolean = true,
    val morningSummaryHour: Int = 7,
    val eveningSummary: Boolean = false,
    val eveningSummaryHour: Int = 19,
    val sound: Boolean = true,
    val vibration: Boolean = true,
    val importantOnly: Boolean = false,
) {
    fun sanitized(): BetaNotificationPreferences = copy(
        categories = categories.filter { it in DEFAULT_CATEGORIES }.toSet(),
        reminderHours = reminderHours.filter { it in ALLOWED_REMINDER_HOURS }.toSet(),
        quietStartHour = quietStartHour.coerceIn(0, 23),
        quietEndHour = quietEndHour.coerceIn(0, 23),
        morningSummaryHour = morningSummaryHour.coerceIn(0, 23),
        eveningSummaryHour = eveningSummaryHour.coerceIn(0, 23),
    )

    companion object {
        val DEFAULT_CATEGORIES = setOf("grades", "homework", "timetable", "system", "summary")
        val ALLOWED_REMINDER_HOURS = setOf(3, 12, 24)
    }
}
