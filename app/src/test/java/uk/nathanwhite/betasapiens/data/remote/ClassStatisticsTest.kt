package uk.nathanwhite.betasapiens.data.remote

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import uk.nathanwhite.betasapiens.domain.ClassComparisonScope.*

class ClassStatisticsTest {
    private fun payload() = JSONObject("""
      {"code":200,"data":{
        "parametrage":{"moyenneSur":40,"moyenneRang":true,"affichageMoyenneDevoir":true},
        "periodes":[
          {"idPeriode":"A01","codePeriode":"T1","periode":"Trimestre 1","cloture":true,"ensembleMatieres":{
            "moyenneGenerale":"28,5","moyenneClasse":"26,0","moyenneMin":"14,5","moyenneMax":37,"disciplines":[
              {"codeMatiere":"M","sousMatiere":true,"discipline":"Géométrie","moyenneClasse":0},
              {"codeMatiere":"M","discipline":"Mathématiques","moyenne":32,"moyenneClasse":"29,5","moyenneMin":16,"moyenneMax":39,"rang":5,"effectif":28},
              {"codeMatiere":"A","discipline":"Allemand","moyenne":24,"moyenneClasse":30,"groupeMatiere":true}
            ]}},
          {"codePeriode":"T2","periode":"Trimestre 2","ensembleMatieres":{"moyenneGenerale":22,"moyenneClasse":25,"disciplines":[
            {"codeMatiere":"M","discipline":"Mathématiques","moyenne":22,"moyenneClasse":25,"moyenneMin":0,"moyenneMax":40}
          ]}}
        ],
        "notes":[
          {"id":1,"codePeriode":"T1","codeMatiere":"M","libelleMatiere":"Maths","devoir":"Calcul","valeur":"8","noteSur":"10","moyenneClasse":"6,25","minClasse":"1,25","maxClasse":"9,5"},
          {"id":2,"codePeriode":"T2","codeMatiere":"M","libelleMatiere":"Maths","devoir":"Fonctions","valeur":"11","noteSur":"20","nonSignificatif":true,"moyenneClasse":"13,5","minClasse":"-5","maxClasse":"--"},
          {"id":3,"codePeriode":"T2","codeMatiere":"M","libelleMatiere":"Maths","devoir":"Sans comparaison","valeur":"10","noteSur":"20"}
        ]
      }}
    """.trimIndent())

    private fun settings(payload: JSONObject) = payload.getJSONObject("data").getJSONObject("parametrage")

    @Test fun evaluationSubjectAndPeriodUseTheirOwnScaleAndNeverInheritMissingBounds() {
        val result = EcoleDirecteNormalizer.gradeSnapshot(payload())
        val evaluation = result.comparisons.first { it.scope == EVALUATION && it.period == "Trimestre 1" }
        assertEquals(result.grades.first().id, evaluation.gradeId)
        assertEquals(12.5, evaluation.mean!!, 0.0)
        assertEquals(2.5, evaluation.min!!, 0.0)
        assertEquals(19.0, evaluation.max!!, 0.0)
        val report = result.comparisons.first { it.scope == PERIOD && it.period == "Trimestre 1" }
        assertEquals(13.0, report.mean!!, 0.0)
        assertEquals(14.25, report.personal!!, 0.0)
        assertEquals(7.25, report.min!!, 0.0)
        val subjects = result.comparisons.filter { it.scope == SUBJECT }
        val math = subjects.single { it.subject == "Mathématiques" && it.period == "Trimestre 1" }
        assertEquals(14.75, math.mean!!, 0.0)
        assertEquals(5, math.rank)
        assertEquals(12.5, subjects.single { it.subject == "Mathématiques" && it.period == "Trimestre 2" }.mean!!, 0.0)
        assertTrue(subjects.single { it.subject == "Allemand" }.group)
        val other = result.comparisons.single { it.scope == EVALUATION && it.period == "Trimestre 2" }
        assertNull(other.min)
        assertNull(other.max)
        assertEquals(2, result.comparisons.count { it.scope == EVALUATION })
    }

