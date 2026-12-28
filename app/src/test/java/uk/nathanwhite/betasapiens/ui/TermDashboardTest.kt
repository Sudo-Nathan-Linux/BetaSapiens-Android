package uk.nathanwhite.betasapiens.ui

import org.junit.Assert.*
import org.junit.Test
import uk.nathanwhite.betasapiens.domain.Course
import uk.nathanwhite.betasapiens.domain.Grade
import uk.nathanwhite.betasapiens.domain.SubjectGrades

class TermDashboardTest {
    private fun grade(id: String, term: String, mark: Double, weight: Double?, at: Long, excluded: Boolean = false) =
        Grade(id, "m", mark, 20.0, 2.0, term, at, excluded = excluded, subjectWeight = weight)

    @Test fun changingTermUsesThatTermsCoefficientAndShowsEveryEntryWithoutCountingExcludedOnes() {
        val first = grade("one", "Trimestre 1", 16.0, 4.0, 10)
        val excluded = grade("excluded", "Trimestre 1", 1.0, 4.0, 20, true)
        val second = grade("two", "Trimestre 2", 12.0, 0.0, 30)
        val maths = SubjectGrades("m", "Maths", 99.0, listOf(first, excluded, second))
        val rows = gradeFeed(listOf(maths), emptyMap(), 30)
        val t1 = termSections(rows, "Trimestre 1").single()
        assertEquals(4.0, t1.weight!!, 0.0)
        assertEquals(16.0, t1.average!!, 0.0)
        assertEquals(listOf("excluded", "one"), t1.rows.map { it.grade.id })
        val t2 = termSections(rows, "Trimestre 2").single()
        assertEquals(0.0, t2.weight!!, 0.0)
        assertEquals(12.0, t2.average!!, 0.0)
        assertEquals(listOf("two"), t2.rows.map { it.grade.id })
    }

    @Test fun regularTermContainsOnlyNamedSubjectsAndAnExcludedOnlySubjectHasNoAverage() {
        val grade = grade("one", "", 1.0, null, 2, true)
        val rows = gradeFeed(listOf(SubjectGrades("m", "Maths", 1.0, listOf(grade))), emptyMap(), 3)
        assertTrue(termSections(rows, "Trimestre 1").isEmpty())
        assertNull(termSections(rows, "").single().average)
        assertNull(termSections(rows, "").single().weight)
    }

    @Test fun courseSearchFindsSubjectTeacherAndRoomAcrossDates() {
        val rows = listOf(Course("a", "Histoire", 20, 40, "B12", "Mme Durand", false), Course("b", "Mathématiques", 10, 15, "A15", "Mme Dubois", false))
        assertEquals(listOf("b"), searchCourses(rows, "mathematiques dubois").map { it.id })
        assertEquals(listOf("a"), searchCourses(rows, "b12").map { it.id })
        assertEquals(listOf("b", "a"), searchCourses(rows, "mme").map { it.id })
        assertTrue(searchCourses(rows, "anglais").isEmpty())
    }
}
