package uk.nathanwhite.betasapiens.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Assignment
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Grade
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import java.time.LocalDate
import kotlinx.coroutines.launch
import uk.nathanwhite.betasapiens.domain.HomeworkStatus

private val bottomDestinations = AppDestination.entries.filter { it.inBottomBar }
private val bottomRoutes = bottomDestinations.mapTo(mutableSetOf()) { it.route }

@Composable
fun BetaSapiensApp(viewModel: BetaAppViewModel, navController: NavHostController = rememberNavController()) {
    val auth by viewModel.auth.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    // Held above the auth switch: "Recommencer la connexion" or a refused attempt no longer makes
    // the student retype their identifier. Never the password, never in saved instance state.
    var loginIdentifier by remember { mutableStateOf("") }
    // Same place, same reason: an unticked "Rester connecté" used to come back ticked after a verification.
    var rememberDevice by rememberSaveable { mutableStateOf(true) }
    var signInDiagnostic by rememberSaveable { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { viewModel.onForeground() }
    when (val state = auth) {
        AuthUiState.Checking -> StartupScreen()
        is AuthUiState.StorageUnavailable -> StorageUnavailableScreen(state.message, viewModel::openStorage)
        is AuthUiState.LoggedOut -> if (signInDiagnostic) SignInDiagnosticScreen(
            settings, state.notice, detailed = { DetailedDiagnostic(viewModel, it) }, onBack = { signInDiagnostic = false },
        ) else DirectEcoleDirecteLogin(
            state = state,
            identifier = loginIdentifier,
            onIdentifierChange = { loginIdentifier = it },
            rememberDevice = rememberDevice,
            onRememberDeviceChange = { rememberDevice = it },
            hasSavedCredentials = settings.hasSavedSchoolCredentials,
            onLogin = viewModel::login,
            onUseSaved = { fill -> viewModel.loadSavedCredentials { id, password -> loginIdentifier = id; fill(password) } },
            onForgetSaved = { viewModel.forgetSavedCredentials() },
            onReturnToCache = viewModel::returnToCache,
            onResetAccount = viewModel::resetAccount,
            onOpenDiagnostic = { signInDiagnostic = true },
        )
        is AuthUiState.Challenge -> SecondaryVerificationScreen(state, viewModel::cancelVerification) { viewModel.verify(state.id, it) }
        is AuthUiState.Authenticated -> {
            // The choice belonged to that sign-in: the next form proposes the default again.
            LaunchedEffect(Unit) { rememberDevice = true }
            MainScreen(viewModel, state, settings, navController)
        }
    }
}

/** Collected here and not higher: the counters move at every request and must not recompose the tabs. */
@Composable
private fun DetailedDiagnostic(viewModel: BetaAppViewModel, report: () -> String) {
    val summary by viewModel.diagnosticSummary.collectAsStateWithLifecycle()
    val notice by viewModel.diagnosticNotice.collectAsStateWithLifecycle()
    DetailedDiagnosticSection(
        summary = summary,
        notice = notice,
        onEnabled = viewModel::setDetailedDiagnostic,
        onCopy = { onReady -> viewModel.copyDetailedDiagnostic(report(), onReady) },
        onExport = { target -> viewModel.exportDetailedDiagnostic(report(), target) },
        onClear = viewModel::clearDetailedDiagnostic,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainScreen(
    viewModel: BetaAppViewModel,
    authenticated: AuthUiState.Authenticated,
    settings: uk.nathanwhite.betasapiens.data.preferences.AppPreferences,
    navController: NavHostController,
) {
    val context = LocalContext.current
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    // Keyed on Unit on purpose: `auth` changes on every sync, and re-keying here re-asked for the
    // notification permission after each refresh.
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    val subjects by viewModel.subjects.collectAsStateWithLifecycle()
    val classRows by viewModel.classComparisons.collectAsStateWithLifecycle()
    val classComparisons = remember(classRows) { ClassComparisonIndex(classRows) }
    val homework by viewModel.homework.collectAsStateWithLifecycle()
    val courses by viewModel.courses.collectAsStateWithLifecycle()
    val changes by viewModel.changes.collectAsStateWithLifecycle()
    val generalGoal by viewModel.generalGoal.collectAsStateWithLifecycle()
    val goalFeedback by viewModel.goalFeedback.collectAsStateWithLifecycle()

    val aiAnswer by viewModel.aiAnswer.collectAsStateWithLifecycle()
    val aiLoading by viewModel.aiLoading.collectAsStateWithLifecycle()
    val focusDate by viewModel.focusDate.collectAsStateWithLifecycle()
    val requestedTab by viewModel.requestedTab.collectAsStateWithLifecycle()
    val homeworkFilters by viewModel.homeworkFilters.collectAsStateWithLifecycle()
    val today = rememberToday()
    val gradeRows = remember(subjects, changes, today) {
        val detected = changes.asSequence().filter { it.type == "GRADE_ADDED" }
            .associate { it.stableId.removePrefix("grade:").removeSuffix(":added") to it.detectedAt }
        gradeFeed(subjects, detected, System.currentTimeMillis())
    }
    val currentPeriod = remember(subjects) {
        subjects.flatMap { it.grades }.filter { it.period.isNotBlank() }
            .maxByOrNull { it.timestamp.takeIf { date -> date > 0 } ?: it.publishedAt ?: 0L }?.period
    }
    val currentSubjects = remember(subjects, currentPeriod) { currentPeriod?.let { subjectsForPeriod(subjects, it) } ?: subjects }
    var selectedPeriod by rememberSaveable { mutableStateOf<String?>(null) }
    val chartSubjects = remember(subjects, selectedPeriod, currentSubjects) { selectedPeriod?.let { subjectsForPeriod(subjects, it) } ?: currentSubjects }
    val entry by navController.currentBackStackEntryAsState()
    val current = AppDestination.entries.firstOrNull { it.route == entry?.destination?.route } ?: AppDestination.HOME
    val snackbarHost = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(authenticated.message) {
        authenticated.message?.let { snackbarHost.showSnackbar(it); viewModel.consumeMessage() }
    }
    // Details are sheets over the current screen, not destinations: tabs never restore a stale one.
    var selectedGradeId by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedHomeworkId by rememberSaveable { mutableStateOf<String?>(null) }
    val openTab: (AppDestination) -> Unit = { tab ->
        selectedGradeId = null
        selectedHomeworkId = null
        // Save/restore root-tab state, not the secondary screens launched from it.
        while (navController.currentDestination?.route?.let { it !in bottomRoutes } == true) {
            if (!navController.popBackStack()) break
        }
        if (navController.currentDestination?.route != tab.route) {
            navController.navigate(tab.route) {
                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }
    }
    val navigate: (AppDestination) -> Unit = { destination ->
        if (destination.inBottomBar) openTab(destination)
        else navController.navigate(destination.route) { launchSingleTop = true }
    }
    val openGrade: (String) -> Unit = { id -> selectedGradeId = id }
    val openHomework: (String) -> Unit = { id -> selectedHomeworkId = id }
    val openPlannerSettings = { navigate(AppDestination.PLANNER_SETTINGS) }
    val openDate: (LocalDate) -> Unit = { date ->
        viewModel.focusOnDate(date.toEpochDay())
        openTab(AppDestination.TIMETABLE)
    }
    // Ticking a homework off removes it from sight on the home screen: a slip must be reversible.
    val setHomeworkStatus: (String, HomeworkStatus) -> Unit = { id, status ->
        val before = homework.firstOrNull { it.id == id }
        viewModel.setHomeworkStatus(id, status)
        if (status == HomeworkStatus.DONE && before != null) scope.launch {
            snackbarHost.currentSnackbarData?.dismiss()
            val choice = snackbarHost.showSnackbar("Devoir terminé", actionLabel = "Annuler", duration = SnackbarDuration.Short)
            if (choice == SnackbarResult.ActionPerformed) {
                val previous = HomeworkStatus.entries.firstOrNull { it.name == before.status } ?: HomeworkStatus.TODO
                viewModel.restoreHomework(id, previous, before.progress)
            }
        }
    }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHost) },
        topBar = {
            // Root tabs draw their own compact header (same height for all five); only secondary
            // screens get an app bar, so two bars are never stacked.
            if (TabHeaderSpec.usesTopAppBar(current)) TopAppBar(
                title = { ShrinkToFitText(current.label, Modifier.fillMaxWidth()) },
                navigationIcon = {
                    if (current.showBack) IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Retour")
                    }
                },
            )
        },
        bottomBar = {
            Column {
                // Below the content rather than above it, so the tab headers keep their geometry.
                authenticated.reconnect?.let { ReconnectBanner(it, viewModel::reconnect) }
                NavigationBar {
                    bottomDestinations.forEach { destination ->
                        NavigationBarItem(
                            selected = current == destination,
                            onClick = { openTab(destination) },
                            icon = { Icon(destination.bottomIcon(), contentDescription = if (settings.appearance.showNavigationLabels) null else destination.label) },
                            label = if (settings.appearance.showNavigationLabels) ({ Text(destination.shortLabel, maxLines = 1) }) else null,
                            alwaysShowLabel = settings.appearance.showNavigationLabels,
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(navController, startDestination = AppDestination.HOME.route, Modifier.padding(padding)) {
            composable(AppDestination.HOME.route) {
                Column {
                    TitleTabHeader(AppDestination.HOME.label) {
                        IconButton(onClick = { navigate(AppDestination.CHANGES) }) {
                            Icon(Icons.Rounded.Notifications, contentDescription = "Derniers changements")
                        }
                    }
                    HomeScreen(
                        subjects = currentSubjects, gradeRows = gradeRows, homework = homework, courses = courses,
                        syncing = authenticated.syncing, onSync = viewModel::sync, navigate = navigate,
                        onGrade = openGrade, onHomework = openHomework, onStatus = setHomeworkStatus,
                        // The banner already explains a needed reconnection: do not say it twice.
                        lastSyncAt = settings.lastSyncAt, lastSyncError = settings.lastSyncError.takeIf { authenticated.reconnect == null },
                    )
                }
            }
            composable(AppDestination.TIMETABLE.route) {
                TimetableScreen(
                    courses = courses,
                    homework = homework,
                    planner = settings.planner,
                    focusEpochDay = focusDate,
                    onFocusConsumed = viewModel::consumeFocusDate,
                    onOpenSettings = openPlannerSettings,
                    refreshing = authenticated.syncing,
                    onRefresh = viewModel::sync,
                )
            }
            composable(AppDestination.GRADES.route) {
                RefreshableTab(authenticated.syncing, viewModel::sync) {
                    GradesScreen(subjects, gradeRows, classComparisons, currentPeriod, selectedPeriod, { selectedPeriod = it }, openGrade, navigate)
                }
            }
            composable(AppDestination.HOMEWORK.route) {
                HomeworkScreen(
                    homework = homework,
                    planner = settings.planner,
                    filters = homeworkFilters,
                    onStatus = setHomeworkStatus,
                    onFilters = viewModel::setHomeworkFilters,
                    onPlanner = { viewModel.setPlanner(it) },
                    onOpenDate = openDate,
                    onOpenSettings = openPlannerSettings,
                    onOpenHomework = openHomework,
                    refreshing = authenticated.syncing,
                    onRefresh = viewModel::sync,
                )
            }
            composable(AppDestination.MORE.route) {
                Column {
                    TitleTabHeader(AppDestination.MORE.label)
                    MoreScreen(navigate)
                }
            }
            composable(AppDestination.SUBJECT.route) { GradesScreen(subjects, gradeRows, classComparisons, currentPeriod, selectedPeriod, { selectedPeriod = it }, openGrade, navigate) }
            composable(AppDestination.ANALYSIS.route) {
                AiRequestPreview(settings.ai, { text, provider, model -> viewModel.askAi(text, provider, model) }) { preview ->
                    GradeAnalysisScreen(chartSubjects, settings.ai.enabled, aiLoading, aiAnswer, preview)
                }
            }
            composable(AppDestination.ORGANIZATION.route) {
                AiRequestPreview(settings.ai, { text, provider, model -> viewModel.askAi(text, provider, model) }) { preview ->
                    OrganizationScreen(courses, homework, subjects, settings.ai.enabled, aiLoading, aiAnswer, preview)
                }
            }
            composable(AppDestination.SIMULATOR.route) {
                SimulatorScreen(currentSubjects) { subject, score, coefficient, period ->
                    viewModel.saveScenario(subject, score, coefficient, period)
                    // Saving used to give no sign at all.
                    scope.launch { snackbarHost.showSnackbar("Scénario enregistré") }
                }
            }
            composable(AppDestination.OBJECTIVES.route) { ObjectivesScreen(currentSubjects, generalGoal, goalFeedback, viewModel::saveGeneralGoal, viewModel::clearGoalFeedback) }
            composable(AppDestination.CHANGES.route) {
                val names = remember(gradeRows, homework, courses) {
                    buildMap {
                        gradeRows.forEach { put("grade:${it.grade.id}", listOfNotNull(it.subject.name, it.grade.category).joinToString(" · ")) }
                        homework.forEach { put("homework:${it.id}", "${it.subjectId} · ${it.title.lineSequence().first().take(80)}") }
                        courses.forEach { put("course:${it.id}", it.subject) }
                    }
                }
                ChangesScreen(changes, names)
            }
            composable(AppDestination.NOTIFICATIONS.route) { NotificationSettingsScreen(settings.notifications) { updated -> viewModel.updateNotifications { updated } } }
            composable(AppDestination.DIAGNOSTIC.route) {
                DiagnosticScreen(authenticated, settings, viewModel::sync, viewModel::reconnect) { DetailedDiagnostic(viewModel, it) }
            }
            composable(AppDestination.PROFILE.route) { AccountScreen(authenticated, settings, subjects.isEmpty() && homework.isEmpty() && courses.isEmpty(), viewModel) }
            composable(AppDestination.SETTINGS.route) { SettingsHubScreen(settings, navigate) }
            composable(AppDestination.APPEARANCE.route) { AppearanceSettingsScreen(settings.appearance, { viewModel.setAppearance(it) }, { viewModel.resetAppearance() }) }
            composable(AppDestination.PLANNER_SETTINGS.route) { PlannerSettingsScreen(settings.planner, { viewModel.setPlanner(it) }, { viewModel.resetPlanner() }) }
            composable(AppDestination.NOTIFICATION_SETTINGS.route) { NotificationSettingsScreen(settings.notifications) { updated -> viewModel.updateNotifications { updated } } }
            composable(AppDestination.SYNC_SETTINGS.route) { SyncSettingsScreen(settings, { viewModel.setSyncEnabled(it) }, { viewModel.setSyncFrequency(it) }, viewModel::sync) }
            composable(AppDestination.AI_SETTINGS.route) { AiSettingsScreen(settings.ai) { value, key -> viewModel.setAiSettings(value, key) } }
            composable(AppDestination.ACCOUNT_SETTINGS.route) { AccountScreen(authenticated, settings, subjects.isEmpty() && homework.isEmpty() && courses.isEmpty(), viewModel) }
            composable(AppDestination.WIDGETS_SETTINGS.route) { WidgetsSettingsScreen() }
            composable(AppDestination.ABOUT.route) { AboutScreen() }
        }
        // Inside the content on purpose: the navigation graph is set by the NavHost just above.
        LaunchedEffect(requestedTab) {
            requestedTab?.let { openTab(it); viewModel.consumeRequestedTab() }
        }
    }
    selectedGradeId?.let { id ->
        val row = gradeRows.firstOrNull { it.grade.id == id }
        if (row == null) LaunchedEffect(id) { selectedGradeId = null } // Removed by a sync: nothing stale stays open.
        else GradeDetailSheet(row, classComparisons.evaluation(row.grade)) { selectedGradeId = null }
    }
    selectedHomeworkId?.let { id ->
        val item = homework.firstOrNull { it.id == id }
        if (item != null) {
            val steps by remember(id) { viewModel.homeworkSteps(id) }.collectAsStateWithLifecycle(initialValue = emptyList())
            HomeworkDetailSheet(
                homework = item, steps = steps, today = today,
                actions = HomeworkActions(
                    // No undo message here: the selector of the sheet is itself the way back.
                    onStatus = { target, status -> viewModel.setHomeworkStatus(target, status) },
                    onNotes = { target, notes -> viewModel.saveHomeworkNotes(target, notes) },
                    onAddStep = viewModel::addHomeworkStep,
                    onStep = { step, completed -> viewModel.setHomeworkStep(step, completed) },
                    onDeleteStep = { viewModel.deleteHomeworkStep(it) },
                    onOpenDate = openDate,
                ),
                onDismiss = { selectedHomeworkId = null },
            )
        }
    }
}

@Composable
private fun AiRequestPreview(
    settings: uk.nathanwhite.betasapiens.ai.AiSettings,
    onSend: (String, uk.nathanwhite.betasapiens.ai.AiProvider, String) -> Unit,
    content: @Composable ((String) -> Unit) -> Unit,
) {
    val provider = settings.provider
    val model = settings.model
    var pending by remember(provider, model, settings.enabled, settings.hasKey) { mutableStateOf<String?>(null) }
    content { pending = it.take(uk.nathanwhite.betasapiens.ai.AiPolicy.PROMPT_LIMIT) }
    pending?.let { text ->
        val routing = if (provider == uk.nathanwhite.betasapiens.ai.AiProvider.OPENROUTER) " OpenRouter relaie la demande au fournisseur du modèle." else ""
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("Envoyer à ${provider.label} ?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(if (settings.hasKey) "Modèle : $model.$routing Le texte ci-dessous sera transmis. Annule si tu ne souhaites pas le partager."
                        else "Enregistre d’abord une clé API pour ce fournisseur dans les réglages. Aucun envoi ne sera effectué.")
                    if (settings.hasKey) { Spacer(Modifier.size(12.dp)); Text(text) }
                }
            },
            confirmButton = {
                if (settings.enabled && settings.hasKey) TextButton(onClick = {
                    if (pending != null) {
                        pending = null
                        onSend(text, provider, model)
                    }
                }) { Text("Envoyer") }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Annuler") } },
        )
    }
}

@Composable
private fun AccountScreen(state: AuthUiState.Authenticated, settings: uk.nathanwhite.betasapiens.data.preferences.AppPreferences, dataEmpty: Boolean, viewModel: BetaAppViewModel) =
    AccountSettingsScreen(
        auth = state,
        settings = settings,
        dataEmpty = dataEmpty,
        onSync = viewModel::sync,
        onLogout = viewModel::logout,
        onReconnect = viewModel::reconnect,
        onForgetSaved = { viewModel.forgetSavedCredentials() },
        onResetAccount = viewModel::resetAccount,
    )

/** Visible whenever cached data is shown without a usable session. */
@Composable
private fun ReconnectBanner(message: String, onReconnect: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.tertiaryContainer, contentColor = MaterialTheme.colorScheme.onTertiaryContainer) {
        Row(
            Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp).semantics { liveRegion = LiveRegionMode.Polite },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.CloudOff, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            Text(message, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, maxLines = 4, overflow = TextOverflow.Ellipsis)
            TextButton(onClick = onReconnect) { Text("Se reconnecter") }
        }
    }
}

private fun AppDestination.bottomIcon(): ImageVector = when (this) {
    AppDestination.HOME -> Icons.Rounded.Home
    AppDestination.TIMETABLE -> Icons.Rounded.CalendarMonth
    AppDestination.GRADES -> Icons.Rounded.Grade
    AppDestination.HOMEWORK -> Icons.AutoMirrored.Rounded.Assignment
    else -> Icons.Rounded.MoreHoriz
}
