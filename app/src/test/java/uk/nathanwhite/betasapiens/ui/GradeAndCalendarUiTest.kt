package uk.nathanwhite.betasapiens.ui

import org.junit.Assert.*
import org.junit.Test
import uk.nathanwhite.betasapiens.domain.Grade
import uk.nathanwhite.betasapiens.domain.SubjectGrades

class GradeAndCalendarUiTest {
    private val grade = Grade("1", "Maths", 7.5, 10.0, 0.5, "T1", 1, subjectWeight = 3.0)

    @Test fun evaluationRowUsesSharedTwentyScaleAndKeepsParentheses() {
        assertEquals("15", gradeEvaluationMark(grade))
        assertEquals("(15)", gradeEvaluationMark(grade.copy(excluded = true)))
        assertEquals("(0,5)", gradeEvaluationCoefficient(grade))
    }

    @Test fun swipingDoesNotChangeTabAndMovesExactlyOneWeek() {
        assertEquals(7, calendarPageDelta(-200f, 64f, true))
        assertEquals(-7, calendarPageDelta(160f, 64f, true))
        assertEquals(1, calendarPageDelta(-200f, 64f, false))
        assertEquals(0, calendarPageDelta(30f, 64f, true))
    }

    @Test fun providerAverageIsPreferredWithoutMixingTerms() {
        val current = grade.copy(reportedSubjectAverage = 13.42, reportedGeneralAverage = 12.6)
        val second = grade.copy(id = "2", period = "T2", reportedSubjectAverage = 17.0, reportedGeneralAverage = 17.0)
        val subjects = listOf(SubjectGrades("Maths", "Maths", 3.0, listOf(second, current)))
        val rows = gradeFeed(subjects, emptyMap(), 2000)
        assertEquals(13.42, termSections(rows, "T1").single().average!!, 0.0)
        assertEquals(12.6, periodOverallAverage(subjectsForPeriod(subjects, "T1"))!!, 0.0)
        assertEquals(17.0, termSections(rows, "T2").single().average!!, 0.0)
    }
}