    @Test fun explicitVisibilityFlagsAndClosedPeriodRuleOmitValuesFromCache() {
        val input = payload()
        settings(input).put("moyenneClasse", false).put("moyenneMax", "non").put("moyenneRang", false)
            .put("moyenneUniquementPeriodeCloture", true).put("affichageMoyenneDevoir", false)
        val found = EcoleDirecteNormalizer.gradeSnapshot(input).comparisons
        assertTrue(found.isNotEmpty())
        assertTrue(found.all { it.scope != EVALUATION && it.period == "Trimestre 1" && it.mean == null && it.max == null && it.rank == null })
        settings(input).put("affichageMoyenne", false)
        assertTrue(EcoleDirecteNormalizer.gradeSnapshot(input).comparisons.isEmpty())
    }

    @Test fun invalidRangesAndAmbiguousPeriodLabelsCannotLookLikeClassDistribution() {
        val input = payload()
        val data = input.getJSONObject("data")
        val note = data.getJSONArray("notes").getJSONObject(0)
        note.put("minClasse", "9").put("maxClasse", "2")
        val periods = data.getJSONArray("periodes")
        periods.getJSONObject(1).put("periode", "Trimestre 1")
        val found = EcoleDirecteNormalizer.gradeSnapshot(input).comparisons
        assertTrue(found.all { it.scope == EVALUATION })
        val first = found.first()
        assertEquals(12.5, first.mean!!, 0.0)
        assertNull(first.min)
        assertNull(first.max)
    }

    @Test fun reportColumnSettingsDoNotSuppressSeparatelyPublishedEvaluationStatistics() {
        val input = payload()
        settings(input).put("affichageMoyenne", false).put("moyenneClasse", false)
            .put("moyenneMin", false).put("moyenneMax", false).put("affichageMoyenneDevoir", true)
        val found = EcoleDirecteNormalizer.gradeSnapshot(input).comparisons
        assertTrue(found.all { it.scope == EVALUATION })
        val evaluation = found.single { it.period == "Trimestre 1" }
        assertEquals(12.5, evaluation.mean!!, 0.0)
        assertEquals(2.5, evaluation.min!!, 0.0)
        assertEquals(19.0, evaluation.max!!, 0.0)
    }

    @Test fun evaluationWithMissingPermissionOrUnpublishedMeanHasNoComparison() {
        val input = payload()
        settings(input).remove("affichageMoyenneDevoir")
        assertTrue(EcoleDirecteNormalizer.gradeSnapshot(input).comparisons.none { it.scope == EVALUATION })
        settings(input).put("affichageMoyenneDevoir", true)
        val data = input.getJSONObject("data")
        val note = data.getJSONArray("notes").getJSONObject(0)
        note.remove("moyenneClasse")
        assertTrue(EcoleDirecteNormalizer.gradeSnapshot(input).comparisons.none { it.scope == EVALUATION && it.period == "Trimestre 1" })
        note.put("moyenneClasse", "0")
        assertTrue(EcoleDirecteNormalizer.gradeSnapshot(input).comparisons.none { it.scope == EVALUATION && it.period == "Trimestre 1" })
    }

    @Test fun evaluationOmitsZeroPlaceholdersButKeepsPublishedReportZero() {
        val input = payload()
        val note = input.getJSONObject("data").getJSONArray("notes").getJSONObject(0)
        note.put("minClasse", "0").put("maxClasse", 0)
        val found = EcoleDirecteNormalizer.gradeSnapshot(input).comparisons
        val evaluation = found.single { it.scope == EVALUATION && it.period == "Trimestre 1" }
        assertNull(evaluation.min)
        assertNull(evaluation.max)
        assertEquals(0.0, found.single { it.scope == SUBJECT && it.period == "Trimestre 2" }.min!!, 0.0)
    }
}
