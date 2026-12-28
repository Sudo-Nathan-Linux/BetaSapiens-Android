package uk.nathanwhite.betasapiens.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale
import uk.nathanwhite.betasapiens.ui.theme.CardStyle
import uk.nathanwhite.betasapiens.ui.theme.LocalBetaLayout

/** Card honoring the "Style des cartes" appearance setting; the shared base for list content. */
@Composable
fun BetaCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    containerColor: Color? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    when (LocalBetaLayout.current.cardStyle) {
        CardStyle.OUTLINED -> {
            val colors = containerColor?.let { CardDefaults.outlinedCardColors(containerColor = it) } ?: CardDefaults.outlinedCardColors()
            if (onClick != null) OutlinedCard(onClick = onClick, modifier = modifier, enabled = enabled, colors = colors, content = content)
            else OutlinedCard(modifier = modifier, colors = colors, content = content)
        }
        CardStyle.ELEVATED -> {
            val colors = containerColor?.let { CardDefaults.elevatedCardColors(containerColor = it) } ?: CardDefaults.elevatedCardColors()
            if (onClick != null) ElevatedCard(onClick = onClick, modifier = modifier, enabled = enabled, colors = colors, content = content)
            else ElevatedCard(modifier = modifier, colors = colors, content = content)
        }
        CardStyle.FILLED -> {
            val colors = containerColor?.let { CardDefaults.cardColors(containerColor = it) } ?: CardDefaults.cardColors()
            if (onClick != null) Card(onClick = onClick, modifier = modifier, enabled = enabled, colors = colors, content = content)
            else Card(modifier = modifier, colors = colors, content = content)
        }
    }
}

@Composable
fun SectionTitle(title: String, action: String? = null, onAction: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).semantics { heading() })
        if (action != null && onAction != null) androidx.compose.material3.TextButton(onClick = onAction) { Text(action) }
    }
}

@Composable
fun MetricCard(label: String, value: String, supporting: String, modifier: Modifier = Modifier, positive: Boolean = true) {
    BetaCard(modifier, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            // Values such as "12,75 / 20" must never be clipped in a two-column row on a small screen.
            ShrinkToFitText(value, Modifier.fillMaxWidth(), MaterialTheme.typography.headlineMedium)
            Text(supporting, style = MaterialTheme.typography.bodyMedium, color = if (positive) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun ListCard(icon: ImageVector, title: String, subtitle: String, modifier: Modifier = Modifier, tint: Color = MaterialTheme.colorScheme.primary, trailing: String? = null, onClick: (() -> Unit)? = null) {
    BetaCard(modifier = modifier.fillMaxWidth(), onClick = onClick, containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.padding(LocalBetaLayout.current.cardPadding.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = CircleShape, color = tint.copy(alpha = .13f), modifier = Modifier.size(44.dp)) {
                Box(contentAlignment = Alignment.Center) { Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp)) }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 5, overflow = TextOverflow.Ellipsis)
            }
            if (trailing != null) Text(trailing, style = MaterialTheme.typography.titleMedium, maxLines = 1, modifier = Modifier.padding(start = 8.dp))
            // The card itself is announced as a button: naming the arrow would only repeat it.
            if (onClick != null) Icon(Icons.Rounded.ArrowForward, contentDescription = null, modifier = Modifier.padding(start = 8.dp))
        }
    }
}

@Composable
fun SkeletonCard(modifier: Modifier = Modifier) {
    val alpha: Float
    if (LocalBetaLayout.current.animationsEnabled) {
        val transition = rememberInfiniteTransition(label = "chargement")
        alpha = transition.animateFloat(.35f, .75f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "opacité").value
    } else {
        alpha = .55f
    }
    Card(modifier.fillMaxWidth().semantics { contentDescription = "Chargement du contenu" }) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.fillMaxWidth(.45f).height(18.dp).clip(CircleShape).background(MaterialTheme.colorScheme.onSurface.copy(alpha = alpha * .16f)))
            Box(Modifier.fillMaxWidth().height(14.dp).clip(CircleShape).background(MaterialTheme.colorScheme.onSurface.copy(alpha = alpha * .12f)))
            Box(Modifier.fillMaxWidth(.7f).height(14.dp).clip(CircleShape).background(MaterialTheme.colorScheme.onSurface.copy(alpha = alpha * .12f)))
        }
    }
}

fun Double.grade() = String.format(Locale.FRANCE, "%.2f", this).trimEnd('0').trimEnd(',')
