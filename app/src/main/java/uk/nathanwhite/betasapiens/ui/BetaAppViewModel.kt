package uk.nathanwhite.betasapiens.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uk.nathanwhite.betasapiens.data.BetaSapiensRepository
import uk.nathanwhite.betasapiens.data.toDomain
import uk.nathanwhite.betasapiens.data.local.CourseEntity
import uk.nathanwhite.betasapiens.data.local.DetectedChangeEntity
import uk.nathanwhite.betasapiens.data.local.HomeworkEntity
import uk.nathanwhite.betasapiens.data.local.HomeworkSubtaskEntity
import uk.nathanwhite.betasapiens.data.preferences.AppPreferences
import uk.nathanwhite.betasapiens.data.preferences.AppPreferencesStore
import uk.nathanwhite.betasapiens.data.remote.ApiException
import uk.nathanwhite.betasapiens.data.remote.AuthFailureKind
import uk.nathanwhite.betasapiens.data.remote.AuthResult
import uk.nathanwhite.betasapiens.data.remote.DiagnosticJournal
import uk.nathanwhite.betasapiens.data.remote.DiagnosticSummary
import uk.nathanwhite.betasapiens.data.remote.SessionNotice
import uk.nathanwhite.betasapiens.data.remote.StartupRoute
import uk.nathanwhite.betasapiens.data.remote.safeUserMessage
import uk.nathanwhite.betasapiens.domain.HomeworkFilters
import uk.nathanwhite.betasapiens.domain.HomeworkStatus
import uk.nathanwhite.betasapiens.domain.HomeworkTracking
import uk.nathanwhite.betasapiens.domain.ClassComparison
import uk.nathanwhite.betasapiens.domain.SubjectGrades
import uk.nathanwhite.betasapiens.domain.SyncFreshness
import uk.nathanwhite.betasapiens.notifications.NotificationRouting
import uk.nathanwhite.betasapiens.startup.StartupDependency
import uk.nathanwhite.betasapiens.startup.StartupGuard

sealed interface AuthUiState {
    data object Checking : AuthUiState

    /**
     * The encrypted local store did not open. This is not a sign-out: the session and the data are
     * still there, so the screen offers another try instead of a password field.
     */
    data class StorageUnavailable(val message: String) : AuthUiState

    /**
     * Sign-in form. [canReturnToCache] offers a way back to the cached data when the form was
     * opened from the reconnect banner; [accountMismatch] offers the explicit account reset.
     */
    data class LoggedOut(
        val error: String? = null,
        val loading: Boolean = false,
        val errorKind: AuthFailureKind? = null,
        val canReturnToCache: Boolean = false,
        val notice: String? = null,
    ) : AuthUiState {
        val accountMismatch: Boolean get() = errorKind == AuthFailureKind.ACCOUNT_MISMATCH
    }

    /**
     * [question] carries ÉcoleDirecte's own wording; nothing is invented. [submitted] is the choice
     * being sent, set by [VerificationGate] on the tap. Never persisted.
     */
    data class Challenge(val id: String, val question: String, val choices: List<String>, val submitted: Int? = null, val error: String? = null) : AuthUiState {
        val loading: Boolean get() = submitted != null
    }

    /**
     * Main app. When [reconnect] is set there is no usable session: cached data stays readable and a
     * banner offers the reconnection.
     */
    data class Authenticated(val syncing: Boolean = false, val message: String? = null, val reconnect: String? = null) : AuthUiState
}

/** Goal as observed from Room: [Loading] until the first emission, then the stored value or null. */
sealed interface StoredGoal {
    data object Loading : StoredGoal
    data class Loaded(val target: Double?) : StoredGoal
}

