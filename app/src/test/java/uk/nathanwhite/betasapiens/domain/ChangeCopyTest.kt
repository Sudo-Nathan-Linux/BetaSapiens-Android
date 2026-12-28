package uk.nathanwhite.betasapiens.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChangeCopyTest {
    @Test
    fun `every change type has a distinct French label`() {
        val labels = ChangeType.entries.map(ChangeCopy::label)
        assertEquals(ChangeType.entries.size, labels.toSet().size)
        assertTrue(labels.all { it.isNotBlank() })
    }

    /** Regression: the change feed used to render the raw enum constant, e.g. "Grade added". */
    @Test
    fun `labels never leak the internal enum wording`() {
        ChangeType.entries.forEach { type ->
            val label = ChangeCopy.label(type)
            assertFalse(label, label.contains("_"))
            assertFalse(label, label.equals(type.name, ignoreCase = true))
        }
        assertEquals("Nouvelle note", ChangeCopy.label(ChangeType.GRADE_ADDED))
        assertEquals("Changement de salle", ChangeCopy.label(ChangeType.ROOM_CHANGED))
    }

    @Test
    fun `stored rows resolve by name and unknown constants stay readable`() {
        assertEquals("Cours annulé", ChangeCopy.label("COURSE_CANCELLED"))
        assertEquals("Changement détecté", ChangeCopy.label("SOMETHING_NEW"))
        assertEquals("Changement détecté", ChangeCopy.label(""))
    }

    private val paris = java.time.ZoneId.of("Europe/Paris")
    private fun at(day: Int, hour: Int) =
        java.time.LocalDate.of(2026, 12, day).atTime(hour, 0).atZone(paris).toInstant().toEpochMilli().toString()

    /** Regression: the feed printed content hashes and epoch milliseconds as they are stored. */
    @Test
    fun `stored values are shown as dates and marks, never as internal data`() {
        assertEquals(null, ChangeCopy.detail("HOMEWORK_ADDED", "", "9f86d081884c7d65", paris))
        assertEquals("lundi 7 décembre → mardi 8 décembre", ChangeCopy.detail("HOMEWORK_DUE_CHANGED", at(7, 8), at(8, 8), paris))
        assertEquals("15 / 20", ChangeCopy.detail("GRADE_ADDED", "", "15.0/20.0", paris))
        assertEquals("7,5 / 10 → 8 / 10", ChangeCopy.detail("GRADE_MODIFIED", "7.5/10.0", "8.0/10.0", paris))
        assertEquals("non précisé → B12", ChangeCopy.detail("ROOM_CHANGED", "", "B12", paris))
        assertEquals("2 pièces jointes", ChangeCopy.detail("HOMEWORK_ATTACHMENT_ADDED", "1", "2", paris))
        val moved = ChangeCopy.detail("TIME_CHANGED", "${at(7, 8)}-${at(7, 9)}", "${at(7, 10)}-${at(7, 11)}", paris)!!
        assertTrue(moved, moved.contains("08:00–09:00 → ") && moved.endsWith("10:00–11:00"))
        assertEquals(null, ChangeCopy.detail("SOMETHING_NEW", "a", "b", paris))
        assertEquals("a corrupt row stays silent", null, ChangeCopy.detail("TIME_CHANGED", "oops", "", paris))
    }

    @Test
    fun `a change is named after its row, even when the id contains colons`() {
        val names = mapOf("homework:42" to "Maths · Exercices", "course:a:b" to "Histoire")
        assertEquals("Maths · Exercices", ChangeCopy.subject("homework:42:due:1765090800000", names))
        assertEquals("Histoire", ChangeCopy.subject("course:a:b:room:C12", names))
        assertEquals(null, ChangeCopy.subject("grade:7:removed", names))
        assertEquals(null, ChangeCopy.subject("nonsense", names))
    }
}
