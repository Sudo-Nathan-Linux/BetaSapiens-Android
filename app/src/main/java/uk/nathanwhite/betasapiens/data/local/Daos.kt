package uk.nathanwhite.betasapiens.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao interface GradeDao {
    @Query("SELECT * FROM grades ORDER BY timestamp DESC, id") fun observeAll(): Flow<List<GradeEntity>>
    @Query("SELECT * FROM grades ORDER BY timestamp DESC, id") suspend fun snapshot(): List<GradeEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertAll(values: List<GradeEntity>)
    @Query("DELETE FROM grades WHERE id NOT IN (:ids)") suspend fun deleteMissing(ids: List<String>)
    @Query("DELETE FROM grades") suspend fun deleteAll()
}

@Dao interface ClassComparisonDao {
    @Query("SELECT * FROM class_grade_stats ORDER BY period, scope, subject, gradeId") fun observeAll(): Flow<List<ClassComparisonEntity>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertAll(rows: List<ClassComparisonEntity>)
    @Query("DELETE FROM class_grade_stats") suspend fun deleteAll()
}

@Dao interface SubjectDao {
    @Query("SELECT * FROM subjects ORDER BY name") fun observeAll(): Flow<List<SubjectEntity>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertAll(values: List<SubjectEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(value: SubjectEntity)
}

@Dao interface HomeworkDao {
    @Query("SELECT * FROM homework WHERE archived = 0 AND status != 'IGNORED' ORDER BY dueAt, id") fun observeActive(): Flow<List<HomeworkEntity>>
    @Query("SELECT * FROM homework ORDER BY dueAt, id") suspend fun snapshot(): List<HomeworkEntity>
    @Query("SELECT * FROM homework WHERE id = :id") suspend fun get(id: String): HomeworkEntity?
    // Update in place: REPLACE deletes the parent row first, which cascades to homework_subtasks.
    @Upsert suspend fun upsertAll(values: List<HomeworkEntity>)
    // Re-checks the pruning guard in SQL: rows the student tracked, annotated or split into subtasks are never deleted.
    @Query("DELETE FROM homework WHERE id IN (:ids) AND status = 'TODO' AND progress = 0 AND spentMinutes = 0 AND personalNotes = '' AND archived = 0 AND NOT EXISTS (SELECT 1 FROM homework_subtasks WHERE homework_subtasks.homeworkId = homework.id)")
    suspend fun deleteUntracked(ids: List<String>)
    @Query("UPDATE homework SET status = :status, progress = :progress, updatedAt = :at WHERE id = :id") suspend fun setStatus(id: String, status: String, progress: Int, at: Long)
    @Query("UPDATE homework SET progress = :progress, spentMinutes = :spentMinutes, personalNotes = :notes, updatedAt = :at WHERE id = :id") suspend fun updateTracking(id: String, progress: Int, spentMinutes: Int, notes: String, at: Long)
    @Query("UPDATE homework SET archived = 1 WHERE status = 'DONE' AND dueAt < :before") suspend fun archiveDone(before: Long)
    @Query("SELECT * FROM homework_subtasks WHERE homeworkId = :homeworkId ORDER BY position, id") fun observeSubtasks(homeworkId: String): Flow<List<HomeworkSubtaskEntity>>
    /** One-shot read for use inside a transaction, where observing a table is not safe. */
    @Query("SELECT * FROM homework_subtasks WHERE homeworkId = :homeworkId ORDER BY position, id") suspend fun subtasks(homeworkId: String): List<HomeworkSubtaskEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertSubtask(value: HomeworkSubtaskEntity)
    @Delete suspend fun deleteSubtask(value: HomeworkSubtaskEntity)
}

@Dao interface CourseDao {
    @Query("SELECT * FROM courses WHERE endAt >= :from AND startAt < :until ORDER BY startAt, id") fun observeRange(from: Long, until: Long): Flow<List<CourseEntity>>
    @Query("SELECT * FROM courses ORDER BY startAt, id") suspend fun snapshot(): List<CourseEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertAll(values: List<CourseEntity>)
    @Query("DELETE FROM courses WHERE id NOT IN (:ids)") suspend fun deleteMissing(ids: List<String>)
    @Query("DELETE FROM courses") suspend fun deleteAll()
}

@Dao interface DetectedChangeDao {
    @Query("SELECT * FROM detected_changes ORDER BY detectedAt DESC, stableId") fun observeAll(): Flow<List<DetectedChangeEntity>>
    @Query("SELECT stableId FROM detected_changes") suspend fun ids(): List<String>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insert(values: List<DetectedChangeEntity>): List<Long>
    @Query("UPDATE detected_changes SET read = 1 WHERE stableId = :id") suspend fun markRead(id: String)
    @Query("DELETE FROM detected_changes") suspend fun clear()
}

@Dao interface ScenarioDao {
    @Query("SELECT * FROM simulation_scenarios ORDER BY updatedAt DESC") fun observeAll(): Flow<List<SimulationScenarioEntity>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(value: SimulationScenarioEntity)
    @Delete suspend fun delete(value: SimulationScenarioEntity)
    @Query("SELECT * FROM simulated_grades WHERE scenarioId = :scenarioId ORDER BY position, id") suspend fun grades(scenarioId: String): List<SimulatedGradeEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertGrades(values: List<SimulatedGradeEntity>)
    @Query("DELETE FROM simulated_grades WHERE scenarioId = :scenarioId") suspend fun clearGrades(scenarioId: String)
}

@Dao interface GoalDao {
    @Query("SELECT * FROM goals ORDER BY period, subjectId") fun observeAll(): Flow<List<GoalEntity>>
    /** Read-only query on the existing table: no schema change, no migration. */
    @Query("SELECT * FROM goals WHERE id = :id LIMIT 1") fun observe(id: String): Flow<GoalEntity?>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(value: GoalEntity)
    @Query("DELETE FROM goals WHERE id = :id") suspend fun delete(id: String)
}

@Dao interface NotificationDao {
    @Query("SELECT * FROM notification_history ORDER BY createdAt DESC") fun observeAll(): Flow<List<NotificationEntity>>
    @Query("SELECT stableId FROM notification_history") suspend fun ids(): List<String>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insert(value: NotificationEntity): Long
    @Query("UPDATE notification_history SET read = 1 WHERE stableId = :id") suspend fun markRead(id: String)
    @Query("DELETE FROM notification_history") suspend fun clear()
}
