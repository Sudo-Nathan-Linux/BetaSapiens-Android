package uk.nathanwhite.betasapiens.data.remote

import java.text.Normalizer
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/**
 * Kotlin port of the gateway's `enrichGradePeriods` (reference/betasapiens-grades.ts), applied to
 * the whole authorised grades envelope (no period filter). It is additive: it links each note to
 * its term and subject, keeps zero coefficients, marks non-significant notes and exposes the
 * provider-published averages on a /20 scale. It never invents a coefficient or replaces a
 * published average with an estimate. Output fields are those [EcoleDirecteNormalizer] reads.
 */
internal object GradePeriodEnricher {
    fun enrich(payload: JSONObject): JSONObject {
        val data = payload.optJSONObject("data") ?: return payload
        if (payload.opt("success") == false) return payload
        if (payload.has("code") && EcoleDirecteProtocol.code(payload) != 200) return payload
        val periods = objects(data.optJSONArray("periodes"))
        val settings = data.optJSONObject("parametrage") ?: JSONObject()
        val scale = number(settings.opt("moyenneSur"))?.takeIf { it > 0 } ?: 20.0
        fun exposed(raw: Any?): Double? = number(raw)?.let { it / scale * 20.0 }

        val index = mutableMapOf<String, JSONObject>()
        for (period in periods) {
            for (key in listOf(periodKey(period), text(period, "idPeriode"), periodName(period))) {
                if (key.isNotEmpty()) index[folded(key)] = period
            }
        }

        fun resolveKey(note: JSONObject, inherited: JSONObject): String {
            val explicit = periodKey(note).ifEmpty { periodKey(inherited) }
            if (explicit.isNotEmpty()) return explicit
            val date = isoDay(text(note, "date", "dateDevoir"))
            if (date.isEmpty()) return ""
            val candidates = periods.filter { p ->
                val start = isoDay(text(p, "dateDebut"))
                val end = isoDay(text(p, "dateFin"))
                !trueFlag(p.opt("annuel")) && !trueFlag(p.opt("examenBlanc")) && start.isNotEmpty() && end.isNotEmpty() &&
                    date >= start && date <= end
            }
            return if (candidates.size == 1) periodKey(candidates[0]) else ""
        }

        fun mapNote(note: JSONObject, inherited: JSONObject, parent: JSONObject?): JSONObject {
            val key = resolveKey(note, inherited)
            val period = index[folded(key)]
            val report = period?.optJSONObject("ensembleMatieres")
            val code = text(note, "codeMatiere").ifEmpty { parent?.let { text(it, "codeMatiere") }.orEmpty() }
            val name = subjectName(note).ifEmpty { parent?.let(::subjectName).orEmpty() }
            val discipline = objects(report?.optJSONArray("disciplines")).firstOrNull { d ->
                !trueFlag(d.opt("sousMatiere")) && text(d, "codeSousMatiere").isEmpty() &&
                    (if (code.isNotEmpty()) text(d, "codeMatiere") == code else name.isNotEmpty() && folded(subjectName(d)) == folded(name))
            }
            val coef = weight(note.opt("coef")) ?: weight(note.opt("coefficient"))
            val subjectCoef = weight(discipline?.opt("coef")) ?: weight(discipline?.opt("coefficient"))
                ?: weight(note.opt("coefMatiere")) ?: weight(note.opt("coefficientMatiere")) ?: weight(parent?.opt("coef"))
            val value = text(note, "valeur", "note", "score").replace(SPACES, "")
            val nonSignificatif = WRAPPED.matches(value) ||
                listOf("nonSignificatif", "horsMoyenne", "excluded").any { trueFlag(note.opt(it)) }
            val averagesShown = !falseFlag(settings.opt("affichageMoyenne"))
            val publishedSubject = if (averagesShown && !falseFlag(settings.opt("moyenneEleveDansMoyenne")) && !falseFlag(settings.opt("moyenneEleve")))
                exposed(discipline?.opt("moyenne")) else null
            val publishedGeneral = if (averagesShown && !falseFlag(settings.opt("moyenneGenerale")))
                exposed(report?.opt("moyenneGenerale")) else null
            val label = if (period != null) periodName(period) else periodName(note).ifEmpty { periodName(inherited) }
            val subject = if (discipline != null) subjectName(discipline).ifEmpty { name } else name

            val out = JSONObject(note.toString())
            coef?.let { out.put("coef", it) }
            subjectCoef?.let { out.put("coefMatiere", it) }
            if (label.isNotEmpty()) out.put("periode", label)
            if (key.isNotEmpty() && text(note, "codePeriode").isEmpty()) out.put("codePeriode", key)
            if (subject.isNotEmpty()) out.put("libelleMatiere", subject)
            out.put("nonSignificatif", nonSignificatif)
            publishedSubject?.let { out.put("betaMoyenneMatiereSur20", it) }
            publishedGeneral?.let { out.put("betaMoyenneGeneraleSur20", it) }
            return out
        }

        fun mapNotes(values: JSONArray?, inherited: JSONObject, parent: JSONObject?): JSONArray =
            JSONArray().apply { objects(values).forEach { put(mapNote(it, inherited, parent)) } }

        val enrichedData = JSONObject(data.toString())
        data.optJSONArray("notes")?.let { enrichedData.put("notes", mapNotes(it, data, null)) }
        data.optJSONArray("disciplines")?.let { disciplines ->
            enrichedData.put("disciplines", JSONArray().apply {
                objects(disciplines).forEach { d ->
                    val inherited = if (periodKey(d).isNotEmpty()) d else data
                    val copy = JSONObject(d.toString())
                    d.optJSONArray("notes")?.let { copy.put("notes", mapNotes(it, inherited, d)) }
                    put(copy)
                }
            })
        }
        return JSONObject(payload.toString()).put("data", enrichedData)
    }

