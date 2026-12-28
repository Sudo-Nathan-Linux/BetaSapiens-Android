package uk.nathanwhite.betasapiens.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import kotlinx.coroutines.delay
import uk.nathanwhite.betasapiens.data.local.CourseEntity
import uk.nathanwhite.betasapiens.data.local.HomeworkEntity
import uk.nathanwhite.betasapiens.domain.Course
import uk.nathanwhite.betasapiens.domain.DayOverview
import uk.nathanwhite.betasapiens.domain.HomeworkFiltering
import uk.nathanwhite.betasapiens.domain.HomeworkStatus
import uk.nathanwhite.betasapiens.domain.PlannerHomework
import uk.nathanwhite.betasapiens.domain.SubjectGrades

/**
 * Pull-to-refresh shared by the data tabs. The gesture is a shortcut: the labelled button of the
 * home screen and the one in Réglages stay available to everyone.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RefreshableTab(refreshing: Boolean, onRefresh: () -> Unit, content: @Composable () -> Unit) {
    // A refresh that ends at once (signed out, already done) must still release the indicator.
    var requested by remember { mutableStateOf(false) }
    LaunchedEffect(requested) {
        if (requested) { delay(400); requested = false }
    }
    PullToRefreshBox(
        isRefreshing = refreshing || requested,
        onRefresh = { requested = true; onRefresh() },
        modifier = Modifier.fillMaxSize(),
    ) { content() }
}

private const val HOME_HOMEWORK_COUNT = 4

/** The day at a glance: where to be now, what is next, what is due, and the last result. */
@Composable
internal fun HomeScreen(
    subjects: List<SubjectGrades>,
    gradeRows: List<GradeFeedRow>,
    homework: List<HomeworkEntity>,
    courses: List<CourseEntity>,
    syncing: Boolean,
    onSync: () -> Unit,
    navigate: (AppDestination) -> Unit,
    onGrade: (String) -> Unit,
    onHomework: (String) -> Unit,
    onStatus: (String, HomeworkStatus) -> Unit,
    lastSyncAt: Long?,
    lastSyncError: String?,
) {
    // Ticks every minute, so "dans 25 min" and the current course stay true while the app is open.
    val minute = rememberMinuteOfDay(enabled = true)
    val today = rememberToday()
    val now = remember(minute, today, courses) { System.currentTimeMillis() }
    val overview = remember(courses, now) { DayOverview.at(courses.map { it.toDomain() }, now, parisZone) }
    val planned = remember(homework) { homework.map { it.toPlanner() } }
    val due = remember(planned, today) { HomeworkFiltering.nextDue(planned, today, parisZone, HOME_HOMEWORK_COUNT) }
    val pending = remember(planned, today) { HomeworkFiltering.pendingCount(planned, today, parisZone) }
    val average = periodOverallAverage(subjects)
    val term = subjects.firstOrNull()?.grades?.firstOrNull()?.period.orEmpty()
    val colors = MaterialTheme.colorScheme

    RefreshableTab(syncing, onSync) {
        Page {
            item {
                Column(Modifier.fillMaxWidth().padding(horizontal = 2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        today.format(fullDayFormat).capitalizeFrench(),
                        Modifier.semantics { heading() },
                        style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold,
                    )
                    SyncStatusCard(lastSyncAt, lastSyncError, syncing, onSync)
                }
            }
            item { DayCard(overview, now) { navigate(AppDestination.TIMETABLE) } }
            item {
                SectionTitle(if (pending == 0) "Devoirs" else "À rendre · $pending", "Tout voir") { navigate(AppDestination.HOMEWORK) }
            }
            item {
                if (due.isEmpty()) QuietText(if (homework.isEmpty()) "Aucun devoir synchronisé." else "Rien à rendre : tout est à jour.")
                else BetaCard(Modifier.fillMaxWidth(), containerColor = colors.surfaceContainerHigh) {
                    due.forEachIndexed { index, item ->
                        if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = colors.outlineVariant)
                        DueRow(item, today, { onHomework(item.id) }) { onStatus(item.id, HomeworkStatus.DONE) }
                    }
                }
            }
            item { SectionTitle("Notes", "Toutes") { navigate(AppDestination.GRADES) } }
            item {
                BetaCard(Modifier.fillMaxWidth(), containerColor = colors.surfaceContainerHigh) {
                    Column(Modifier.padding(6.dp)) {
                        CompactRow("Moyenne générale", term.ifBlank { null }, average?.let { "${it.grade()} / 20" } ?: "—") { navigate(AppDestination.GRADES) }
                        gradeRows.firstOrNull()?.let { GradeRow(it, onGrade) }
                    }
                }
            }
            item { CompactRow("Mon planning", "Cours et travail personnel du jour") { navigate(AppDestination.ORGANIZATION) } }
        }
    }
}

