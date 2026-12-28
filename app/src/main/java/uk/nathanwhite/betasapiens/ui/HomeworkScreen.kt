package uk.nathanwhite.betasapiens.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import kotlinx.coroutines.launch
import uk.nathanwhite.betasapiens.data.local.HomeworkEntity
import uk.nathanwhite.betasapiens.data.preferences.HomeworkCardSize
import uk.nathanwhite.betasapiens.data.preferences.HomeworkGrouping
import uk.nathanwhite.betasapiens.data.preferences.HomeworkSort
import uk.nathanwhite.betasapiens.data.preferences.PlannerSettings
import uk.nathanwhite.betasapiens.domain.DueRange
import uk.nathanwhite.betasapiens.domain.HomeworkFilters
import uk.nathanwhite.betasapiens.domain.HomeworkFiltering
import uk.nathanwhite.betasapiens.domain.HomeworkStatus
import uk.nathanwhite.betasapiens.domain.PlannerHomework
import uk.nathanwhite.betasapiens.ui.theme.LocalBetaLayout

/**
 * Homework grouped into sections, with combinable filters,
 * a live result count and a direct jump to any date.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun HomeworkScreen(
    homework: List<HomeworkEntity>,
    planner: PlannerSettings,
    filters: HomeworkFilters,
    onStatus: (String, HomeworkStatus) -> Unit,
    onFilters: (HomeworkFilters) -> Unit,
    onPlanner: (PlannerSettings) -> Unit,
    onOpenDate: (LocalDate) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenHomework: (String) -> Unit = {},
    refreshing: Boolean = false,
    onRefresh: () -> Unit = {},
) {
    val today = rememberToday()
    var showFilterSheet by rememberSaveable { mutableStateOf(false) }
    var showDatePicker by rememberSaveable { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    val items = remember(homework) { homework.map { it.toPlanner() } }
    val allSubjects = remember(items) { HomeworkFiltering.subjectsOf(items) }
    val filtered = remember(items, filters, today, planner.weekStart) {
        HomeworkFiltering.apply(items, filters, today, parisZone, planner.weekStart.dayOfWeek)
    }
    val groups = remember(filtered, today, planner.homeworkGrouping, planner.homeworkSort) {
        HomeworkFiltering.group(filtered, planner.homeworkGrouping, planner.homeworkSort, today, parisZone)
    }
    // Rows stay dated in every grouping so “aller à une date” works in every view.
    val rows = remember(groups) { HomeworkFiltering.rows(groups, parisZone, headerOffset = 0) }

    Column(Modifier.fillMaxSize()) {
        CompactSchoolSearch(
            query = filters.query,
            onQuery = { onFilters(filters.copy(query = it)) },
            label = "Rechercher un devoir",
            settingsLabel = "Réglages et filtres des devoirs",
            onSettings = { showFilterSheet = true },
            activeFilters = filters.activeCount,
        )
        PeriodChips(filters.range) { range -> onFilters(filters.copy(range = range, customFrom = null, customTo = null)) }
        RefreshableTab(refreshing, onRefresh) {
            if (groups.isEmpty()) HomeworkEmptyState(
                filtered = !filters.isDefault,
                hasHistory = filters.isDefault && items.isNotEmpty(),
                onReset = { onFilters(HomeworkFilters()) },
                onShowHistory = { onFilters(filters.copy(range = DueRange.ALL)) },
            )
            else LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = LocalBetaLayout.current.pagePadding.dp,
                    end = LocalBetaLayout.current.pagePadding.dp,
                    bottom = 28.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                groups.forEach { group ->
                    stickyHeader(key = group.key) {
                        HomeworkGroupHeader(
                            title = group.title,
                            subtitle = group.subtitle,
                            count = group.items.size,
                            date = group.date,
                            onOpenDate = onOpenDate,
                        )
                    }
                    items(group.items, key = { it.id }) { item ->
                        HomeworkCard(
                            item = item,
                            cardSize = planner.homeworkCardSize,
                            today = today,
                            onStatus = onStatus,
                            onOpen = onOpenHomework,
                        )
                    }
                }
            }
        }
    }

    if (showFilterSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(onDismissRequest = { showFilterSheet = false }, sheetState = sheetState) {
            HomeworkFilterSheet(
                filters = filters,
                planner = planner,
                subjects = allSubjects,
                matchCount = filtered.size,
                onFilters = onFilters,
                onPlanner = onPlanner,
                onJumpToDate = { showFilterSheet = false; showDatePicker = true },
                onOpenSettings = { showFilterSheet = false; onOpenSettings() },
                onClose = { showFilterSheet = false },
            )
        }
    }

    if (showDatePicker) {
        PlannerDatePickerDialog(
            initial = rows.firstOrNull { !it.date.isBefore(today) }?.date ?: today,
            title = "Aller à une date",
            onDismiss = { showDatePicker = false },
        ) { picked ->
            showDatePicker = false
            HomeworkFiltering.indexForDate(rows, picked)?.let { index ->
                scope.launch { listState.animateScrollToItem(index) }
            }
        }
    }
}

/** The periods used every day, one tap away; the sheet keeps the full set and the other filters. */
@Composable
private fun PeriodChips(selected: DueRange, onSelect: (DueRange) -> Unit) {
    val usual = listOf(DueRange.UPCOMING, DueRange.TODAY, DueRange.TOMORROW, DueRange.THIS_WEEK, DueRange.LATE, DueRange.ALL)
    // A period chosen in the sheet stays visible here, so an unusual filter is never a surprise.
    val ranges = if (selected in usual) usual else listOf(selected) + usual
    LazyRow(
        Modifier.fillMaxWidth().selectableGroup(),
        contentPadding = PaddingValues(horizontal = LocalBetaLayout.current.pagePadding.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(ranges, key = { it.key }) { range ->
            FilterChip(selected = range == selected, onClick = { if (range != selected) onSelect(range) }, label = { Text(range.label) })
        }
    }
}

@Composable
private fun HomeworkGroupHeader(
    title: String,
    subtitle: String?,
    count: Int,
    date: LocalDate?,
    onOpenDate: (LocalDate) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.surface, modifier = Modifier.fillMaxWidth()) {
        if (date != null) {
            Surface(color = colors.primaryContainer, contentColor = colors.onPrimaryContainer, shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth().padding(top = 7.dp, bottom = 3.dp)) {
                Row(Modifier.fillMaxWidth().padding(start = 11.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text(date.dayOfMonth.toString(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Column(Modifier.weight(1f).padding(vertical = 5.dp)) {
                        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(listOfNotNull(subtitle?.takeUnless { it.equals(title, true) }, HomeworkFiltering.countLabel(count)).joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                    }
                    IconButton(onClick = { onOpenDate(date) }) {
                        Icon(Icons.Rounded.CalendarMonth, contentDescription = "Voir l’emploi du temps du $title", modifier = Modifier.size(19.dp))
                    }
                }
            }
        } else {
            Column(Modifier.padding(vertical = 7.dp)) {
                Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(HomeworkFiltering.countLabel(count), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HomeworkCard(
    item: PlannerHomework,
    cardSize: HomeworkCardSize,
    today: LocalDate,
    onStatus: (String, HomeworkStatus) -> Unit,
    onOpen: (String) -> Unit,
) {
    val (title, detail) = homeworkDisplayText(item.title, item.description)
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val (_, subjectColor) = subjectTone(item.subject, dark)
    val done = item.status == HomeworkStatus.DONE
    val due = HomeworkFiltering.dueDate(item, parisZone)
    val late = due.isBefore(today) && !done
    val relative = if (due.isBefore(today) && done) null else HomeworkFiltering.relativeLabel(due, today)
    val dateLabel = HomeworkFiltering.dateTitle(due, today)
    val taskLabel = title.lineSequence().first().take(80).trimEnd().let { if (it.isBlank()) "le devoir" else "« $it »" }
    val completionLabel = "Marquer $taskLabel comme ${if (done) "à faire" else "terminé"}"
    BetaCard(Modifier.fillMaxWidth(), onClick = { onOpen(item.id) }) {
        Column(
            Modifier.fillMaxWidth().padding(
                horizontal = (cardSize.paddingDp - 6).dp,
                vertical = (cardSize.paddingDp - 8).dp,
            ),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        item.subject.ifBlank { "Sans matière" },
                        style = MaterialTheme.typography.labelMedium,
                        color = subjectColor,
                    )
                    Text(
                        title,
                        style = if (detail == null) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleSmall,
                        maxLines = if (detail == null) 3 + cardSize.descriptionLines else 3,
                        overflow = TextOverflow.Ellipsis,
                        textDecoration = if (done) TextDecoration.LineThrough else null,
                    )
                    if (detail != null && cardSize.descriptionLines > 0) {
                        Text(
                            detail,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = cardSize.descriptionLines,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                // One completion control: unchecking still restores the homework to « À faire ».
                Checkbox(
                    checked = done,
                    onCheckedChange = { checked -> onStatus(item.id, if (checked) HomeworkStatus.DONE else HomeworkStatus.TODO) },
                    modifier = Modifier.semantics { contentDescription = completionLabel },
                )
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    listOfNotNull(due.format(dayMonthFormat), relative).distinct().joinToString(" · "),
                    modifier = Modifier.align(Alignment.CenterVertically).clearAndSetSemantics {
                        contentDescription = "À rendre le $dateLabel${if (late) ", $relative" else ""}"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    color = if (late) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                )
                if (item.attachmentCount > 0) {
                    val plural = if (item.attachmentCount > 1) "s" else ""
                    Text(
                        "${item.attachmentCount} pièce$plural jointe$plural",
                        modifier = Modifier.align(Alignment.CenterVertically),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (item.status == HomeworkStatus.STARTED) {
                    Text(
                        if (item.progress > 0) "En cours · ${item.progress} %" else "En cours",
                        modifier = Modifier.align(Alignment.CenterVertically),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (item.progress in 1..99) {
                LinearProgressIndicator({ item.progress / 100f }, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun HomeworkEmptyState(filtered: Boolean, hasHistory: Boolean, onReset: () -> Unit, onShowHistory: () -> Unit) {
    // The whole area scrolls, so pulling to refresh also works on an empty list.
    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                when {
                    filtered -> "Aucun devoir ne correspond"
                    hasHistory -> "Aucun devoir à venir"
                    else -> "Aucun devoir"
                },
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
            )
            Text(
                when {
                    filtered -> "Élargis la recherche ou remets les filtres à zéro."
                    hasHistory -> "Les devoirs des jours passés restent dans l’historique."
                    else -> "Les devoirs apparaîtront après une synchronisation."
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if (filtered) Button(onReset) { Text("Réinitialiser les filtres") }
            if (hasHistory) OutlinedButton(onShowHistory) { Text("Voir l’historique") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HomeworkFilterSheet(
    filters: HomeworkFilters,
    planner: PlannerSettings,
    subjects: List<String>,
    matchCount: Int,
    onFilters: (HomeworkFilters) -> Unit,
    onPlanner: (PlannerSettings) -> Unit,
    onJumpToDate: () -> Unit,
    onOpenSettings: () -> Unit,
    onClose: () -> Unit,
) {
    var pickingFrom by remember { mutableStateOf(false) }
    var pickingTo by remember { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Réglages des devoirs", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f).semantics { heading() })
            TextButton(onClick = { onFilters(HomeworkFilters()) }, enabled = !filters.isDefault) { Text("Tout effacer") }
        }
        Text(
            "${HomeworkFiltering.countLabel(matchCount)} correspondant${if (matchCount > 1) "s" else ""}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        TextButton(onClick = onJumpToDate) { Text("Aller à une date") }
        SheetSection("Période")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            DueRange.entries.forEach { range ->
                FilterChip(
                    selected = filters.range == range,
                    onClick = {
                        onFilters(
                            if (range == DueRange.CUSTOM) filters.copy(range = range)
                            else filters.copy(range = range, customFrom = null, customTo = null),
                        )
                    },
                    label = { Text(range.label) },
                )
            }
        }
        if (filters.range == DueRange.CUSTOM) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { pickingFrom = true }, modifier = Modifier.weight(1f)) {
                    Text("Du ${filters.customFrom?.format(dayMonthFormat) ?: "…"}")
                }
                OutlinedButton(onClick = { pickingTo = true }, modifier = Modifier.weight(1f)) {
                    Text("Au ${filters.customTo?.format(dayMonthFormat) ?: "…"}")
                }
            }
        }

        SheetSection("Statut")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf(HomeworkStatus.TODO, HomeworkStatus.STARTED, HomeworkStatus.DONE).forEach { status ->
                FilterChip(
                    selected = status in filters.statuses,
                    onClick = {
                        val next = if (status in filters.statuses) filters.statuses - status else filters.statuses + status
                        onFilters(filters.copy(statuses = next))
                    },
                    label = { Text(HomeworkFiltering.statusLabel(status)) },
                )
            }
        }

        SheetSection("Matière")
        if (subjects.isEmpty()) {
            Text("Aucune matière synchronisée.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                subjects.forEach { subject ->
                    FilterChip(
                        selected = subject in filters.subjects,
                        onClick = {
                            val next = if (subject in filters.subjects) filters.subjects - subject else filters.subjects + subject
                            onFilters(filters.copy(subjects = next))
                        },
                        label = { Text(subject) },
                    )
                }
            }
        }

        SheetSection("Autres filtres")
        FilterChip(
            selected = filters.withAttachmentsOnly,
            onClick = { onFilters(filters.copy(withAttachmentsOnly = !filters.withAttachmentsOnly)) },
            label = { Text("Avec pièce jointe") },
        )

        SheetSection("Affichage")
        Text("Regrouper", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            HomeworkGrouping.entries.forEach { grouping ->
                FilterChip(
                    selected = planner.homeworkGrouping == grouping,
                    onClick = { onPlanner(planner.copy(homeworkGrouping = grouping)) },
                    label = { Text(grouping.label) },
                )
            }
        }
        Text("Trier", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            HomeworkSort.entries.forEach { sort ->
                FilterChip(
                    selected = planner.homeworkSort == sort,
                    onClick = { onPlanner(planner.copy(homeworkSort = sort)) },
                    label = { Text(sort.label) },
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = onOpenSettings, modifier = Modifier.weight(1f)) {
                Icon(Icons.Rounded.Tune, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Réglages")
            }
            Button(onClick = onClose, modifier = Modifier.weight(1f)) { Text("Afficher") }
        }
    }

    if (pickingFrom) {
        PlannerDatePickerDialog(
            initial = filters.customFrom ?: LocalDate.now(parisZone),
            title = "Début de la plage",
            onDismiss = { pickingFrom = false },
            confirmLabel = "Choisir ce début",
        ) { picked -> onFilters(filters.copy(range = DueRange.CUSTOM, customFrom = picked)); pickingFrom = false }
    }
    if (pickingTo) {
        PlannerDatePickerDialog(
            initial = filters.customTo ?: filters.customFrom ?: LocalDate.now(parisZone),
            title = "Fin de la plage",
            onDismiss = { pickingTo = false },
            confirmLabel = "Choisir cette fin",
        ) { picked -> onFilters(filters.copy(range = DueRange.CUSTOM, customTo = picked)); pickingTo = false }
    }
}

@Composable
private fun SheetSection(title: String) {
    Text(title, modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
}
