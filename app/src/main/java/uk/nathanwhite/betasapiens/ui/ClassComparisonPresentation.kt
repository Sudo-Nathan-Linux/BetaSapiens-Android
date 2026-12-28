package uk.nathanwhite.betasapiens.ui

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs
import uk.nathanwhite.betasapiens.domain.ClassComparison
import uk.nathanwhite.betasapiens.domain.ClassComparisonScope.*
import uk.nathanwhite.betasapiens.domain.Grade

internal enum class ComparisonDirection(val marker: String, val wording: String) {
    ABOVE("↑", "Au-dessus"), BELOW("↓", "En dessous"), EQUAL("=", "À la moyenne"),
}

internal data class ClassDifference(val direction: ComparisonDirection, val points: Double) {
    val compact: String get() {
        if (direction == ComparisonDirection.EQUAL) return direction.wording
        val amount = abs(points)
        return (if (points < 0) "−" else "+") + schoolNumber(amount) + if (amount > 1) " pts" else " pt"
    }
}

internal fun classDifference(personal: Double?, mean: Double?): ClassDifference? {
    if (personal?.isFinite() != true || mean?.isFinite() != true) return null
    // Compare the same two-decimal values the student can actually read.
    val roundedPersonal = BigDecimal.valueOf(personal).setScale(2, RoundingMode.HALF_UP)
    val roundedMean = BigDecimal.valueOf(mean).setScale(2, RoundingMode.HALF_UP)
    val delta = roundedPersonal.subtract(roundedMean).toDouble()
    val direction = when { delta > 0 -> ComparisonDirection.ABOVE; delta < 0 -> ComparisonDirection.BELOW; else -> ComparisonDirection.EQUAL }
    return ClassDifference(direction, delta)
}

internal fun cohortLabel(comparison: ClassComparison) = if (comparison.group) "Groupe" else "Classe"

internal class ClassComparisonIndex(rows: List<ClassComparison>) {
    private val byPeriod = rows.filter { it.scope == PERIOD }.associateBy(ClassComparison::period)
    private val bySubject = rows.filter { it.scope == SUBJECT }.groupBy(ClassComparison::period)
        .mapValues { (_, rows) -> rows.associateBy(ClassComparison::subject) }
    private val byGrade = rows.filter { it.scope == EVALUATION }.associateBy(ClassComparison::gradeId)
    private val coveredPeriods = rows.map(ClassComparison::period).toSet()
    val reportPeriods = (byPeriod.keys + bySubject.keys).filter(String::isNotBlank)

    fun period(period: String?) = byPeriod[period]
    fun subject(period: String?, subject: String) = bySubject[period]?.get(subject)
    fun subjects(period: String?) = bySubject[period]?.values.orEmpty()
    fun evaluation(grade: Grade) = byGrade[grade.id]?.takeIf { it.period == grade.period && it.subject == grade.subjectId }
    fun hasData(period: String?) = period in coveredPeriods
}
