package uk.nathanwhite.betasapiens.data.remote

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GradePeriodEnricherTest {
    private fun payload(parametrage: JSONObject = JSONObject(), subjectAverage: String = "15,2", general: String = "14,5") = JSONObject()
        .put("code", 200)
        .put("data", JSONObject()
            .put("parametrage", parametrage)
            .put("periodes", JSONArray()
                .put(JSONObject()
                    .put("idPeriode", "A001").put("codePeriode", "A001").put("periode", "Trimestre 1")
                    .put("dateDebut", "2026-09-01").put("dateFin", "2026-11-30")
                    .put("ensembleMatieres", JSONObject()
                        .put("moyenneGenerale", general)
                        .put("disciplines", JSONArray()
                            .put(JSONObject().put("codeMatiere", "MATHS").put("discipline", "Mathématiques").put("moyenne", subjectAverage).put("coef", 3))
                            .put(JSONObject().put("codeMatiere", "MATHS").put("codeSousMatiere", "ALG").put("sousMatiere", true).put("moyenne", "1")))))
                .put(JSONObject()
                    .put("idPeriode", "A002").put("codePeriode", "A002").put("periode", "Trimestre 2")
                    .put("dateDebut", "2026-12-01").put("dateFin", "2027-03-01")
                    .put("ensembleMatieres", JSONObject().put("disciplines", JSONArray()))))
            .put("notes", JSONArray()
                .put(JSONObject().put("id", 1).put("codeMatiere", "MATHS").put("devoir", "Calcul").put("valeur", "15")
                    .put("noteSur", "20").put("coef", "2").put("date", "2026-10-10").put("codePeriode", "A001"))
                .put(JSONObject().put("id", 2).put("codeMatiere", "MATHS").put("devoir", "Test").put("valeur", "(8)")
                    .put("noteSur", "20").put("coef", "0").put("date", "2026-10-12"))))

    private fun notes(enriched: JSONObject) = enriched.getJSONObject("data").getJSONArray("notes")

    @Test fun `published averages, coefficients and terms are attached to each note`() {
        val notes = notes(GradePeriodEnricher.enrich(payload()))
        val first = notes.getJSONObject(0)
        assertEquals(15.2, first.getDouble("betaMoyenneMatiereSur20"), 1e-9)
        assertEquals(14.5, first.getDouble("betaMoyenneGeneraleSur20"), 1e-9)
        assertEquals(3.0, first.getDouble("coefMatiere"), 1e-9)
        assertEquals(2.0, first.getDouble("coef"), 1e-9)
        assertEquals("Trimestre 1", first.getString("periode"))
        assertEquals("Mathématiques", first.getString("libelleMatiere"))
        assertFalse(first.getBoolean("nonSignificatif"))
        val second = notes.getJSONObject(1)
        assertEquals("term resolved from the date", "A001", second.getString("codePeriode"))
        assertTrue("parenthesised note is excluded", second.getBoolean("nonSignificatif"))
        assertEquals("a zero coefficient is kept, never replaced", 0.0, second.getDouble("coef"), 0.0)
    }

    @Test fun `the normalizer reads the reported averages`() {
        val grades = EcoleDirecteNormalizer.grades(GradePeriodEnricher.enrich(payload()))
        assertEquals(2, grades.size)
        grades.forEach {
            assertEquals(15.2, it.reportedSubjectAverage!!, 1e-9)
            assertEquals(14.5, it.reportedGeneralAverage!!, 1e-9)
            assertEquals("Trimestre 1", it.period)
        }
        assertTrue(grades.single { it.score == 8.0 }.excluded)
    }

    @Test fun `averages published on another scale are shown on 20`() {
        val note = notes(GradePeriodEnricher.enrich(payload(JSONObject().put("moyenneSur", 10), subjectAverage = "7,5", general = "6"))).getJSONObject(0)
        assertEquals(15.0, note.getDouble("betaMoyenneMatiereSur20"), 1e-9)
        assertEquals(12.0, note.getDouble("betaMoyenneGeneraleSur20"), 1e-9)
    }

    @Test fun `averages hidden by the school are never exposed`() {
        val hidden = notes(GradePeriodEnricher.enrich(payload(JSONObject().put("affichageMoyenne", false)))).getJSONObject(0)
        assertFalse(hidden.has("betaMoyenneMatiereSur20"))
        assertFalse(hidden.has("betaMoyenneGeneraleSur20"))
        val noGeneral = notes(GradePeriodEnricher.enrich(payload(JSONObject().put("moyenneGenerale", false)))).getJSONObject(0)
        assertTrue(noGeneral.has("betaMoyenneMatiereSur20"))
        assertFalse(noGeneral.has("betaMoyenneGeneraleSur20"))
        val grades = EcoleDirecteNormalizer.grades(GradePeriodEnricher.enrich(payload(JSONObject().put("affichageMoyenne", false))))
        assertNull(grades.first().reportedSubjectAverage)
    }

    @Test fun `a non-success envelope is returned untouched`() {
        val refused = JSONObject().put("code", 520).put("data", JSONObject().put("notes", JSONArray().put(JSONObject().put("valeur", "1"))))
        assertEquals(refused.toString(), GradePeriodEnricher.enrich(refused).toString())
    }
}
