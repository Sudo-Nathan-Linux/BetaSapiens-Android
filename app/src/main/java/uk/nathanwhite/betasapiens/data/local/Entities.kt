package uk.nathanwhite.betasapiens.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "subjects")
data class SubjectEntity(@PrimaryKey val id: String, val name: String, val weight: Double = 1.0, val specialty: Boolean = false, val color: Long? = null)

@Entity(tableName = "grades", indices = [Index("subjectId"), Index("period"), Index("timestamp")])
data class GradeEntity(@PrimaryKey val id: String, val subjectId: String, val score: Double, val scale: Double, val coefficient: Double, val period: String, val timestamp: Long, val title: String? = null, val excluded: Boolean = false, val updatedAt: Long, val subjectWeight: Double? = null, val publishedAt: Long? = null, val comment: String? = null, val reportedSubjectAverage: Double? = null, val reportedGeneralAverage: Double? = null)

@Entity(tableName = "class_grade_stats", primaryKeys = ["scope", "period", "subject", "gradeId"])
data class ClassComparisonEntity(
    val scope: String, val period: String, val subject: String, val gradeId: String,
    val mean: Double?, val min: Double?, val max: Double?, val personal: Double?, val rank: Int?, val isGroup: Boolean,
)

@Entity(tableName = "homework", indices = [Index("dueAt"), Index("status"), Index("subjectId")])
data class HomeworkEntity(
    @PrimaryKey val id: String,
    val title: String,
    val description: String = "",
    val subjectId: String,
    val dueAt: Long,
    val status: String = "TODO",
    val progress: Int = 0,
    val estimatedMinutes: Int? = null,
    val spentMinutes: Int = 0,
    val personalNotes: String = "",
    val attachmentCount: Int = 0,
    val fingerprint: String,
    val addedAt: Long,
    val updatedAt: Long,
    val archived: Boolean = false,
)

@Entity(tableName = "homework_subtasks", foreignKeys = [ForeignKey(entity = HomeworkEntity::class, parentColumns = ["id"], childColumns = ["homeworkId"], onDelete = ForeignKey.CASCADE)], indices = [Index("homeworkId")])
data class HomeworkSubtaskEntity(@PrimaryKey val id: String, val homeworkId: String, val title: String, val completed: Boolean = false, val position: Int = 0, val updatedAt: Long)

@Entity(tableName = "courses", indices = [Index("startAt"), Index("subject")])
data class CourseEntity(@PrimaryKey val id: String, val subject: String, val startAt: Long, val endAt: Long, val room: String? = null, val teacher: String? = null, val cancelled: Boolean = false, val fingerprint: String, val updatedAt: Long)

@Entity(tableName = "detected_changes", indices = [Index("detectedAt"), Index("read")])
data class DetectedChangeEntity(@PrimaryKey val stableId: String, val type: String, val oldValue: String, val newValue: String, val detectedAt: Long, val read: Boolean = false)

@Entity(tableName = "simulation_scenarios")
data class SimulationScenarioEntity(@PrimaryKey val id: String, val name: String, val updatedAt: Long)

@Entity(tableName = "simulated_grades", foreignKeys = [ForeignKey(entity = SimulationScenarioEntity::class, parentColumns = ["id"], childColumns = ["scenarioId"], onDelete = ForeignKey.CASCADE)], indices = [Index("scenarioId")])
data class SimulatedGradeEntity(@PrimaryKey val id: String, val scenarioId: String, val subjectId: String, val score: Double, val scale: Double, val coefficient: Double, val period: String, val category: String? = null, val position: Int = 0)

@Entity(tableName = "goals", indices = [Index("subjectId"), Index("period")])
data class GoalEntity(@PrimaryKey val id: String, val subjectId: String? = null, val specialty: Boolean = false, val period: String, val target: Double, val updatedAt: Long)

@Entity(tableName = "notification_history", indices = [Index("createdAt"), Index("category")])
data class NotificationEntity(@PrimaryKey val stableId: String, val category: String, val title: String, val message: String, val relatedEntityId: String? = null, val createdAt: Long, val read: Boolean = false)
