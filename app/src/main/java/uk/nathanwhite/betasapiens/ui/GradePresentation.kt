package uk.nathanwhite.betasapiens.ui

import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale
import uk.nathanwhite.betasapiens.data.remote.AuthFailureKind
import uk.nathanwhite.betasapiens.domain.Grade
import uk.nathanwhite.betasapiens.domain.GradeCalculator

private val detailDateFormat = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.FRENCH)

/** Left-to-right order of the note chips under a subject: evaluation date, then stable id. */
internal fun noteChipOrder(rows: List<GradeFeedRow>): List<GradeFeedRow> =
    rows.sortedWith(compareBy<GradeFeedRow> { it.grade.timestamp.takeIf { t -> t > 0 } ?: it.displayDate }.thenBy { it.grade.id })

/** One merged accessibility sentence per chip, so TalkBack reads a note as one item. */
internal fun gradeChipDescription(row: GradeFeedRow): String {
    val grade = row.grade
    val mark = schoolNumber(grade.score / grade.scale * 20.0)
    return buildList {
        add(grade.category ?: "Évaluation")
        add("$mark sur 20")
        add("coefficient ${schoolNumber(grade.coefficient)}")
        if (!grade.countsInAverage()) add("hors moyenne")
        if (row.recent) add("récente")
    }.joinToString(", ")
}

/** Content of the grade bottom sheet, computed without Compose so it can be tested. */
internal data class GradeDetailFacts(
    val subject: String,
    val title: String,
    val mark: String,
    val countsInAverage: Boolean,
    val metadata: List<Pair<String, String>>,
    val notes: List<String>,
    val comment: String?,
) {
    /** Single sentence for the hero, read once by TalkBack. */
    val heroDescription: String
        get() = "$subject, $title, $mark sur 20" + if (countsInAverage) "" else ", ne compte pas dans la moyenne"
}

internal fun gradeDetailFacts(row: GradeFeedRow): GradeDetailFacts {
    val grade = row.grade
    val sameTerm = row.subject.grades.filter { it.period == grade.period }
    val weight = grade.subjectWeight ?: sameTerm.firstNotNullOfOrNull { it.subjectWeight }
    val average = sameTerm.firstNotNullOfOrNull { it.reportedSubjectAverage }
        ?: GradeCalculator.subjectAverage(sameTerm).takeIf { sameTerm.any(Grade::countsInAverage) }
    fun day(at: Long) = Instant.ofEpochMilli(at).atZone(parisZone).format(detailDateFormat).capitalizeFrench()
    val metadata = buildList {
        if (grade.timestamp > 0) add("Date" to day(grade.timestamp))
        grade.publishedAt?.takeIf { it > 0 && it != grade.timestamp }?.let { add("Publiée" to day(it)) }
        add("Coefficient" to schoolNumber(grade.coefficient))
        add("Coef. matière" to (weight?.let(::schoolNumber) ?: "non communiqué"))
        grade.period.takeIf(String::isNotBlank)?.let { add("Période" to it) }
        average?.let { add("Moyenne matière" to "${schoolNumber(it)} / 20") }
    }
    val notes = buildList {
        if (grade.excluded) add("Note entre parenthèses : elle ne compte pas dans la moyenne.")
        else if (grade.coefficient == 0.0) add("Coefficient nul : sans effet sur la moyenne.")
        if (grade.scale != 20.0) add("Note d’origine : ${gradeScoreText(grade)}")
    }
    return GradeDetailFacts(
        subject = row.subject.name,
        title = grade.category ?: "Évaluation",
        mark = gradeEvaluationMark(grade),
        countsInAverage = grade.countsInAverage(),
        metadata = metadata,
        notes = notes,
        comment = grade.comment?.takeIf(String::isNotBlank),
    )
}

/** The five root tabs share one compact header of fixed height; only its content differs. */
internal object TabHeaderSpec {
    const val HEIGHT_DP = 56

    enum class Kind { TITLE, TERM_SELECTOR, SEARCH }

    fun kind(destination: AppDestination): Kind? = when (destination) {
        AppDestination.HOME, AppDestination.MORE -> Kind.TITLE
        AppDestination.GRADES -> Kind.TERM_SELECTOR
        AppDestination.HOMEWORK, AppDestination.TIMETABLE -> Kind.SEARCH
        else -> null
    }

    /** Notes deliberately has no title: the term selector is its header. */
    fun title(destination: AppDestination): String? = if (kind(destination) == Kind.TITLE) destination.label else null

    /** Secondary screens keep a regular top app bar with a back arrow. */
    fun usesTopAppBar(destination: AppDestination): Boolean = kind(destination) == null
}

/** Short heading above a sign-in error, so the three main causes are told apart at a glance. */
internal fun loginErrorTitle(kind: AuthFailureKind?): String = when (kind) {
    AuthFailureKind.INVALID_CREDENTIALS -> "Identifiants refusés"
    AuthFailureKind.NETWORK -> "Problème de connexion"
    AuthFailureKind.MFA_UNSUPPORTED, AuthFailureKind.MFA_REJECTED, AuthFailureKind.MFA_EXPIRED -> "Vérification ÉcoleDirecte"
    AuthFailureKind.PROVIDER_REFUSED -> "Accès refusé par ÉcoleDirecte"
    AuthFailureKind.PROVIDER_UNAVAILABLE -> "ÉcoleDirecte indisponible"
    AuthFailureKind.ACCOUNT_MISMATCH -> "Autre compte détecté"
    AuthFailureKind.LOCAL, null -> "Connexion impossible"
}
