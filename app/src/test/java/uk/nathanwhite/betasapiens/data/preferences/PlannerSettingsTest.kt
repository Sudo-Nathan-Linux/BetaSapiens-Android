package uk.nathanwhite.betasapiens.data.preferences

import java.time.DayOfWeek
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlannerSettingsTest {
    @Test fun defaultsAreAUsableSchoolDay() {
        val defaults = PlannerSettings()
        assertEquals(TimetableView.WEEK, defaults.defaultTimetableView)
        assertEquals(DayOfWeek.MONDAY, defaults.weekStart.dayOfWeek)
        assertEquals(8, defaults.dayStartHour)
        assertEquals(18, defaults.dayEndHour)
        assertEquals(10, defaults.visibleHours)
        assertTrue(defaults.autoFitHours)
    }

    @Test fun sanitizedKeepsAtLeastOneVisibleHour() {
        assertEquals(1, PlannerSettings(dayStartHour = 10, dayEndHour = 10).sanitized().visibleHours)
        assertEquals(1, PlannerSettings(dayStartHour = 18, dayEndHour = 6).sanitized().visibleHours)
        val clamped = PlannerSettings(dayStartHour = -4, dayEndHour = 99).sanitized()
        assertEquals(0, clamped.dayStartHour)
        assertEquals(24, clamped.dayEndHour)
    }

    @Test fun unknownStoredKeysFallBackToDefaults() {
        val restored = PlannerSettings.fromKeys(
            defaultTimetableView = "hologram", weekStart = "moonday", showWeekend = true,
            dayStartHour = 30, dayEndHour = 2, autoFitHours = false, slotDensity = "gigantic",
            showCancelledCourses = false, colorBySubject = false, showCurrentTimeLine = false,
            homeworkGrouping = "vibes", homeworkSort = "random", homeworkCardSize = "huge",
            showHomeworkOnTimetable = false, rememberHomeworkFilters = true,
        )
        assertEquals(TimetableView.WEEK, restored.defaultTimetableView)
        assertEquals(WeekStart.MONDAY, restored.weekStart)
        assertEquals(SlotDensity.COMFORTABLE, restored.slotDensity)
        assertEquals(HomeworkGrouping.DATE, restored.homeworkGrouping)
        assertEquals(HomeworkSort.DUE_DATE, restored.homeworkSort)
        assertEquals(HomeworkCardSize.LARGE, restored.homeworkCardSize)
        assertTrue(restored.visibleHours >= 1)
        // Valid booleans are preserved even when the enum keys were nonsense.
        assertTrue(restored.showWeekend)
        assertTrue(restored.rememberHomeworkFilters)
    }

    @Test fun densityDrivesReadableHourHeights() {
        assertTrue(SlotDensity.COMPACT.hourHeightDp < SlotDensity.COMFORTABLE.hourHeightDp)
        assertTrue(SlotDensity.COMFORTABLE.hourHeightDp < SlotDensity.SPACIOUS.hourHeightDp)
        assertTrue(SlotDensity.COMPACT.hourHeightDp >= 48)
    }

    @Test fun cardSizesGrowWithTheirDescriptionBudget() {
        assertTrue(HomeworkCardSize.COMPACT.paddingDp < HomeworkCardSize.LARGE.paddingDp)
        assertTrue(HomeworkCardSize.LARGE.paddingDp < HomeworkCardSize.EXTRA.paddingDp)
        assertTrue(HomeworkCardSize.EXTRA.descriptionLines > HomeworkCardSize.LARGE.descriptionLines)
    }
}
