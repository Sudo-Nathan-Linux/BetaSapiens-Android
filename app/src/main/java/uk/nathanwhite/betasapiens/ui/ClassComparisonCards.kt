package uk.nathanwhite.betasapiens.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import uk.nathanwhite.betasapiens.domain.ClassComparison

@Composable
private fun comparisonInk(direction: ComparisonDirection) = when (direction) {
    ComparisonDirection.ABOVE -> MaterialTheme.colorScheme.primary
    ComparisonDirection.BELOW -> MaterialTheme.colorScheme.error
    ComparisonDirection.EQUAL -> MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
internal fun DifferenceBadge(difference: ClassDifference) {
    val ink = comparisonInk(difference.direction)
    Surface(color = ink.copy(alpha = 0.11f), shape = MaterialTheme.shapes.extraLarge) {
        Text("${difference.direction.marker} ${difference.compact}",
            Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            color = ink, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun ClassStatsCard(title: String, personal: Double?, stats: ClassComparison?,
    calculated: Boolean = false, hint: String? = null) {
    val colors = MaterialTheme.colorScheme
    val diff = classDifference(personal, stats?.mean)
    val cohort = stats?.let(::cohortLabel) ?: "Classe"
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        color = if (stats == null) colors.surfaceContainerHigh else colors.primaryContainer.copy(alpha = .46f)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold)
            if (personal != null || stats?.mean != null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (personal != null) MetricCell(if (calculated) "Toi · calculée" else "Toi", personal, Modifier.weight(1f), highlighted = true)
                    if (stats?.mean != null) MetricCell(cohort, stats.mean, Modifier.weight(1f))
                }
            }
            if (diff != null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(when (diff.direction) {
                        ComparisonDirection.ABOVE -> "Au-dessus de la moyenne"
                        ComparisonDirection.BELOW -> "En dessous de la moyenne"
                        ComparisonDirection.EQUAL -> "Même moyenne"
                    }, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = comparisonInk(diff.direction))
                    if (diff.direction != ComparisonDirection.EQUAL) DifferenceBadge(diff)
                }
            }
            if (stats != null && (stats.mean != null || (stats.min != null && stats.max != null))) {
                ComparisonTrack(personal, stats)
            }
            if (stats != null && (stats.min != null || stats.max != null)) {
                val (min, max) = stats.min to stats.max
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (min != null) MetricCell("${cohort} · minimum", min, Modifier.weight(1f), small = true)
                    if (max != null) MetricCell("${cohort} · maximum", max, Modifier.weight(1f), small = true)
                }
            }
            stats?.rank?.let { Text("Rang publié : $it", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant) }
            hint?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant) }
        }
    }
}

@Composable
private fun MetricCell(label: String, value: Double, modifier: Modifier, highlighted: Boolean = false, small: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Surface(modifier, color = colors.surface.copy(alpha = 0.8f), shape = MaterialTheme.shapes.medium) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            Text("${schoolNumber(value)} / 20", style = if (small) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold, color = if (highlighted) colors.primary else colors.onSurface)
        }
    }
}

/** Decorative scale; all values and the sign of the difference are also exposed as text. */
@Composable
private fun ComparisonTrack(personal: Double?, stats: ClassComparison) {
    val colors = MaterialTheme.colorScheme
    val min = stats.min
    val max = stats.max
    Canvas(Modifier.fillMaxWidth().height(23.dp).padding(horizontal = 5.dp)) {
        fun x(value: Double) = (value.coerceIn(0.0, 20.0) / 20 * size.width).toFloat()
        val middle = size.height / 2
        val stroke = 3.dp.toPx()
        drawLine(colors.outlineVariant, Offset(0f, middle), Offset(size.width, middle), stroke, StrokeCap.Round)
        if (min != null && max != null) {
            drawLine(colors.primary.copy(alpha = 0.52f), Offset(x(min), middle), Offset(x(max), middle), 5.dp.toPx(), StrokeCap.Round)
        }
        stats.mean?.let { drawLine(colors.onSurfaceVariant, Offset(x(it), middle - 7.dp.toPx()), Offset(x(it), middle + 7.dp.toPx()), 2.dp.toPx()) }
        personal?.takeIf(Double::isFinite)?.let { drawCircle(colors.primary, 4.dp.toPx(), Offset(x(it), middle)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SubjectClassStats(personal: Double?, comparison: ClassComparison) {
    val palette = MaterialTheme.colorScheme
    val cohort = cohortLabel(comparison)
    val diff = classDifference(personal, comparison.mean)
    Column(Modifier.fillMaxWidth().padding(start = 11.dp, end = 9.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (comparison.mean != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("$cohort : ${schoolNumber(comparison.mean)} / 20", style = MaterialTheme.typography.labelMedium,
                    color = palette.onSurfaceVariant, modifier = Modifier.weight(1f))
                diff?.let { DifferenceBadge(it) }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            comparison.min?.let { Text("Min. ${schoolNumber(it)}", style = MaterialTheme.typography.labelSmall, color = palette.onSurfaceVariant) }
            comparison.max?.let { Text("Max. ${schoolNumber(it)}", style = MaterialTheme.typography.labelSmall, color = palette.onSurfaceVariant) }
            comparison.rank?.let { Text("Rang publié : $it", style = MaterialTheme.typography.labelSmall, color = palette.onSurfaceVariant) }
        }
    }
}