@OptIn(ExperimentalCoroutinesApi::class)
class BetaAppViewModel(application: Application) : AndroidViewModel(application) {
    /** Null until the encrypted database is open. Opening it can be retried without leaving the app. */
    private val opened = MutableStateFlow<BetaSapiensRepository?>(null)
    private val repository: BetaSapiensRepository? get() = opened.value
    private val mutableAuth = MutableStateFlow<AuthUiState>(AuthUiState.Checking)
    val auth: StateFlow<AuthUiState> = mutableAuth
    private var openJob: Job? = null
    private var syncJob: Job? = null
    private var logoutJob: Job? = null
    /** Reconnect reason kept while the sign-in form is open over the cached data. */
    private var pendingReconnect: String? = null
    private var lastSyncAttemptAt: Long? = null
    private val verification = VerificationGate()
    /** Independent of the encrypted database: readable from the sign-in form too. */
    private val diagnostics = DiagnosticJournal.get(application)
    internal val diagnosticSummary: StateFlow<DiagnosticSummary> = diagnostics.summary
    private val mutableDiagnosticNotice = MutableStateFlow<String?>(null)
    val diagnosticNotice: StateFlow<String?> = mutableDiagnosticNotice
    /** One at a time and in order: switching off then on must not end up off. */
    private val diagnosticIo = Dispatchers.IO.limitedParallelism(1)
    private val mutableAiAnswer = MutableStateFlow<String?>(null)
    val aiAnswer: StateFlow<String?> = mutableAiAnswer
    private val mutableAiLoading = MutableStateFlow(false)
    val aiLoading: StateFlow<Boolean> = mutableAiLoading
    private var aiJob: Job? = null
    private var aiAccountGeneration = 0L
    /** Epoch day requested from another screen, so "voir ce jour" lands on the right date. */
    private val mutableFocusDate = MutableStateFlow<Long?>(null)
    val focusDate: StateFlow<Long?> = mutableFocusDate
    /** Tab requested by a tapped notification, consumed once the main screen is shown. */
    private val mutableRequestedTab = MutableStateFlow<AppDestination?>(null)
    val requestedTab: StateFlow<AppDestination?> = mutableRequestedTab
    private val mutableHomeworkFilters = MutableStateFlow(HomeworkFilters())
    val homeworkFilters: StateFlow<HomeworkFilters> = mutableHomeworkFilters
    private var homeworkFiltersTouched = false
    private var homeworkFiltersJob: Job? = null
    private val mutableGoalFeedback = MutableStateFlow<GoalFeedback?>(null)
    val goalFeedback: StateFlow<GoalFeedback?> = mutableGoalFeedback
    private var goalJob: Job? = null

    private fun <T> observe(initial: T, source: (BetaSapiensRepository) -> Flow<T>): StateFlow<T> =
        opened.flatMapLatest { repository -> if (repository == null) flowOf(initial) else source(repository) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initial)

