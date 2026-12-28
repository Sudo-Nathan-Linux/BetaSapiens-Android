package uk.nathanwhite.betasapiens.ui

import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import java.time.format.DateTimeFormatter
import java.util.Locale
import uk.nathanwhite.betasapiens.BuildConfig
import uk.nathanwhite.betasapiens.data.preferences.AppPreferences
import uk.nathanwhite.betasapiens.data.remote.DiagnosticEntry
import uk.nathanwhite.betasapiens.data.remote.DiagnosticSummary
import uk.nathanwhite.betasapiens.data.remote.LoginFact
import uk.nathanwhite.betasapiens.data.remote.SessionLogEntry

/** Text of the detailed journal. Pure, and built only from numbers and fixed labels. */
internal object DiagnosticPresenter {
    /** The Android clipboard is not made for thousands of lines; the export has them all. */
    const val MAX_COPIED = 300
    const val EXPLANATION = "Jusqu’à 2 000 événements sur 90 jours, 256 Ko au plus : étapes de connexion, accès d’appareil, codes de réponse, durées, " +
        "et forme des échanges de connexion (champs connus présents, absents ou vides, sans leur valeur). Jamais d’identifiant, de mot de passe, de jeton, de question ou réponse de vérification, ni de donnée scolaire. Reste sur cet appareil, hors sauvegarde."
    private val stamp = DateTimeFormatter.ofPattern("d MMM · HH:mm:ss", Locale.FRENCH)

    fun line(entry: DiagnosticEntry): String {
        val facts = listOfNotNull(
            entry.event?.label,
            entry.access?.label,
            entry.flag?.let { if (it) "oui" else "non" },
            entry.outcome?.label,
            entry.http?.let { "HTTP $it" },
            entry.code?.let { "code $it" },
            entry.durationMs?.let { "$it ms" },
            entry.facts?.let { LoginFact.of(it).joinToString(", ") { fact -> fact.label } },
        )
        val prefix = "${entry.at.atParis().format(stamp)} : ${entry.step.label}"
        return if (facts.isEmpty()) prefix else "$prefix — ${facts.joinToString(", ")}"
    }

    /** [report], then the [max] most recent entries, newest first like the session journal. */
    fun text(report: String, entries: List<DiagnosticEntry>, max: Int = Int.MAX_VALUE): String = buildString {
        appendLine(report)
        appendLine()
        val shown = entries.takeLast(max)
        appendLine(if (shown.size < entries.size) "Journal détaillé (${shown.size} plus récents sur ${entries.size}) :" else "Journal détaillé (${entries.size}) :")
        shown.asReversed().forEach { appendLine("- ${line(it)}") }
    }.trimEnd()

    fun summary(value: DiagnosticSummary): String {
        val count = if (value.count > 1) "${value.count} événements" else "${value.count} événement"
        val since = value.oldestAt?.let { " depuis le ${SessionHealthPresenter.date(it)}" }.orEmpty()
        return "$count$since · ${(value.bytes + 1023) / 1024} Ko"
    }
}

/** The opt-in switch and, while it is on, what was collected and the three things to do with it. */
@Composable
internal fun DetailedDiagnosticSection(
    summary: DiagnosticSummary,
    notice: String?,
    onEnabled: (Boolean) -> Unit,
    onCopy: (onReady: (String) -> Unit) -> Unit,
    onExport: (Uri) -> Unit,
    onClear: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    var confirmStop by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { target ->
        if (target != null) onExport(target)
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ToggleSetting("Journal détaillé", DiagnosticPresenter.EXPLANATION, summary.enabled) { wanted ->
            if (wanted) onEnabled(true) else confirmStop = true
        }
        if (summary.enabled) {
            Text(DiagnosticPresenter.summary(summary), style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(onClick = { onCopy { clipboard.setText(AnnotatedString(it)) } }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.ContentCopy, null)
                Text(
                    if (summary.count > DiagnosticPresenter.MAX_COPIED) "Copier les ${DiagnosticPresenter.MAX_COPIED} derniers" else "Copier le journal détaillé",
                    Modifier.padding(start = 8.dp),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { export.launch("betasapiens-diagnostic.txt") }, modifier = Modifier.weight(1f)) { Text("Exporter") }
                OutlinedButton(onClick = { confirmClear = true }, modifier = Modifier.weight(1f)) { Text("Effacer") }
            }
        }
        Text(
            if (summary.enabled) "Désactiver l’option arrête la collecte et efface ce contenu." else "Désactivé : aucun détail n’est enregistré.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        notice?.let {
            Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (confirmStop) ConfirmDialog(
        "Désactiver le journal détaillé ?",
        "La collecte s’arrête aussitôt et tout son contenu est effacé. Copie-le ou exporte-le d’abord si tu en as besoin. Le journal de la session n’est pas touché.",
        "Désactiver et effacer", onConfirm = { confirmStop = false; onEnabled(false) }, onDismiss = { confirmStop = false },
    )
    if (confirmClear) ConfirmDialog(
        "Effacer le journal détaillé ?",
        "Son contenu est supprimé et la collecte continue. Le journal de la session n’est pas touché.",
        "Effacer", onConfirm = { confirmClear = false; onClear() }, onDismiss = { confirmClear = false },
    )
}

@Composable
private fun ConfirmDialog(title: String, text: String, action: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(action) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

/** One dated reason of the session journal, shared by both diagnostic screens. */
@Composable
internal fun SessionLogRow(entry: SessionLogEntry) {
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { }, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(SessionHealthPresenter.date(entry.at), Modifier.widthIn(min = 104.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(entry.event.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    }
}

/**
 * Diagnostic reachable from the sign-in form, when no session opens the main screens: the past
 * reasons stay readable, and the detailed journal can be switched on before signing in.
 */
@Composable
internal fun SignInDiagnosticScreen(
    settings: AppPreferences,
    reconnect: String?,
    detailed: @Composable (report: () -> String) -> Unit,
    onBack: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    val report = {
        val health = SessionHealthPresenter.describe(false, reconnect, settings.sessionLog, System.currentTimeMillis())
        SessionHealthPresenter.report(BuildConfig.VERSION_NAME, Build.VERSION.SDK_INT, health, settings.sessionLog, settings.lastSyncAt)
    }
    BackHandler(onBack = onBack)
    AuthPage {
        Text("Diagnostic", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
        detailed(report)
        Text("Journal de la session", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        if (settings.sessionLog.isEmpty()) Text("Rien à signaler pour l’instant.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        settings.sessionLog.asReversed().forEach { SessionLogRow(it) }
        OutlinedButton(onClick = { clipboard.setText(AnnotatedString(report())); copied = true }, modifier = Modifier.fillMaxWidth()) {
            Text(if (copied) "Rapport copié" else "Copier le rapport")
        }
        TextButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Retour à la connexion") }
    }
}
