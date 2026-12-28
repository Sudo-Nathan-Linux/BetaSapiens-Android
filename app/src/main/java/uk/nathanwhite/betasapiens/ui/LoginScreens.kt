package uk.nathanwhite.betasapiens.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import uk.nathanwhite.betasapiens.data.remote.AuthFailureKind

internal fun passwordTransformation(visible: Boolean): VisualTransformation =
    if (visible) VisualTransformation.None else PasswordVisualTransformation()

/**
 * The verification headline is ÉcoleDirecte's own question. When the payload carried none we say so
 * plainly instead of inventing a question the school never asked.
 */
internal fun challengeQuestionText(question: String): String =
    question.trim().ifBlank { "ÉcoleDirecte n’a pas transmis l’intitulé de la question." }

internal fun challengeQuestionIsAuthentic(question: String): Boolean = question.isNotBlank()

/** Outer and card padding (dp): narrow phones and large font scales keep room for the fields. */
internal data class AuthPagePadding(val outer: Int, val card: Int)

internal fun authPagePadding(screenWidthDp: Int): AuthPagePadding =
    if (screenWidthDp < 360) AuthPagePadding(outer = 12, card = 16) else AuthPagePadding(outer = 24, card = 24)

/**
 * Frame of the sign-in screens and their diagnostic. It draws its own background and keeps clear of the system bars
 * and the keyboard: outside the main scaffold nothing did, so the form slid under the status bar
 * and stayed on a light window in dark mode.
 */
@Composable
internal fun AuthPage(content: @Composable ColumnScope.() -> Unit) {
    val spacing = authPagePadding(LocalConfiguration.current.screenWidthDp)
    Surface(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(spacing.outer.dp),
            contentAlignment = Alignment.Center,
        ) {
            Card(Modifier.widthIn(max = 560.dp).fillMaxWidth(), shape = MaterialTheme.shapes.large) {
                Column(Modifier.padding(spacing.card.dp), verticalArrangement = Arrangement.spacedBy(16.dp), content = content)
            }
        }
    }
}

