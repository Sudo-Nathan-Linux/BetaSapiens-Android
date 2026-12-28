package uk.nathanwhite.betasapiens.domain

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * French wording for detected changes.
 *
 * The change feed used to render the raw enum constant (`GRADE_ADDED` → "Grade added"), which is
 * both English and internal. Labels here describe only *what kind* of change was detected — the
 * values themselves always come from the stored change row.
 */
object ChangeCopy {
    fun label(type: ChangeType): String = when (type) {
        ChangeType.GRADE_ADDED -> "Nouvelle note"
        ChangeType.GRADE_MODIFIED -> "Note modifiée"
        ChangeType.GRADE_REMOVED -> "Note supprimée"
        ChangeType.HOMEWORK_ADDED -> "Nouveau devoir"
        ChangeType.HOMEWORK_DUE_CHANGED -> "Échéance modifiée"
        ChangeType.HOMEWORK_ATTACHMENT_ADDED -> "Pièce jointe ajoutée"
        ChangeType.HOMEWORK_MODIFIED -> "Devoir modifié"
        ChangeType.COURSE_CANCELLED -> "Cours annulé"
        ChangeType.ROOM_CHANGED -> "Changement de salle"
        ChangeType.TIME_CHANGED -> "Changement d’horaire"
        ChangeType.TEACHER_CHANGED -> "Changement d’enseignant"
        ChangeType.COURSE_ADDED -> "Cours ajouté"
        ChangeType.COURSE_REMOVED -> "Cours supprimé"
    }

    /** Stored rows keep the enum name; an unknown constant stays readable instead of crashing. */
    fun label(storedType: String): String =
        runCatching { label(ChangeType.valueOf(storedType)) }.getOrElse { "Changement détecté" }

    private val day = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.FRENCH)
    private val shortDay = DateTimeFormatter.ofPattern("EEE d MMM", Locale.FRENCH)
    private val hour = DateTimeFormatter.ofPattern("HH:mm", Locale.FRANCE)

    /**
     * Readable values of a stored change, or null when the row only holds internal data. The feed
     * used to print them as stored: content hashes for homework, epoch milliseconds for dates.
     */
    fun detail(storedType: String, oldValue: String, newValue: String, zone: ZoneId): String? {
        val type = runCatching { ChangeType.valueOf(storedType) }.getOrNull() ?: return null
        return when (type) {
            ChangeType.HOMEWORK_ADDED, ChangeType.HOMEWORK_MODIFIED -> null
            ChangeType.HOMEWORK_DUE_CHANGED -> arrow(dayOf(oldValue, zone), dayOf(newValue, zone))
            ChangeType.HOMEWORK_ATTACHMENT_ADDED -> newValue.toIntOrNull()?.let { if (it > 1) "$it pièces jointes" else "$it pièce jointe" }
            ChangeType.GRADE_ADDED, ChangeType.GRADE_MODIFIED, ChangeType.GRADE_REMOVED -> arrow(mark(oldValue), mark(newValue))
            ChangeType.TIME_CHANGED -> arrow(slot(oldValue, zone), slot(newValue, zone))
            ChangeType.ROOM_CHANGED, ChangeType.TEACHER_CHANGED ->
                "${oldValue.ifBlank { "non précisé" }} → ${newValue.ifBlank { "non précisé" }}"
            ChangeType.COURSE_ADDED, ChangeType.COURSE_REMOVED -> newValue.ifBlank { oldValue }.ifBlank { null }
            ChangeType.COURSE_CANCELLED -> null
        }
    }

    /**
     * What the change is about, from the names of the rows still in the cache. Stable ids read
     * `kind:id:reason`, where the id itself may contain colons: the shortest known prefix wins.
     */
    fun subject(stableId: String, names: Map<String, String>): String? {
        var end = stableId.indexOf(':', startIndex = stableId.indexOf(':') + 1)
        while (end > 0) {
            names[stableId.substring(0, end)]?.let { return it }
            end = stableId.indexOf(':', startIndex = end + 1)
        }
        return null
    }

    private fun arrow(before: String?, after: String?): String? = when {
        before == null -> after
        after == null -> before
        else -> "$before → $after"
    }

    private fun dayOf(value: String, zone: ZoneId): String? =
        value.toLongOrNull()?.takeIf { it > 0 }?.let { Instant.ofEpochMilli(it).atZone(zone).format(day) }

    /** "15.0/20.0" as stored, "15 / 20" as read. */
    private fun mark(value: String): String? {
        val parts = value.split('/').map { it.toDoubleOrNull() ?: return null }
        if (parts.size != 2) return null
        return parts.joinToString(" / ") { String.format(Locale.FRANCE, "%.2f", it).trimEnd('0').trimEnd(',') }
    }

    private fun slot(value: String, zone: ZoneId): String? {
        val bounds = value.split('-').map { it.toLongOrNull() ?: return null }
        if (bounds.size != 2) return null
        val (start, end) = bounds.map { Instant.ofEpochMilli(it).atZone(zone) }
        return "${start.format(shortDay)} ${start.format(hour)}–${end.format(hour)}"
    }
}
