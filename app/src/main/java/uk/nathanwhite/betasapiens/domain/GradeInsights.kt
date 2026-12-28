package uk.nathanwhite.betasapiens.domain

import java.time.Instant
import java.time.ZoneId
import java.util.Locale

data class SubjectInsight(
    val subjectId: String,
    val name: String,
    val average: Double,
    val trend: Double,
    val weightedImpact: Double,
    val weakKeywords: List<String>,
    val priority: Int,
)

data class GradeAnalysis(
    val subjects: List<SubjectInsight>,
    val weakest: List<SubjectInsight>,
    val globalTrend: Double,
    val summary: List<String>,
)

object GradeInsights {
    private val stopWords = setOf(
        "avec", "dans", "pour", "sans", "sur", "une", "des", "les", "de", "du", "la", "le", "et", "en",
        "note", "evaluation", "évaluation", "controle", "contrôle", "devoir", "interrogation", "oral", "ecrit", "écrit"
    )

    fun normalized(grade: Grade): Double = if (grade.scale > 0.0) (grade.score / grade.scale * 20.0).coerceIn(0.0, 20.0) else 0.0

    fun analyze(subjects: List<SubjectGrades>): GradeAnalysis {
        val insights = subjects.mapNotNull { subject ->
            val grades = subject.grades.filter { !it.excluded && it.scale > 0.0 && it.coefficient > 0.0 }.sortedBy { it.timestamp }
            if (grades.isEmpty()) return@mapNotNull null
            val average = GradeCalculator.subjectAverage(grades)
            val split = (grades.size / 2).coerceAtLeast(1)
            val older = grades.take(split).map(::normalized).average()
            val recent = grades.takeLast(split).map(::normalized).average()
            val trend = if (grades.size < 2) 0.0 else recent - older
            val impact = grades.sumOf { normalized(it) * it.coefficient.coerceAtLeast(0.0) }
            val weakWords = grades.filter { normalized(it) < 12.0 }
                .flatMap { tokenize(it.category.orEmpty()) }
                .groupingBy { it }.eachCount().entries
                .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
                .take(4).map { it.key }
            val priority = ((14.0 - average).coerceAtLeast(0.0) * 5 + (-trend).coerceAtLeast(0.0) * 3 + weakWords.size).toInt().coerceIn(0, 100)
            SubjectInsight(subject.id, subject.name, average, trend, impact, weakWords, priority)
        }.sortedBy { it.average }
        val all = subjects.flatMap { it.grades }.filter { !it.excluded && it.scale > 0.0 && it.coefficient > 0.0 }.sortedBy { it.timestamp }
        val globalTrend = if (all.size < 2) 0.0 else {
            val split = (all.size / 2).coerceAtLeast(1)
            all.takeLast(split).map(::normalized).average() - all.take(split).map(::normalized).average()
        }
        val weakest = insights.filter { it.average < 14.0 || it.trend < -1.0 }.sortedByDescending { it.priority }.take(4)
        val summary = buildList {
            weakest.firstOrNull()?.let { add("Priorité : ${it.name} (${oneDecimal(it.average)}/20).") }
            insights.filter { it.trend < -0.5 }.take(2).forEach { add("Tendance en baisse en ${it.name} : ${signed(it.trend)} point(s).") }
            weakest.filter { it.weakKeywords.isNotEmpty() }.take(2).forEach { add("À revoir en ${it.name} : ${it.weakKeywords.joinToString(", ")}.") }
            if (isEmpty() && insights.isNotEmpty()) add("Aucun point faible net détecté dans les notes disponibles.")
        }
        return GradeAnalysis(insights, weakest, globalTrend, summary)
    }

    fun compactPrompt(subjects: List<SubjectGrades>): String {
        val analysis = analyze(subjects)
        return buildString {
            append("Analyse ces données scolaires minimisées, sans inventer de notes. Réponds en français avec 3 priorités concrètes.\n")
            analysis.subjects.forEach { item ->
                append("- ${item.name}: moyenne=${oneDecimal(item.average)}/20, tendance=${signed(item.trend)}, mots-faibles=${item.weakKeywords.joinToString("|").ifBlank { "aucun" }}\n")
            }
        }.take(6000)
    }

    private fun tokenize(text: String): List<String> = text.lowercase(Locale.FRENCH)
        .replace(Regex("[^a-zà-ÿ0-9 ]"), " ")
        .split(Regex("\\s+"))
        .filter { it.length >= 4 && it !in stopWords && it.toIntOrNull() == null }

    private fun oneDecimal(value: Double) = String.format(Locale.FRANCE, "%.1f", value)
    private fun signed(value: Double) = String.format(Locale.FRANCE, "%+.1f", value)
}

data class GradeTimelinePoint(val timestamp: Long, val value: Double, val label: String)

fun SubjectGrades.timeline(): List<GradeTimelinePoint> = grades.filter { !it.excluded && it.scale > 0 && it.coefficient > 0 }
    .sortedBy { it.timestamp }
    .map { GradeTimelinePoint(it.timestamp, GradeInsights.normalized(it), it.category ?: "Évaluation") }

fun Long.schoolDay(zone: ZoneId = ZoneId.of("Europe/Paris")): String =
    Instant.ofEpochMilli(this).atZone(zone).toLocalDate().toString()
