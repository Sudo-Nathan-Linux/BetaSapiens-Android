package uk.nathanwhite.betasapiens.domain

object ChangeDetector {
    fun homework(before: List<HomeworkSnapshot>, after: List<HomeworkSnapshot>, detectedAt: Long = System.currentTimeMillis()): List<DetectedChange> {
        val old = before.associateBy { it.id }
        val current = after.associateBy { it.id }
        val changes = mutableListOf<DetectedChange>()
        current.forEach { (id, item) ->
            val previous = old[id]
            if (previous == null) {
                changes += change("homework:$id:added", ChangeType.HOMEWORK_ADDED, "", item.fingerprint, detectedAt)
            } else {
                if (previous.dueAt != item.dueAt) changes += change("homework:$id:due:${item.dueAt}", ChangeType.HOMEWORK_DUE_CHANGED, previous.dueAt.toString(), item.dueAt.toString(), detectedAt)
                if (item.attachmentCount > previous.attachmentCount) changes += change("homework:$id:attachments:${item.attachmentCount}", ChangeType.HOMEWORK_ATTACHMENT_ADDED, previous.attachmentCount.toString(), item.attachmentCount.toString(), detectedAt)
                if (previous.fingerprint != item.fingerprint && previous.dueAt == item.dueAt && item.attachmentCount <= previous.attachmentCount) {
                    changes += change("homework:$id:modified:${item.fingerprint}", ChangeType.HOMEWORK_MODIFIED, previous.fingerprint, item.fingerprint, detectedAt)
                }
            }
        }
        return changes
    }

    fun grades(before: List<Grade>, after: List<Grade>, detectedAt: Long = System.currentTimeMillis()): List<DetectedChange> {
        val old = before.associateBy { it.id }
        val current = after.associateBy { it.id }
        val changes = mutableListOf<DetectedChange>()
        current.forEach { (id, grade) ->
            val previous = old[id]
            if (previous == null) changes += change("grade:$id:added", ChangeType.GRADE_ADDED, "", gradeValue(grade), detectedAt)
            else if (gradeValue(previous) != gradeValue(grade) || previous.coefficient != grade.coefficient) {
                changes += change("grade:$id:modified:${gradeValue(grade)}:${grade.coefficient}", ChangeType.GRADE_MODIFIED, gradeValue(previous), gradeValue(grade), detectedAt)
            }
        }
        old.keys.minus(current.keys).forEach { id -> changes += change("grade:$id:removed", ChangeType.GRADE_REMOVED, gradeValue(old.getValue(id)), "", detectedAt) }
        return changes
    }

    fun timetable(before: List<Course>, after: List<Course>, detectedAt: Long = System.currentTimeMillis()): List<DetectedChange> {
        val old = before.associateBy { it.id }
        val current = after.associateBy { it.id }
        val changes = mutableListOf<DetectedChange>()
        current.forEach { (id, course) ->
            val previous = old[id]
            if (previous == null) changes += change("course:$id:added", ChangeType.COURSE_ADDED, "", course.subject, detectedAt)
            else {
                if (!previous.cancelled && course.cancelled) changes += change("course:$id:cancelled", ChangeType.COURSE_CANCELLED, "Prévu", "Annulé", detectedAt)
                if (previous.room != course.room) changes += change("course:$id:room:${course.room}", ChangeType.ROOM_CHANGED, previous.room.orEmpty(), course.room.orEmpty(), detectedAt)
                if (previous.startAt != course.startAt || previous.endAt != course.endAt) changes += change("course:$id:time:${course.startAt}:${course.endAt}", ChangeType.TIME_CHANGED, "${previous.startAt}-${previous.endAt}", "${course.startAt}-${course.endAt}", detectedAt)
                if (previous.teacher != course.teacher) changes += change("course:$id:teacher:${course.teacher}", ChangeType.TEACHER_CHANGED, previous.teacher.orEmpty(), course.teacher.orEmpty(), detectedAt)
            }
        }
        old.keys.minus(current.keys).forEach { id -> changes += change("course:$id:removed", ChangeType.COURSE_REMOVED, old.getValue(id).subject, "", detectedAt) }
        return changes
    }

    private fun gradeValue(grade: Grade) = "${grade.score}/${grade.scale}"
    private fun change(id: String, type: ChangeType, old: String, new: String, at: Long) = DetectedChange(id, type, old, new, at)
}

class NotificationDeduplicator(seenIds: Set<String>) {
    private val seen = seenIds.toMutableSet()
    fun shouldNotify(change: DetectedChange): Boolean = seen.add(change.stableId)
}

object ReminderRules {
    fun shouldRemind(homework: Homework, now: Long): Boolean = homework.status != HomeworkStatus.DONE && homework.status != HomeworkStatus.IGNORED
}