    val homework: StateFlow<List<HomeworkEntity>> = observe(emptyList()) { it.homework }
    val courses: StateFlow<List<CourseEntity>> = observe(emptyList()) { it.courses }
    val changes: StateFlow<List<DetectedChangeEntity>> = observe(emptyList()) { it.changes }
    internal val classComparisons: StateFlow<List<ClassComparison>> = observe(emptyList()) { it.classComparisons }
    /** Read directly: the theme must not wait for the encrypted database to open. */
    val settings: StateFlow<AppPreferences> = AppPreferencesStore(application).values
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppPreferences())
    val generalGoal: StateFlow<StoredGoal> = observe<StoredGoal>(StoredGoal.Loading) { available ->
        available.generalGoal.map { StoredGoal.Loaded(it) }
    }
    val subjects: StateFlow<List<SubjectGrades>> = observe(emptyList()) { available ->
        available.grades.map { entities ->
            entities.groupBy { it.subjectId }.map { (subject, grades) ->
                SubjectGrades(subject, subject, grades.firstNotNullOfOrNull { it.subjectWeight } ?: 1.0, grades.map { it.toDomain() })
            }.sortedBy { it.name }
        }
    }

    init {
        viewModelScope.launch(diagnosticIo) { diagnostics.enabled } // Publishes the summary.
        openStorage()
        viewModelScope.launch {
            settings.collect { preferences ->
                if (!homeworkFiltersTouched && preferences.planner.rememberHomeworkFilters) {
                    mutableHomeworkFilters.value = preferences.homeworkFilters
                }
            }
        }
    }

    /** Opens the encrypted store off the main thread, then decides the first screen from local state only. */
    fun openStorage() {
        if (openJob?.isActive == true || repository != null) return
        mutableAuth.value = AuthUiState.Checking
        openJob = viewModelScope.launch {
            val dependency = withContext(Dispatchers.IO) {
                StartupGuard.capture { BetaSapiensRepository(getApplication<Application>()) }
            }
            val available = when (dependency) {
                is StartupDependency.Ready -> dependency.value
                is StartupDependency.Failed -> {
                    mutableAuth.value = AuthUiState.StorageUnavailable(dependency.message)
                    return@launch
                }
            }
            try {
                available.applyPendingHomeworkActions()
                val state = available.startupState()
                opened.value = available
                mutableAuth.value = when (state.route) {
                    StartupRoute.SESSION -> AuthUiState.Authenticated()
                    StartupRoute.CACHED_RECONNECT -> AuthUiState.Authenticated(reconnect = state.notice ?: SessionNotice.SIGNED_OUT)
                    StartupRoute.LOGIN -> AuthUiState.LoggedOut(notice = state.notice)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                mutableAuth.value = AuthUiState.StorageUnavailable(StartupGuard.safeMessage(error))
                return@launch
            }
            refreshIfStale()
            watchSession(available)
        }
    }

    /** WorkManager can be the one told that the session is over: show it without waiting for a tap. */
    private suspend fun watchSession(available: BetaSapiensRepository) {
        available.settings.map { it.hasSchoolSession }.distinctUntilChanged().collect { present ->
            val state = mutableAuth.value as? AuthUiState.Authenticated ?: return@collect
            if (present || state.syncing || state.reconnect != null) return@collect
            val reason = available.settings.first().lastSyncError?.takeIf(SessionNotice::asksReconnection)
            mutableAuth.value = AuthUiState.Authenticated(reconnect = reason ?: SessionNotice.EXPIRED)
        }
    }

    /** The app came back to the front: apply notification actions, then refresh old data quietly. */
    fun onForeground() {
        val available = repository ?: return
        viewModelScope.launch {
            try { available.applyPendingHomeworkActions() }
            catch (error: CancellationException) { throw error }
            catch (_: Exception) { /* Kept for the next sync, which applies them too. */ }
            refreshIfStale()
        }
    }

    private suspend fun refreshIfStale() {
        val available = repository ?: return
        val state = mutableAuth.value as? AuthUiState.Authenticated ?: return
        if (state.syncing || state.reconnect != null) return
        val preferences = available.settings.first()
        if (SyncFreshness.shouldRefresh(preferences.syncEnabled, preferences.lastSyncAt, lastSyncAttemptAt, System.currentTimeMillis())) {
            startSync(quiet = true)
        }
    }

    fun login(identifier: String, password: CharArray, rememberDevice: Boolean, saveCredentials: Boolean) {
        val state = mutableAuth.value as? AuthUiState.LoggedOut
        val available = repository
        if (state == null || state.loading || available == null) {
            password.fill('\u0000')
            return
        }
        mutableAuth.value = state.copy(loading = true, error = null, errorKind = null)
        viewModelScope.launch {
            try { applyAuthResult(available.login(identifier, password, rememberDevice, saveCredentials), state.canReturnToCache) }
            catch (error: CancellationException) { password.fill('\u0000'); throw error }
            catch (error: Exception) {
                password.fill('\u0000')
                mutableAuth.value = state.copy(loading = false, error = error.safeUserMessage("Connexion impossible"), errorKind = AuthFailureKind.NETWORK)
            }
        }
    }

    /** Sends the tapped answer. [verification] lets it through once; every other call is ignored. */
    fun verify(challengeId: String, index: Int) {
        val available = repository ?: return
        val challenge = verification.submit(mutableAuth.value, challengeId, index) ?: return
        mutableAuth.value = challenge
        viewModelScope.launch {
            try {
                when (val result = available.verify(challengeId, index)) {
                    // Only a local input problem, where nothing was sent, keeps the same challenge on screen.
                    is AuthResult.Failure -> mutableAuth.value = if (result.kind == AuthFailureKind.LOCAL) verification.reopen(challenge, result.message)
                        else loggedOut(result.message, result.kind)
                    else -> applyAuthResult(result, pendingReconnect != null)
                }
            } catch (error: CancellationException) { throw error }
            catch (error: Exception) { mutableAuth.value = loggedOut(error.safeUserMessage("Vérification impossible"), AuthFailureKind.MFA_EXPIRED) }
        }
    }

    /** Leaves the verification: the in-memory challenge and the password it held are wiped. */
    fun cancelVerification() {
        val challenge = mutableAuth.value as? AuthUiState.Challenge ?: return
        if (challenge.loading) return
        repository?.cancelVerification(challenge.id)
        mutableAuth.value = loggedOut(null, null)
    }

    /** From the reconnect banner: open the sign-in form, keeping a way back to the cached data. */
    fun reconnect() {
        val state = mutableAuth.value as? AuthUiState.Authenticated ?: return
        if (state.syncing) return
        pendingReconnect = state.reconnect ?: SessionNotice.SIGNED_OUT
        mutableAuth.value = AuthUiState.LoggedOut(canReturnToCache = true, notice = pendingReconnect)
    }

    fun returnToCache() {
        val state = mutableAuth.value as? AuthUiState.LoggedOut ?: return
        if (state.loading || !state.canReturnToCache) return
        mutableAuth.value = AuthUiState.Authenticated(reconnect = pendingReconnect ?: SessionNotice.SIGNED_OUT)
    }

    /** One-shot, explicit reuse of saved identifiers. The caller owns and must wipe the password. */
    fun loadSavedCredentials(onLoaded: (String, CharArray) -> Unit) = viewModelScope.launch {
        val saved = repository?.savedCredentials()
        if (saved == null) {
            (mutableAuth.value as? AuthUiState.LoggedOut)?.let {
                mutableAuth.value = it.copy(error = "Identifiants enregistrés illisibles : saisis-les de nouveau.", errorKind = AuthFailureKind.LOCAL)
            }
            return@launch
        }
        onLoaded(saved.identifier, saved.password)
    }

    fun forgetSavedCredentials() = viewModelScope.launch { repository?.forgetSavedCredentials() }

    /** Explicit, destructive reset so that a different student can use this device. */
    fun resetAccount() {
        val available = repository ?: return
        if (logoutJob?.isActive == true) return
        clearAccountAiState()
        syncJob?.cancel()
        mutableAuth.value = AuthUiState.Checking
        logoutJob = viewModelScope.launch {
            try {
                available.resetAccount()
                pendingReconnect = null
                mutableAuth.value = AuthUiState.LoggedOut(notice = "Les données de l’appareil ont été effacées. Connecte-toi avec le compte souhaité.")
            } catch (error: CancellationException) { throw error }
            catch (error: Exception) { mutableAuth.value = AuthUiState.LoggedOut(error.safeUserMessage("Effacement impossible"), errorKind = AuthFailureKind.LOCAL) }
        }
    }

    /** Explicit refresh, from a button or a pull: always reports how it ended. */
    fun sync() = startSync(quiet = false)

    private fun startSync(quiet: Boolean, note: String? = null) {
        val state = mutableAuth.value as? AuthUiState.Authenticated ?: return
        val available = repository ?: return
        if (state.syncing || logoutJob?.isActive == true) return
        if (state.reconnect != null) {
            if (!quiet) mutableAuth.value = state.copy(message = "Reconnecte-toi pour synchroniser.")
            return
        }
        lastSyncAttemptAt = System.currentTimeMillis()
        mutableAuth.value = AuthUiState.Authenticated(syncing = true)
        syncJob = viewModelScope.launch {
            try {
                val result = available.sync()
                val summary = when {
                    result.baseline -> "Données initialisées"
                    result.changes == 0 -> "Tout est à jour".takeUnless { quiet }
                    result.changes == 1 -> "1 changement"
                    else -> "${result.changes} changements"
                }
                val message = listOfNotNull(summary, result.retentionNotice.takeUnless { quiet }, note).joinToString(" · ")
                mutableAuth.value = AuthUiState.Authenticated(message = message.ifBlank { null })
            } catch (error: CancellationException) {
                if ((mutableAuth.value as? AuthUiState.Authenticated)?.syncing == true) mutableAuth.value = state
                throw error
            } catch (error: Exception) {
                // A definitive revocation keeps the cache on screen and asks for a reconnection;
                // every other failure is temporary and leaves the session untouched.
                mutableAuth.value = if (error is ApiException && error.sessionRejected) {
                    AuthUiState.Authenticated(reconnect = error.message ?: SessionNotice.EXPIRED)
                } else AuthUiState.Authenticated(message = error.safeUserMessage("Synchronisation impossible").takeUnless { quiet })
            }
        }
    }

    /** Once shown, a message is dropped: it must not come back with the screen, nor hide an identical one. */
    fun consumeMessage() {
        val state = mutableAuth.value as? AuthUiState.Authenticated ?: return
        if (state.message != null) mutableAuth.value = state.copy(message = null)
    }

    /**
     * Validates the typed goal, writes it to Room and reports success only once the write returned.
     * Invalid input is reported as such, never silently clamped.
     */
    fun saveGeneralGoal(input: String) {
        val available = repository ?: run { mutableGoalFeedback.value = GoalFeedback.Failed("Stockage local indisponible."); return }
        if (goalJob?.isActive == true) return
        goalJob = viewModelScope.launch {
            mutableGoalFeedback.value = GoalFeedback.Saving
            mutableGoalFeedback.value = GoalSaver.save(input) { available.saveGeneralGoal(it) }
        }
    }

    fun clearGoalFeedback() { if (mutableGoalFeedback.value != GoalFeedback.Saving) mutableGoalFeedback.value = null }

    fun saveScenario(subjectId: String, score: Double, coefficient: Double, period: String) = viewModelScope.launch { repository?.saveScenario(subjectId, score, coefficient, period) }
    fun updateNotifications(transform: (uk.nathanwhite.betasapiens.notifications.BetaNotificationPreferences) -> uk.nathanwhite.betasapiens.notifications.BetaNotificationPreferences) = viewModelScope.launch { repository?.updateNotifications(transform) }
    fun setAppearance(value: uk.nathanwhite.betasapiens.ui.theme.AppearanceSettings) = viewModelScope.launch { repository?.setAppearance(value) }
    fun resetAppearance() = viewModelScope.launch { repository?.resetAppearance() }
    fun setPlanner(value: uk.nathanwhite.betasapiens.data.preferences.PlannerSettings) = viewModelScope.launch { repository?.setPlanner(value) }
    fun resetPlanner() = viewModelScope.launch { repository?.resetPlanner() }
    fun setSyncEnabled(enabled: Boolean) = viewModelScope.launch { repository?.setSyncEnabled(enabled) }
    fun setSyncFrequency(hours: Int) = viewModelScope.launch { repository?.setSyncFrequency(hours) }
    fun setAiSettings(settings: uk.nathanwhite.betasapiens.ai.AiSettings, newApiKey: String?) = viewModelScope.launch {
        repository?.setAiSettings(settings, newApiKey)
    }
    fun askAi(prompt: String, provider: uk.nathanwhite.betasapiens.ai.AiProvider, model: String) {
        val available = repository ?: return
        if (mutableAuth.value !is AuthUiState.Authenticated || mutableAiLoading.value) return
        val generation = aiAccountGeneration
        mutableAiLoading.value = true
        mutableAiAnswer.value = null
        aiJob = viewModelScope.launch {
            try {
                val answer = try { available.askAi(prompt, provider, model) }
                    catch (error: CancellationException) { throw error }
                    catch (error: IllegalStateException) { error.message ?: "Analyse IA impossible" }
                    catch (error: Exception) { error.safeUserMessage("Analyse IA impossible") }
                if (generation == aiAccountGeneration) mutableAiAnswer.value = answer
            } finally {
                if (generation == aiAccountGeneration) mutableAiLoading.value = false
            }
        }
    }

    private fun clearAccountAiState() {
        // Invalidate before canceling: an old request must not publish after a new account logs in.
        aiAccountGeneration++
        aiJob?.cancel()
        aiJob = null
        mutableAiAnswer.value = null
        mutableAiLoading.value = false
    }
    fun focusOnDate(epochDay: Long) { mutableFocusDate.value = epochDay }
    fun consumeFocusDate() { mutableFocusDate.value = null }
    fun openFromNotification(stableId: String) { NotificationRouting.destination(stableId)?.let { mutableRequestedTab.value = it } }
    fun consumeRequestedTab() { mutableRequestedTab.value = null }

    /** Debounced: typing in the search field must not write to DataStore on every keystroke. */
    fun setHomeworkFilters(value: HomeworkFilters) {
        homeworkFiltersTouched = true
        mutableHomeworkFilters.value = value
        homeworkFiltersJob?.cancel()
        homeworkFiltersJob = viewModelScope.launch {
            kotlinx.coroutines.delay(FILTER_PERSIST_DELAY_MS)
            repository?.setHomeworkFilters(value)
        }
    }

    fun setHomeworkStatus(id: String, status: HomeworkStatus) = viewModelScope.launch { repository?.setHomeworkStatus(id, status) }
    fun restoreHomework(id: String, status: HomeworkStatus, progress: Int) = viewModelScope.launch { repository?.restoreHomework(id, status, progress) }
    fun homeworkSteps(homeworkId: String): Flow<List<HomeworkSubtaskEntity>> = repository?.homeworkSteps(homeworkId) ?: flowOf(emptyList())
    fun saveHomeworkNotes(id: String, notes: String) = viewModelScope.launch { repository?.saveHomeworkNotes(id, notes) }
    fun addHomeworkStep(homeworkId: String, input: String) {
        val title = HomeworkTracking.stepTitle(input) ?: return
        viewModelScope.launch { repository?.addHomeworkStep(homeworkId, title) }
    }
    fun setHomeworkStep(step: HomeworkSubtaskEntity, completed: Boolean) = viewModelScope.launch { repository?.setHomeworkStep(step, completed) }
    fun deleteHomeworkStep(step: HomeworkSubtaskEntity) = viewModelScope.launch { repository?.deleteHomeworkStep(step) }

    // --- Detailed diagnostic: opt-in, local, erased when switched off -------------------------

    fun setDetailedDiagnostic(enabled: Boolean) {
        // The collection stops with the tap; only erasing the file waits for the disk.
        if (!enabled) diagnostics.halt()
        diagnosticAction(if (enabled) "Activation impossible : stockage indisponible." else "Le journal est arrêté mais n’a pas pu être effacé. Réessaie.") {
            if (enabled) diagnostics.enable() else diagnostics.disable()
            null
        }
    }

    fun clearDetailedDiagnostic() = diagnosticAction("Effacement impossible. Réessaie.") {
        diagnostics.clear()
        "Journal détaillé effacé."
    }

    /** Hands [report] followed by the most recent entries to [onReady], for the clipboard. */
    fun copyDetailedDiagnostic(report: String, onReady: (String) -> Unit) = viewModelScope.launch {
        val text = try {
            withContext(diagnosticIo) { DiagnosticPresenter.text(report, diagnostics.entries(), DiagnosticPresenter.MAX_COPIED) }
        } catch (error: CancellationException) { throw error }
        catch (_: Exception) { null }
        if (text != null) onReady(text)
        mutableDiagnosticNotice.value = if (text != null) "Journal copié." else "Lecture du journal impossible."
    }

    /** Writes the whole journal to the document the user just chose. */
    fun exportDetailedDiagnostic(report: String, target: Uri) = diagnosticAction("Export impossible.") {
        val text = DiagnosticPresenter.text(report, diagnostics.entries())
        val output = getApplication<Application>().contentResolver.openOutputStream(target, "wt") ?: throw IOException("No output")
        output.use { it.write(text.toByteArray(Charsets.UTF_8)) }
        "Journal exporté."
    }

    private fun diagnosticAction(failure: String, action: () -> String?) {
        viewModelScope.launch {
            mutableDiagnosticNotice.value = try { withContext(diagnosticIo) { action() } }
                catch (error: CancellationException) { throw error }
                catch (_: Exception) { failure }
        }
    }

    fun logout() {
        if (logoutJob?.isActive == true || mutableAuth.value !is AuthUiState.Authenticated) return
        clearAccountAiState()
        mutableAuth.value = AuthUiState.Checking
        syncJob?.cancel()
        logoutJob = viewModelScope.launch {
            try {
                repository?.logout()
                pendingReconnect = null
                mutableAuth.value = AuthUiState.LoggedOut()
            } catch (error: CancellationException) { throw error }
            catch (error: Exception) { mutableAuth.value = AuthUiState.LoggedOut(error.safeUserMessage("Déconnexion impossible")) }
        }
    }

    private companion object {
        const val FILTER_PERSIST_DELAY_MS = 400L
    }

    private fun loggedOut(message: String?, kind: AuthFailureKind?) = AuthUiState.LoggedOut(
        error = message, errorKind = kind, canReturnToCache = pendingReconnect != null, notice = pendingReconnect,
    )

    private fun applyAuthResult(result: AuthResult, canReturnToCache: Boolean) {
        when (result) {
            is AuthResult.Authenticated -> {
                pendingReconnect = null
                mutableAuth.value = AuthUiState.Authenticated()
                // Said at once rather than discovered at the next expiry.
                startSync(quiet = false, note = SessionHealthPresenter.signInNote(result.deviceAccess))
            }
            is AuthResult.Challenge -> mutableAuth.value = AuthUiState.Challenge(result.challengeId, result.question, result.choices)
            is AuthResult.Failure -> mutableAuth.value = AuthUiState.LoggedOut(
                error = result.message, errorKind = result.kind, canReturnToCache = canReturnToCache, notice = pendingReconnect,
            )
        }
    }
}
