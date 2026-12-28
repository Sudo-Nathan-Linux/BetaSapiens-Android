package uk.nathanwhite.betasapiens.domain

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import uk.nathanwhite.betasapiens.data.preferences.HomeworkGrouping
import uk.nathanwhite.betasapiens.data.preferences.HomeworkSort

/** Homework as the planner needs it, decoupled from the Room entity so the rules stay testable. */
data class PlannerHomework(
    val id: String,
    val title: String,
    val description: String,
    val subject: String,
    val dueAt: Long,
    val status: HomeworkStatus,
    val progress: Int = 0,
    val attachmentCount: Int = 0,
    val addedAt: Long = 0L,
)

/**
 * [UPCOMING] is the default: work due on a school date before today (Europe/Paris) leaves the list
 * at local midnight, while [ALL] keeps the full history one tap away. [ALL] no longer uses the
 * "all" key, so filters remembered by earlier versions (which stored "all" as their default) now
 * read back as [UPCOMING] instead of pinning past work on screen.
 */
enum class DueRange(val key: String, val label: String) {
    UPCOMING("upcoming", "À venir"),
    ALL("history", "Toutes les dates"),
    LATE("late", "En retard"),
    TODAY("today", "Aujourd’hui"),
    TOMORROW("tomorrow", "Demain"),
    THIS_WEEK("week", "Cette semaine"),
    NEXT_SEVEN("next7", "7 prochains jours"),
    CUSTOM("custom", "Plage personnalisée");

    companion object { fun fromKey(key: String?): DueRange = entries.firstOrNull { it.key == key } ?: UPCOMING }
}

/**
 * Every filter combines with the others; [isDefault] drives the "Réinitialiser" affordance and
 * [activeCount] the badge telling how many filters are currently narrowing the list.
 */
data class HomeworkFilters(
    val query: String = "",
    val subjects: Set<String> = emptySet(),
    val statuses: Set<HomeworkStatus> = emptySet(),
    val range: DueRange = DueRange.UPCOMING,
    val customFrom: LocalDate? = null,
    val customTo: LocalDate? = null,
    val withAttachmentsOnly: Boolean = false,
) {
    val isDefault: Boolean
        get() = query.isBlank() && subjects.isEmpty() && statuses.isEmpty() &&
            range == DueRange.UPCOMING && !withAttachmentsOnly

    val activeCount: Int
        get() = listOf(
            query.isNotBlank(),
            subjects.isNotEmpty(),
            statuses.isNotEmpty(),
            range != DueRange.UPCOMING,
            withAttachmentsOnly,
        ).count { it }

    /** A custom range with a single bound is still usable; reversed bounds are swapped, not dropped. */
    fun normalized(): HomeworkFilters {
        if (range != DueRange.CUSTOM) return copy(customFrom = null, customTo = null)
        val from = customFrom
        val to = customTo
        if (from != null && to != null && to.isBefore(from)) return copy(customFrom = to, customTo = from)
        return this
    }
}

data class HomeworkGroup(
    val key: String,
    val title: String,
    val subtitle: String?,
    val date: LocalDate?,
    val items: List<PlannerHomework>,
)

/** One scrollable row of the homework list, paired with the due date it represents. */
data class HomeworkRow(val date: LocalDate, val index: Int)

object HomeworkFiltering {
    /**
     * French ordering: a plain String comparison puts "Équations" after "Rapport" because "É"
     * sits past "z" in code-point order. A collator keeps accented matières and titles in place.
     */
    private val frenchOrder: Comparator<String> = java.text.Collator.getInstance(Locale.FRENCH)
        .apply { strength = java.text.Collator.SECONDARY }
        .let { collator -> Comparator { left, right -> collator.compare(left, right) } }

