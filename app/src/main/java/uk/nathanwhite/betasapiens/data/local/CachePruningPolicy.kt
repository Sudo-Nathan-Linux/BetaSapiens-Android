package uk.nathanwhite.betasapiens.data.local

import java.time.LocalDate
import java.time.ZoneId
import org.json.JSONObject

/**
 * Decides what a sync is allowed to delete from the local ÉcoleDirecte cache.
 *
 * A sync that returns rows can safely drop the rows it no longer lists — that is a real removal
 * upstream. A sync that returns *nothing at all* while the cache holds data is indistinguishable
 * from a partial outage, so the previous snapshot is kept: the app would otherwise silently empty
 * a student's grades or timetable on a transient upstream hiccup, and there is no second copy.
 */
object CachePruningPolicy {
    /** Only completed daily homework details can invalidate an untouched local row.
     * Never remove work the student has annotated, tracked, archived or completed. */
    fun staleHomeworkIds(payload: JSONObject, freshIds: Set<String>, cached: List<HomeworkEntity>): List<String> {
        val details = payload.optJSONArray("details") ?: return emptyList()
        val coveredDates = buildSet {
            for (index in 0 until details.length()) {
                val detail = details.optJSONObject(index) ?: continue
                if (detail.optInt("code") != 200) continue
                val date = detail.optString("forDate")
                if (!date.matches(Regex("\\d{4}-\\d{2}-\\d{2}"))) continue
                runCatching { LocalDate.parse(date) }.getOrNull()?.let { add(it) }
            }
        }
        val zone = ZoneId.of("Europe/Paris")
        return cached.filter { row ->
            row.id !in freshIds && row.dueAt > 0L &&
                LocalDate.ofInstant(java.time.Instant.ofEpochMilli(row.dueAt), zone) in coveredDates &&
                row.status == "TODO" && row.progress == 0 && row.spentMinutes == 0 &&
                row.personalNotes.isBlank() && !row.archived
        }.map { it.id }
    }
    enum class Decision {
        /** Fresh rows were returned: upsert them and drop everything they no longer mention. */
        PRUNE_MISSING,

        /** The feed is genuinely empty and so is the cache: nothing to do. */
        NOTHING_TO_PRUNE,

        /** The feed came back empty over a non-empty cache: keep the snapshot and flag it. */
        KEEP_STALE_SNAPSHOT,
    }

    fun decide(freshCount: Int, cachedCount: Int): Decision = when {
        freshCount > 0 -> Decision.PRUNE_MISSING
        cachedCount > 0 -> Decision.KEEP_STALE_SNAPSHOT
        else -> Decision.NOTHING_TO_PRUNE
    }

    fun keepsStaleSnapshot(freshCount: Int, cachedCount: Int): Boolean =
        decide(freshCount, cachedCount) == Decision.KEEP_STALE_SNAPSHOT

    /**
     * Message shown after a sync that preserved a snapshot, so the retention is never silent.
     * Reports only which feeds came back empty — it never states a count the API did not send.
     */
    fun retentionNotice(emptyFeeds: List<String>): String? = when {
        emptyFeeds.isEmpty() -> null
        else -> "ÉcoleDirecte n’a renvoyé aucune donnée pour : ${emptyFeeds.joinToString(", ")}. " +
            "L’instantané précédent est conservé."
    }
}
