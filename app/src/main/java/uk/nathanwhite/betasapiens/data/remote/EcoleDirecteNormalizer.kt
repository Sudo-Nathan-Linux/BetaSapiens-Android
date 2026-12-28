package uk.nathanwhite.betasapiens.data.remote

import java.security.MessageDigest
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.text.Normalizer
import java.util.Base64
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject
import uk.nathanwhite.betasapiens.domain.Course
import uk.nathanwhite.betasapiens.domain.Grade
import uk.nathanwhite.betasapiens.domain.GradeSnapshot

data class RemoteHomework(
    val id: String,
    val title: String,
    val description: String,
    val subject: String,
    val dueAt: Long,
    val attachmentCount: Int,
    val fingerprint: String,
)

/** Defensive, deterministic normalization. Raw payloads and student identity fields are never retained. */
object EcoleDirecteNormalizer {
    internal fun gradeSnapshot(payload: JSONObject): GradeSnapshot {
        val statistics = ClassStatistics.from(payload)
        val comparisons = statistics?.reports().orEmpty().toMutableList()
        val grades = normalizeGrades(payload) { grade, note -> statistics?.evaluation(note, grade)?.let(comparisons::add) }
        return GradeSnapshot(grades, comparisons)
    }

    fun grades(payload: JSONObject): List<Grade> = normalizeGrades(payload) { _, _ -> }

    private fun normalizeGrades(payload: JSONObject, onGrade: (Grade, JSONObject) -> Unit): List<Grade> {
        val output = linkedMapOf<String, Grade>()
        val periods = mutableMapOf<String, String>()
        val disciplines = mutableMapOf<Pair<String, String>, GradeDiscipline>()
        visit(payload, Context()) { node, _ ->
            val rows = node.optJSONObject("ensembleMatieres")?.optJSONArray("disciplines")
                ?: node.optJSONArray("disciplines") ?: return@visit
            val code = text(node, "codePeriode", "idPeriode")
            val label = text(node, "periode", "libellePeriode", "nomPeriode", "period").ifBlank { code }
            if (code.isNotBlank()) periods[code] = label
            for (index in 0 until rows.length()) {
                val entry = rows.optJSONObject(index) ?: continue
                if (text(entry, "codeSousMatiere").isNotBlank() || bool(entry, "sousMatiere")) continue
                val subjectCode = text(entry, "codeMatiere")
                if (subjectCode.isBlank()) continue
                disciplines[code to subjectCode] = GradeDiscipline(
                    subjectText(entry), number(entry, "coef", "coefficient")?.takeIf { it >= 0.0 },
                )
            }
        }
        visit(payload, Context()) { objectValue, context ->
            val rawScore = text(objectValue, "valeur", "score", "note")
            val wrapped = rawScore.startsWith('(') && rawScore.endsWith(')')
            val score = if (wrapped) parseNumber(rawScore.removeSurrounding("(", ")")) else number(objectValue, "valeur", "score", "note")
            val scale = number(objectValue, "noteSur", "bareme", "outOf", "sur")
            if (score != null && scale != null && scale > 0.0) {
                val coefficient = number(objectValue, "coef", "coefficient")?.takeIf { it >= 0.0 } ?: 1.0
                val subjectCode = text(objectValue, "codeMatiere").ifBlank { context.subjectCode }
                val periodCode = text(objectValue, "codePeriode").ifBlank { context.periodCode }
                val discipline = disciplines[periodCode to subjectCode] ?: disciplines["" to subjectCode]
                val rawSubject = subjectText(objectValue).ifBlank { context.subject }
                val subject = discipline?.name.orEmpty().ifBlank { rawSubject.ifBlank { subjectCode.ifBlank { "Non classé" } } }
                val period = text(objectValue, "periode", "libellePeriode").ifBlank { periods[periodCode] ?: context.period.ifBlank { periodCode } }
                val title = text(objectValue, "devoir", "titre", "libelle", "title", "nom")
                val date = text(objectValue, "date", "dateDevoir", "date_note", "dateSaisie").take(19)
                val publishedAt = parseTime(text(objectValue, "dateSaisie", "datePublication").take(19)).takeIf { it > 0L }
                val upstreamId = text(objectValue, "id", "idDevoir", "idNote")
                val identity = if (upstreamId.isNotBlank()) "id:$upstreamId" else listOf(rawSubject.ifBlank { "Non classé" }, title, date).joinToString("|")
                val id = "ed:grade:${hash(identity)}"
                if (id in output) return@visit
                val grade = Grade(id, subject, score, scale, coefficient, period, parseTime(date),
                    category = title.ifBlank { text(objectValue, "typeDevoir").ifBlank { null } },
                    excluded = wrapped || bool(objectValue, "nonSignificatif", "excluded", "horsMoyenne"),
                    subjectWeight = number(objectValue, "coefMatiere", "coefficientMatiere")?.takeIf { it >= 0.0 } ?: discipline?.weight,
                    reportedSubjectAverage = number(objectValue, "betaMoyenneMatiereSur20"),
                    reportedGeneralAverage = number(objectValue, "betaMoyenneGeneraleSur20"),
                    publishedAt = publishedAt,
                    comment = decodeHomeworkText(text(objectValue, "commentaire", "comment")).take(4_000).ifBlank { null },
                )
                output[id] = grade
                onGrade(grade, objectValue)
            }
        }
        return output.values.toList()
    }

