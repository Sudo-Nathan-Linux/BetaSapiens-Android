package uk.nathanwhite.betasapiens.widget

import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import org.json.JSONObject
import uk.nathanwhite.betasapiens.data.local.HomeworkEntity
import uk.nathanwhite.betasapiens.domain.Course
import uk.nathanwhite.betasapiens.domain.GradeCalculator
import uk.nathanwhite.betasapiens.domain.SubjectGrades
import uk.nathanwhite.betasapiens.ui.theme.BetaPalette

data class WidgetCourse(val id: String, val subject: String, val startAt: Long, val endAt: Long, val room: String?, val cancelled: Boolean)
data class WidgetHomework(val id: String, val title: String, val subject: String, val dueAt: Long)

/** Snapshot rendered by every widget: built only from really synchronized data, nulls mean "nothing yet". */
data class WidgetSnapshot(
    val generatedAt: Long,
    val lastSyncAt: Long?,
    val paletteKey: String,
    val nextCourse: WidgetCourse?,
    val nextHomework: WidgetHomework?,
    val todayCourseCount: Int,
    val todayRemainingCourseCount: Int,
    val dueTodayCount: Int,
    val dueTomorrowCount: Int,
    val activeHomeworkCount: Int,
    val averageText: String?,
    val lastGradeText: String?,
    val lastGradeSubject: String?,
    val gradeCount: Int,
    val subjectCount: Int,
)

object WidgetProjection {
    private val EXCLUDED_STATUSES = setOf("DONE", "IGNORED")

    fun build(
        courses: List<Course>,
        homework: List<HomeworkEntity>,
        subjects: List<SubjectGrades>,
        lastSyncAt: Long?,
        paletteKey: String,
        now: Long,
        zone: ZoneId,
    ): WidgetSnapshot {
        val allGrades = subjects.flatMap { it.grades }
        val lastGrade = allGrades.maxByOrNull { it.timestamp }
        val grades = WidgetSnapshot(
            generatedAt = now,
            lastSyncAt = lastSyncAt,
            paletteKey = BetaPalette.fromKey(paletteKey).key,
            nextCourse = null,
            nextHomework = null,
            todayCourseCount = 0,
            todayRemainingCourseCount = 0,
            dueTodayCount = 0,
            dueTomorrowCount = 0,
            activeHomeworkCount = 0,
            averageText = if (allGrades.isEmpty()) null else formatGrade(GradeCalculator.generalAverage(subjects)),
            lastGradeText = lastGrade?.let { "${formatGrade(it.score)} / ${formatGrade(it.scale)}" },
            lastGradeSubject = lastGrade?.subjectId,
            gradeCount = allGrades.size,
            subjectCount = subjects.size,
        )
        return refresh(grades, courses, homework, now, zone)
    }

    /**
     * Time-sensitive figures as of [now]. The stored snapshot is only rebuilt on sync, so each render
     * recomputes courses and homework from the encrypted database rows; grades and palette are kept.
     * When the rows could not be read (null), nothing computed on an earlier Paris day is shown as today's.
     */
    fun refresh(snapshot: WidgetSnapshot, courses: List<Course>?, homework: List<HomeworkEntity>?, now: Long, zone: ZoneId): WidgetSnapshot {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val startOfDay = today.atStartOfDay(zone)
        val todayStart = startOfDay.toInstant().toEpochMilli()
        val tomorrowStart = startOfDay.plusDays(1).toInstant().toEpochMilli()
        val afterTomorrow = startOfDay.plusDays(2).toInstant().toEpochMilli()
        if (courses == null || homework == null) {
            if (Instant.ofEpochMilli(snapshot.generatedAt).atZone(zone).toLocalDate() != today) {
                return snapshot.copy(
                    nextCourse = null, nextHomework = null, todayCourseCount = 0, todayRemainingCourseCount = 0,
                    dueTodayCount = 0, dueTomorrowCount = 0, activeHomeworkCount = 0,
                )
            }
            return snapshot.copy(
                nextCourse = snapshot.nextCourse?.takeIf { it.endAt > now },
                nextHomework = snapshot.nextHomework?.takeIf { it.dueAt >= todayStart },
            )
        }
        val active = homework.filter { it.status !in EXCLUDED_STATUSES && !it.archived && it.dueAt >= todayStart }
            .sortedWith(compareBy<HomeworkEntity> { it.dueAt }.thenBy { it.id })
        val next = courses.filter { !it.cancelled && it.endAt > now }.minByOrNull { it.startAt }
        val todayCourses = courses.filter { !it.cancelled && it.startAt >= todayStart && it.startAt < tomorrowStart }
        return snapshot.copy(
            generatedAt = now,
            nextCourse = next?.let { WidgetCourse(it.id, it.subject, it.startAt, it.endAt, it.room, it.cancelled) },
            nextHomework = active.firstOrNull()?.let { WidgetHomework(it.id, it.title, it.subjectId, it.dueAt) },
            todayCourseCount = todayCourses.size,
            todayRemainingCourseCount = todayCourses.count { it.endAt > now },
            dueTodayCount = active.count { it.dueAt in todayStart until tomorrowStart },
            dueTomorrowCount = active.count { it.dueAt in tomorrowStart until afterTomorrow },
            activeHomeworkCount = active.size,
        )
    }

