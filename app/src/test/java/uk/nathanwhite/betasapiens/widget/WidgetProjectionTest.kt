package uk.nathanwhite.betasapiens.widget

import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.nathanwhite.betasapiens.data.local.HomeworkEntity
import uk.nathanwhite.betasapiens.domain.Course
import uk.nathanwhite.betasapiens.domain.Grade
import uk.nathanwhite.betasapiens.domain.SubjectGrades

private val paris = ZoneId.of("Europe/Paris")
private fun at(day: Int, hour: Int, minute: Int = 0): Long =
    ZonedDateTime.of(2026, 3, day, hour, minute, 0, 0, paris).toInstant().toEpochMilli()

private fun homework(id: String, dueAt: Long, status: String = "TODO", archived: Boolean = false) = HomeworkEntity(
    id = id, title = "Devoir $id", subjectId = "MATHS", dueAt = dueAt, status = status,
    fingerprint = "f", addedAt = 0L, updatedAt = 0L, archived = archived,
)

class WidgetProjectionTest {
    private val now = at(2, 10) // Monday 2026-03-02 10:00 Paris

    @Test
    fun `empty data produces an honest empty snapshot`() {
        val snapshot = WidgetProjection.build(emptyList(), emptyList(), emptyList(), lastSyncAt = null, paletteKey = "indigo", now = now, zone = paris)
        assertNull(snapshot.nextCourse)
        assertNull(snapshot.nextHomework)
        assertNull(snapshot.averageText)
        assertNull(snapshot.lastGradeText)
        assertEquals(0, snapshot.todayCourseCount)
        assertEquals(0, snapshot.activeHomeworkCount)
        assertNull(snapshot.lastSyncAt)
    }

    @Test
    fun `next course skips cancelled and finished courses`() {
        val courses = listOf(
            Course("past", "Histoire", at(2, 8), at(2, 9), "A1", null, cancelled = false),
            Course("cancelled", "Maths", at(2, 11), at(2, 12), "B2", null, cancelled = true),
            Course("next", "Physique", at(2, 14), at(2, 15), "C3", null, cancelled = false),
            Course("later", "Anglais", at(3, 9), at(3, 10), null, null, cancelled = false),
        )
        val snapshot = WidgetProjection.build(courses, emptyList(), emptyList(), null, "indigo", now, paris)
        assertEquals("next", snapshot.nextCourse?.id)
        assertEquals("Physique", snapshot.nextCourse?.subject)
        assertEquals(2, snapshot.todayCourseCount) // past + next (cancelled excluded)
        assertEquals(1, snapshot.todayRemainingCourseCount)
    }

    @Test
    fun `next homework ignores done ignored and archived items`() {
        val items = listOf(
            homework("done", at(2, 18), status = "DONE"),
            homework("ignored", at(2, 18), status = "IGNORED"),
            homework("archived", at(2, 18), archived = true),
            homework("today", at(2, 17)),
            homework("tomorrow", at(3, 8)),
        )
        val snapshot = WidgetProjection.build(emptyList(), items, emptyList(), null, "indigo", now, paris)
        assertEquals("today", snapshot.nextHomework?.id)
        assertEquals(2, snapshot.activeHomeworkCount)
        assertEquals(1, snapshot.dueTodayCount)
        assertEquals(1, snapshot.dueTomorrowCount)
    }

    @Test
    fun `grades summary uses french formatting`() {
        val subjects = listOf(
            SubjectGrades("MATHS", "Maths", 1.0, listOf(
                Grade("g1", "MATHS", 15.0, 20.0, 1.0, "T2", at(1, 9)),
                Grade("g2", "MATHS", 12.5, 20.0, 1.0, "T2", at(2, 9)),
            )),
        )
        val snapshot = WidgetProjection.build(emptyList(), emptyList(), subjects, lastSyncAt = now, paletteKey = "ocean", now = now, zone = paris)
        assertEquals("13,75", snapshot.averageText)
        assertEquals("12,5 / 20", snapshot.lastGradeText)
        assertEquals("MATHS", snapshot.lastGradeSubject)
        assertEquals(2, snapshot.gradeCount)
        assertEquals(1, snapshot.subjectCount)
        assertEquals(now, snapshot.lastSyncAt)
    }

    @Test
    fun `snapshot json round trips and rejects garbage`() {
        val original = WidgetProjection.build(
            listOf(Course("c", "Maths", at(2, 14), at(2, 15), "B2", "M. X", false)),
            listOf(homework("h", at(3, 8))),
            emptyList(), lastSyncAt = now, paletteKey = "coral", now = now, zone = paris,
        )
        val decoded = WidgetSnapshotCodec.decode(WidgetSnapshotCodec.encode(original))
        assertEquals(original, decoded)
        assertNull(WidgetSnapshotCodec.decode("not json"))
        assertNull(WidgetSnapshotCodec.decode(""))
        assertNull(WidgetSnapshotCodec.decode(null))
    }