    fun homework(payload: JSONObject): List<RemoteHomework> {
        val output = linkedMapOf<String, RemoteHomework>()
        visit(payload, Context()) { value, context ->
            val description = decodeHomeworkText(text(value, "description", "contenu", "consigne", "content")).take(4_000)
            val explicitTitle = decodeHomeworkText(text(value, "titre", "devoir", "libelle", "title"))
            val title = explicitTitle.ifBlank { if (context.homeworkBranch) description.take(240) else "" }
            val explicitDue = text(value, "date", "dateRendu", "pourLe", "dueDate", "date_echeance")
            val due = explicitDue.ifBlank { context.dueDate }
            val subject = subjectText(value).ifBlank { context.subject }
            val looksLikeHomework = !context.lessonContentBranch && title.isNotBlank() && parseTime(due) > 0L &&
                subject.isNotBlank() && (context.homeworkBranch || explicitDue.isNotBlank())
            if (looksLikeHomework) {
                val upstreamId = text(value, "id", "idDevoir", "uid")
                val identity = if (upstreamId.isNotBlank()) "id:$upstreamId" else listOf(subject, title).joinToString("|")
                val id = "ed:homework:${hash(identity)}"
                val attachmentCount = listOf("pieceJointes", "piecesJointes", "attachments", "documents").maxOfOrNull { value.optJSONArray(it)?.length() ?: 0 } ?: 0
                val fingerprint = hash(listOf(title, description, subject, due, attachmentCount).joinToString("|"))
                output.putIfAbsent(id, RemoteHomework(id, title.take(240), description, subject, parseTime(due), attachmentCount, fingerprint))
            }
        }
        return output.values.toList()
    }

    fun courses(payload: JSONObject): List<Course> {
        val output = linkedMapOf<String, Course>()
        visit(payload, Context()) { value, context ->
            val startText = text(value, "start_date", "startDate", "debut", "dateDebut", "start")
            val endText = text(value, "end_date", "endDate", "fin", "dateFin", "end")
            val start = parseTime(startText)
            val end = parseTime(endText)
            if (start > 0L && end > start) {
                val subject = text(value, "matiere", "discipline", "subject", "libelle").ifBlank { context.subject.ifBlank { "Cours" } }
                val room = text(value, "salle", "room", "location").ifBlank { null }
                val teacher = text(value, "prof", "professeur", "teacher", "enseignant").ifBlank { null }
                val cancelled = bool(value, "isAnnule", "annule", "cancelled")
                val upstreamId = text(value, "id", "idCours", "uid")
                val identity = if (upstreamId.isNotBlank()) "id:$upstreamId" else listOf(subject, startText.take(10), teacher).joinToString("|")
                val id = "ed:course:${hash(identity)}"
                output.putIfAbsent(id, Course(id, subject, start, end, room, teacher, cancelled))
            }
        }
        return output.values.sortedBy { it.startAt }
    }

    private data class Context(
        val subject: String = "", val period: String = "", val dueDate: String = "",
        val homeworkBranch: Boolean = false, val lessonContentBranch: Boolean = false,
        val subjectCode: String = "", val periodCode: String = "",
    )

    private data class GradeDiscipline(val name: String, val weight: Double?)

    private val homeworkBranches = setOf("afaire", "devoirs", "homework", "homeworks", "travailafaire")
    private val lessonContentBranches = setOf("contenudeseance", "contenusdeseance", "contenuseance", "contenudecours", "coursecontent", "lessoncontent")

    /** ÉcoleDirecte transmits some instructions as base64-encoded UTF-8 HTML. Never show the
     * encoded bytes or raw markup in a homework title, and do not decode ordinary short text. */
    private fun decodeHomeworkText(raw: String): String {
        var value = raw.trim()
        if (value.length in 8..65_536 && value.length % 4 == 0 && value.matches(Regex("[A-Za-z0-9+/]+={0,2}"))) {
            val decoded = runCatching {
                val bytes = Base64.getDecoder().decode(value)
                StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
            }.getOrNull()
            if (!decoded.isNullOrBlank() && (decoded.any(Char::isWhitespace) || '<' in decoded)) value = decoded
        }
        return value.replace(Regex("(?i)<br\\s*/?>"), " ")
            .replace(Regex("<[^>]+>"), " ")
            .replace("&nbsp;", " ", ignoreCase = true)
            .replace("&amp;", "&", ignoreCase = true)
            .replace("&lt;", "<", ignoreCase = true)
            .replace("&gt;", ">", ignoreCase = true)
            .replace("&quot;", "\"", ignoreCase = true)
            .replace("&#39;", "'")
            .replace(Regex("\\s+"), " ").trim()
    }