    private val dayFormat = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.FRENCH)
    private val dayWithYearFormat = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.FRENCH)
    private val shortDayFormat = DateTimeFormatter.ofPattern("d MMM", Locale.FRENCH)

    fun dueDate(item: PlannerHomework, zone: ZoneId): LocalDate =
        Instant.ofEpochMilli(item.dueAt).atZone(zone).toLocalDate()

    /** Every distinct subject present in the data, so the subject filter never invents a matière. */
    fun subjectsOf(items: List<PlannerHomework>): List<String> =
        items.map { it.subject }.filter { it.isNotBlank() }.distinct().sortedWith(frenchOrder)

    fun apply(
        items: List<PlannerHomework>,
        filters: HomeworkFilters,
        today: LocalDate,
        zone: ZoneId,
        firstDay: DayOfWeek = DayOfWeek.MONDAY,
    ): List<PlannerHomework> {
        val safe = filters.normalized()
        val needle = safe.query.trim().lowercase(Locale.FRENCH)
        // "Cette semaine" keeps the calendar week's end but never reaches back before today.
        val window = rangeBounds(safe, today, firstDay)?.let { bounds ->
            if (safe.range == DueRange.THIS_WEEK && bounds.first.isBefore(today)) today to bounds.second else bounds
        }
        return items.filter { item ->
            val due = dueDate(item, zone)
            val matchesQuery = needle.isEmpty() ||
                item.title.lowercase(Locale.FRENCH).contains(needle) ||
                item.subject.lowercase(Locale.FRENCH).contains(needle) ||
                item.description.lowercase(Locale.FRENCH).contains(needle)
            val matchesSubject = safe.subjects.isEmpty() || item.subject in safe.subjects
            val matchesStatus = safe.statuses.isEmpty() || item.status in safe.statuses
            val matchesAttachments = !safe.withAttachmentsOnly || item.attachmentCount > 0
            val matchesRange = when {
                safe.range == DueRange.LATE -> due.isBefore(today) && item.status != HomeworkStatus.DONE
                safe.range == DueRange.UPCOMING -> !due.isBefore(today)
                window == null -> true
                else -> !due.isBefore(window.first) && !due.isAfter(window.second)
            }
            matchesQuery && matchesSubject && matchesStatus && matchesAttachments && matchesRange
        }
    }

    /** Unfinished work due today or later, the figure behind the home screen "À faire" card. */
    fun pendingCount(items: List<PlannerHomework>, today: LocalDate, zone: ZoneId): Int = items.count {
        it.status != HomeworkStatus.DONE && it.status != HomeworkStatus.IGNORED && !dueDate(it, zone).isBefore(today)
    }

    /** The next unfinished homework, soonest first: what the home screen lists and lets tick off. */
    fun nextDue(items: List<PlannerHomework>, today: LocalDate, zone: ZoneId, limit: Int): List<PlannerHomework> = sorted(
        items.filter {
            it.status != HomeworkStatus.DONE && it.status != HomeworkStatus.IGNORED && !dueDate(it, zone).isBefore(today)
        },
        HomeworkSort.DUE_DATE,
    ).take(limit)

    /** Inclusive bounds for the selected range, or null when the range does not restrict dates. */
    fun rangeBounds(filters: HomeworkFilters, today: LocalDate, firstDay: DayOfWeek): Pair<LocalDate, LocalDate>? =
        when (filters.range) {
            DueRange.UPCOMING, DueRange.ALL, DueRange.LATE -> null
            DueRange.TODAY -> today to today
            DueRange.TOMORROW -> today.plusDays(1) to today.plusDays(1)
            DueRange.THIS_WEEK -> {
                val start = TimetableLayout.startOfWeek(today, firstDay)
                start to start.plusDays(6)
            }
            DueRange.NEXT_SEVEN -> today to today.plusDays(7)
            DueRange.CUSTOM -> {
                val from = filters.customFrom ?: filters.customTo
                val to = filters.customTo ?: filters.customFrom
                if (from == null || to == null) null else from to to
            }
        }

    fun sorted(items: List<PlannerHomework>, sort: HomeworkSort): List<PlannerHomework> = when (sort) {
        HomeworkSort.DUE_DATE -> items.sortedWith(
            compareBy<PlannerHomework> { it.dueAt }.thenBy(frenchOrder) { it.subject }.thenBy { it.id },
        )
        HomeworkSort.SUBJECT -> items.sortedWith(
            compareBy<PlannerHomework, String>(frenchOrder) { it.subject }.thenBy { it.dueAt }.thenBy { it.id },
        )
        HomeworkSort.TITLE -> items.sortedWith(
            compareBy<PlannerHomework, String>(frenchOrder) { it.title }.thenBy { it.dueAt }.thenBy { it.id },
        )
        HomeworkSort.RECENT -> items.sortedWith(compareByDescending<PlannerHomework> { it.addedAt }.thenBy { it.dueAt }.thenBy { it.id })
    }

    fun group(
        items: List<PlannerHomework>,
        grouping: HomeworkGrouping,
        sort: HomeworkSort,
        today: LocalDate,
        zone: ZoneId,
    ): List<HomeworkGroup> {
        val ordered = sorted(items, sort)
        return when (grouping) {
            HomeworkGrouping.DATE -> ordered.groupBy { dueDate(it, zone) }
                .toSortedMap()
                .map { (date, entries) ->
                    HomeworkGroup(
                        key = "date:$date",
                        title = dateTitle(date, today),
                        subtitle = relativeLabel(date, today),
                        date = date,
                        items = entries,
                    )
                }
            HomeworkGrouping.SUBJECT -> ordered.groupBy { it.subject.ifBlank { "Sans matière" } }
                .toList()
                .sortedWith(compareBy(frenchOrder) { it.first })
                .map { (subject, entries) ->
                    HomeworkGroup(
                        key = "subject:$subject",
                        title = subject,
                        subtitle = nextDueLabel(entries, today, zone),
                        date = null,
                        items = entries,
                    )
                }
            HomeworkGrouping.STATUS -> ordered.groupBy { it.status }
                .toList()
                .sortedBy { STATUS_ORDER.indexOf(it.first) }
                .map { (status, entries) ->
                    HomeworkGroup(
                        key = "status:${status.name}",
                        title = statusLabel(status),
                        subtitle = nextDueLabel(entries, today, zone),
                        date = null,
                        items = entries,
                    )
                }
        }
    }

    /**
     * Every row of the rendered list paired with its due date, in display order. Group headers are
     * included only when they carry a date, so "aller à une date" lands on the "Jeudi 22 août"
     * banner when grouping by date and on the matching card when grouping by matière or statut.
     *
     * [headerOffset] is the number of rows the screen draws before the first group.
     */
    fun rows(groups: List<HomeworkGroup>, zone: ZoneId, headerOffset: Int = 0): List<HomeworkRow> {
        val rows = mutableListOf<HomeworkRow>()
        var index = headerOffset
        groups.forEach { group ->
            group.date?.let { rows += HomeworkRow(it, index) }
            index++
            group.items.forEach { item ->
                rows += HomeworkRow(dueDate(item, zone), index)
                index++
            }
        }
        return rows
    }

    /**
     * Row to scroll to for [target]: the earliest row due on or after it, or the very last due row
     * when the whole list is already in the past. Null only when there is nothing to scroll to.
     */
    fun indexForDate(rows: List<HomeworkRow>, target: LocalDate): Int? {
        if (rows.isEmpty()) return null
        // Sorting by subject or title makes the row order non-chronological, so the nearest date is
        // searched across every row rather than taken from the first one that matches.
        val upcoming = rows.filter { !it.date.isBefore(target) }
        val reachable = upcoming.ifEmpty { rows.filter { it.date == rows.maxOf(HomeworkRow::date) } }
        // Topmost row of the closest date, so its group header stays on screen.
        val closest = reachable.minOf(HomeworkRow::date)
        return reachable.filter { it.date == closest }.minOf(HomeworkRow::index)
    }

    /** "Jeudi 22 août", with the year only when it differs from the current one. */
    fun dateTitle(date: LocalDate, today: LocalDate): String {
        val formatter = if (date.year == today.year) dayFormat else dayWithYearFormat
        return date.format(formatter).replaceFirstChar { it.titlecase(Locale.FRENCH) }
    }

    fun relativeLabel(date: LocalDate, today: LocalDate): String? {
        val days = java.time.temporal.ChronoUnit.DAYS.between(today, date)
        return when {
            days < -1L -> "En retard de ${-days} jours"
            days == -1L -> "En retard d’un jour"
            days == 0L -> "Aujourd’hui"
            days == 1L -> "Demain"
            days in 2L..6L -> "Dans $days jours"
            else -> null
        }
    }

    fun statusLabel(status: HomeworkStatus): String = when (status) {
        HomeworkStatus.TODO -> "À faire"
        HomeworkStatus.STARTED -> "En cours"
        HomeworkStatus.DONE -> "Terminés"
        HomeworkStatus.IGNORED -> "Ignorés"
    }

    fun countLabel(count: Int): String = if (count <= 1) "$count devoir" else "$count devoirs"

    /** "3 devoirs · 2 matières", the always-visible feedback for the active filter combination. */
    fun resultSummary(items: List<PlannerHomework>): String {
        if (items.isEmpty()) return "Aucun devoir"
        val subjects = items.map { it.subject }.filter { it.isNotBlank() }.distinct().size
        val subjectLabel = if (subjects <= 1) "$subjects matière" else "$subjects matières"
        return "${countLabel(items.size)} · $subjectLabel"
    }

    private fun nextDueLabel(items: List<PlannerHomework>, today: LocalDate, zone: ZoneId): String? {
        val next = items.minByOrNull { it.dueAt } ?: return null
        val date = dueDate(next, zone)
        return relativeLabel(date, today) ?: "Prochain : ${date.format(shortDayFormat)}"
    }

    private val STATUS_ORDER = listOf(HomeworkStatus.TODO, HomeworkStatus.STARTED, HomeworkStatus.DONE, HomeworkStatus.IGNORED)
}
