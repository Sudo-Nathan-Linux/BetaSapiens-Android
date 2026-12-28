package uk.nathanwhite.betasapiens.domain

data class Grade(
    val id: String,
    val subjectId: String,
    val score: Double,
    val scale: Double,
    val coefficient: Double,
    val period: String,
    val timestamp: Long,
    val category: String? = null,
    val excluded: Boolean = false,
    val fictitious: Boolean = false,
    val subjectWeight: Double? = null,
    val publishedAt: Long? = null,
    val comment: String? = null,
    val reportedSubjectAverage: Double? = null,
    val reportedGeneralAverage: Double? = null,
)

data class SubjectGrades(val id: String, val name: String, val weight: Double, val grades: List<Grade>)
data class SimulatedGrade(val subjectId: String, val score: Double, val scale: Double, val coefficient: Double, val period: String, val category: String? = null)
data class SimulationScenario(val id: String, val name: String, val grades: List<SimulatedGrade>)
data class SimulationResult(
    val oldSubjectAverages: Map<String, Double>,
    val newSubjectAverages: Map<String, Double>,
    val subjectVariations: Map<String, Double>,
    val oldGeneralAverage: Double,
    val newGeneralAverage: Double
)
data class RequiredGradeResult(val possible: Boolean, val requiredScore: Double, val explanation: String)
data class RequiredCombination(val scores: List<Double>, val coefficients: List<Double>)

enum class HomeworkStatus { TODO, STARTED, DONE, IGNORED }
data class Homework(val id: String, val title: String, val dueAt: Long, val status: HomeworkStatus, val progress: Int = 0)
data class HomeworkSnapshot(val id: String, val dueAt: Long, val fingerprint: String, val attachmentCount: Int)
data class Course(val id: String, val subject: String, val startAt: Long, val endAt: Long, val room: String?, val teacher: String?, val cancelled: Boolean)

enum class ChangeType {
    GRADE_ADDED, GRADE_MODIFIED, GRADE_REMOVED,
    HOMEWORK_ADDED, HOMEWORK_MODIFIED, HOMEWORK_DUE_CHANGED, HOMEWORK_ATTACHMENT_ADDED,
    COURSE_ADDED, COURSE_REMOVED, COURSE_CANCELLED, ROOM_CHANGED, TIME_CHANGED, TEACHER_CHANGED
}
data class DetectedChange(
    val stableId: String,
    val type: ChangeType,
    val oldValue: String,
    val newValue: String,
    val detectedAt: Long
)