@Composable
private fun DayCard(overview: DayOverview, now: Long, onOpen: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val current = overview.current
    val next = overview.next
    Card(
        onClick = onOpen, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = colors.primaryContainer, contentColor = colors.onPrimaryContainer),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (current != null) {
                CourseSummary("En cours, jusqu’à ${current.endAt.timeLabel()}", current, prominent = true)
                LinearProgressIndicator(
                    progress = { overview.progress },
                    modifier = Modifier.fillMaxWidth(),
                    color = colors.onPrimaryContainer,
                    trackColor = colors.onPrimaryContainer.copy(alpha = 0.2f),
                )
            }
            if (next != null) {
                val lead = if (current == null) "Prochain cours" else "Ensuite"
                CourseSummary("$lead, ${DayOverview.startLabel(next.startAt, now, parisZone)}", next, prominent = current == null)
            }
            if (current == null && next == null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Rounded.CalendarMonth, null)
                    Column(Modifier.weight(1f)) {
                        Text("Aucun cours à venir", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text("Le planning enregistré ne contient pas d’autre cours.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            val facts = listOfNotNull(
                when (overview.remainingToday) { 0 -> null; 1 -> "Encore 1 cours aujourd’hui"; else -> "Encore ${overview.remainingToday} cours aujourd’hui" },
                when (overview.cancelledToday) { 0 -> null; 1 -> "1 cours annulé"; else -> "${overview.cancelledToday} cours annulés" },
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(facts.joinToString(" · ").ifEmpty { "Voir l’emploi du temps" }, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                Icon(Icons.Rounded.ChevronRight, null, Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun CourseSummary(label: String, course: Course, prominent: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        Text(
            course.subject,
            style = if (prominent) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        val place = listOfNotNull(course.room?.takeIf(String::isNotBlank), course.teacher?.takeIf(String::isNotBlank)).joinToString(" · ")
        if (place.isNotEmpty()) Text(place, style = MaterialTheme.typography.bodyMedium)
    }
}

/** Two distinct targets: the box ticks the homework off, the text opens its details. */
@Composable
private fun DueRow(item: PlannerHomework, today: LocalDate, onOpen: () -> Unit, onDone: () -> Unit) {
    val (title, _) = homeworkDisplayText(item.title, item.description)
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val (_, subjectColor) = subjectTone(item.subject, dark)
    val date = HomeworkFiltering.dueDate(item, parisZone)
    val deadline = HomeworkFiltering.relativeLabel(date, today) ?: date.format(dayMonthFormat)
    val shortTitle = title.lineSequence().first().take(80)
    Row(Modifier.fillMaxWidth().padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(
            checked = false, onCheckedChange = { onDone() },
            modifier = Modifier.semantics { contentDescription = "Marquer « $shortTitle » comme terminé" },
        )
        Column(
            Modifier.weight(1f).clickable(onClickLabel = "Voir le devoir", onClick = onOpen)
                .heightIn(min = 56.dp).padding(horizontal = 6.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Text(item.subject.ifBlank { "Sans matière" }, style = MaterialTheme.typography.labelMedium, color = subjectColor)
            Text(title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Text(
            deadline, Modifier.padding(end = 14.dp), style = MaterialTheme.typography.labelMedium,
            color = if (!date.isAfter(today.plusDays(1))) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
