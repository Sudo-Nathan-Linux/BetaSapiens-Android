package uk.nathanwhite.betasapiens.data.remote

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import uk.nathanwhite.betasapiens.domain.GradeCalculator
import uk.nathanwhite.betasapiens.domain.SubjectGrades

class GradeReportTest {
    private val feed = JSONObject("""{"data":{"periodes":[
      {"codePeriode":"A001","periode":"Trimestre 1","ensembleMatieres":{"disciplines":[{"codeMatiere":"M","discipline":"Maths","coef":"3,5"},{"codeMatiere":"M","codeSousMatiere":"O","discipline":"Oral","coef":99},{"codeMatiere":"H","discipline":"Histoire","coef":2}]}},
      {"codePeriode":"A002","periode":"Trimestre 2","ensembleMatieres":{"disciplines":[{"codeMatiere":"M","discipline":"Maths","coef":4}]}},
      {"codePeriode":"A999Z","annuel":true,"ensembleMatieres":{"disciplines":[{"codeMatiere":"M","discipline":"Maths","coef":8}]}},
      {"codePeriode":"A003","periode":"Trimestre 3","ensembleMatieres":{"disciplines":[{"codeMatiere":"M","discipline":"Maths","coef":0}]} }
    ],"notes":[
      {"id":1,"devoir":"Calcul","codePeriode":"A001","codeMatiere":"M","codeSousMatiere":"O","date":"2026-09-10","dateSaisie":"2026-09-24","coef":"2,5","valeur":"8","noteSur":"10"},
      {"id":2,"devoir":"Essai","codePeriode":"A001","codeMatiere":"M","coef":1,"valeur":"( 4,5 )","noteSur":"20"},
      {"id":3,"devoir":"Blanc","codePeriode":"A001","codeMatiere":"M","nonSignificatif":true,"coef":3,"valeur":"2","noteSur":"20"},
      {"id":4,"devoir":"Bonus non compté","codePeriode":"A001","codeMatiere":"M","coef":"0,0","valeur":"20","noteSur":"20"},
      {"id":5,"devoir":"Sujet","codePeriode":"A001","codeMatiere":"H","coef":1,"valeur":"10","noteSur":"20"},
      {"id":6,"devoir":"Semestre suivant","codePeriode":"A002","codeMatiere":"M","coef":1,"valeur":"14","noteSur":"20"},
      {"id":7,"devoir":"Sans poids général","codePeriode":"A003","codeMatiere":"M","coef":1,"valeur":"13","noteSur":"20"}
    ]}}""")

    @Test fun parenthesesAndProviderFlagRemainVisibleButDoNotCount() {
        val grades = EcoleDirecteNormalizer.grades(feed).associateBy { it.category }
        assertEquals(4.5, grades.getValue("Essai").score, 0.0)
        assertTrue(grades.getValue("Essai").excluded)
        assertTrue(grades.getValue("Blanc").excluded)
        assertEquals(0.0, grades.getValue("Bonus non compté").coefficient, 0.0)
        assertEquals(16.0, GradeCalculator.subjectAverage(grades.values.filter { it.subjectId == "Maths" && it.period == "Trimestre 1" }), 0.001)
    }

    @Test fun reportLinksSubjectCodesAndPeriodWithoutConfusingTheSubsubjectWeight() {
        val grades = EcoleDirecteNormalizer.grades(feed).associateBy { it.category }
        val math = grades.getValue("Calcul")
        val history = grades.getValue("Sujet")
        assertEquals("Trimestre 1", math.period)
        assertEquals(2.5, math.coefficient, 0.0)
        assertEquals(3.5, math.subjectWeight!!, 0.0)
        assertEquals(4.0, grades.getValue("Semestre suivant").subjectWeight!!, 0.0)
        assertEquals(0.0, grades.getValue("Sans poids général").subjectWeight!!, 0.0)
        assertEquals(2.0, history.subjectWeight!!, 0.0)
        assertEquals(76.0 / 5.5, GradeCalculator.generalAverage(listOf(SubjectGrades(math.subjectId, math.subjectId, math.subjectWeight!!, listOf(math)), SubjectGrades(history.subjectId, history.subjectId, history.subjectWeight!!, listOf(history)))), 0.001)
    }

    @Test fun publicationDateDoesNotReplaceAssessmentDate() {
        val grade = EcoleDirecteNormalizer.grades(feed).first { it.category == "Calcul" }
        assertEquals(14 * 86_400_000L, grade.publishedAt!! - grade.timestamp)
    }

    @Test fun keepsReportedAveragesAndExactPeriodFromGatewayMetadata() {
        val grade = EcoleDirecteNormalizer.grades(JSONObject("""{"code":200,"data":{"notes":[{"id":91,"libelleMatiere":"Maths","codePeriode":"A002","periode":"Trimestre 2","valeur":"(7,5)","noteSur":10,"coef":0,"coefMatiere":3.5,"betaMoyenneMatiereSur20":16.4,"betaMoyenneGeneraleSur20":14.2}]}}""")).single()
        assertEquals("Trimestre 2", grade.period)
        assertEquals(0.0, grade.coefficient, 0.0)
        assertEquals(3.5, grade.subjectWeight!!, 0.0)
        assertEquals(16.4, grade.reportedSubjectAverage!!, 0.0)
        assertEquals(14.2, grade.reportedGeneralAverage!!, 0.0)
        assertTrue(grade.excluded)
    }
}
