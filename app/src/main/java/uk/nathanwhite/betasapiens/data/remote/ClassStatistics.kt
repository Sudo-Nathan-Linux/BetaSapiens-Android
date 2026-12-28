package uk.nathanwhite.betasapiens.data.remote

import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject
import uk.nathanwhite.betasapiens.domain.ClassComparison
import uk.nathanwhite.betasapiens.domain.ClassComparisonScope
import uk.nathanwhite.betasapiens.domain.ClassComparisonScope.*
import uk.nathanwhite.betasapiens.domain.Grade

/** Only anonymous aggregates from the authorised notes response; never individual peer marks. */
internal class ClassStatistics private constructor(private val data: JSONObject) {
    private val settings = data.optJSONObject("parametrage") ?: JSONObject()
    private val reportScale = if (settings.has("moyenneSur")) decimal(settings.opt("moyenneSur")) else 20.0
    private val knownNotes = (objects(data.optJSONArray("notes")) + objects(data.optJSONArray("disciplines"))
        .flatMap { objects(it.optJSONArray("notes")) }).toSet()

    fun evaluation(note: JSONObject, grade: Grade): ClassComparison? {
        if (note !in knownNotes || flag(settings.opt("affichageMoyenneDevoir")) != true || !allowed("affichageNote")) return null
        if (flag(note.opt("enLettre")) == true) return null
        return statistics(note, grade.scale, EVALUATION, grade.period, grade.subjectId, grade.id)
    }

    fun reports(): List<ClassComparison> {
        if (!allowed("affichageMoyenne")) return emptyList()
        val scale = reportScale?.takeIf { it > 0 } ?: return emptyList()
        val periods = objects(data.optJSONArray("periodes")).groupBy(::label)
        return buildList {
            for ((period, records) in periods) {
                // The app groups notes by label, so do not attach results to an ambiguous label.
                if (period.isBlank() || records.size != 1) continue
                val record = records.single()
                if (flag(settings.opt("moyenneUniquementPeriodeCloture")) == true && flag(record.opt("cloture")) != true) continue
                if (flag(record.opt("annuel")) == true && !allowed("moyennePeriodeAnnuelle")) continue
                if (flag(record.opt("examenBlanc")) == true && !allowed("moyennePeriodeHorsP")) continue
                val report = record.optJSONObject("ensembleMatieres") ?: continue
                if (allowed("moyenneGenerale")) statistics(report, scale, PERIOD, period)?.let(::add)
                val subjects = objects(report.optJSONArray("disciplines"))
                    .filter { flag(it.opt("sousMatiere")) != true && text(it, "codeSousMatiere").isEmpty() }
                    .groupBy { text(it, "discipline", "libelleMatiere", "matiere", "subject") }
                for ((name, candidates) in subjects) {
                    if (name.isBlank() || candidates.size != 1) continue
                    statistics(candidates.single(), scale, SUBJECT, period, name)?.let(::add)
                }
            }
        }
    }

    private fun statistics(row: JSONObject, scale: Double, scope: ClassComparisonScope, period: String,
        subject: String = "", gradeId: String = ""): ClassComparison? {
        if (scale <= 0 || !scale.isFinite()) return null
        fun mark(key: String) = decimal(row.opt(key))?.takeIf { it in 0.0..scale }?.let { it / scale * 20.0 }
        // The evaluation card uses affichageMoyenneDevoir, not the bulletin's column switches.
        val evaluation = scope == EVALUATION
        fun evaluationMark(key: String) = mark(key)?.takeIf { it > 0.0 }
        // The student evaluation view treats zero here as indistinguishable from unavailable.
        // Do not display evaluation bounds when the mean itself isn't displayed by the provider.
        val mean = if (evaluation) evaluationMark("moyenneClasse") ?: return null
            else if (allowed("moyenneClasse")) mark("moyenneClasse") else null
        var min = if (evaluation) evaluationMark("minClasse") else if (allowed("moyenneMin")) mark("moyenneMin") else null
        var max = if (evaluation) evaluationMark("maxClasse") else if (allowed("moyenneMax")) mark("moyenneMax") else null
        if (min != null && max != null && min > max) { min = null; max = null }
        // Rounded reports can differ by one hundredth even for identical marks.
        if (mean != null && min != null && min - mean > 0.01) min = null
        if (mean != null && max != null && mean - max > 0.01) max = null
        val rank = if (scope == SUBJECT && flag(settings.opt("moyenneRang")) == true)
            decimal(row.opt("rang"))?.takeIf { it in 1.0..Int.MAX_VALUE.toDouble() && it % 1.0 == 0.0 }?.toInt() else null
        if (mean == null && min == null && max == null && rank == null) return null
        val personal = when (scope) {
            PERIOD -> mark("moyenneGenerale")
            SUBJECT -> if (allowed("moyenneEleve") && allowed("moyenneEleveDansMoyenne")) mark("moyenne") else null
            EVALUATION -> null
        }
        return ClassComparison(scope, period, subject, gradeId, mean, min, max, personal, rank,
            group = scope == SUBJECT && (flag(row.opt("groupeMatiere")) == true || flag(row.opt("displayMoyenneGroupeMatiere")) == true))
    }

    private fun allowed(key: String) = flag(settings.opt(key)) != false

    companion object {
        fun from(payload: JSONObject): ClassStatistics? {
            if (payload.opt("success") == false || (payload.has("code") && EcoleDirecteProtocol.code(payload) != 200)) return null
            return payload.optJSONObject("data")?.let(::ClassStatistics)
        }
        private val numeric = Regex("^[+-]?(?:\\d+(?:\\.\\d*)?|\\.\\d+)$")
        private fun decimal(value: Any?): Double? = when (value) {
            is Number -> value.toDouble().takeIf(Double::isFinite)
            is String -> value.trim().replace(',', '.').takeIf(numeric::matches)?.toDoubleOrNull()?.takeIf(Double::isFinite)
            else -> null
        }
        private fun flag(value: Any?): Boolean? = when (value) {
            is Boolean -> value
            is Number -> when (value.toDouble()) { 0.0 -> false; 1.0 -> true; else -> null }
            is String -> when (value.trim().lowercase(Locale.ROOT)) { "0", "false", "non" -> false; "1", "true", "oui" -> true; else -> null }
            else -> null
        }
        private fun objects(value: JSONArray?): List<JSONObject> = (0 until (value?.length() ?: 0)).mapNotNull { value?.optJSONObject(it) }
        private fun text(row: JSONObject, vararg keys: String): String = keys.firstNotNullOfOrNull { key ->
            (row.opt(key) as? String)?.trim()?.takeIf(String::isNotEmpty)
        }.orEmpty()
        private fun label(row: JSONObject) = text(row, "periode", "libellePeriode", "nomPeriode", "period", "codePeriode", "idPeriode")
    }
}
