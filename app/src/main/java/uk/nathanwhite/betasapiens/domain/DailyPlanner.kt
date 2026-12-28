package uk.nathanwhite.betasapiens.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

sealed interface DailyBlock {
    val startAt: Long
    val endAt: Long
    val title: String
    data class CourseBlock(override val startAt: Long, override val endAt: Long, override val title: String, val detail: String) : DailyBlock
    data class WorkBlock(override val startAt: Long, override val endAt: Long, override val title: String, val homeworkId: String, val reason: String) : DailyBlock
}

data class DailyPlan(val date: LocalDate, val blocks: List<DailyBlock>, val notices: List<String>)

object DailyPlanner {
    fun build(
        courses: List<Course>,
        homework: List<Homework>,
        subjects: List<SubjectGrades>,
        now: Long,
        zone: ZoneId = ZoneId.of("Europe/Paris"),
    ): DailyPlan {
        val date = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val start = date.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val dayCourses = courses.filter { !it.cancelled && it.startAt in start until end }.sortedBy { it.startAt }
        val priorities = GradeInsights.analyze(subjects).subjects.associate { it.subjectId.lowercase() to it.priority }
        // Work due on an earlier school date is history, not something to plan today.
        val active = homework.filter { it.status !in setOf(HomeworkStatus.DONE, HomeworkStatus.IGNORED) && it.dueAt >= start }
            .sortedWith(compareByDescending<Homework> { item -> priorities.entries.firstOrNull { item.title.lowercase().contains(it.key) }?.value ?: 0 }
                .thenBy { it.dueAt })
        val blocks = dayCourses.map { DailyBlock.CourseBlock(it.startAt, it.endAt, it.subject, listOfNotNull(it.room, it.teacher).joinToString(" · ")) }.toMutableList<DailyBlock>()
        var cursor = maxOf(now, start + 16 * 60 * 60 * 1000L)
        for (task in active.take(3)) {
            val duration = 35 * 60 * 1000L
            while (dayCourses.any { cursor < it.endAt && cursor + duration > it.startAt }) {
                cursor = dayCourses.first { cursor < it.endAt && cursor + duration > it.startAt }.endAt + 15 * 60 * 1000L
            }
            if (cursor + duration >= end) break
            val urgent = if (task.dueAt < end) "échéance proche" else "priorité selon échéance et notes"
            blocks += DailyBlock.WorkBlock(cursor, cursor + duration, task.title, task.id, urgent)
            cursor += duration + 10 * 60 * 1000L
        }
        val notices = buildList {
            if (dayCourses.isEmpty()) add("Aucun cours réel synchronisé pour aujourd’hui.")
            if (active.isEmpty()) add("Aucun devoir actif : aucun bloc de travail inventé.")
        }
        return DailyPlan(date, blocks.sortedBy { it.startAt }, notices)
    }
}
