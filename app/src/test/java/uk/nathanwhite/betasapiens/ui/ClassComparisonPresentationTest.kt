package uk.nathanwhite.betasapiens.ui

import org.junit.Assert.*
import org.junit.Test
import uk.nathanwhite.betasapiens.domain.ClassComparison
import uk.nathanwhite.betasapiens.domain.ClassComparisonScope.*
import uk.nathanwhite.betasapiens.domain.Grade

class ClassComparisonPresentationTest {
    private val assessment = ClassComparison(EVALUATION, "T1", "Maths", "g1", mean = 12.5, min = 0.0, max = 19.0)

    @Test fun comparisonUsesDisplayedPrecisionAndFrenchSigns() {
        assertEquals("+3,5 pts", classDifference(16.0, assessment.mean)?.compact)
        assertEquals("−1 pt", classDifference(11.5, assessment.mean)?.compact)
        assertEquals("À la moyenne", classDifference(12.5001, assessment.mean)?.compact)
        assertEquals(ComparisonDirection.ABOVE, classDifference(16.0, assessment.mean)?.direction)
        assertEquals(ComparisonDirection.BELOW, classDifference(11.5, assessment.mean)?.direction)
        assertEquals(ComparisonDirection.EQUAL, classDifference(12.5, assessment.mean)?.direction)
        assertNull(classDifference(14.0, null))
        assertNull(classDifference(Double.NaN, 14.0))
    }

    @Test fun lookupsKeepPeriodSubjectGroupAndAssessmentIndependent() {
        val firstReport = ClassComparison(PERIOD, "T1", mean = 13.0, min = 5.0, max = 16.0)
        val otherReport = firstReport.copy(period = "T2", mean = 11.0)
        val subject = firstReport.copy(scope = SUBJECT, subject = "Maths", group = true)
        val index = ClassComparisonIndex(listOf(firstReport, otherReport, assessment, subject))
        assertEquals(firstReport, index.period("T1"))
        assertEquals(otherReport, index.period("T2"))
        assertNull(index.period("T3"))
        assertEquals(subject, index.subject("T1", "Maths"))
        assertNull(index.subject("T2", "Maths"))
        assertEquals(assessment, index.evaluation(Grade("g1", "Maths", 8.0, 10.0, 1.0, "T1", 0)))
        assertNull(index.evaluation(Grade("g1", "Maths", 8.0, 10.0, 1.0, "T2", 0)))
        assertTrue(index.hasData("T2"))
        assertEquals("Groupe", cohortLabel(subject))
    }
}