    private val SPACES = Regex("[\\s\\p{Z}]+")
    private val WRAPPED = Regex("^\\([+-]?(?:\\d+(?:[.,]\\d*)?|[.,]\\d+)\\)$")
    private val DECIMAL = Regex("^[+-]?(?:\\d+(?:\\.\\d*)?|\\.\\d+)$")
    private val MARKS = Regex("\\p{M}+")

    private fun objects(array: JSONArray?): List<JSONObject> =
        if (array == null) emptyList() else (0 until array.length()).mapNotNull { array.optJSONObject(it) }

    private fun text(item: JSONObject, vararg keys: String): String {
        for (key in keys) {
            when (val value = item.opt(key)) {
                is String -> if (value.isNotBlank()) return value.trim()
                is Number -> value.toDouble().takeIf(Double::isFinite)?.let { return plain(it) }
            }
        }
        return ""
    }

    private fun plain(value: Double): String =
        if (value == Math.floor(value) && kotlin.math.abs(value) < 1e15) value.toLong().toString() else value.toString()

    private fun number(value: Any?): Double? = when (value) {
        is Number -> value.toDouble().takeIf(Double::isFinite)
        is String -> value.replace(SPACES, "").replace(',', '.').takeIf(DECIMAL::matches)?.toDoubleOrNull()?.takeIf(Double::isFinite)
        else -> null
    }

    private fun weight(value: Any?): Double? = number(value)?.takeIf { it >= 0.0 }

    private fun trueFlag(value: Any?) = value == true || (value is Number && value.toDouble() == 1.0) ||
        (value is String && value.trim().lowercase(Locale.ROOT) in setOf("true", "1", "oui"))

    private fun falseFlag(value: Any?) = value == false || (value is Number && value.toDouble() == 0.0) ||
        (value is String && value.trim().lowercase(Locale.ROOT) in setOf("false", "0", "non"))

    private fun folded(value: String) = Normalizer.normalize(value, Normalizer.Form.NFD).replace(MARKS, "")
        .lowercase(Locale.ROOT).trim().replace(Regex("\\s+"), " ")

    private fun isoDay(value: String) = Regex("^\\d{4}-\\d{2}-\\d{2}").find(value)?.value.orEmpty()
    private fun periodKey(row: JSONObject) = text(row, "codePeriode", "idPeriode", "periode", "nomPeriode")
    private fun periodName(row: JSONObject) = text(row, "periode", "libellePeriode", "nomPeriode", "period").ifEmpty { periodKey(row) }
    private fun subjectName(row: JSONObject) = text(row, "libelleMatiere", "discipline", "matiere", "subject")
}
