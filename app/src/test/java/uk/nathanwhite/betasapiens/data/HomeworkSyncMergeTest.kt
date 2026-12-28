package uk.nathanwhite.betasapiens.data

import java.time.LocalDate
import java.time.ZoneId
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import uk.nathanwhite.betasapiens.data.local.HomeworkEntity
import uk.nathanwhite.betasapiens.data.remote.RemoteHomework

class HomeworkSyncMergeTest {
    private val due = LocalDate.parse("2026-09-25").atStartOfDay(ZoneId.of("Europe/Paris")).toInstant().toEpochMilli()
    private val payload = JSONObject("""{"details":[{"forDate":"2026-09-25","code":200}]}""")
    private fun row(id: String) = HomeworkEntity(id = id, title = id, subjectId = "MATHS", dueAt = due, fingerprint = id, addedAt = 1, updatedAt = 1)
    private fun remote(id: String) = RemoteHomework(id, "$id v2", "consigne", "MATHS", due, 1, "$id-v2")

    /**
     * Regression: sync merged remote rows over a snapshot read before the network call, so a status
     * or note saved meanwhile was overwritten, and an annotated row could still be pruned.
     */
    @Test
    fun `merge and prune use the latest local tracking fields`() {
        val beforeFetch = listOf(row("kept"), row("lesson"))
        val latest = listOf(
            row("kept").copy(status = "DONE", progress = 100, spentMinutes = 25, personalNotes = "rendu", estimatedMinutes = 30, addedAt = 7),
            row("lesson").copy(personalNotes = "à revoir"),
        )
        assertEquals(listOf("lesson"), HomeworkSyncMerge.plan(payload, listOf(remote("kept")), beforeFetch, now = 50).obsoleteIds)

        val plan = HomeworkSyncMerge.plan(payload, listOf(remote("kept"), remote("new")), latest, now = 50)
        assertEquals(emptyList<String>(), plan.obsoleteIds)
        val kept = plan.rows.single { it.id == "kept" }
        assertEquals("DONE", kept.status)
        assertEquals(100, kept.progress)
        assertEquals(25, kept.spentMinutes)
        assertEquals(30, kept.estimatedMinutes)
        assertEquals("rendu", kept.personalNotes)
        assertEquals(7L, kept.addedAt)
        assertEquals("kept v2", kept.title)
        assertEquals("kept-v2", kept.fingerprint)
        val fresh = plan.rows.single { it.id == "new" }
        assertEquals("TODO", fresh.status)
        assertEquals(50L, fresh.addedAt)
    }
}