    fun formatGrade(value: Double): String = String.format(Locale.FRANCE, "%.2f", value).trimEnd('0').trimEnd(',')
}

object WidgetSnapshotCodec {
    fun encode(snapshot: WidgetSnapshot): String = JSONObject().apply {
        put("generatedAt", snapshot.generatedAt)
        snapshot.lastSyncAt?.let { put("lastSyncAt", it) }
        put("paletteKey", snapshot.paletteKey)
        snapshot.nextCourse?.let {
            put("nextCourse", JSONObject().apply {
                put("id", it.id); put("subject", it.subject); put("startAt", it.startAt)
                put("endAt", it.endAt); it.room?.let { room -> put("room", room) }; put("cancelled", it.cancelled)
            })
        }
        snapshot.nextHomework?.let { put("nextHomework", encodeHomework(it)) }
        put("todayCourseCount", snapshot.todayCourseCount)
        put("todayRemainingCourseCount", snapshot.todayRemainingCourseCount)
        put("dueTodayCount", snapshot.dueTodayCount)
        put("dueTomorrowCount", snapshot.dueTomorrowCount)
        put("activeHomeworkCount", snapshot.activeHomeworkCount)
        snapshot.averageText?.let { put("averageText", it) }
        snapshot.lastGradeText?.let { put("lastGradeText", it) }
        snapshot.lastGradeSubject?.let { put("lastGradeSubject", it) }
        put("gradeCount", snapshot.gradeCount)
        put("subjectCount", snapshot.subjectCount)
    }.toString()

    private fun encodeHomework(item: WidgetHomework) = JSONObject().apply {
        put("id", item.id); put("title", item.title); put("subject", item.subject); put("dueAt", item.dueAt)
    }

    private fun decodeHomework(json: JSONObject) =
        WidgetHomework(json.getString("id"), json.getString("title"), json.getString("subject"), json.getLong("dueAt"))

    fun decode(raw: String?): WidgetSnapshot? {
        if (raw.isNullOrBlank()) return null
        return try {
            val json = JSONObject(raw)
            WidgetSnapshot(
                generatedAt = json.getLong("generatedAt"),
                lastSyncAt = if (json.has("lastSyncAt")) json.getLong("lastSyncAt") else null,
                paletteKey = BetaPalette.fromKey(json.getString("paletteKey")).key,
                nextCourse = json.optJSONObject("nextCourse")?.let {
                    WidgetCourse(it.getString("id"), it.getString("subject"), it.getLong("startAt"), it.getLong("endAt"),
                        if (it.has("room")) it.getString("room") else null, it.getBoolean("cancelled"))
                },
                nextHomework = json.optJSONObject("nextHomework")?.let(::decodeHomework),
                todayCourseCount = json.getInt("todayCourseCount"),
                todayRemainingCourseCount = json.getInt("todayRemainingCourseCount"),
                dueTodayCount = json.getInt("dueTodayCount"),
                dueTomorrowCount = json.getInt("dueTomorrowCount"),
                activeHomeworkCount = json.getInt("activeHomeworkCount"),
                averageText = if (json.has("averageText")) json.getString("averageText") else null,
                lastGradeText = if (json.has("lastGradeText")) json.getString("lastGradeText") else null,
                lastGradeSubject = if (json.has("lastGradeSubject")) json.getString("lastGradeSubject") else null,
                gradeCount = json.getInt("gradeCount"),
                subjectCount = json.getInt("subjectCount"),
            )
        } catch (_: Exception) { null }
    }
}
