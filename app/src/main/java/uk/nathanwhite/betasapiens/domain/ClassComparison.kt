package uk.nathanwhite.betasapiens.domain

internal enum class ClassComparisonScope { PERIOD, SUBJECT, EVALUATION }

/** Published distribution for exactly one report, subject, or assessment. All marks are /20. */
internal data class ClassComparison(
    val scope: ClassComparisonScope,
    val period: String,
    val subject: String = "",
    val gradeId: String = "",
    val mean: Double?,
    val min: Double?,
    val max: Double?,
    val personal: Double? = null,
    val rank: Int? = null,
    val group: Boolean = false,
)

internal data class GradeSnapshot(val grades: List<Grade>, val comparisons: List<ClassComparison>)