    private fun normalizedKey(key: String): String = Normalizer.normalize(key, Normalizer.Form.NFD)
        .replace(Regex("[\\u0300-\\u036f]"), "").lowercase(Locale.ROOT)

    private fun subjectText(value: JSONObject): String {
        text(value, "discipline", "matiere", "nomMatiere", "libelleMatiere", "subject").takeIf { it.isNotBlank() }?.let { return it }
        for (key in listOf("discipline", "matiere", "nomMatiere", "libelleMatiere", "subject")) {
            val nested = value.optJSONObject(key) ?: continue
            text(nested, "libelle", "nom", "name", "codeMatiere").takeIf { it.isNotBlank() }?.let { return it }
        }
        return ""
    }

    private fun visit(node: Any?, inherited: Context, candidate: (JSONObject, Context) -> Unit) {
        when (node) {
            is JSONArray -> for (index in 0 until node.length()) visit(node.opt(index), inherited, candidate)
            is JSONObject -> {
                val context = Context(
                    subjectText(node).ifBlank { inherited.subject },
                    text(node, "periode", "libellePeriode", "nomPeriode", "period").ifBlank { inherited.period },
                    text(node, "forDate").ifBlank { inherited.dueDate }, inherited.homeworkBranch, inherited.lessonContentBranch,
                    text(node, "codeMatiere").ifBlank { inherited.subjectCode },
                    text(node, "codePeriode").ifBlank { inherited.periodCode },
                )
                candidate(node, context)
                val keys = node.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val child = node.opt(key)
                    if (child is JSONObject || child is JSONArray) {
                        val homeworkBranch = homeworkBranches.contains(normalizedKey(key))
                        visit(child, context.copy(
                            dueDate = if (key.matches(Regex("\\d{4}-\\d{2}-\\d{2}"))) key else context.dueDate,
                            homeworkBranch = context.homeworkBranch || homeworkBranch,
                            lessonContentBranch = if (homeworkBranch) false else context.lessonContentBranch || lessonContentBranches.contains(normalizedKey(key)),
                        ), candidate)
                    }
                }
            }
        }
    }

    private fun text(value: JSONObject, vararg keys: String): String {
        for (key in keys) {
            val item = value.opt(key)
            if (item is String && item.isNotBlank()) return item.trim()
            if (item is Number) return item.toString()
        }
        return ""
    }

    private fun number(value: JSONObject, vararg keys: String): Double? {
        for (key in keys) {
            val item = value.opt(key)
            if (item is Number) return item.toDouble().takeIf(Double::isFinite)
            if (item is String) parseNumber(item)?.let { return it }
        }
        return null
    }

    private val decimal = Regex("^[+-]?(?:\\d+(?:\\.\\d*)?|\\.\\d+)$")

    private fun parseNumber(item: String): Double? {
        val normalized = item.filterNot(Char::isWhitespace).replace(',', '.')
        return normalized.takeIf(decimal::matches)?.toDoubleOrNull()?.takeIf(Double::isFinite)
    }

    private fun bool(value: JSONObject, vararg keys: String): Boolean {
        for (key in keys) when (val item = value.opt(key)) {
            is Boolean -> return item
            is Number -> return item.toInt() != 0
            is String -> if (item.equals("true", true) || item == "1" || item.equals("oui", true)) return true
        }
        return false
    }

    private fun hash(value: String) = MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).take(12).joinToString("") { "%02x".format(it) }

    private fun parseTime(raw: String): Long {
        if (raw.isBlank()) return 0L
        val cleaned = raw.trim().replace('T', ' ').removeSuffix("Z")
        val zone = ZoneId.of("Europe/Paris")
        for (pattern in listOf("yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd HH:mm", "dd/MM/yyyy HH:mm")) {
            try { return LocalDateTime.parse(cleaned, DateTimeFormatter.ofPattern(pattern)).atZone(zone).toInstant().toEpochMilli() }
            catch (_: DateTimeParseException) { }
        }
        for (pattern in listOf("yyyy-MM-dd", "dd/MM/yyyy")) {
            try { return LocalDate.parse(cleaned.take(10), DateTimeFormatter.ofPattern(pattern)).atStartOfDay(zone).toInstant().toEpochMilli() }
            catch (_: DateTimeParseException) { }
        }
        return 0L
    }
}
