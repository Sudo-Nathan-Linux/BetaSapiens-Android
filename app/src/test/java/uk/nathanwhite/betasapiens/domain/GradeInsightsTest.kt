package uk.nathanwhite.betasapiens.domain

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class GradeInsightsTest {
    private fun grade(id: String, score: Double, time: Long, title: String, coefficient: Double = 1.0) =
        Grade(id, "maths", score, 20.0, coefficient, "T1", time, title)

    @Test fun detectsWeakSubjectTrendAndKeywords() {
        val subject = SubjectGrades("maths", "Mathématiques", 1.0, listOf(
            grade("1", 15.0, 1, "Fonctions dérivées"),
            grade("2", 9.0, 2, "Fonctions dérivées", 2.0),
        ))
        val result = GradeInsights.analyze(listOf(subject))
        assertEquals("maths", result.weakest.first().subjectId)
        assertTrue(result.subjects.first().trend < 0)
        assertTrue("fonctions" in result.subjects.first().weakKeywords)
        assertTrue(GradeInsights.compactPrompt(listOf(subject)).contains("Mathématiques"))
    }

    @Test fun emptyInputIsHonest() {
        val result = GradeInsights.analyze(emptyList())
        assertTrue(result.subjects.isEmpty())
        assertTrue(result.summary.isEmpty())
    }
}
