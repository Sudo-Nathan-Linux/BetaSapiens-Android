package uk.nathanwhite.betasapiens.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ColorLens
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Sort
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.ViewCompact
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt
import uk.nathanwhite.betasapiens.BuildConfig
import uk.nathanwhite.betasapiens.data.preferences.AppPreferences
import uk.nathanwhite.betasapiens.data.preferences.HomeworkCardSize
import uk.nathanwhite.betasapiens.data.preferences.HomeworkGrouping
import uk.nathanwhite.betasapiens.data.preferences.HomeworkSort
import uk.nathanwhite.betasapiens.data.preferences.PlannerSettings
import uk.nathanwhite.betasapiens.data.preferences.SlotDensity
import uk.nathanwhite.betasapiens.data.preferences.TimetableView
import uk.nathanwhite.betasapiens.data.preferences.WeekStart
import uk.nathanwhite.betasapiens.data.remote.AuthIndicator
import uk.nathanwhite.betasapiens.data.remote.SecondFactorStatus
import uk.nathanwhite.betasapiens.notifications.BetaNotificationPreferences
import uk.nathanwhite.betasapiens.ui.theme.AppearanceSettings
import uk.nathanwhite.betasapiens.ui.theme.BetaAccent
import uk.nathanwhite.betasapiens.ui.theme.BetaColorUtil
import uk.nathanwhite.betasapiens.ui.theme.BetaPalette
import uk.nathanwhite.betasapiens.ui.theme.CardStyle
import uk.nathanwhite.betasapiens.ui.theme.CornerStyle
import uk.nathanwhite.betasapiens.ui.theme.Density
import uk.nathanwhite.betasapiens.ui.theme.LocalBetaLayout
import uk.nathanwhite.betasapiens.ui.theme.TextScale
import uk.nathanwhite.betasapiens.ui.theme.ThemeMode
import uk.nathanwhite.betasapiens.ai.AiProvider
import uk.nathanwhite.betasapiens.ai.AiSettings
import androidx.compose.ui.text.input.PasswordVisualTransformation

@Composable
private fun SettingsPage(content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    val layout = LocalBetaLayout.current
    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(layout.pagePadding.dp),
        verticalArrangement = Arrangement.spacedBy(layout.itemSpacing.dp),
        content = content,
    )
}

@Composable
private fun SettingEntry(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    detail: String,
    onClick: () -> Unit,
) {
    BetaCard(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(LocalBetaLayout.current.cardPadding.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                contentAlignment = Alignment.Center,
            ) { Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimaryContainer) }
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Rounded.ArrowForward, contentDescription = null)
        }
    }
}

