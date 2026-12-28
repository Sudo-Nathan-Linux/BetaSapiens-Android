package uk.nathanwhite.betasapiens.ui

import org.junit.Assert.*
import org.junit.Test
import uk.nathanwhite.betasapiens.domain.Grade
import uk.nathanwhite.betasapiens.domain.SubjectGrades

class SchoolPresentationTest {
    @Test fun identicalHomeworkIsShownOnceEvenWithWhitespaceOrCaseDifferences() {
        assertEquals("Lire le chapitre" to null, homeworkDisplayText("Lire le chapitre", " LIRE  le chapitre "))
    }

    @Test fun aLongInstructionIsNotRepeatedOrTruncatedWhenItGeneratedTheTitle() {
        val description = "Commencer par lire la consigne. ".repeat(12).trim()
        assertEquals(description to null, homeworkDisplayText(description.take(240), description))
        assertEquals("Chapitre 4" to description, homeworkDisplayText("Chapitre 4", description))
    }

    @Test fun aNewlyPublishedOldAssessmentComesFirstExactlyOnce() {
        val day = 86_400_000L
        val now = 40 * day
        val recent = Grade("new", "Maths", 8.5, 10.0, 2.0, "T1", 10 * day, excluded = true)
        val past = recent.copy(id = "past", timestamp = 30 * day, publishedAt = 30 * day)
        val laterPeriod = past.copy(id = "t2", timestamp = 35 * day, publishedAt = 35 * day, period = "T2", subjectWeight = 4.0)
        val subjects = listOf(SubjectGrades("Maths", "Maths", 2.0, listOf(laterPeriod, past, recent)))
        val ordered = gradeFeed(subjects, mapOf("new" to now), now)
        assertEquals(listOf("new", "t2", "past"), ordered.map { it.grade.id })
        assertEquals(listOf(true, true, false), ordered.map { it.recent })
        assertEquals("(8,5 / 10)", gradeScoreText(recent))
        assertEquals(listOf("new", "past"), gradeFeed(subjects, mapOf("new" to now), now, "T1").map { it.grade.id })
        assertEquals(4.0, subjectsForPeriod(subjects, "T2").single().weight, 0.0)
    }
}
