package uk.nathanwhite.betasapiens.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * Shared header of the five root tabs: one fixed height ([TabHeaderSpec.HEIGHT_DP]) and a divider,
 * so switching tabs never moves the content. It replaces the top app bar on those tabs, which
 * therefore never stack two bars.
 */
@Composable
internal fun TabHeader(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier.fillMaxWidth().height(TabHeaderSpec.HEIGHT_DP.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            content = content,
        )
        HorizontalDivider()
    }
}

/** Title variant (Accueil, Plus) with optional trailing actions. */
@Composable
internal fun TitleTabHeader(title: String, actions: @Composable RowScope.() -> Unit = {}) {
    TabHeader(Modifier.padding(start = 16.dp, end = 4.dp)) {
        Text(
            title,
            Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        actions()
    }
}

/** Same one-row search and settings affordance in homework and timetable, inside the shared header. */
@Composable
internal fun CompactSchoolSearch(query: String, onQuery: (String) -> Unit, label: String, settingsLabel: String, onSettings: () -> Unit, activeFilters: Int = 0) {
    val colors = MaterialTheme.colorScheme
    val style = MaterialTheme.typography.bodyMedium
    val focus = LocalFocusManager.current
    TabHeader(Modifier.padding(start = 12.dp, end = 6.dp)) {
        BasicTextField(
            value = query,
            onValueChange = { onQuery(it.take(160)) },
            modifier = Modifier.weight(1f).semantics { contentDescription = label },
            singleLine = true,
            textStyle = style.copy(color = colors.onSurface),
            cursorBrush = SolidColor(colors.primary),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
            decorationBox = { input ->
                Row(
                    Modifier.fillMaxWidth().height(44.dp)
                        .background(colors.surfaceContainerHigh, MaterialTheme.shapes.extraLarge)
                        .padding(start = 13.dp, end = if (query.isBlank()) 12.dp else 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Search, null, Modifier.size(19.dp), tint = colors.onSurfaceVariant)
                    Box(Modifier.weight(1f)) {
                        if (query.isEmpty()) Text(label, style = style, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        input()
                    }
                    if (query.isNotEmpty()) IconButton(onClick = { onQuery("") }) {
                        Icon(Icons.Rounded.Clear, "Effacer la recherche", Modifier.size(19.dp))
                    }
                }
            },
        )
        IconButton(onClick = { focus.clearFocus(); onSettings() }) {
            BadgedBox(badge = { if (activeFilters > 0) Badge() }) {
                Icon(Icons.Rounded.Tune, if (activeFilters > 0) "$settingsLabel, $activeFilters filtres actifs" else settingsLabel)
            }
        }
    }
}
