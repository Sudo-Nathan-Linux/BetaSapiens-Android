package uk.nathanwhite.betasapiens.ui

import java.text.Normalizer
import java.util.Locale
import uk.nathanwhite.betasapiens.domain.Course
import uk.nathanwhite.betasapiens.domain.GradeCalculator
import uk.nathanwhite.betasapiens.domain.Grade
import uk.nathanwhite.betasapiens.domain.SubjectGrades

private val spaces = Regex("[\\s\\p{Z}]+")

internal fun homeworkDisplayText(title: String, description: String): Pair<String, String?> {
    val heading = title.trim()
    val body = description.trim()
    val a = heading.replace(spaces, " ")
    val b = body.replace(spaces, " ")
    return when {
        a.isEmpty() -> body to null
        a.equals(b, ignoreCase = true) -> heading to null
        heading.length == 240 && b.startsWith(a, ignoreCase = true) -> body to null
        else -> heading to body.ifBlank { null }
    }
}

internal data class GradeFeedRow(val subject: SubjectGrades, val grade: Grade, val displayDate: Long, val recent: Boolean)

internal fun gradeFeed(subjects: List<SubjectGrades>, detected: Map<String, Long>, now: Long, period: String? = null): List<GradeFeedRow> =
    subjects.flatMap { subject ->
        subject.grades.filter { period == null || it.period == period }.map { grade ->
            val date = maxOf(grade.publishedAt ?: grade.timestamp, detected[grade.id] ?: 0L)
            GradeFeedRow(subject, grade, date, date > 0 && now - date in 0..7 * 86_400_000L)
        }
    }.sortedWith(compareByDescending<GradeFeedRow> { it.displayDate }.thenByDescending { it.grade.timestamp }.thenBy { it.grade.id })

internal fun subjectsForPeriod(subjects: List<SubjectGrades>, period: String): List<SubjectGrades> = subjects.mapNotNull { subject ->
    val grades = subject.grades.filter { it.period == period }
    if (grades.isEmpty()) null else subject.copy(weight = grades.firstNotNullOfOrNull { it.subjectWeight } ?: 1.0, grades = grades)
}

internal fun gradeScoreText(grade: Grade): String = "${schoolNumber(grade.score)} / ${schoolNumber(grade.scale)}".let {
    if (grade.excluded) "($it)" else it
}

internal fun schoolNumber(value: Double): String = String.format(Locale.FRANCE, "%.2f", value).trimEnd('0').trimEnd(',')
internal fun Grade.countsInAverage(): Boolean = !excluded && coefficient > 0 && scale > 0

internal data class TermSection(val subject: SubjectGrades, val weight: Double?, val average: Double?, val rows: List<GradeFeedRow>)

internal fun termSections(rows: List<GradeFeedRow>, term: String): List<TermSection> = rows.asSequence()
    .filter { it.grade.period == term }
    .groupBy { it.subject.id }
    .values.map { group ->
        val grades = group.map(GradeFeedRow::grade)
        TermSection(group.first().subject, grades.firstNotNullOfOrNull { it.subjectWeight },
            grades.firstNotNullOfOrNull { it.reportedSubjectAverage }
                ?: GradeCalculator.subjectAverage(grades).takeIf { grades.any(Grade::countsInAverage) }, group)
    }.sortedWith(compareByDescending<TermSection> { it.rows.any(GradeFeedRow::recent) }
        .thenBy { schoolSearchText(it.subject.name) })

private val marks = Regex("\\p{M}+")
private fun schoolSearchText(value: String) = Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD)
    .replace(marks, "")

internal fun searchCourses(courses: List<Course>, query: String): List<Course> {
    val terms = schoolSearchText(query).split(spaces).filter(String::isNotBlank)
    return courses.filter { course ->
        val searchable = schoolSearchText(listOfNotNull(course.subject, course.room, course.teacher).joinToString(" "))
        terms.all(searchable::contains)
    }.sortedBy(Course::startAt)
}


internal fun gradeEvaluationMark(grade: Grade): String = schoolNumber(grade.score / grade.scale * 20.0).let { if (grade.excluded) "($it)" else it }
internal fun gradeEvaluationCoefficient(grade: Grade): String = "(${schoolNumber(grade.coefficient)})"

internal fun periodOverallAverage(subjects: List<SubjectGrades>): Double? =
    subjects.asSequence().flatMap { it.grades.asSequence() }.mapNotNull { it.reportedGeneralAverage }.firstOrNull()
        ?: GradeCalculator.generalAverage(subjects).takeIf { subjects.any { it.weight > 0 && it.grades.any(Grade::countsInAverage) } }

internal fun calendarPageDelta(drag: Float, threshold: Float, week: Boolean): Int = when {
    drag <= -threshold -> if (week) 7 else 1
    drag >= threshold -> if (week) -7 else -1
    else -> 0
}