    /** Only the one homework the widget shows may leave the encrypted database in plaintext. */
    @Test
    fun `stored json keeps at most the next homework title`() {
        val items = listOf(homework("today", at(2, 17)), homework("tomorrow", at(3, 8)), homework("later", at(9, 8)))
        val json = WidgetSnapshotCodec.encode(WidgetProjection.build(emptyList(), items, emptyList(), now, "indigo", now, paris))
        assertTrue(json.contains("Devoir today"))
        assertFalse(json.contains("Devoir tomorrow"))
        assertFalse(json.contains("Devoir later"))
    }

    /** Exact shape written by 0.3.4, before any upgrade. */
    private val legacySnapshot = """
        {"generatedAt":${at(2, 10)},"lastSyncAt":${at(2, 10)},"paletteKey":"ocean",
         "nextCourse":{"id":"c-today","subject":"Physique","startAt":${at(2, 14)},"endAt":${at(2, 15)},"room":"C3","cancelled":false},
         "nextHomework":{"id":"today","title":"Devoir today","subject":"MATHS","dueAt":${at(2, 17)}},
         "todayCourseCount":3,"todayRemainingCourseCount":2,"dueTodayCount":1,"dueTomorrowCount":1,"activeHomeworkCount":2,
         "averageText":"13,75","lastGradeText":"12,5 / 20","lastGradeSubject":"MATHS","gradeCount":2,"subjectCount":1}
    """.trimIndent()

    /**
     * Regression: the snapshot is only rebuilt on sync, so after Paris midnight the widgets kept
     * showing yesterday's homework, homework counts and course counts as today's.
     */
    @Test
    fun `upgraded legacy snapshot is recomputed from the database at paris midnight`() {
        val stored = WidgetSnapshotCodec.decode(legacySnapshot)!!
        val courses = listOf(
            Course("c-today", "Physique", at(2, 14), at(2, 15), "C3", null, cancelled = false),
            Course("c-tomorrow", "Anglais", at(3, 9), at(3, 10), null, null, cancelled = false),
        )
        val items = listOf(
            homework("yesterday", at(1, 17)),
            homework("today", at(2, 17)),
            homework("tomorrow", at(3, 8)),
            homework("after", at(4, 8)),
        )
        val midnight = WidgetProjection.refresh(stored, courses, items, at(3, 0, 0), paris)
        assertEquals("tomorrow", midnight.nextHomework?.id)
        assertEquals(1, midnight.dueTodayCount)
        assertEquals(1, midnight.dueTomorrowCount)
        assertEquals(2, midnight.activeHomeworkCount)
        assertEquals("c-tomorrow", midnight.nextCourse?.id)
        assertEquals(1, midnight.todayCourseCount)
        assertEquals(1, midnight.todayRemainingCourseCount)
        // Grades and palette come from the stored snapshot, not the render.
        assertEquals("13,75", midnight.averageText)
        assertEquals("12,5 / 20", midnight.lastGradeText)
        assertEquals("ocean", midnight.paletteKey)
        assertEquals(stored.lastSyncAt, midnight.lastSyncAt)
    }

    @Test
    fun `homework completed after the sync leaves the widget on the next render`() {
        val items = listOf(homework("today", at(2, 17)), homework("tomorrow", at(3, 8)))
        val stored = WidgetProjection.build(emptyList(), items, emptyList(), now, "indigo", now, paris)
        val refreshed = WidgetProjection.refresh(stored, emptyList(), listOf(items[0].copy(status = "DONE"), items[1]), at(2, 11), paris)
        assertEquals("tomorrow", refreshed.nextHomework?.id)
        assertEquals(0, refreshed.dueTodayCount)
        assertEquals(1, refreshed.activeHomeworkCount)
    }

    @Test
    fun `unreadable database same day only expires finished course and past homework`() {
        val stored = WidgetSnapshotCodec.decode(legacySnapshot)!!
        val afternoon = WidgetProjection.refresh(stored, null, null, at(2, 15, 30), paris)
        assertNull(afternoon.nextCourse)
        assertEquals("today", afternoon.nextHomework?.id)
        assertEquals(2, afternoon.activeHomeworkCount)
    }

    @Test
    fun `unreadable database on a later day never shows yesterday figures as today`() {
        val stored = WidgetSnapshotCodec.decode(legacySnapshot)!!
        val nextDay = WidgetProjection.refresh(stored, null, null, at(3, 0, 0), paris)
        assertNull(nextDay.nextHomework)
        assertNull(nextDay.nextCourse)
        assertEquals(0, nextDay.todayCourseCount)
        assertEquals(0, nextDay.todayRemainingCourseCount)
        assertEquals(0, nextDay.dueTodayCount)
        assertEquals(0, nextDay.dueTomorrowCount)
        assertEquals(0, nextDay.activeHomeworkCount)
        assertEquals("13,75", nextDay.averageText)
    }

    @Test
    fun `palette key falls back to indigo when unknown`() {
        val snapshot = WidgetProjection.build(emptyList(), emptyList(), emptyList(), null, "weird", now, paris)
        assertEquals("indigo", snapshot.paletteKey)
        assertTrue(WidgetSnapshotCodec.encode(snapshot).isNotBlank())
    }
}
