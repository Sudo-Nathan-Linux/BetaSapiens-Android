package uk.nathanwhite.betasapiens.data

import org.json.JSONObject
import uk.nathanwhite.betasapiens.data.local.CachePruningPolicy
import uk.nathanwhite.betasapiens.data.local.HomeworkEntity
import uk.nathanwhite.betasapiens.data.remote.RemoteHomework

data class HomeworkSyncPlan(val rows: List<HomeworkEntity>, val obsoleteIds: List<String>)

/**
 * Merges fresh ÉcoleDirecte homework over the local rows. [local] must be read inside the same
 * transaction that writes the plan, so a status, note or progress saved during the network call
 * is carried over (and protects the row from pruning) instead of being overwritten.
 */
object HomeworkSyncMerge {
    fun plan(payload: JSONObject, remote: List<RemoteHomework>, local: List<HomeworkEntity>, now: Long): HomeworkSyncPlan {
        val existing = local.associateBy { it.id }
        val rows = remote.map { fresh ->
            val old = existing[fresh.id]
            HomeworkEntity(
                id = fresh.id, title = fresh.title, description = fresh.description, subjectId = fresh.subject,
                dueAt = fresh.dueAt, status = old?.status ?: "TODO", progress = old?.progress ?: 0,
                estimatedMinutes = old?.estimatedMinutes, spentMinutes = old?.spentMinutes ?: 0,
                personalNotes = old?.personalNotes.orEmpty(), attachmentCount = fresh.attachmentCount,
                fingerprint = fresh.fingerprint, addedAt = old?.addedAt ?: now, updatedAt = now,
                archived = old?.archived ?: false,
            )
        }
        return HomeworkSyncPlan(rows, CachePruningPolicy.staleHomeworkIds(payload, remote.map { it.id }.toSet(), local))
    }
}
