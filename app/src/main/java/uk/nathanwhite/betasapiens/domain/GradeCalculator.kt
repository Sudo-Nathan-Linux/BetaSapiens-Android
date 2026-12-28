package uk.nathanwhite.betasapiens.domain

import kotlin.math.max

object GradeCalculator {
    fun subjectAverage(grades: List<Grade>): Double {
        val included = grades.filter { !it.excluded && it.scale > 0.0 && it.coefficient > 0.0 }
        val coefficients = included.sumOf { it.coefficient }
        if (coefficients == 0.0) return 0.0
        return included.sumOf { it.score / it.scale * 20.0 * it.coefficient } / coefficients
    }

    fun generalAverage(subjects: List<SubjectGrades>): Double {
        val active = subjects.filter { it.weight > 0.0 && it.grades.any { grade -> !grade.excluded && grade.coefficient > 0.0 && grade.scale > 0.0 } }
        val weights = active.sumOf { it.weight }
        if (weights == 0.0) return 0.0
        return active.sumOf { subjectAverage(it.grades) * it.weight } / weights
    }

    fun simulate(subjects: List<SubjectGrades>, scenario: SimulationScenario): SimulationResult {
        val old = subjects.associate { it.id to subjectAverage(it.grades) }
        val augmented = subjects.map { subject ->
            val simulated = scenario.grades.filter { it.subjectId == subject.id }.mapIndexed { index, grade ->
                Grade("simulation:${scenario.id}:$index", grade.subjectId, grade.score, grade.scale, grade.coefficient, grade.period, Long.MAX_VALUE - index, grade.category, fictitious = true)
            }
            subject.copy(grades = subject.grades + simulated)
        }
        val updated = augmented.associate { it.id to subjectAverage(it.grades) }
        return SimulationResult(old, updated, updated.mapValues { (id, value) -> value - old.getValue(id) }, generalAverage(subjects), generalAverage(augmented))
    }

    fun requiredGrade(grades: List<Grade>, targetAverage: Double, futureScale: Double, futureCoefficient: Double): RequiredGradeResult {
        require(futureScale > 0.0 && futureCoefficient > 0.0)
        val included = grades.filter { !it.excluded && it.scale > 0.0 && it.coefficient > 0.0 }
        val currentCoefficient = included.sumOf { it.coefficient }
        val currentPoints = included.sumOf { it.score / it.scale * 20.0 * it.coefficient }
        val requiredOnTwenty = (targetAverage * (currentCoefficient + futureCoefficient) - currentPoints) / futureCoefficient
        val requiredScore = requiredOnTwenty / 20.0 * futureScale
        val possible = requiredScore in 0.0..futureScale
        val explanation = "Somme actuelle ${format(currentPoints)} pour ${format(currentCoefficient)} coefficients ; avec une note coefficient ${format(futureCoefficient)}, il faut ${format(requiredScore)}/${format(futureScale)} pour viser ${format(targetAverage)}."
        return RequiredGradeResult(possible, max(0.0, requiredScore), explanation)
    }

    fun requiredGradeForGeneralTarget(
        subjects: List<SubjectGrades>,
        futureSubjectId: String,
        targetGeneralAverage: Double,
        futureScale: Double,
        futureCoefficient: Double,
    ): RequiredGradeResult {
        val targetSubject = subjects.firstOrNull { it.id == futureSubjectId }
            ?: return RequiredGradeResult(false, Double.NaN, "Matière introuvable.")
        val active = subjects.filter { it.weight > 0.0 }
        val totalWeight = active.sumOf { it.weight }
        val otherPoints = active.filterNot { it.id == futureSubjectId }.sumOf { subjectAverage(it.grades) * it.weight }
        val requiredSubjectAverage = (targetGeneralAverage * totalWeight - otherPoints) / targetSubject.weight
        val result = requiredGrade(targetSubject.grades, requiredSubjectAverage, futureScale, futureCoefficient)
        return result.copy(explanation = "Pour viser ${format(targetGeneralAverage)} de moyenne générale, ${targetSubject.name} doit atteindre ${format(requiredSubjectAverage)}. ${result.explanation}")
    }

    fun influenceRanking(subjects: List<SubjectGrades>): List<Pair<String, Double>> {
        val totalWeight = subjects.filter { it.weight > 0.0 }.sumOf { it.weight }
        if (totalWeight == 0.0) return emptyList()
        return subjects.filter { it.weight > 0.0 }.map { it.id to it.weight / totalWeight }.sortedByDescending { it.second }
    }

    fun requiredCombinations(grades: List<Grade>, targetAverage: Double, scale: Double, coefficients: List<Double>): List<RequiredCombination> {
        if (coefficients.isEmpty() || coefficients.any { it <= 0.0 } || scale <= 0.0) return emptyList()
        val totalFutureCoefficient = coefficients.sum()
        val equal = requiredGrade(grades, targetAverage, scale, totalFutureCoefficient).requiredScore
        val results = mutableListOf(RequiredCombination(coefficients.map { equal }, coefficients))
        if (coefficients.size >= 2) {
            for (delta in listOf(-2.0, -1.0, 1.0, 2.0)) {
                val scores = MutableList(coefficients.size) { equal }
                scores[0] = equal + delta
                scores[1] = equal - delta * coefficients[0] / coefficients[1]
                if (scores.all { it in 0.0..scale }) results += RequiredCombination(scores, coefficients)
            }
        }
        return results.distinctBy { it.scores.map { score -> format(score) } }
    }

    private fun format(value: Double) = "%.2f".format(java.util.Locale.FRANCE, value)
}
