package uk.nathanwhite.betasapiens.ui

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.HourglassEmpty
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import uk.nathanwhite.betasapiens.BuildConfig
import uk.nathanwhite.betasapiens.data.preferences.AppPreferences
import uk.nathanwhite.betasapiens.ui.theme.LocalBetaLayout

/** Shown while the encrypted cache opens; announced, so the first seconds are not silent. */
@Composable
internal fun StartupScreen() {
    Surface(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().semantics { contentDescription = "Ouverture de BetaSapiens" }, contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
    }
}

/** The local store did not open. No sign-in form here: neither the session nor the data is lost. */
@Composable
internal fun StorageUnavailableScreen(message: String, onRetry: () -> Unit) {
    Surface(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp), contentAlignment = Alignment.Center) {
            Column(Modifier.widthIn(max = 480.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Rounded.Lock, null, Modifier.size(44.dp), tint = MaterialTheme.colorScheme.primary)
                Text("Stockage momentanément indisponible", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                Text(message, textAlign = TextAlign.Center)
                Text(
                    "Rien n’a été effacé et tu n’as pas été déconnecté. Réessaie ; si le problème persiste, redémarre l’appareil.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                )
                Button(onRetry) { Text("Réessayer") }
            }
        }
    }
}

/** One readable card for the state of the session, shared by Compte and Diagnostic. */
@Composable
internal fun SessionHealthCard(health: SessionHealthCopy) {
    val colors = MaterialTheme.colorScheme
    val (container, content, icon) = when (health.level) {
        SessionHealthLevel.GOOD -> Triple(colors.secondaryContainer, colors.onSecondaryContainer, Icons.Rounded.CloudDone)
        SessionHealthLevel.ATTENTION -> Triple(colors.tertiaryContainer, colors.onTertiaryContainer, Icons.Rounded.HourglassEmpty)
        SessionHealthLevel.DISCONNECTED -> Triple(colors.errorContainer, colors.onErrorContainer, Icons.Rounded.CloudOff)
    }
    Surface(Modifier.fillMaxWidth(), color = container, contentColor = content, shape = MaterialTheme.shapes.large) {
        Row(
            Modifier.padding(18.dp).semantics(mergeDescendants = true) { },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(icon, null, Modifier.size(28.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(health.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(health.detail, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** A tap used to destroy the session and its device access at once. */
@Composable
internal fun SignOutDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Se déconnecter ?") },
        text = {
            Text("L’accès d’appareil fourni par ÉcoleDirecte sera supprimé : il faudra saisir de nouveau ton mot de passe, et peut-être répondre à une vérification. Tes données scolaires restent sur l’appareil.")
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Se déconnecter") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Rester connecté") } },
    )
}

/** Explains the session with facts: its state, then the dated reasons of its last changes. */
@Composable
internal fun DiagnosticScreen(
    auth: AuthUiState.Authenticated,
    settings: AppPreferences,
    onSync: () -> Unit,
    onReconnect: () -> Unit,
    detailed: @Composable (report: () -> String) -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    val connected = settings.hasSchoolSession && auth.reconnect == null
    val health = SessionHealthPresenter.describe(connected, auth.reconnect, settings.sessionLog, System.currentTimeMillis())
    val layout = LocalBetaLayout.current
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val report = { SessionHealthPresenter.report(BuildConfig.VERSION_NAME, Build.VERSION.SDK_INT, health, settings.sessionLog, settings.lastSyncAt) }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(layout.pagePadding.dp),
        verticalArrangement = Arrangement.spacedBy(layout.itemSpacing.dp),
    ) {
        item { SessionHealthCard(health) }
        item {
            if (connected) Button(onSync, Modifier.fillMaxWidth(), enabled = !auth.syncing) {
                Icon(Icons.Rounded.Sync, null)
                Text(if (auth.syncing) "Synchronisation…" else "Tester la synchronisation", Modifier.padding(start = 8.dp))
            } else Button(onReconnect, Modifier.fillMaxWidth()) { Text("Se reconnecter") }
        }
        item { Text("Journal de la session", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium) }
        if (settings.sessionLog.isEmpty()) {
            item { Text("Rien à signaler pour l’instant. Les prochains renouvellements apparaîtront ici.", color = quiet) }
        }
        items(settings.sessionLog.asReversed()) { entry -> SessionLogRow(entry) }
        item {
            OutlinedButton(
                onClick = {
                    clipboard.setText(AnnotatedString(report()))
                    copied = true
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Rounded.ContentCopy, null)
                Text(if (copied) "Rapport copié" else "Copier le rapport", Modifier.padding(start = 8.dp))
            }
        }
        item { detailed(report) }
        item {
            Text(
                "Le journal de la session et le rapport ne contiennent que des dates et des motifs : ni identifiant, ni jeton, ni donnée scolaire. Connexion HTTPS directe à api.ecoledirecte.com ; cache Room chiffré par SQLCipher.",
                style = MaterialTheme.typography.bodySmall, color = quiet,
            )
        }
    }
}
