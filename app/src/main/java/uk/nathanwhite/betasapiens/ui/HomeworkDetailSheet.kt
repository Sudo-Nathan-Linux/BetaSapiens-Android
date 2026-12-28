package uk.nathanwhite.betasapiens.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import uk.nathanwhite.betasapiens.data.local.HomeworkEntity
import uk.nathanwhite.betasapiens.data.local.HomeworkSubtaskEntity
import uk.nathanwhite.betasapiens.domain.HomeworkFiltering
import uk.nathanwhite.betasapiens.domain.HomeworkStatus
import uk.nathanwhite.betasapiens.domain.HomeworkTracking

/** Everything the student can do to one homework, gathered so the sheet keeps a short signature. */
internal class HomeworkActions(
    val onStatus: (String, HomeworkStatus) -> Unit,
    val onNotes: (String, String) -> Unit,
    val onAddStep: (String, String) -> Unit,
    val onStep: (HomeworkSubtaskEntity, Boolean) -> Unit,
    val onDeleteStep: (HomeworkSubtaskEntity) -> Unit,
    val onOpenDate: (LocalDate) -> Unit,
)

/**
 * Full homework over the current tab. Cards cut long instructions; this is where they can be read
 * whole and copied, with the student's own steps and notes, which stay on the device.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HomeworkDetailSheet(
    homework: HomeworkEntity,
    steps: List<HomeworkSubtaskEntity>,
    today: LocalDate,
    actions: HomeworkActions,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        val item = homework.toPlanner()
        val (title, detail) = homeworkDisplayText(item.title, item.description)
        val date = HomeworkFiltering.dueDate(item, parisZone)
        val deadline = listOfNotNull(HomeworkFiltering.dateTitle(date, today), HomeworkFiltering.relativeLabel(date, today)?.takeUnless { item.status == HomeworkStatus.DONE && date.isBefore(today) })
        val (_, subjectColor) = subjectTone(item.subject, MaterialTheme.colorScheme.surface.luminance() < 0.5f)
        val quiet = MaterialTheme.colorScheme.onSurfaceVariant
        Column(
            Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).semantics(mergeDescendants = true) { heading() }, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(item.subject.ifBlank { "Sans matière" }, style = MaterialTheme.typography.titleMedium, color = subjectColor)
                    Text("Pour le ${deadline.joinToString(" · ").replaceFirstChar(Char::lowercaseChar)}", style = MaterialTheme.typography.bodyMedium, color = quiet)
                }
                IconButton(onClick = { actions.onOpenDate(date) }) {
                    Icon(Icons.Rounded.CalendarMonth, contentDescription = "Voir l’emploi du temps de ce jour")
                }
            }
            StatusSelector(item.status) { actions.onStatus(item.id, it) }
            SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(title, style = if (detail == null) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.titleMedium)
                    detail?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
                }
            }
            if (item.attachmentCount > 0) {
                val plural = if (item.attachmentCount > 1) "s" else ""
                Text("${item.attachmentCount} pièce$plural jointe$plural, à ouvrir sur ÉcoleDirecte.", style = MaterialTheme.typography.bodyMedium, color = quiet)
            }
            StepList(homework.id, steps, actions)
            NotesField(homework, actions.onNotes)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StatusSelector(status: HomeworkStatus, onStatus: (HomeworkStatus) -> Unit) {
    val choices = listOf(HomeworkStatus.TODO to "À faire", HomeworkStatus.STARTED to "En cours", HomeworkStatus.DONE to "Terminé")
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        choices.forEachIndexed { index, (choice, label) ->
            SegmentedButton(
                selected = status == choice,
                onClick = { if (status != choice) onStatus(choice) },
                shape = SegmentedButtonDefaults.itemShape(index, choices.size),
                label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            )
        }
    }
}

@Composable
private fun StepList(homeworkId: String, steps: List<HomeworkSubtaskEntity>, actions: HomeworkActions) {
    var draft by rememberSaveable(homeworkId) { mutableStateOf("") }
    val add = {
        if (draft.isNotBlank()) {
            actions.onAddStep(homeworkId, draft)
            draft = ""
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val done = steps.count { it.completed }
        Text(
            if (steps.isEmpty()) "Mes étapes" else "Mes étapes · $done sur ${steps.size}",
            Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall,
        )
        steps.forEach { step ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.weight(1f).heightIn(min = 48.dp)
                        .toggleable(step.completed, role = Role.Checkbox) { actions.onStep(step, it) },
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Checkbox(step.completed, onCheckedChange = null)
                    Text(step.title, textDecoration = if (step.completed) TextDecoration.LineThrough else null)
                }
                IconButton(onClick = { actions.onDeleteStep(step) }) {
                    Icon(Icons.Rounded.Close, "Supprimer l’étape « ${step.title} »", Modifier.size(20.dp))
                }
            }
        }
        OutlinedTextField(
            value = draft,
            onValueChange = { draft = it.take(HomeworkTracking.MAX_STEP_CHARS) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("Ajouter une étape") },
            trailingIcon = { IconButton(onClick = add, enabled = draft.isNotBlank()) { Icon(Icons.Rounded.Add, "Ajouter l’étape") } },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { add() }),
        )
    }
}

/** Saved on demand and, whatever closes the sheet, when it goes away: nothing typed is lost. */
@Composable
private fun NotesField(homework: HomeworkEntity, onNotes: (String, String) -> Unit) {
    var draft by rememberSaveable(homework.id) { mutableStateOf(homework.personalNotes) }
    var saved by remember(homework.id) { mutableStateOf(homework.personalNotes) }
    val currentDraft by rememberUpdatedState(draft)
    val currentSaved by rememberUpdatedState(saved)
    val currentOnNotes by rememberUpdatedState(onNotes)
    DisposableEffect(homework.id) {
        onDispose { if (currentDraft != currentSaved) currentOnNotes(homework.id, currentDraft) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Mes notes", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        OutlinedTextField(
            value = draft,
            onValueChange = { draft = it.take(HomeworkTracking.MAX_NOTES_CHARS) },
            modifier = Modifier.fillMaxWidth(),
            minLines = 2,
            placeholder = { Text("Visible uniquement sur cet appareil") },
        )
        if (draft != saved) TextButton(onClick = { onNotes(homework.id, draft); saved = draft }, Modifier.align(Alignment.End)) { Text("Enregistrer") }
    }
}
