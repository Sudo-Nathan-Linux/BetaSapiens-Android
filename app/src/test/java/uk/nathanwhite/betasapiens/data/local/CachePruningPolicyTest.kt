package uk.nathanwhite.betasapiens.data.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId
import uk.nathanwhite.betasapiens.domain.ChangeDetector
import uk.nathanwhite.betasapiens.domain.Course
import uk.nathanwhite.betasapiens.domain.Grade

class CachePruningPolicyTest {
    @Test fun `remove only untracked obsolete homework on dates with confirmed detail feeds`() {
        val due = LocalDate.parse("2026-09-25").atStartOfDay(ZoneId.of("Europe/Paris")).toInstant().toEpochMilli()
        fun row(id: String, day: Long = due, notes: String = "") = HomeworkEntity(
            id = id, title = id, subjectId = "MATHS", dueAt = day, fingerprint = id,
            addedAt = 1, updatedAt = 1, personalNotes = notes,
        )
        val cached = listOf(row("lesson"), row("real"), row("annotated", notes = "important"), row("other-day", day = due + 86_400_000))
        val response = JSONObject("""{"details":[{"forDate":"2026-09-25","code":200},{"forDate":"2026-09-26","code":502}]}""")
        assertEquals(listOf("lesson"), CachePruningPolicy.staleHomeworkIds(response, setOf("real"), cached))
        assertTrue(CachePruningPolicy.staleHomeworkIds(JSONObject("{}"), emptySet(), cached).isEmpty())
    }
    @Test
    fun `a populated feed prunes the rows it no longer lists`() {
        assertEquals(CachePruningPolicy.Decision.PRUNE_MISSING, CachePruningPolicy.decide(freshCount = 3, cachedCount = 5))
        assertFalse(CachePruningPolicy.keepsStaleSnapshot(freshCount = 3, cachedCount = 5))
    }

    @Test
    fun `an empty feed over a populated cache keeps the snapshot`() {
        assertEquals(CachePruningPolicy.Decision.KEEP_STALE_SNAPSHOT, CachePruningPolicy.decide(freshCount = 0, cachedCount = 12))
        assertTrue(CachePruningPolicy.keepsStaleSnapshot(freshCount = 0, cachedCount = 12))
    }

    @Test
    fun `an empty feed over an empty cache is a no-op, not a retention`() {
        assertEquals(CachePruningPolicy.Decision.NOTHING_TO_PRUNE, CachePruningPolicy.decide(freshCount = 0, cachedCount = 0))
        assertFalse(CachePruningPolicy.keepsStaleSnapshot(freshCount = 0, cachedCount = 0))
    }

    @Test
    fun `retention is announced, never silent`() {
        assertNull(CachePruningPolicy.retentionNotice(emptyList()))
        val notice = CachePruningPolicy.retentionNotice(listOf("notes", "emploi du temps"))!!
        assertTrue(notice.contains("notes"))
        assertTrue(notice.contains("emploi du temps"))
        assertTrue(notice.contains("conservé"))
    }

    /**
     * Regression: before the policy existed, an empty upstream payload both wiped the cache and
     * announced every cached row as removed, flooding the change feed and the notifications.
     */
    @Test
    fun `keeping a snapshot also suppresses the removal change flood`() {
        val cached = List(9) { Grade("g$it", "MATHS", 12.0, 20.0, 1.0, "T1", it.toLong(), "Devoir", false) }
        val removals = ChangeDetector.grades(cached, emptyList(), detectedAt = 1_000L)
        assertEquals(9, removals.size)
        assertTrue(CachePruningPolicy.keepsStaleSnapshot(freshCount = 0, cachedCount = cached.size))

        val cachedCourses = List(4) { Course("c$it", "PHYSIQUE", it.toLong(), it + 1L, "B12", "Mme X", false) }
        assertEquals(4, ChangeDetector.timetable(cachedCourses, emptyList(), detectedAt = 1_000L).size)
        assertTrue(CachePruningPolicy.keepsStaleSnapshot(freshCount = 0, cachedCount = cachedCourses.size))
    }
}
