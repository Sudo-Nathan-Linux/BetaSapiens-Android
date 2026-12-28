package uk.nathanwhite.betasapiens.domain

import org.junit.Assert.*
import org.junit.Test

class GradeCalculatorTest {
    private val maths = SubjectGrades("maths", "Mathématiques", 1.0, listOf(
        Grade("m1", "maths", 15.0, 20.0, 2.0, "T1", 1L),
        Grade("m2", "maths", 8.0, 10.0, 1.0, "T1", 2L)
    ))

    @Test fun weightedAverageNormalizesDifferentScales() {
        assertEquals(15.333, GradeCalculator.subjectAverage(maths.grades), 0.001)
    }

    @Test fun excludedGradesDoNotAffectAverage() {
        val excluded = maths.grades.map { if (it.id == "m1") it.copy(excluded = true) else it }
        assertEquals(16.0, GradeCalculator.subjectAverage(excluded), 0.001)
    }

    @Test fun simulationSupportsSeveralFictitiousGradesWithoutMixingRealData() {
        val scenario = SimulationScenario("ambitious", "Ambitieux", listOf(
            SimulatedGrade("maths", 18.0, 20.0, 2.0, "T1"),
            SimulatedGrade("maths", 14.0, 20.0, 1.0, "T1")
        ))
        val result = GradeCalculator.simulate(listOf(maths), scenario)
        assertEquals(15.333, result.oldSubjectAverages.getValue("maths"), 0.001)
        assertEquals(16.0, result.newSubjectAverages.getValue("maths"), 0.001)
        assertEquals(0.667, result.subjectVariations.getValue("maths"), 0.001)
        assertTrue(maths.grades.none { it.fictitious })
    }

    @Test fun generalAverageUsesSubjectWeights() {
        val physics = SubjectGrades("physics", "Physique", 2.0, listOf(Grade("p1", "physics", 12.0, 20.0, 1.0, "T1", 1L)))
        assertEquals(13.111, GradeCalculator.generalAverage(listOf(maths, physics)), 0.001)
    }

    @Test fun requiredGradeComputesExactTargetAndExplainsIt() {
        val result = GradeCalculator.requiredGrade(maths.grades, targetAverage = 16.0, futureScale = 20.0, futureCoefficient = 3.0)
        assertTrue(result.possible)
        assertEquals(16.667, result.requiredScore, 0.001)
        assertTrue(result.explanation.contains("coefficient 3"))
    }

    @Test fun impossibleTargetIsReported() {
        val result = GradeCalculator.requiredGrade(maths.grades, 19.5, 20.0, 1.0)
        assertFalse(result.possible)
        assertTrue(result.requiredScore > 20.0)
    }

    @Test fun generalTargetCalculatesTheFutureScoreInTheChosenSubject() {
        val physics = SubjectGrades("physics", "Physique", 1.0, listOf(Grade("p1", "physics", 12.0, 20.0, 1.0, "T1", 1L)))
        val result = GradeCalculator.requiredGradeForGeneralTarget(listOf(maths, physics), "maths", 14.0, 20.0, 2.0)
        assertTrue(result.possible)
        assertEquals(17.0, result.requiredScore, 0.001)
    }

    @Test fun influenceRankingPutsTheHighestWeightedSubjectFirst() {
        val physics = SubjectGrades("physics", "Physique", 3.0, listOf(Grade("p1", "physics", 12.0, 20.0, 1.0, "T1", 1L)))
        assertEquals("physics", GradeCalculator.influenceRanking(listOf(maths, physics)).first().first)
    }

    @Test fun combinationsDistributeRequiredPointsAcrossFutureGrades() {
        val options = GradeCalculator.requiredCombinations(maths.grades, 16.0, 20.0, listOf(1.0, 2.0))
        assertTrue(options.isNotEmpty())
        assertTrue(options.all { it.scores.size == 2 })
        assertTrue(options.any { it.scores.all { score -> score in 0.0..20.0 } })
    }
}