@Composable
fun DirectEcoleDirecteLogin(
    state: AuthUiState.LoggedOut,
    identifier: String,
    onIdentifierChange: (String) -> Unit,
    rememberDevice: Boolean,
    onRememberDeviceChange: (Boolean) -> Unit,
    hasSavedCredentials: Boolean,
    onLogin: (String, CharArray, Boolean, Boolean) -> Unit,
    onUseSaved: ((CharArray) -> Unit) -> Unit,
    onForgetSaved: () -> Unit,
    onReturnToCache: () -> Unit,
    onResetAccount: () -> Unit,
    onOpenDiagnostic: () -> Unit,
) {
    // The password lives only in this composition: never in saved instance state, never logged.
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    // Off by default: identifiers are kept only on an explicit, informed choice.
    var saveCredentials by rememberSaveable { mutableStateOf(false) }
    var showOptions by rememberSaveable { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
    val canSubmit = identifier.isNotBlank() && password.isNotEmpty() && !state.loading
    val submit = {
        if (canSubmit) {
            keyboard?.hide()
            focus.clearFocus()
            val chars = password.toCharArray()
            password = ""
            passwordVisible = false
            onLogin(identifier, chars, rememberDevice, saveCredentials)
        }
    }
    // Back returns to the cached data the form was opened from, instead of leaving the app.
    BackHandler(enabled = state.canReturnToCache && !state.loading, onBack = onReturnToCache)
    AuthPage {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Rounded.School, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(36.dp))
            Text(if (state.canReturnToCache) "Se reconnecter" else "Connexion ÉcoleDirecte", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
        }
        if (state.notice == null) {
            Text("Utilise tes identifiants ÉcoleDirecte habituels. La connexion est directe, sans intermédiaire.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.medium) {
                Text(state.notice, Modifier.fillMaxWidth().padding(12.dp), style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (hasSavedCredentials) {
            FilledTonalButton(
                onClick = { onUseSaved { chars -> password = String(chars); chars.fill('\u0000'); saveCredentials = true } },
                modifier = Modifier.fillMaxWidth(),
                enabled = !state.loading,
            ) {
                Icon(Icons.Rounded.Key, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Remplir avec mes identifiants enregistrés")
            }
        }
        OutlinedTextField(identifier, { onIdentifierChange(it.take(256)) }, Modifier.fillMaxWidth(), label = { Text("Identifiant") }, singleLine = true, enabled = !state.loading,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next, autoCorrectEnabled = false))
        OutlinedTextField(
            value = password,
            onValueChange = { password = it.take(512) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Mot de passe") },
            visualTransformation = passwordTransformation(passwordVisible),
            trailingIcon = {
                IconButton(onClick = { passwordVisible = !passwordVisible }) {
                    Icon(
                        if (passwordVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        contentDescription = if (passwordVisible) "Masquer le mot de passe" else "Afficher le mot de passe",
                    )
                }
            },
            singleLine = true,
            enabled = !state.loading,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done, autoCorrectEnabled = false),
            keyboardActions = KeyboardActions(onDone = { submit() }),
        )
        LabeledCheckbox(
            checked = rememberDevice,
            enabled = !state.loading,
            onChange = onRememberDeviceChange,
            title = "Rester connecté sur cet appareil",
            detail = if (rememberDevice) "La session se renouvelle seule tant qu’ÉcoleDirecte reconnaît cet appareil, sans réutiliser ton mot de passe."
                else "Il faudra te reconnecter à chaque expiration de la session.",
        )
        state.error?.let { AuthErrorText(loginErrorTitle(state.errorKind), it) }
        if (state.errorKind in setOf(AuthFailureKind.INVALID_CREDENTIALS, AuthFailureKind.PROVIDER_REFUSED)) {
            TextButton(onClick = { runCatching { uriHandler.openUri("https://www.ecoledirecte.com/login") } }) {
                Text("Vérifier sur le site officiel")
            }
        }
        if (state.accountMismatch) {
            OutlinedButton(onClick = { confirmReset = true }, Modifier.fillMaxWidth(), enabled = !state.loading) {
                Text("Effacer les données de l’appareil")
            }
        }
        Button(onClick = submit, enabled = canSubmit, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
            if (state.loading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Icon(Icons.Rounded.Lock, null)
            Spacer(Modifier.width(8.dp)); Text(if (state.loading) "Connexion en cours…" else "Se connecter")
        }
        if (state.canReturnToCache) {
            TextButton(onClick = onReturnToCache, Modifier.fillMaxWidth(), enabled = !state.loading) { Text("Continuer hors connexion") }
        }
        // Secondary choice folded away: two long check boxes made the form look like a contract.
        TextButton(onClick = { showOptions = !showOptions }, Modifier.semantics { contentDescription = if (showOptions) "Masquer les options de connexion" else "Afficher les options de connexion" }) {
            Text("Options")
            Icon(if (showOptions) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null)
        }
        if (showOptions) {
            LabeledCheckbox(
                checked = saveCredentials,
                enabled = !state.loading,
                onChange = { saveCredentials = it },
                title = "Enregistrer mes identifiants",
                detail = "Pour pré-remplir ce formulaire, jamais pour te connecter à ta place. Chiffrés sur l’appareil et exclus des sauvegardes.",
            )
            if (hasSavedCredentials) TextButton(onClick = onForgetSaved, enabled = !state.loading) { Text("Oublier les identifiants enregistrés") }
        }
        TextButton(onClick = onOpenDiagnostic, enabled = !state.loading) { Text("Diagnostic de connexion") }
        Text("Si ÉcoleDirecte demande une vérification, c’est toi qui y réponds.",style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (confirmReset) AccountResetDialog(onConfirm = { confirmReset = false; onResetAccount() }, onDismiss = { confirmReset = false })
}

@Composable
private fun LabeledCheckbox(checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit, title: String, detail: String) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .toggleable(checked, enabled = enabled, role = Role.Checkbox, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked, onCheckedChange = null, enabled = enabled)
        Spacer(Modifier.width(10.dp))
        Column {
            Text(title)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Explicit confirmation before the only operation that deletes cached school data. */
@Composable
internal fun AccountResetDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Effacer les données de l’appareil ?") },
        text = { Text("Notes, devoirs, emploi du temps, objectifs, scénarios, session et identifiants enregistrés seront supprimés de cet appareil. Tu pourras ensuite te connecter avec un autre compte.") },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Tout effacer") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

/** Error read out by TalkBack as soon as it appears, since focus stays on the button just pressed. */
@Composable
private fun AuthErrorText(title: String, message: String) {
    Surface(color = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer, shape = MaterialTheme.shapes.medium) {
        Column(
            Modifier.fillMaxWidth().padding(12.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(message, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/**
 * A tap on an answer sends it. What is shown comes only from [state], so composing this screen again,
 * after a rotation for instance, sends nothing; [VerificationGate] makes the first tap the only one.
 */
@Composable
fun SecondaryVerificationScreen(state: AuthUiState.Challenge, onCancel: () -> Unit, onVerify: (Int) -> Unit) {
    // Back abandons this verification and returns to the form; it no longer closes the app.
    BackHandler(enabled = !state.loading, onBack = onCancel)
    AuthPage {
        Text("Vérification ÉcoleDirecte", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
        Text("Cette question vient directement d’ÉcoleDirecte. Touche ta réponse : elle est envoyée aussitôt, une seule fois.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            challengeQuestionText(state.question),
            style = MaterialTheme.typography.titleMedium,
            color = if (challengeQuestionIsAuthentic(state.question)) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
            modifier = Modifier.semantics { heading() },
        )
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.semantics { contentDescription = "Réponses proposées par ÉcoleDirecte" },
        ) {
            // Full-width buttons rather than chips: ÉcoleDirecte answers can be long, and a chip
            // clipped them to a single unreadable line.
            state.choices.forEachIndexed { index, value ->
                val sending = state.submitted == index
                Surface(
                    onClick = { onVerify(index) },
                    enabled = !state.loading,
                    shape = MaterialTheme.shapes.medium,
                    color = if (sending) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth().semantics { role = Role.Button },
                ) {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // The surface does not dim by itself: the other answers must look closed.
                        val closed = state.loading && !sending
                        Text(value, Modifier.weight(1f), color = LocalContentColor.current.copy(alpha = if (closed) 0.38f else 1f))
                        if (sending) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    }
                }
            }
        }
        if (state.loading) Text(
            "Vérification en cours…",
            Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.titleSmall,
        )
        state.error?.let { AuthErrorText("Vérification ÉcoleDirecte", it) }
        TextButton(onCancel, Modifier.fillMaxWidth(), enabled = !state.loading) { Text("Recommencer la connexion") }
    }
}
