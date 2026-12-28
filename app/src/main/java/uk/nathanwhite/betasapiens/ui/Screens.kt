package uk.nathanwhite.betasapiens.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import uk.nathanwhite.betasapiens.data.local.DetectedChangeEntity
import uk.nathanwhite.betasapiens.domain.*
import uk.nathanwhite.betasapiens.ui.theme.LocalBetaLayout

private val paris = ZoneId.of("Europe/Paris")
private val dateTimeFormat = DateTimeFormatter.ofPattern("EEE d MMM · HH:mm", Locale.FRENCH)
private fun Long.schoolDate() = Instant.ofEpochMilli(this).atZone(paris).format(dateTimeFormat)

@Composable internal fun Page(content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    val layout = LocalBetaLayout.current
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(layout.pagePadding.dp),
        verticalArrangement = Arrangement.spacedBy(layout.itemSpacing.dp),
        content = content,
    )
}

@Composable private fun EmptyState(icon: ImageVector, title: String, detail: String) {
    BetaCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(24.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(icon, null, Modifier.size(42.dp), tint = MaterialTheme.colorScheme.primary)
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(detail, color = MaterialTheme.colorScheme.onSurfaceVariant)
    } }
}

@Composable private fun MetricCard(title: String, value: String, detail: String, modifier: Modifier = Modifier) {
    BetaCard(modifier) { Column(Modifier.padding(LocalBetaLayout.current.cardPadding.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(title, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        ShrinkToFitText(value, Modifier.fillMaxWidth(), MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold))
        Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
    } }
}

@Composable
internal fun QuietText(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun CompactRow(title: String, subtitle: String? = null, value: String? = null, highlighted: Boolean = false, onClick: () -> Unit) {
    val shape = MaterialTheme.shapes.small
    val color = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
    Row(
        Modifier.fillMaxWidth().clip(shape)
            .background(if (highlighted) MaterialTheme.colorScheme.primary.copy(alpha = 0.075f) else Color.Transparent)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 52.dp).padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = color, maxLines = 2, overflow = TextOverflow.Ellipsis)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        value?.let { Text(it, color = color, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyLarge) }
        Icon(Icons.Rounded.ChevronRight, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun GradeRow(row: GradeFeedRow, onGrade: (String) -> Unit, showSubject: Boolean = true) {
    val date = row.displayDate.takeIf { it > 0 }?.let { Instant.ofEpochMilli(it).atZone(paris).format(gradeDateFormat) }
    val subtitle = listOfNotNull(row.grade.category.takeIf { showSubject }, if (row.recent) "Récente" else null, date).joinToString(" · ")
    val title = if (showSubject) row.subject.name else row.grade.category ?: "Évaluation"
    CompactRow(title, subtitle.ifBlank { null }, gradeScoreText(row.grade), row.recent) { onGrade(row.grade.id) }
}

/**
 * One evaluation as a compact chip: normalized /20 mark (parentheses kept for excluded notes) with
 * its coefficient in subscript. Recent notes keep the highlighted style. The chip is one merged,
 * clickable accessibility node that opens the detail sheet.
 */
@Composable
private fun GradeChip(row: GradeFeedRow, comparison: ClassComparison?, onGrade: (String) -> Unit) {
    val grade = row.grade
    val colors = MaterialTheme.colorScheme
    val mark = gradeEvaluationMark(grade)
    val coefficient = gradeEvaluationCoefficient(grade)
    val ink = if (row.recent) colors.primary else colors.onSurface
    val shape = MaterialTheme.shapes.small
    val difference = classDifference(grade.score / grade.scale * 20.0, comparison?.mean)
    val description = gradeChipDescription(row) + (difference?.let {
        if (it.direction == ComparisonDirection.EQUAL) ", à la moyenne de la classe"
        else ", ${it.direction.wording.lowercase()} de la moyenne de classe (${it.compact})"
    }.orEmpty())
    Box(
        Modifier.heightIn(min = 44.dp).widthIn(min = 48.dp).clip(shape)
            .background(if (row.recent) colors.primary.copy(alpha = 0.10f) else colors.surfaceContainerHigh)
            .then(if (row.recent) Modifier.border(1.dp, colors.primary.copy(alpha = 0.55f), shape) else Modifier)
            .clickable(role = Role.Button, onClickLabel = "Voir le détail de la note") { onGrade(grade.id) }
            .semantics(mergeDescendants = true) { contentDescription = description }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            buildAnnotatedString {
                append(mark)
                withStyle(SpanStyle(fontSize = 11.sp, baselineShift = BaselineShift.Subscript, fontWeight = FontWeight.Normal, color = colors.onSurfaceVariant)) { append(coefficient) }
                difference?.let {
                    withStyle(SpanStyle(fontSize = 11.sp, color = if (it.direction == ComparisonDirection.BELOW) colors.error else colors.primary)) {
                        append(" ${it.direction.marker}")
                    }
                }
            },
            Modifier.clearAndSetSemantics { },
            style = MaterialTheme.typography.titleSmall, color = ink, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false,
        )
    }
}

private val gradeDateFormat = DateTimeFormatter.ofPattern("d MMM", Locale.FRENCH)

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun GradesScreen(subjects: List<SubjectGrades>, allRows: List<GradeFeedRow>, comparisons: ClassComparisonIndex, currentPeriod: String?, selectedPeriod: String?, onSelectPeriod: (String) -> Unit, onGrade: (String) -> Unit, navigate: (AppDestination) -> Unit) {
    val periods = remember(allRows, comparisons) { (allRows.map { it.grade.period } + comparisons.reportPeriods).distinct().sortedWith(compareBy<String> { it.isBlank() }.thenBy { it }) }
    var menu by remember { mutableStateOf(false) }
    val term = selectedPeriod?.takeIf { it in periods } ?: currentPeriod?.takeIf { it in periods } ?: periods.firstOrNull()
    val sections = remember(allRows, term) { if (term == null) emptyList() else termSections(allRows, term) }
    val averageSubjects = remember(subjects, term) { term?.let { subjectsForPeriod(subjects, it) }.orEmpty() }
    val report = comparisons.period(term)
    val officialAverage = report?.personal ?: averageSubjects.firstNotNullOfOrNull { it.grades.firstNotNullOfOrNull { grade -> grade.reportedGeneralAverage } }
    val overallAverage = officialAverage ?: periodOverallAverage(averageSubjects)
    val reportOnlySubjects = remember(sections, comparisons, term) {
        val shown = sections.map { it.subject.name }.toSet()
        comparisons.subjects(term).filterNot { it.subject in shown }.sortedBy { it.subject }
    }
    val colors = MaterialTheme.colorScheme
    val horizontalPadding = LocalBetaLayout.current.pagePadding.dp
    fun periodLabel(period: String?) = period?.ifBlank { "Sans période" } ?: "Aucune période"
    Column(Modifier.fillMaxSize()) {
        // No "Notes" title: the term selector is the header, with the same geometry as the other tabs.
        TabHeader(Modifier.padding(start = horizontalPadding, end = 4.dp)) {
            Box(Modifier.weight(1f)) {
                FilterChip(
                    selected = term != null,
                    onClick = { menu = true },
                    enabled = periods.isNotEmpty(),
                    label = { Text(periodLabel(term), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    trailingIcon = { Icon(Icons.Rounded.ArrowDropDown, "Choisir la période", Modifier.size(18.dp)) },
                )
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    periods.forEach { option -> DropdownMenuItem(
                        text = { Text(periodLabel(option)) },
                        onClick = { onSelectPeriod(option); menu = false },
                        trailingIcon = if (option == term) ({ Icon(Icons.Rounded.Check, "Sélectionné") }) else null,
                    ) }
                }
            }
            TextButton(onClick = { navigate(AppDestination.ANALYSIS) }) { Text("Analyse") }
        }
        androidx.compose.runtime.key(term) {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = horizontalPadding, end = horizontalPadding, top = 8.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                item(key = "summary") {
                    ClassStatsCard("Moyenne générale", overallAverage, report, calculated = overallAverage != null && officialAverage == null,
                        hint = when {
                            term == null -> "Synchronise tes notes pour afficher les résultats."
                            !comparisons.hasData(term) -> "Statistiques de classe indisponibles pour cette période."
                            else -> "Comparaisons publiées par ÉcoleDirecte."
                        })
                }
                if (sections.isEmpty() && reportOnlySubjects.isEmpty()) item { Box(Modifier.padding(10.dp)) { QuietText("Aucune note pour cette période.") } }
                sections.forEach { section ->
                    item(key = "subject:${section.subject.id}") {
                        val cohort = comparisons.subject(term, section.subject.name)
                        val personal = cohort?.personal ?: section.average
                        Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Surface(Modifier.fillMaxWidth(), color = colors.surfaceContainerHighest, shape = MaterialTheme.shapes.small) {
                                Column {
                                    Row(Modifier.padding(horizontal = 11.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(section.subject.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                        Column(horizontalAlignment = Alignment.End) {
                                            Text(personal?.let { "${it.grade()} / 20" } ?: "—", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                            Text("Coef. ${section.weight?.grade() ?: "—"}", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                        }
                                    }
                                    cohort?.let { SubjectClassStats(personal, it) }
                                }
                            }
                            // Notes side by side, left to right in evaluation order, wrapping on narrow screens.
                            FlowRow(
                                Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                noteChipOrder(section.rows).forEach { row -> GradeChip(row, comparisons.evaluation(row.grade), onGrade) }
                            }
                        }
                    }
                }
                items(reportOnlySubjects, key = { "report:${it.subject}" }) { cohort ->
                    Box(Modifier.padding(top = 8.dp)) { ClassStatsCard(cohort.subject, cohort.personal, cohort) }
                }
            }
        }
    }
}

/**
 * Grade detail as a rounded modal bottom sheet over the current tab (no navigation destination,
 * so tabs never restore a stale detail). Dismissed by back, a tap on the scrim or a swipe down.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GradeDetailSheet(row: GradeFeedRow, comparison: ClassComparison?, onDismiss: () -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        GradeDetailContent(gradeDetailFacts(row), row.grade.score / row.grade.scale * 20.0, comparison)
    }
}

@Composable
private fun GradeDetailContent(facts: GradeDetailFacts, personal: Double, comparison: ClassComparison?) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Hero: one merged node so TalkBack announces the note in a single sentence.
        Row(
            Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = facts.heroDescription; heading() },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(facts.subject, style = MaterialTheme.typography.labelLarge, color = colors.primary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(facts.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            }
            Surface(shape = MaterialTheme.shapes.large, color = if (facts.countsInAverage) colors.primaryContainer else colors.surfaceContainerHighest) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.Bottom) {
                    Text(facts.mark, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Text(" / 20", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(bottom = 4.dp))
                }
            }
        }
        if (comparison != null) ClassStatsCard("Classe · cette évaluation", personal, comparison)
        else Text("Statistiques de classe non disponibles pour cette évaluation.", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        HorizontalDivider()
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            facts.metadata.forEach { (label, value) ->
                Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { }, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, textAlign = androidx.compose.ui.text.style.TextAlign.End)
                }
            }
        }
        if (facts.notes.isNotEmpty()) Surface(color = colors.surfaceContainerHigh, shape = MaterialTheme.shapes.medium) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                facts.notes.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        }
        facts.comment?.let { comment ->
            Column(Modifier.semantics(mergeDescendants = true) { }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Commentaire", style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
                Text(comment, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun SimulatorScreen(subjects: List<SubjectGrades>, onSave: (String, Double, Double, String) -> Unit) {
    if (subjects.isEmpty()) { Page { item { EmptyState(Icons.Rounded.Science, "Simulation indisponible", "Il faut au moins une matière synchronisée.") } }; return }
    var subjectIndex by remember { mutableIntStateOf(0) }
    var score by remember { mutableFloatStateOf(15f) }
    var coefficient by remember { mutableFloatStateOf(1f) }
    var target by remember { mutableFloatStateOf(16f) }
    val safeIndex = subjectIndex.coerceIn(0, subjects.lastIndex)
    val subject = subjects[safeIndex]
    val scenario = SimulationScenario("live", "Aperçu", listOf(SimulatedGrade(subject.id, score.toDouble(), 20.0, coefficient.toDouble(), subject.grades.firstOrNull()?.period ?: "courante")))
    val result = GradeCalculator.simulate(subjects, scenario)
    val required = GradeCalculator.requiredGrade(subject.grades, target.toDouble(), 20.0, coefficient.toDouble())
    Page {
        item { Text("Aucune donnée réelle n’est modifiée : le calcul reste local.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        // Every synchronised subject is selectable: the previous segmented row silently capped the
        // simulator at the first three matières.
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Matière simulée", style = MaterialTheme.typography.titleMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    subjects.forEachIndexed { index, item ->
                        FilterChip(
                            selected = safeIndex == index,
                            onClick = { subjectIndex = index },
                            label = { Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            modifier = Modifier.semantics { role = Role.RadioButton },
                        )
                    }
                }
            }
        }
        item { ValueSlider("Note simulée", score, "${score.toDouble().grade()} / 20", { score = it }, 0f..20f, 39) }
        item { ValueSlider("Coefficient", coefficient, coefficient.toDouble().grade(), { coefficient = it }, .5f..4f, 6) }
        item { Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { MetricCard("Avant", result.oldSubjectAverages.getValue(subject.id).grade(), "Moyenne matière", Modifier.weight(1f)); MetricCard("Après", result.newSubjectAverages.getValue(subject.id).grade(), "Variation ${result.subjectVariations.getValue(subject.id).grade()}", Modifier.weight(1f)) } }
        item { HorizontalDivider(); Text("Note nécessaire", style = MaterialTheme.typography.titleLarge) }
        item { ValueSlider("Objectif", target, "${target.toDouble().grade()} / 20", { target = it }, 10f..20f, 19) }
        item { BetaCard(containerColor = if (required.possible) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.errorContainer) { Column(Modifier.padding(18.dp)) { Text(if (required.possible) "Il faut ${required.requiredScore.grade()} / 20" else "Objectif impossible : ${required.requiredScore.grade()} / 20", style = MaterialTheme.typography.titleLarge); Text(required.explanation) } } }
        item { OutlinedButton({ onSave(subject.id, score.toDouble(), coefficient.toDouble(), subject.grades.firstOrNull()?.period ?: "courante") }, Modifier.fillMaxWidth()) { Icon(Icons.Rounded.Save, null); Spacer(Modifier.width(8.dp)); Text("Enregistrer ce scénario") } }
    }
}

@Composable private fun ValueSlider(label: String, value: Float, display: String, onChange: (Float) -> Unit, range: ClosedFloatingPointRange<Float>, steps: Int) { Column { Row(Modifier.fillMaxWidth()) { Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium); Text(display, fontWeight = FontWeight.Bold) }; Slider(value, onChange, valueRange = range, steps = steps) } }

/**
 * General-average goal, read back from Room on every open: the field shows the stored value until
 * the student edits it. "Enregistré" appears only after the database write succeeded.
 */
@Composable
fun ObjectivesScreen(
    subjects: List<SubjectGrades>,
    stored: StoredGoal,
    feedback: GoalFeedback?,
    onSave: (String) -> Unit,
    onClearFeedback: () -> Unit,
) {
    var draft by rememberSaveable { mutableStateOf<String?>(null) }
    val text = GoalHydration.text(draft, stored).orEmpty()
    val parsed = remember(text) { GoalInputParser.parse(text) }
    val loading = stored is StoredGoal.Loading
    val saving = feedback == GoalFeedback.Saving
    // After a confirmed write the field returns to the value read from Room.
    LaunchedEffect(feedback) { if (feedback is GoalFeedback.Saved) draft = null }
    DisposableEffect(Unit) { onDispose { onClearFeedback() } }
    val current = GradeCalculator.generalAverage(subjects)
    val target = (parsed as? GoalInput.Valid)?.value ?: (stored as? StoredGoal.Loaded)?.target
    val colors = MaterialTheme.colorScheme
    Page {
        item { Text("Ton objectif reste sur l’appareil, avec tes autres données.", color = colors.onSurfaceVariant) }
        item {
            BetaCard {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = text,
                        onValueChange = { draft = it.take(8); onClearFeedback() },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !loading && !saving,
                        singleLine = true,
                        label = { Text("Moyenne générale visée") },
                        placeholder = { Text("ex. 15,5") },
                        suffix = { Text("/ 20") },
                        isError = draft != null && text.isNotEmpty() && parsed is GoalInput.Invalid,
                        supportingText = {
                            Text(if (draft != null && text.isNotEmpty() && parsed is GoalInput.Invalid) parsed.message else "Entre 0 et 20, virgule acceptée.")
                        },
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal,
                            imeAction = androidx.compose.ui.text.input.ImeAction.Done,
                        ),
                        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { if (!saving) onSave(text) }),
                    )
                    if (target != null && target > 0.0 && subjects.isNotEmpty()) {
                        LinearProgressIndicator({ (current / target).toFloat().coerceIn(0f, 1f) }, Modifier.fillMaxWidth())
                    }
                    Text("Actuel : ${if (subjects.isEmpty()) "—" else "${current.grade()} / 20"}", color = colors.onSurfaceVariant)
                }
            }
        }
        item {
            Button({ onSave(text) }, Modifier.fillMaxWidth(), enabled = !loading && !saving) {
                if (saving) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Icon(Icons.Rounded.Flag, null)
                Spacer(Modifier.width(8.dp)); Text("Enregistrer l’objectif")
            }
        }
        feedback?.takeIf { it != GoalFeedback.Saving }?.let { shown ->
            item {
                Text(
                    GoalSaver.message(shown),
                    Modifier.fillMaxWidth().semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite },
                    color = if (shown is GoalFeedback.Saved) colors.primary else colors.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

/** [names] maps `kind:id` to the readable name of the rows still in the cache. */
@Composable
internal fun ChangesScreen(changes: List<DetectedChangeEntity>, names: Map<String, String>) = Page {
    if (changes.isEmpty()) item { EmptyState(Icons.Rounded.History, "Aucun changement détecté", "La première synchronisation sert de référence et ne déclenche pas d’alerte.") }
    items(changes, key = { it.stableId }) { change ->
        val about = ChangeCopy.subject(change.stableId, names)
        val detail = ChangeCopy.detail(change.type, change.oldValue, change.newValue, paris)?.takeUnless { it == about }
        ListCard(changeIcon(change.type), changeLabel(change.type), listOfNotNull(about, detail, "Détecté ${change.detectedAt.schoolDate()}").joinToString("\n"))
    }
}
private fun changeLabel(type: String) = ChangeCopy.label(type)
private fun changeIcon(type: String) = when { type.startsWith("GRADE") -> Icons.Rounded.Grade; type.startsWith("HOMEWORK") -> Icons.Rounded.Assignment; "ROOM" in type -> Icons.Rounded.Room; "CANCELLED" in type -> Icons.Rounded.Cancel; else -> Icons.Rounded.Schedule }

@Composable
fun MoreScreen(navigate: (AppDestination) -> Unit) = Page {
    item { Text("Outils scolaires", Modifier.padding(start = 2.dp, top = 3.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }
    item {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MoreTile("Mon planning", "Organiser ma journée", Icons.Rounded.CalendarMonth, AppDestination.ORGANIZATION, Modifier.weight(1f), true, navigate)
            MoreTile("Analyse des notes", "Graphiques et tendances", Icons.Rounded.Insights, AppDestination.ANALYSIS, Modifier.weight(1f), false, navigate)
        }
    }
    item {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MoreTile("Simulateur", "Essayer une note", Icons.Rounded.Science, AppDestination.SIMULATOR, Modifier.weight(1f), false, navigate)
            MoreTile("Objectifs", "Suivre mes objectifs", Icons.Rounded.Flag, AppDestination.OBJECTIVES, Modifier.weight(1f), false, navigate)
        }
    }
    item { HorizontalDivider(Modifier.padding(top = 6.dp)) }
    item { CompactRow("Changements", "Notes, devoirs et cours") { navigate(AppDestination.CHANGES) } }
    item { CompactRow("Réglages", "Compte, synchronisation et apparence") { navigate(AppDestination.SETTINGS) } }
}

@Composable
private fun MoreTile(title: String, subtitle: String, icon: ImageVector, target: AppDestination, modifier: Modifier, featured: Boolean, navigate: (AppDestination) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val ink = if (featured) colors.onPrimaryContainer else colors.onSurface
    BetaCard(modifier.heightIn(min = 106.dp), onClick = { navigate(target) }, containerColor = if (featured) colors.primaryContainer else colors.surfaceContainerHigh) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(icon, null, Modifier.size(22.dp), tint = if (featured) ink else colors.primary)
            Text(title, color = ink, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = if (featured) ink else colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
}