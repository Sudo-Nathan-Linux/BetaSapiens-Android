package uk.nathanwhite.betasapiens.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.util.Locale
import uk.nathanwhite.betasapiens.data.local.CourseEntity
import uk.nathanwhite.betasapiens.data.local.HomeworkEntity
import uk.nathanwhite.betasapiens.domain.*
import uk.nathanwhite.betasapiens.ui.theme.LocalBetaLayout

@Composable
fun GradeAnalysisScreen(
    subjects: List<SubjectGrades>,
    aiEnabled: Boolean,
    aiLoading: Boolean,
    aiAnswer: String?,
    onAskAi: (String) -> Unit,
) {
    val analysis = GradeInsights.analyze(subjects)
    val timeline = subjects.flatMap { it.timeline() }.filter { it.timestamp > 0L }.sortedBy { it.timestamp }
    val allValues = subjects.flatMap { it.grades }.filter(Grade::countsInAverage).map(GradeInsights::normalized)
    val averages = subjects.mapNotNull { subject ->
        val mean = subject.grades.firstNotNullOfOrNull { it.reportedSubjectAverage }
            ?: GradeCalculator.subjectAverage(subject.grades).takeIf { subject.grades.any(Grade::countsInAverage) }
        mean?.let { subject.name to it }
    }.sortedByDescending { it.second }
    val trends = analysis.subjects.sortedByDescending { it.trend }.map { it.name to it.trend }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { Text("Graphiques", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold) }
        if (allValues.isEmpty() && averages.isEmpty()) item { InsightCard("Aucune donnée", "Aucune note comptabilisée pour cette période.") }
        else {
            item { ChartCard("Moyennes par matière", "Matières en abscisse, moyenne sur 20 en ordonnée. " +
                (averages.firstOrNull()?.let { "La moyenne la plus haute est ${it.first} (${schoolNumber(it.second)})." } ?: "Aucune moyenne disponible.")) {
                NamedBars(averages, "Moyenne / 20", "Matières", 0.0, maxOf(20.0, averages.maxOfOrNull { it.second } ?: 20.0))
            } }
            item { ChartCard("Évolution chronologique", "Date de l’évaluation en abscisse, note sur 20 en ordonnée. ${timeline.size} évaluation(s) datée(s), hors notes exclues et coefficient zéro.") {
                DateLine(timeline)
            } }
            item { ChartCard("Répartition des notes", "Tranches de notes en abscisse, nombre d’évaluations en ordonnée. Chaque évaluation comptée vaut une occurrence, quel que soit son coefficient.") {
                Histogram(allValues)
            } }
            item { ChartCard("Tendances par matière", "Matières en abscisse, variation en points en ordonnée. On compare les évaluations les plus récentes aux plus anciennes ; la ligne zéro indique une stabilité.") {
                val bound = maxOf(5.0, kotlin.math.ceil((trends.maxOfOrNull { kotlin.math.abs(it.second) } ?: 0.0) / 5.0) * 5.0)
                NamedBars(trends, "Écart (points)", "Matières", -bound, bound)
            } }
            item { Text("Points faibles et impact", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) }
            items(analysis.subjects.sortedByDescending { it.priority }, key = { it.subjectId }) { insight ->
                BetaCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Row { Text(insight.name, Modifier.weight(1f), fontWeight = FontWeight.Bold); Text("${fmt(insight.average)}/20") }
                    LinearProgressIndicator({ insight.priority / 100f }, Modifier.fillMaxWidth())
                    Text("Tendance ${signed(insight.trend)} · priorité ${insight.priority}/100", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (insight.weakKeywords.isNotEmpty()) Text("Notions associées aux notes faibles : ${insight.weakKeywords.joinToString(", ")}")
                } }
            }
            item { analysis.summary.forEach { InsightCard("Conseil local", it) } }
            // L’IA est optionnelle : désactivée, elle disparaît complètement de cet écran métier.
            // Son activation et sa configuration vivent uniquement dans Réglages.
            if (aiEnabled) {
                item {
                    Button(
                        onClick = { onAskAi(GradeInsights.compactPrompt(subjects)) },
                        enabled = !aiLoading,
                        modifier = Modifier.fillMaxWidth(),
                    ) { if (aiLoading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Icon(Icons.Rounded.AutoAwesome, null); Spacer(Modifier.width(8.dp)); Text("Demander une synthèse IA") }
                }
                aiAnswer?.let { item { InsightCard("Synthèse IA", it) } }
            }
        }
    }
}