@Composable
fun SettingsHubScreen(settings: AppPreferences, navigate: (AppDestination) -> Unit) = SettingsPage {
    item {
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Personnalise BetaSapiens", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text("Chaque option est enregistrée sur cet appareil et peut être réinitialisée.", color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }
    }
    item { SettingEntry(Icons.Rounded.Palette, "Apparence", "Thèmes, couleurs, arrondis, densité, texte et cartes") { navigate(AppDestination.APPEARANCE) } }
    item {
        SettingEntry(
            Icons.Rounded.CalendarMonth,
            "Planning et devoirs",
            "Vue par défaut, semaine, heures affichées, taille des blocs, tri et regroupement",
        ) { navigate(AppDestination.PLANNER_SETTINGS) }
    }
    item { SettingEntry(Icons.Rounded.Notifications, "Notifications", "Catégories, rappels, résumés et heures silencieuses") { navigate(AppDestination.NOTIFICATION_SETTINGS) } }
    item { SettingEntry(Icons.Rounded.Sync, "Synchronisation", if (settings.syncEnabled) "Active toutes les ${settings.syncFrequencyHours} h" else "Désactivée") { navigate(AppDestination.SYNC_SETTINGS) } }
    item { SettingEntry(Icons.Rounded.AutoAwesome, "Intelligence artificielle", if (settings.ai.enabled) "Active · ${settings.ai.provider.label}" else "Optionnelle et désactivée") { navigate(AppDestination.AI_SETTINGS) } }
    item { SettingEntry(Icons.Rounded.AccountCircle, "Compte ÉcoleDirecte", if (settings.hasSchoolSession) "Session directe chiffrée présente" else "Aucune session") { navigate(AppDestination.ACCOUNT_SETTINGS) } }
    item { SettingEntry(Icons.Rounded.Widgets, "Widgets", "Cours, devoirs, résumé et notes sur l’écran d’accueil") { navigate(AppDestination.WIDGETS_SETTINGS) } }
    item { SettingEntry(Icons.Rounded.MonitorHeart, "Diagnostic", "État de la session, du cache sécurisé et de la synchronisation") { navigate(AppDestination.DIAGNOSTIC) } }
    item { SettingEntry(Icons.Rounded.Info, "À propos", "Version, sécurité, technologies et limites") { navigate(AppDestination.ABOUT) } }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AppearanceSettingsScreen(settings: AppearanceSettings, onChange: (AppearanceSettings) -> Unit, onReset: () -> Unit) {
    var tab by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("themes") }
    SettingsPage {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Aperçu en direct", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.secondary, MaterialTheme.colorScheme.tertiary).forEach { color ->
                            Box(Modifier.size(38.dp).background(color, MaterialTheme.shapes.medium))
                        }
                        Column {
                            Text(if (settings.advancedColorsEnabled) "Thème personnalisé" else settings.palette.label, fontWeight = FontWeight.SemiBold)
                            Text("Couleurs appliquées en direct", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(tab == "themes", { tab = "themes" }, { Text("Thèmes") })
                FilterChip(tab == "custom", { tab = "custom" }, { Text("Personnalisé") })
            }
        }
        if (tab == "themes") {
            item { SettingsSection("Mode", Icons.Rounded.DarkMode) }
            item { ChoiceFlow(ThemeMode.entries, settings.themeMode, { it.label }) { onChange(settings.copy(themeMode = it)) } }
            item { SettingsSection("12 thèmes", Icons.Rounded.ColorLens) }
            item { ChoiceFlow(BetaPalette.entries, settings.palette, { it.label }) { onChange(settings.copy(palette = it, useCustomAccent = false, advancedColorsEnabled = false)) } }
            item { ToggleSetting("Couleurs dynamiques", "Utiliser les couleurs du fond d’écran sur Android 12+", settings.dynamicColor) { enabled -> onChange(settings.copy(dynamicColor = enabled, advancedColorsEnabled = if (enabled) false else settings.advancedColorsEnabled)) } }
            item { ToggleSetting("Accent rapide", "Change uniquement la couleur principale du thème", settings.useCustomAccent) { enabled -> onChange(settings.copy(useCustomAccent = enabled, dynamicColor = if (enabled) false else settings.dynamicColor, advancedColorsEnabled = if (enabled) false else settings.advancedColorsEnabled)) } }
            if (settings.useCustomAccent) {
                item {
                    var text by remember(settings.customAccent) { mutableStateOf(settings.customAccent) }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                            BetaAccent.PRESETS.forEach { hex ->
                                val argb = BetaColorUtil.parseHex(hex)!!
                                val chosen = hex.equals(settings.customAccent, ignoreCase = true)
                                Box(
                                    Modifier.size(48.dp).clip(CircleShape).background(Color(argb))
                                        .selectable(chosen, role = Role.RadioButton) { text = hex; onChange(settings.copy(customAccent = hex)) }
                                        .semantics { contentDescription = "Accent $hex" },
                                    contentAlignment = Alignment.Center,
                                ) { if (chosen) Icon(Icons.Rounded.Check, null, tint = Color(BetaColorUtil.bestOn(argb))) }
                            }
                        }
                        OutlinedTextField(
                            value = text,
                            onValueChange = { value ->
                                text = value.take(7)
                                if (BetaColorUtil.parseHex(text) != null) onChange(settings.copy(customAccent = text.uppercase()))
                            },
                            label = { Text("Couleur hexadécimale") },
                            supportingText = { if (BetaColorUtil.parseHex(text) == null) Text("Format attendu : #RRGGBB") },
                            isError = BetaColorUtil.parseHex(text) == null,
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        } else {
            item { SettingsSection("Couleurs sur mesure", Icons.Rounded.Palette) }
            item {
                ToggleSetting(
                    "Activer le thème personnalisé",
                    "Contrôle séparément les accents, le fond, les cartes, les contours et le texte",
                    settings.advancedColorsEnabled,
                ) { enabled -> onChange(settings.copy(advancedColorsEnabled = enabled, dynamicColor = if (enabled) false else settings.dynamicColor, useCustomAccent = if (enabled) false else settings.useCustomAccent)) }
            }
            if (settings.advancedColorsEnabled) {
                item { Text("Les contrastes trop faibles sont corrigés automatiquement pour que le texte reste lisible.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                item { AdvancedColorField("Couleur principale", "Boutons et éléments actifs", settings.customColors.primary) { onChange(settings.copy(customColors = settings.customColors.copy(primary = it))) } }
                item { AdvancedColorField("Couleur secondaire", "Informations et éléments complémentaires", settings.customColors.secondary) { onChange(settings.copy(customColors = settings.customColors.copy(secondary = it))) } }
                item { AdvancedColorField("Troisième accent", "Variations et mises en avant", settings.customColors.tertiary) { onChange(settings.copy(customColors = settings.customColors.copy(tertiary = it))) } }
                item { AdvancedColorField("Fond général", "Couleur de base derrière les écrans", settings.customColors.background) { onChange(settings.copy(customColors = settings.customColors.copy(background = it))) } }
                item { AdvancedColorField("Intérieur des cartes", "Menus, cartes et panneaux", settings.customColors.surface) { onChange(settings.copy(customColors = settings.customColors.copy(surface = it))) } }
                item { AdvancedColorField("Contours", "Bordures, séparateurs et champs", settings.customColors.outline) { onChange(settings.copy(customColors = settings.customColors.copy(outline = it))) } }
                item { AdvancedColorField("Texte principal", "Texte sur le fond et dans les cartes", settings.customColors.text) { onChange(settings.copy(customColors = settings.customColors.copy(text = it))) } }
            }
        }
        item { SettingsSection("Forme et confort", Icons.Rounded.ViewCompact) }
        item { Text("Arrondis", style = MaterialTheme.typography.titleMedium) }
        item { ChoiceFlow(CornerStyle.entries, settings.cornerStyle, { it.label }) { onChange(settings.copy(cornerStyle = it)) } }
        item { Text("Densité", style = MaterialTheme.typography.titleMedium) }
        item { ChoiceFlow(Density.entries, settings.density, { it.label }) { onChange(settings.copy(density = it)) } }
        item { Text("Taille du texte", style = MaterialTheme.typography.titleMedium) }
        item { ChoiceFlow(TextScale.entries, settings.textScale, { it.label }) { onChange(settings.copy(textScale = it)) } }
        item { Text("Style des cartes", style = MaterialTheme.typography.titleMedium) }
        item { ChoiceFlow(CardStyle.entries, settings.cardStyle, { it.label }) { onChange(settings.copy(cardStyle = it)) } }
        item { ToggleSetting("Libellés dans le menu", "Affiche le nom sous chaque icône de navigation", settings.showNavigationLabels) { onChange(settings.copy(showNavigationLabels = it)) } }
        item { ToggleSetting("Animations", "Transitions et indicateurs de chargement sobres", settings.animationsEnabled) { onChange(settings.copy(animationsEnabled = it)) } }
        item { OutlinedButton(onReset, Modifier.fillMaxWidth()) { Icon(Icons.Rounded.RestartAlt, null); Spacer(Modifier.size(8.dp)); Text("Réinitialiser l’apparence") } }
    }
}

@Composable
private fun AdvancedColorField(title: String, detail: String, value: String, onValidChange: (String) -> Unit) {
    var text by remember(value) { mutableStateOf(value) }
    val parsed = BetaColorUtil.parseHex(text)
    BetaCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(LocalBetaLayout.current.cardPadding.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(42.dp).background(parsed?.let(::Color) ?: MaterialTheme.colorScheme.errorContainer, CircleShape))
                Column(Modifier.weight(1f)) {
                    Text(title, fontWeight = FontWeight.SemiBold)
                    Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            OutlinedTextField(
                value = text,
                onValueChange = { next ->
                    text = next.take(7)
                    if (BetaColorUtil.parseHex(text) != null) onValidChange(text.uppercase())
                },
                label = { Text("#RRGGBB") },
                supportingText = { if (parsed == null) Text("Entre une couleur hexadécimale valide") },
                isError = parsed == null,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> ChoiceFlow(values: Iterable<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        values.forEach { value ->
            FilterChip(
                selected = value == selected,
                onClick = { onSelect(value) },
                label = { Text(label(value), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                modifier = Modifier.semantics { role = Role.RadioButton },
            )
        }
    }
}

/** Same row, but every value toggles independently and shows its own selected state. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> MultiChoiceFlow(values: Iterable<T>, selected: Set<T>, label: (T) -> String, onToggle: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        values.forEach { value ->
            FilterChip(
                selected = value in selected,
                onClick = { onToggle(value) },
                label = { Text(label(value), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                modifier = Modifier.semantics { role = Role.Checkbox },
            )
        }
    }
}

@Composable
private fun SettingsSection(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
    }
}

@Composable
internal fun ToggleSetting(title: String, detail: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    BetaCard(Modifier.fillMaxWidth()) {
        // One target for the whole row: TalkBack used to announce a nameless switch, apart from its text.
        Row(
            Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChecked)
                .padding(LocalBetaLayout.current.cardPadding.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) { Text(title, fontWeight = FontWeight.SemiBold); Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Switch(checked, onCheckedChange = null)
        }
    }
}

@Composable
fun NotificationSettingsScreen(prefs: BetaNotificationPreferences, onChange: (BetaNotificationPreferences) -> Unit) {
    val context = LocalContext.current
    SettingsPage {
        item { SettingsSection("Catégories", Icons.Rounded.Notifications) }
        items(listOf("grades" to "Notes", "homework" to "Devoirs", "timetable" to "Emploi du temps", "system" to "Système", "summary" to "Résumés")) { (key, label) ->
            ToggleSetting(label, "Autoriser les alertes $label", key in prefs.categories) { enabled -> onChange(prefs.copy(categories = if (enabled) prefs.categories + key else prefs.categories - key)) }
        }
        item { ToggleSetting("Modifications de notes", "Prévenir aussi quand une note change ou disparaît", prefs.gradeModifications) { onChange(prefs.copy(gradeModifications = it)) } }
        item { ToggleSetting("Modifications de devoirs", "Consignes et pièces jointes modifiées", prefs.homeworkModifications) { onChange(prefs.copy(homeworkModifications = it)) } }
        item { ToggleSetting("Seulement les changements importants", "Réduit les alertes secondaires", prefs.importantOnly) { onChange(prefs.copy(importantOnly = it)) } }
        item { SettingsSection("Rappels de devoirs", Icons.Rounded.Backup) }
        item { ToggleSetting("Rappels activés", "Jamais pour un devoir terminé ou ignoré", prefs.remindersEnabled) { onChange(prefs.copy(remindersEnabled = it)) } }
        if (prefs.remindersEnabled) item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Me prévenir avant l’échéance", style = MaterialTheme.typography.titleMedium)
                // Multi-select: each delay toggles on its own, so the chips show every active one
                // instead of the single-selection row that could never look selected.
                MultiChoiceFlow(listOf(24, 12, 3), prefs.reminderHours, { "$it h" }) { hour ->
                    onChange(prefs.copy(reminderHours = if (hour in prefs.reminderHours) prefs.reminderHours - hour else prefs.reminderHours + hour))
                }
                Text(
                    if (prefs.reminderHours.isEmpty()) "Aucun rappel actif"
                    else "Actifs : ${prefs.reminderHours.sortedDescending().joinToString(", ") { "$it h" }}",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item { SettingsSection("Résumés", Icons.Rounded.AutoAwesome) }
        item { ToggleSetting("Résumé du matin", "À ${prefs.morningSummaryHour} h", prefs.morningSummary) { onChange(prefs.copy(morningSummary = it)) } }
        if (prefs.morningSummary) item { HourSlider("Heure du matin", prefs.morningSummaryHour) { onChange(prefs.copy(morningSummaryHour = it)) } }
        item { ToggleSetting("Résumé du soir", "À ${prefs.eveningSummaryHour} h", prefs.eveningSummary) { onChange(prefs.copy(eveningSummary = it)) } }
        if (prefs.eveningSummary) item { HourSlider("Heure du soir", prefs.eveningSummaryHour) { onChange(prefs.copy(eveningSummaryHour = it)) } }
        item { SettingsSection("Discrétion", Icons.Rounded.Notifications) }
        item { ToggleSetting("Heures silencieuses", "De ${prefs.quietStartHour} h à ${prefs.quietEndHour} h", prefs.quietEnabled) { onChange(prefs.copy(quietEnabled = it)) } }
        if (prefs.quietEnabled) {
            item { HourSlider("Début", prefs.quietStartHour) { onChange(prefs.copy(quietStartHour = it)) } }
            item { HourSlider("Fin", prefs.quietEndHour) { onChange(prefs.copy(quietEndHour = it)) } }
        }
        item { ToggleSetting("Son", "Les réglages du canal Android restent prioritaires", prefs.sound) { onChange(prefs.copy(sound = it)) } }
        item { ToggleSetting("Vibration", "Les réglages du canal Android restent prioritaires", prefs.vibration) { onChange(prefs.copy(vibration = it)) } }
        item {
            OutlinedButton(
                onClick = {
                    context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    })
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Icon(Icons.Rounded.Android, null); Spacer(Modifier.size(8.dp)); Text("Réglages de notifications Android") }
        }
    }
}

/**
 * Every timetable and homework preference in one place. Values are written to DataStore on each
 * change, so the planner screens keep their layout across restarts.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlannerSettingsScreen(
    settings: PlannerSettings,
    onChange: (PlannerSettings) -> Unit,
    onReset: () -> Unit,
) = SettingsPage {
    item { SettingsSection("Emploi du temps", Icons.Rounded.CalendarMonth) }
    item {
        InfoCard(
            "Aperçu",
            // "blocs ${label}" produced "blocs confortable"; the colon avoids the plural agreement.
            "${settings.defaultTimetableView.label} · ${settings.visibleHours} h affichées · blocs : ${settings.slotDensity.label.lowercase()}",
        )
    }
    item { Text("Vue par défaut", style = MaterialTheme.typography.titleMedium) }
    item { ChoiceFlow(TimetableView.entries, settings.defaultTimetableView, { it.label }) { onChange(settings.copy(defaultTimetableView = it)) } }
    item { Text("Premier jour de la semaine", style = MaterialTheme.typography.titleMedium) }
    item { ChoiceFlow(WeekStart.entries, settings.weekStart, { it.label }) { onChange(settings.copy(weekStart = it)) } }
    item { Text("Taille des blocs", style = MaterialTheme.typography.titleMedium) }
    item { ChoiceFlow(SlotDensity.entries, settings.slotDensity, { it.label }) { onChange(settings.copy(slotDensity = it)) } }
    item {
        HourRangeSetting(settings.dayStartHour, settings.dayEndHour) { start, end ->
            onChange(settings.copy(dayStartHour = start, dayEndHour = end))
        }
    }
    item {
        ToggleSetting(
            "Élargir automatiquement",
            "Affiche aussi les cours qui débordent de la plage horaire choisie",
            settings.autoFitHours,
        ) { onChange(settings.copy(autoFitHours = it)) }
    }
    item {
        ToggleSetting("Afficher le week-end", "Samedi et dimanche restent visibles même sans cours", settings.showWeekend) {
            onChange(settings.copy(showWeekend = it))
        }
    }
    item {
        ToggleSetting("Cours annulés", "Garde les cours annulés visibles et barrés", settings.showCancelledCourses) {
            onChange(settings.copy(showCancelledCourses = it))
        }
    }
    item {
        ToggleSetting("Couleur par matière", "Chaque matière garde la même teinte d’une semaine à l’autre", settings.colorBySubject) {
            onChange(settings.copy(colorBySubject = it))
        }
    }
    item {
        ToggleSetting("Ligne de l’heure actuelle", "Repère rouge sur la journée en cours", settings.showCurrentTimeLine) {
            onChange(settings.copy(showCurrentTimeLine = it))
        }
    }
    item {
        ToggleSetting("Devoirs sur le planning", "Pastille indiquant les devoirs à rendre chaque jour", settings.showHomeworkOnTimetable) {
            onChange(settings.copy(showHomeworkOnTimetable = it))
        }
    }

    item { SettingsSection("Devoirs", Icons.Rounded.Sort) }
    item { Text("Regroupement", style = MaterialTheme.typography.titleMedium) }
    item { ChoiceFlow(HomeworkGrouping.entries, settings.homeworkGrouping, { it.label }) { onChange(settings.copy(homeworkGrouping = it)) } }
    item { Text("Tri", style = MaterialTheme.typography.titleMedium) }
    item { ChoiceFlow(HomeworkSort.entries, settings.homeworkSort, { it.label }) { onChange(settings.copy(homeworkSort = it)) } }
    item { Text("Taille des cartes", style = MaterialTheme.typography.titleMedium) }
    item { ChoiceFlow(HomeworkCardSize.entries, settings.homeworkCardSize, { it.label }) { onChange(settings.copy(homeworkCardSize = it)) } }
    item {
        ToggleSetting(
            "Mémoriser les filtres",
            "Retrouve la recherche, les matières et la période au prochain lancement",
            settings.rememberHomeworkFilters,
        ) { onChange(settings.copy(rememberHomeworkFilters = it)) }
    }
    item { OutlinedButton(onReset, Modifier.fillMaxWidth()) { Icon(Icons.Rounded.RestartAlt, null); Spacer(Modifier.size(8.dp)); Text("Réinitialiser le planning") } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HourRangeSetting(start: Int, end: Int, onChange: (Int, Int) -> Unit) {
    BetaCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(LocalBetaLayout.current.cardPadding.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row {
                Text("Heures affichées", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                Text("%02dh – %02dh".format(start, end), fontWeight = FontWeight.Bold)
            }
            RangeSlider(
                value = start.toFloat()..end.toFloat(),
                onValueChange = { range ->
                    val newStart = range.start.roundToInt().coerceIn(0, 23)
                    val newEnd = range.endInclusive.roundToInt().coerceIn(newStart + 1, 24)
                    if (newStart != start || newEnd != end) onChange(newStart, newEnd)
                },
                modifier = Modifier.semantics { contentDescription = "Heures affichées, de $start h à $end h" },
                valueRange = 0f..24f,
                steps = 23,
            )
            Text(
                "La journée scolaire affichée par défaut. Les cours hors plage restent visibles si l’élargissement automatique est actif.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun HourSlider(label: String, value: Int, onChange: (Int) -> Unit) {
    BetaCard {
        Column(Modifier.padding(16.dp)) {
            Row { Text(label, Modifier.weight(1f)); Text("$value h", fontWeight = FontWeight.Bold) }
            Slider(
                value.toFloat(),
                // Rounded, not truncated: a step can land on 6.9999 and used to select the hour before.
                { picked -> picked.roundToInt().let { if (it != value) onChange(it) } },
                Modifier.semantics { contentDescription = label; stateDescription = "$value heures" },
                valueRange = 0f..23f, steps = 22,
            )
        }
    }
}

@Composable
fun SyncSettingsScreen(settings: AppPreferences, onEnabled: (Boolean) -> Unit, onFrequency: (Int) -> Unit, onSync: () -> Unit) = SettingsPage {
    item { ToggleSetting("Synchronisation automatique", "En arrière-plan, et à l’ouverture si les données ont plus d’une heure", settings.syncEnabled, onEnabled) }
    item { Text("Fréquence", style = MaterialTheme.typography.titleMedium) }
    item { ChoiceFlow(listOf(1, 3, 6, 12, 24), settings.syncFrequencyHours, { "$it h" }, onFrequency) }
    item { Button(onSync, Modifier.fillMaxWidth()) { Icon(Icons.Rounded.Sync, null); Spacer(Modifier.size(8.dp)); Text("Tester la connexion et synchroniser") } }
    item { InfoCard("Dernière synchronisation", settings.lastSyncAt?.let { DateFormat.getDateTimeInstance().format(Date(it)) } ?: "Jamais") }
    settings.lastSyncError?.let { item { InfoCard("Dernière erreur", it, error = true) } }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiSettingsScreen(settings: AiSettings, onSave: (AiSettings, String?) -> Unit) {
    var enabled by remember(settings.enabled) { mutableStateOf(settings.enabled) }
    var provider by remember(settings.provider) { mutableStateOf(settings.provider) }
    var model by remember(settings.model) { mutableStateOf(settings.model) }
    var apiKey by remember { mutableStateOf("") }
    SettingsPage {
        item { SettingsSection("IA optionnelle", Icons.Rounded.AutoAwesome) }
        item { ToggleSetting("Activer l’IA", "Aucun appel n’est effectué tant que cette option reste coupée", enabled) { enabled = it } }
        item { Text("Fournisseur", style = MaterialTheme.typography.titleMedium) }
        item { ChoiceFlow(AiProvider.entries, provider, { it.label }) { selected ->
            if (selected != provider) { provider = selected; model = selected.defaultModel; apiKey = "" }
        } }
        item { OutlinedTextField(model, { model = it.take(100) }, label = { Text("Modèle") }, singleLine = true, modifier = Modifier.fillMaxWidth()) }
        item {
            OutlinedTextField(
                value = apiKey, onValueChange = { apiKey = it.take(300) },
                label = { Text(if (settings.hasKey && settings.provider == provider) "Nouvelle clé API (clé protégée présente)" else "Clé API") },
                visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth(),
                supportingText = { Text("Chiffrée avec Android Keystore. En laissant vide, seule une clé déjà associée à ce fournisseur peut être conservée.") },
            )
        }
        item { Button({ onSave(AiSettings(enabled, provider, model), apiKey.ifBlank { null }); apiKey = "" }, Modifier.fillMaxWidth()) { Icon(Icons.Rounded.Security, null); Spacer(Modifier.size(8.dp)); Text("Enregistrer") } }
        if (settings.hasKey && provider == settings.provider) item {
            OutlinedButton({ onSave(AiSettings(enabled, provider, model), ""); apiKey = "" }, Modifier.fillMaxWidth()) { Text("Oublier la clé API") }
        }
        item { InfoCard("Confidentialité", "Les données minimisées ne sont envoyées qu’après une action explicite. La clé API n’est jamais affichée ni journalisée.") }
    }
}

@Composable
fun AccountSettingsScreen(
    auth: AuthUiState.Authenticated,
    settings: AppPreferences,
    dataEmpty: Boolean,
    onSync: () -> Unit,
    onLogout: () -> Unit,
    onReconnect: () -> Unit,
    onForgetSaved: () -> Unit,
    onResetAccount: () -> Unit,
) {
    var confirmReset by remember { mutableStateOf(false) }
    var confirmSignOut by remember { mutableStateOf(false) }
    val connected = settings.hasSchoolSession && auth.reconnect == null
    val health = SessionHealthPresenter.describe(connected, auth.reconnect, settings.sessionLog, System.currentTimeMillis())
    SettingsPage {
        item { SessionHealthCard(health) }
        if (!connected) item { Button(onReconnect, Modifier.fillMaxWidth()) { Text("Se reconnecter") } }
        item { InfoCard("Double authentification", AuthIndicator.label(settings.secondFactor)) }
        item { InfoCard("Dernière connexion", settings.lastLoginAt?.let { DateFormat.getDateTimeInstance().format(Date(it)) } ?: "Non enregistrée") }
        item { InfoCard("Dernière synchro réussie", settings.lastSyncAt?.let { DateFormat.getDateTimeInstance().format(Date(it)) } ?: "Aucune") }
        if (connected && dataEmpty) item { InfoCard("Données vides", "La session peut fonctionner même si ÉcoleDirecte ne fournit actuellement aucune note, aucun devoir ou aucun cours — notamment pendant les vacances.") }
        // The card above already carries the reason of a reconnection: do not print it twice.
        settings.lastSyncError?.takeIf { it != auth.reconnect }?.let { item { InfoCard("Dernière erreur", it, error = true) } }
        item { Button(onSync, Modifier.fillMaxWidth(), enabled = connected && !auth.syncing) { Icon(Icons.Rounded.Sync, null); Spacer(Modifier.size(8.dp)); Text("Tester et synchroniser") } }
        item {
            InfoCard(
                "Identifiants enregistrés",
                if (settings.hasSavedSchoolCredentials) "Présents, chiffrés sur cet appareil. Ils ne servent qu’à pré-remplir la connexion, à ta demande."
                else "Aucun. Tu peux choisir de les enregistrer lors d’une connexion.",
            )
        }
        if (settings.hasSavedSchoolCredentials) item { OutlinedButton(onForgetSaved, Modifier.fillMaxWidth()) { Text("Oublier les identifiants enregistrés") } }
        item {
            OutlinedButton({ confirmSignOut = true }, Modifier.fillMaxWidth(), enabled = settings.hasSchoolSession || settings.hasSavedSchoolCredentials || auth.reconnect != null) {
                Text("Se déconnecter")
            }
        }
        item { Text("La déconnexion supprime la session, l’accès d’appareil et les identifiants enregistrés. Tes données scolaires restent consultables après reconnexion au même compte.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        item { OutlinedButton({ confirmReset = true }, Modifier.fillMaxWidth()) { Text("Effacer les données et changer de compte") } }
    }
    if (confirmSignOut) SignOutDialog(onConfirm = { confirmSignOut = false; onLogout() }, onDismiss = { confirmSignOut = false })
    if (confirmReset) AccountResetDialog(onConfirm = { confirmReset = false; onResetAccount() }, onDismiss = { confirmReset = false })
}

@Composable
fun WidgetsSettingsScreen() = SettingsPage {
    item { SettingsSection("Widgets disponibles", Icons.Rounded.Widgets) }
    items(listOf(
        "Prochain cours" to "Horaire, matière et salle",
        "Prochain devoir" to "Échéance la plus proche encore active",
        "Résumé du jour" to "Cours restants et devoirs à rendre",
        "Notes" to "Moyenne et dernière note synchronisée",
        "Tableau de bord" to "Vue compacte de l’essentiel",
    )) { (title, detail) -> InfoCard(title, detail) }
    item { InfoCard("Mise à jour", "Les widgets utilisent uniquement les vraies données locales après une synchronisation. En vacances, ils affichent honnêtement qu’aucune donnée n’est disponible.") }
    item { Text("Pour les ajouter : appui long sur l’écran d’accueil → Widgets → BetaSapiens.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
}

@Composable
fun AboutScreen() {
    val context = LocalContext.current
    var license by remember { mutableStateOf<Pair<String, String>?>(null) }
    license?.let { (title, body) ->
        AlertDialog(
            onDismissRequest = { license = null },
            title = { Text(title) },
            text = { Text(body, Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton(onClick = { license = null }) { Text("Fermer") } },
        )
    }
    SettingsPage {
    item {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(72.dp).background(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.shapes.large), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(38.dp), tint = MaterialTheme.colorScheme.primary) }
            Spacer(Modifier.height(12.dp)); Text("BetaSapiens", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text("Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    item { InfoCard("Projet indépendant", "Application Android tierce, non officielle et sans affiliation à ÉcoleDirecte ou Aplim. Projet de Nathan White développé avec Claude Code (Anthropic).") }
    item { InfoCard("Version expérimentale", "En développement, sans garantie dans les limites légales. À utiliser à tes risques et périls. Vérifie les informations importantes dans ÉcoleDirecte.") }
    item { InfoCard("Compte", "Complément de ton compte ÉcoleDirecte : aucun compte BetaSapiens séparé.") }
    item { InfoCard("Sécurité", "Connexion HTTPS directe à ÉcoleDirecte, session chiffrée par Android Keystore et cache Room SQLCipher. Aucun intermédiaire BetaSapiens.") }
    item { InfoCard("Technologies", "Kotlin, Jetpack Compose, Material 3, Room, DataStore, WorkManager et Glance.") }
    item { InfoCard("Service contacté", "https://api.ecoledirecte.com (client non officiel)") }
    item { InfoCard("Intelligence artificielle optionnelle", "Désactivée par défaut. Les graphiques et analyses locales restent déterministes ; une synthèse externe n’est demandée qu’après action explicite.") }
    item {
        BetaCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(LocalBetaLayout.current.cardPadding.dp)) {
                Text("Licences tierces", fontWeight = FontWeight.SemiBold)
                listOf("SQLCipher (Zetetic LLC)" to "SQLCipher", "OpenSSL" to "OpenSSL", "Apache License 2.0" to "Apache-2.0").forEach { (title, file) ->
                    TextButton(onClick = {
                        license = title to runCatching { context.assets.open("licenses/$file.txt").bufferedReader().use { it.readText() } }
                            .getOrDefault("Le texte de cette licence est inclus dans la documentation du projet.")
                    }) { Text(title) }
                }
            }
        }
    }
    item { Text("BetaSapiens ne remplace pas ÉcoleDirecte et ne reproduit ni sa messagerie ni son espace documentaire.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
private fun InfoCard(title: String, detail: String, error: Boolean = false) {
    BetaCard(Modifier.fillMaxWidth(), containerColor = if (error) MaterialTheme.colorScheme.errorContainer else null) {
        Column(Modifier.padding(LocalBetaLayout.current.cardPadding.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(detail, color = if (error) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