@Composable
fun OrganizationScreen(
    courses: List<CourseEntity>, homework: List<HomeworkEntity>, subjects: List<SubjectGrades>,
    aiEnabled: Boolean, aiLoading: Boolean, aiAnswer: String?, onAskAi: (String) -> Unit,
) {
    // Reading the observed date recomposes at midnight, so a screen left open overnight replans.
    val today = rememberToday()
    val now = System.currentTimeMillis().coerceAtLeast(today.atStartOfDay(parisZone).toInstant().toEpochMilli())
    val plan = DailyPlanner.build(
        courses.map { Course(it.id, it.subject, it.startAt, it.endAt, it.room, it.teacher, it.cancelled) },
        homework.map { Homework(it.id, "${it.subjectId} — ${it.title}", it.dueAt, runCatching { HomeworkStatus.valueOf(it.status) }.getOrDefault(HomeworkStatus.TODO), it.progress) },
        subjects, now,
    )
    val pagePadding = LocalBetaLayout.current.pagePadding.dp
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = pagePadding, end = pagePadding, top = 8.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // The app bar already names the screen; the agenda starts with the actual school date.
        item {
            Text(
                plan.date.format(fullDayFormat).capitalizeFrench(),
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
        items(plan.notices) { notice ->
            Text(notice, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(plan.blocks) { block ->
            val (kind, detail) = when (block) {
                is DailyBlock.CourseBlock -> "Cours" to block.detail
                is DailyBlock.WorkBlock -> "Travail personnel" to block.reason.capitalizeFrench()
            }
            BetaCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "${block.startAt.timeLabel()} – ${block.endAt.timeLabel()} · $kind",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(block.title, style = MaterialTheme.typography.titleSmall)
                    if (detail.isNotBlank()) {
                        Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        // Idem : aucune trace de l’IA ici tant qu’elle n’a pas été activée dans Réglages.
        if (aiEnabled) {
            if (plan.blocks.isNotEmpty()) item {
                OutlinedButton(
                    onClick = {
                        val facts = plan.blocks.joinToString("\n") { "${it.startAt.timeLabel()}-${it.endAt.timeLabel()} ${it.title}" }
                        onAskAi("Améliore l'organisation ci-dessous sans ajouter de cours, devoir ou contrainte inexistante. Conserve tous les horaires de cours. Réponds en français.\n$facts")
                    },
                    enabled = !aiLoading,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (aiLoading) "Optimisation en cours…" else "Optimiser avec l’IA")
                }
            }
            aiAnswer?.let { answer ->
                item {
                    Text("Suggestion IA", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
                }
                item { Text(answer, style = MaterialTheme.typography.bodyMedium) }
            }
        }
    }
}

@Composable private fun InsightCard(title: String, detail: String) { BetaCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { Text(title, fontWeight = FontWeight.Bold); Text(detail) } } }
@Composable private fun ChartCard(title: String, description: String, chart: @Composable () -> Unit) {
    BetaCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            chart()
        }
    }
}

@Composable
private fun Axes(yTitle: String, xTitle: String, xLabels: List<String>, ticks: List<Double>, centeredLabels: Boolean,
                 draw: androidx.compose.ui.graphics.drawscope.DrawScope.(Float, Float) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val ink = colors.onSurfaceVariant
    val chartHeight = 145.dp
    val labelStyle = MaterialTheme.typography.labelSmall
    Text(yTitle, style = labelStyle, fontWeight = FontWeight.Medium, color = ink)
    Row(Modifier.fillMaxWidth()) {
        Column(Modifier.width(36.dp).height(chartHeight), verticalArrangement = Arrangement.SpaceBetween) {
            ticks.forEach { Text(schoolNumber(it), style = labelStyle, color = ink, maxLines = 1) }
        }
        Column(Modifier.weight(1f)) {
            Canvas(Modifier.fillMaxWidth().height(chartHeight).background(colors.surfaceContainerLow)) {
                val top = 7.dp.toPx()
                val bottom = size.height - top
                ticks.forEachIndexed { index, _ ->
                    val y = top + (bottom - top) * index / ticks.lastIndex.coerceAtLeast(1)
                    drawLine(colors.outlineVariant, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
                }
                drawLine(ink, Offset(0f, top), Offset(0f, bottom), 1.dp.toPx())
                drawLine(ink, Offset(0f, bottom), Offset(size.width, bottom), 1.dp.toPx())
                draw(top, bottom)
            }
            val labels = Modifier.fillMaxWidth().padding(top = 3.dp)
            if (centeredLabels) Row(labels) {
                xLabels.forEach { Text(it, Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center, style = labelStyle, maxLines = 1, color = ink) }
            } else Row(labels, horizontalArrangement = Arrangement.SpaceBetween) {
                xLabels.forEach { Text(it, style = labelStyle, color = ink) }
            }
            Text(xTitle, Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center, style = labelStyle, color = ink)
        }
    }
}

@Composable private fun DateLine(points: List<GradeTimelinePoint>) {
    if (points.isEmpty()) { Text("Aucune évaluation datée.", style = MaterialTheme.typography.bodySmall); return }
    val colors = MaterialTheme.colorScheme
    val first = points.first().timestamp
    val last = points.last().timestamp
    val formatter = java.time.format.DateTimeFormatter.ofPattern("dd/MM", Locale.FRANCE)
    fun label(at: Long) = java.time.Instant.ofEpochMilli(at).atZone(parisZone).format(formatter)
    val labels = if (first == last) listOf(label(first)) else listOf(label(first), label(first + (last - first) / 2), label(last)).distinct()
    val high = maxOf(20.0, kotlin.math.ceil(points.maxOf { it.value } / 5) * 5)
    val low = minOf(0.0, kotlin.math.floor(points.minOf { it.value } / 5) * 5)
    Axes("Note / 20", "Date de l’évaluation", labels, listOf(high, high * .75 + low * .25, (high + low) / 2, high * .25 + low * .75, low), first == last) { top, bottom ->
        val pad = 4.dp.toPx()
        val offsets = points.map { point ->
            val elapsed = if (last == first) .5 else (point.timestamp - first).toDouble() / (last - first)
            Offset(pad + (size.width - 2*pad) * elapsed.toFloat(), bottom - (bottom - top) * ((point.value - low) / (high - low)).toFloat())
        }
        if (offsets.size > 1) drawPath(Path().apply {
            moveTo(offsets.first().x, offsets.first().y); offsets.drop(1).forEach { lineTo(it.x, it.y) }
        }, colors.primary, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
        offsets.forEach { drawCircle(colors.primary, 3.dp.toPx(), it) }
    }
}

@Composable private fun NamedBars(values: List<Pair<String, Double>>, yTitle: String, xTitle: String, low: Double, high: Double) {
    if (values.isEmpty()) { Text("Aucune donnée à tracer.", style = MaterialTheme.typography.bodySmall); return }
    // Keep x labels readable regardless of how many subjects are present.
    values.chunked(7).forEachIndexed { group, visible ->
        Bars(visible.map { it.second }, visible.indices.map { (it + 1 + group * 7).toString() }, yTitle, xTitle, low, high,
            listOf(high, (high * 3 + low) / 4, (high + low) / 2, (high + low * 3) / 4, low))
        visible.forEachIndexed { index, (name, value) ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${index + group * 7 + 1}. $name", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                Text(if (low < 0 && value > 0) "+${schoolNumber(value)}" else schoolNumber(value), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable private fun Bars(values: List<Double>, labels: List<String>, yTitle: String, xTitle: String, low: Double, high: Double, ticks: List<Double>) {
    val colors = MaterialTheme.colorScheme
    Axes(yTitle, xTitle, labels, ticks, true) { top, bottom ->
        fun y(value: Double) = bottom - (bottom - top) * ((value.coerceIn(low, high) - low) / (high - low)).toFloat()
        val w = size.width / values.size
        val zero = y(0.0)
        if (low < 0) drawLine(colors.onSurfaceVariant, Offset(0f, zero), Offset(size.width, zero), 1.dp.toPx())
        values.forEachIndexed { i, value ->
            val vy = y(value)
            drawRect(if (value < 0) colors.tertiary else colors.primary, Offset(w * i + w * .17f, minOf(vy, zero)),
                androidx.compose.ui.geometry.Size(w * .66f, kotlin.math.abs(vy - zero)))
        }
    }
}

@Composable private fun Histogram(values: List<Double>) {
    if (values.isEmpty()) { Text("Aucune évaluation comptabilisée.", style = MaterialTheme.typography.bodySmall); return }
    val bins = IntArray(5)
    values.forEach { bins[(it.coerceIn(0.0, 19.999) / 4).toInt()]++ }
    val step = kotlin.math.ceil((bins.maxOrNull() ?: 1) / 4.0).coerceAtLeast(1.0)
    Bars(bins.map(Int::toDouble), listOf("<4", "4–8", "8–12", "12–16", "≥16"), "Évaluations", "Tranches sur 20", 0.0, 4*step, (4 downTo 0).map { it * step })
}

private fun fmt(value: Double) = String.format(Locale.FRANCE, "%.1f", value)
private fun signed(value: Double) = String.format(Locale.FRANCE, "%+.1f", value)
