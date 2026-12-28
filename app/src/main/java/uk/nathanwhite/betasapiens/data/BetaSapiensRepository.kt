package uk.nathanwhite.betasapiens.data

import android.content.Context
import androidx.room.withTransaction
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import uk.nathanwhite.betasapiens.data.local.*
import uk.nathanwhite.betasapiens.data.preferences.AppPreferencesStore
import uk.nathanwhite.betasapiens.data.remote.*
import uk.nathanwhite.betasapiens.domain.*
import uk.nathanwhite.betasapiens.notifications.BetaLocalNotifications
import uk.nathanwhite.betasapiens.notifications.BetaNotificationChannels
import uk.nathanwhite.betasapiens.notifications.BetaNotificationPolicy
import uk.nathanwhite.betasapiens.notifications.BetaNotificationPreferences
import uk.nathanwhite.betasapiens.notifications.BetaNotificationRequest
import uk.nathanwhite.betasapiens.notifications.BetaNotificationScheduler
import uk.nathanwhite.betasapiens.notifications.BetaReminderPlanner
import uk.nathanwhite.betasapiens.notifications.BetaSilentHours
import uk.nathanwhite.betasapiens.notifications.BetaSummaryPlanner
import kotlinx.coroutines.flow.map
import uk.nathanwhite.betasapiens.ai.AiPromptGuard
import uk.nathanwhite.betasapiens.ai.AiProvider
import uk.nathanwhite.betasapiens.sync.BetaSyncScheduler
import uk.nathanwhite.betasapiens.ui.theme.AppearanceSettings
import uk.nathanwhite.betasapiens.widget.BetaNextCourseStore
import uk.nathanwhite.betasapiens.widget.BetaWidgetSnapshotStore
import uk.nathanwhite.betasapiens.widget.WidgetProjection
import uk.nathanwhite.betasapiens.ai.AiAssistantClient
import uk.nathanwhite.betasapiens.ai.AiSettings
import uk.nathanwhite.betasapiens.security.KeystoreAesGcmCipher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private val parisZone = ZoneId.of("Europe/Paris")

data class SyncOutcome(
    val grades: Int,
    val homework: Int,
    val courses: Int,
    val changes: Int,
    val baseline: Boolean,
    /** Set when a feed came back empty and the previous snapshot was kept instead of being erased. */
    val retentionNotice: String? = null,
)

/** Where the app opens and what the reconnect banner says, computed from local state only. */
data class StartupState(val route: StartupRoute, val notice: String?)

class BetaSapiensRepository(private val context: Context) {
    private val database = BetaSapiensDatabase.get(context)
    private val connection = SchoolConnection.get(context)
    private val preferences = connection.preferences
    private val sessions = connection.sessions
    private val aiCipher = KeystoreAesGcmCipher("betasapiens.ai.api.v1")
    private val aiClient = AiAssistantClient()

    val grades: Flow<List<GradeEntity>> = database.grades().observeAll()
    internal val classComparisons: Flow<List<ClassComparison>> = database.classComparisons().observeAll().map { rows ->
        rows.map { row ->
            ClassComparison(ClassComparisonScope.valueOf(row.scope), row.period, row.subject, row.gradeId,
                row.mean, row.min, row.max, row.personal, row.rank, row.isGroup)
        }
    }
    val homework: Flow<List<HomeworkEntity>> = database.homework().observeActive()
    val courses: Flow<List<CourseEntity>> = database.courses().observeRange(0L, Long.MAX_VALUE)
    val changes: Flow<List<DetectedChangeEntity>> = database.detectedChanges().observeAll()
    val notificationHistory: Flow<List<NotificationEntity>> = database.notifications().observeAll()
    /** The current general goal as stored in Room (exact id), or null when none was saved. */
    val generalGoal: Flow<Double?> = database.goals().observe(GENERAL_GOAL_ID).map { it?.target?.takeIf(Double::isFinite) }
    val settings = preferences.values

    /**
     * Local-only startup decision. The former relay token, if any, is deleted here without ever
     * being sent anywhere, and the cached data stays readable while a one-time reconnection is offered.
     */
    suspend fun startupState(): StartupState {
        preferences.migrateLegacyGatewayToken()
        val prefs = preferences.current()
        // A session that Android cannot decrypt right now is still a session: only its absence, a
        // lost key or a provider refusal may ask the user to sign in again.
        val state = sessions.state()
        val hasSession = state.usable
        val route = StartupPolicy.route(hasSession, hasCache = prefs.lastSyncAt != null, prefs.signedOutExplicitly, prefs.legacyReenrollment)
        val notice = when {
            state is VaultState.Unreadable && state.permanent -> SessionNotice.KEY_LOST
            prefs.legacyReenrollment && !hasSession -> SessionNotice.LEGACY_REENROLLMENT
            route != StartupRoute.CACHED_RECONNECT -> SessionNotice.startupMessage(hasSession, prefs.lastSyncError)
            SessionNotice.asksReconnection(prefs.lastSyncError) -> prefs.lastSyncError
            else -> SessionNotice.SIGNED_OUT
        }
        return StartupState(route, notice)
    }

    suspend fun login(identifier: String, password: CharArray, rememberDevice: Boolean, saveCredentials: Boolean): AuthResult =
        signIn { connection.auth.login(identifier, password, rememberDevice, saveCredentials) }

    suspend fun verify(challengeId: String, answerIndex: Int): AuthResult =
        signIn { connection.auth.verify(challengeId, answerIndex) }

    /**
     * Once submitted, a sign-in is carried to its end and stored even if the screen goes away: the
     * answer to a verification is consumed by the provider and could not be sent a second time.
     */
    private suspend fun signIn(attempt: suspend () -> AuthResult): AuthResult = connection.accountGate.withLock {
        withContext(NonCancellable) {
            val result = sessions.exclusive(attempt)
            if (result is AuthResult.Authenticated) preferences.setSyncError(null)
            result
        }
    }

    fun cancelVerification(challengeId: String) = connection.auth.cancel(challengeId)

    /** Explicit reuse only: decrypts the identifiers the user chose to keep, for pre-filling. */
    suspend fun savedCredentials(): SavedCredentials? = connection.credentials.load()

    suspend fun forgetSavedCredentials() = connection.credentials.forget()

    /**
     * Explicit sign-out: the provider session, the remembered-device credential, the device id
     * and any saved identifiers are deleted. Cached school data, goals and homework tracking stay,
     * still bound to the same student. Nothing is sent anywhere.
     */
    suspend fun logout() = connection.accountGate.withLock {
        connection.auth.cancelAll()
        sessions.logout()
        preferences.clearSignInState()
        connection.journal.record(SessionEvent.SIGNED_OUT, System.currentTimeMillis())
        BetaNotificationScheduler.cancelScheduledGroup(context, BetaNotificationScheduler.REMINDER_WORK_TAG)
        BetaNotificationScheduler.cancelScheduledGroup(context, BetaNotificationScheduler.SUMMARY_WORK_TAG)
    }

    /**
     * Explicit account reset, the only way to use this device with another student: deletes the
     * session, saved identifiers, binding and every cached school row, goal and scenario.
     */
    suspend fun resetAccount() = connection.accountGate.withLock {
        connection.auth.cancelAll()
        sessions.logout()
        // Clear data before lifting the prior student fence, even if the operation is interrupted.
        withContext(Dispatchers.IO) { database.clearAllTables() }
        preferences.resetAccountState()
        // Same rule as the short journal: a reset starts from an empty history. The option itself stays.
        withContext(Dispatchers.IO) { runCatching { connection.diagnostics.clear() } }
        BetaNotificationScheduler.cancelScheduledGroup(context, BetaNotificationScheduler.REMINDER_WORK_TAG)
        BetaNotificationScheduler.cancelScheduledGroup(context, BetaNotificationScheduler.SUMMARY_WORK_TAG)
        val now = System.currentTimeMillis()
        BetaNextCourseStore.update(context, emptyList(), now)
        BetaWidgetSnapshotStore.update(context, WidgetProjection.build(emptyList(), emptyList(), emptyList(), now, preferences.current().appearance.palette.key, now, parisZone))
    }

    suspend fun sync(): SyncOutcome = coroutineScope {
        val started = try {
            sessions.active()
        } catch (error: ApiException) {
            // A missing session keeps the reason already recorded; a busy store is only temporary.
            if (!error.sessionRejected) preferences.setSyncError(error.message)
            throw error
        }
        val fence = preferences.accountFence()
        if (fence != null && AccountFence.decide(fence, started.session.studentId) != AccountFence.Decision.SAME) {
            throw ApiException(409, AccountFence.MISMATCH_MESSAGE)
        }
        val settings = preferences.current()
        val today = LocalDate.now(parisZone)
        try {
            val feeds = fetchSchoolFeeds(
                grades = { sessions.grades() },
                homework = { sessions.homework(today, 45) },
                timetable = { sessions.timetable(today.minusDays(1), today.plusDays(28)) },
                schoolLife = { sessions.schoolLife() },
            )
            connection.accountGate.withLock {
                if (sessions.epoch() != started.stamp.epoch) throw CancellationException("School session changed during sync")
                val gradeSnapshot = EcoleDirecteNormalizer.gradeSnapshot(feeds.grades)
                val newGrades = gradeSnapshot.grades
                val homeworkPayload = feeds.homework
                val newHomework = EcoleDirecteNormalizer.homework(homeworkPayload)
                val newCourses = EcoleDirecteNormalizer.courses(feeds.timetable)
                val now = System.currentTimeMillis()
                val oldGrades = database.grades().snapshot().map { it.toDomain() }
                // Only used to detect upstream changes; personal fields are merged from the rows read in the transaction.
                val oldHomework = database.homework().snapshot()
                val oldCourses = database.courses().snapshot().map { it.toDomain() }
                val baseline = settings.lastSyncAt == null
                // An empty feed over a populated cache is treated as an outage, not as a deletion:
                // pruning it would erase the snapshot *and* announce every row as removed.
                val gradesStale = CachePruningPolicy.keepsStaleSnapshot(newGrades.size, oldGrades.size)
                val coursesStale = CachePruningPolicy.keepsStaleSnapshot(newCourses.size, oldCourses.size)
                val retentionNotice = CachePruningPolicy.retentionNotice(
                    buildList {
                        if (gradesStale) add("notes")
                        if (coursesStale) add("emploi du temps")
                    },
                )
                val detected = if (baseline) emptyList() else buildList {
                    if (!gradesStale) addAll(ChangeDetector.grades(oldGrades, newGrades, now))
                    addAll(ChangeDetector.homework(oldHomework.map { it.snapshot() }, newHomework.map { it.snapshot() }, now))
                    if (!coursesStale) addAll(ChangeDetector.timetable(oldCourses, newCourses, now))
                }
                val gradeEntities = newGrades.map { it.toEntity(now) }
                val classEntities = gradeSnapshot.comparisons.map { it.toEntity() }
                val courseEntities = newCourses.map { it.toEntity(now) }
                val insertedChanges = mutableListOf<DetectedChange>()
                val homeworkEntities = database.withTransaction {
                    database.subjects().upsertAll(newGrades.map { it.subjectId }.plus(newHomework.map { it.subject }).distinct().map { SubjectEntity(it, it) })
                    database.grades().upsertAll(gradeEntities)
                    if (!gradesStale) database.grades().deleteMissing(gradeEntities.map { it.id })
                    // A previously visible statistic can be withdrawn by the school. Replace the
                    // entire aggregate snapshot rather than merging old, now-hidden values back in.
                    database.classComparisons().deleteAll()
                    if (classEntities.isNotEmpty()) database.classComparisons().upsertAll(classEntities)
                    // Read, merge and prune under the write lock so a status or note saved during the
                    // network call is serialized before this write instead of being overwritten.
                    val homeworkPlan = HomeworkSyncMerge.plan(homeworkPayload, newHomework, database.homework().snapshot(), now)
                    database.homework().upsertAll(homeworkPlan.rows)
                    if (homeworkPlan.obsoleteIds.isNotEmpty()) database.homework().deleteUntracked(homeworkPlan.obsoleteIds)
                    database.courses().upsertAll(courseEntities)
                    if (!coursesStale) database.courses().deleteMissing(courseEntities.map { it.id })
                    val rows = detected.map { DetectedChangeEntity(it.stableId, it.type.name, it.oldValue, it.newValue, it.detectedAt) }
                    val insertResults = database.detectedChanges().insert(rows)
                    insertResults.forEachIndexed { index, value -> if (value != -1L) insertedChanges += detected[index] }
                    BetaHomeworkActionReceiverBridge.consume(context, database, now)
                    database.homework().snapshot()
                }
                val existingHomework = homeworkEntities.associateBy { it.id }
                preferences.setSyncState(null, now)
                // Widgets mirror what the cache still holds, so a kept snapshot stays visible on the
                // home screen instead of blanking out.
                val widgetCourses = if (coursesStale) oldCourses else newCourses
                val widgetGrades = if (gradesStale) oldGrades else newGrades
                BetaNextCourseStore.update(context, widgetCourses, now)
                val subjectGrades = widgetGrades.groupBy { it.subjectId }
                    .map { (subject, grades) -> SubjectGrades(subject, subject, grades.sortedByDescending { it.timestamp }.firstNotNullOfOrNull { it.subjectWeight } ?: 1.0, grades) }
                    .sortedBy { it.name }
                BetaWidgetSnapshotStore.update(
                    context,
                    WidgetProjection.build(widgetCourses, homeworkEntities, subjectGrades, now, settings.appearance.palette.key, now, parisZone),
                )
                planScheduledNotifications(homeworkEntities, settings.notifications, now)
                notifyChanges(insertedChanges, existingHomework, settings.notifications, now)
                SyncOutcome(widgetGrades.size, newHomework.size, widgetCourses.size, insertedChanges.size, baseline, retentionNotice)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            connection.accountGate.withLock {
                val epoch = sessions.epoch()
                if (preferences.current().signedOutExplicitly || (epoch != null && epoch != started.stamp.epoch)) {
                    throw CancellationException("School session changed during sync")
                }
                preferences.setSyncError(
                    if (error is ApiException) error.message else "Synchronisation temporairement indisponible",
                )
            }
            throw error
        }
    }

    suspend fun setHomeworkStatus(id: String, status: HomeworkStatus) {
        val now = System.currentTimeMillis()
        database.homework().setStatus(id, status.name, if (status == HomeworkStatus.DONE) 100 else 0, now)
        planScheduledNotifications(database.homework().snapshot(), preferences.current().notifications, now)
    }

    /** Puts back exactly the state shown before "Terminé" was tapped by mistake. */
    suspend fun restoreHomework(id: String, status: HomeworkStatus, progress: Int) {
        val now = System.currentTimeMillis()
        database.homework().setStatus(id, status.name, progress.coerceIn(0, 100), now)
        planScheduledNotifications(database.homework().snapshot(), preferences.current().notifications, now)
    }

    /**
     * "Terminé" or "Ignorer" tapped in a notification used to wait for the next successful sync.
     * Applied as soon as the app is opened instead.
     */
    suspend fun applyPendingHomeworkActions() {
        val now = System.currentTimeMillis()
        if (BetaHomeworkActionReceiverBridge.consume(context, database, now) == 0) return
        planScheduledNotifications(database.homework().snapshot(), preferences.current().notifications, now)
    }

    // Personal tracking uses columns and tables that already exist: no schema change.

    fun homeworkSteps(homeworkId: String): Flow<List<HomeworkSubtaskEntity>> = database.homework().observeSubtasks(homeworkId)

    suspend fun saveHomeworkNotes(id: String, notes: String) = database.withTransaction {
        val row = database.homework().get(id) ?: return@withTransaction
        database.homework().updateTracking(id, row.progress, row.spentMinutes, notes.take(HomeworkTracking.MAX_NOTES_CHARS), System.currentTimeMillis())
    }

    suspend fun addHomeworkStep(homeworkId: String, title: String) = changeSteps(homeworkId) { steps, now ->
        val position = (steps.maxOfOrNull { it.position } ?: -1) + 1
        database.homework().upsertSubtask(HomeworkSubtaskEntity(java.util.UUID.randomUUID().toString(), homeworkId, title, false, position, now))
    }

    suspend fun setHomeworkStep(step: HomeworkSubtaskEntity, completed: Boolean) = changeSteps(step.homeworkId) { _, now ->
        database.homework().upsertSubtask(step.copy(completed = completed, updatedAt = now))
    }

    suspend fun deleteHomeworkStep(step: HomeworkSubtaskEntity) = changeSteps(step.homeworkId) { _, _ ->
        database.homework().deleteSubtask(step)
    }

    /** Steps and the progress they imply are written together or not at all. */
    private suspend fun changeSteps(homeworkId: String, change: suspend (List<HomeworkSubtaskEntity>, Long) -> Unit) {
        val now = System.currentTimeMillis()
        database.withTransaction {
            val row = database.homework().get(homeworkId) ?: return@withTransaction
            change(database.homework().subtasks(homeworkId), now)
            val steps = database.homework().subtasks(homeworkId)
            val status = runCatching { HomeworkStatus.valueOf(row.status) }.getOrDefault(HomeworkStatus.TODO)
            val state = HomeworkTracking.afterSteps(status, steps.count { it.completed }, steps.size)
            if (state.status.name != row.status || state.progress != row.progress) {
                database.homework().setStatus(homeworkId, state.status.name, state.progress, now)
            }
        }
    }

    suspend fun updateNotifications(transform: (BetaNotificationPreferences) -> BetaNotificationPreferences) {
        preferences.updateNotifications(transform)
        planScheduledNotifications(database.homework().snapshot(), preferences.current().notifications, System.currentTimeMillis())
    }
    suspend fun setAppearance(value: AppearanceSettings) = preferences.setAppearance(value)
    suspend fun resetAppearance() = preferences.resetAppearance()
    suspend fun setPlanner(value: uk.nathanwhite.betasapiens.data.preferences.PlannerSettings) = preferences.setPlanner(value)
    suspend fun resetPlanner() = preferences.resetPlanner()
    suspend fun setHomeworkFilters(value: HomeworkFilters) = preferences.setHomeworkFilters(value)
    suspend fun setAiSettings(settings: AiSettings, newApiKey: String?) {
        val replacement = newApiKey?.trim()?.takeIf(String::isNotEmpty)?.let(aiCipher::encrypt)
        preferences.setAiSettings(settings, replacement, clearKey = newApiKey?.isBlank() == true)
    }

    suspend fun askAi(prompt: String, provider: AiProvider, model: String): String = withContext(Dispatchers.IO) {
        val settings = preferences.current().ai
        check(settings.enabled) { "L’IA est désactivée dans les réglages." }
        check(settings.provider == provider && settings.model == model) { "Le fournisseur ou le modèle a changé. Vérifie de nouveau le texte à transmettre." }
        val envelope = settings.encryptedApiKey ?: error("Enregistre une clé API pour ce fournisseur dans les réglages.")
        val key = try { aiCipher.decrypt(envelope) } catch (_: Exception) { error("La clé API protégée est illisible. Enregistre-la de nouveau.") }
        // The optional AI provider must never receive ÉcoleDirecte identifiers or the password.
        val saved = connection.credentials.load()
        val safe = try { AiPromptGuard.isFreeOfCredentials(prompt, saved) } finally { saved?.wipe() }
        check(safe) { "Demande IA bloquée : elle contenait des identifiants ÉcoleDirecte." }
        try { aiClient.complete(settings.provider, settings.model, key, prompt) } finally { /* String cannot be wiped; never persisted or logged. */ }
    }
    suspend fun setSyncEnabled(enabled: Boolean) {
        preferences.setSyncEnabled(enabled)
        if (enabled) BetaSyncScheduler.schedule(context, preferences.current().syncFrequencyHours)
        else BetaSyncScheduler.cancel(context)
    }
    suspend fun setSyncFrequency(hours: Int) {
        preferences.setSyncFrequency(hours)
        if (preferences.current().syncEnabled) BetaSyncScheduler.schedule(context, hours)
    }
    /** Stores the goal exactly as validated; out-of-range or non-finite values are refused, never coerced. */
    suspend fun saveGeneralGoal(target: Double) {
        require(target.isFinite() && target in 0.0..20.0) { "Objectif hors de l’échelle 0–20" }
        database.goals().upsert(GoalEntity(GENERAL_GOAL_ID, null, false, "courante", target, System.currentTimeMillis()))
    }
    suspend fun saveScenario(subjectId: String, score: Double, coefficient: Double, period: String) {
        val id = java.util.UUID.randomUUID().toString()
        database.withTransaction {
            database.scenarios().upsert(SimulationScenarioEntity(id, "Scénario ${java.time.LocalDate.now(ZoneId.of("Europe/Paris"))}", System.currentTimeMillis()))
            database.scenarios().upsertGrades(listOf(SimulatedGradeEntity("$id:0", id, subjectId, score.coerceIn(0.0, 20.0), 20.0, coefficient.coerceAtLeast(0.01), period, position = 0)))
        }
    }

    /** Refreshes WorkManager-backed homework reminders and daily summaries after each successful sync. */
    private fun planScheduledNotifications(homework: List<HomeworkEntity>, prefs: BetaNotificationPreferences, now: Long) {
        // Reconcile instead of only appending: reminders for work just marked DONE/IGNORED,
        // removed homework, or disabled preferences must not survive in WorkManager.
        BetaNotificationScheduler.cancelScheduledGroup(context, BetaNotificationScheduler.REMINDER_WORK_TAG)
        BetaNotificationScheduler.cancelScheduledGroup(context, BetaNotificationScheduler.SUMMARY_WORK_TAG)
        BetaNotificationScheduler.setSilentHours(
            context,
            if (prefs.quietEnabled) BetaSilentHours(prefs.quietStartHour * 60, prefs.quietEndHour * 60) else BetaSilentHours(0, 0),
        )
        val byId = homework.associateBy { it.id }
        val domainHomework = homework.map {
            Homework(it.id, it.title, it.dueAt, runCatching { HomeworkStatus.valueOf(it.status) }.getOrDefault(HomeworkStatus.TODO), it.progress)
        }
        for (reminder in BetaReminderPlanner.plan(domainHomework, prefs, now)) {
            val item = byId.getValue(reminder.homeworkId)
            BetaNotificationScheduler.schedule(
                context,
                BetaNotificationRequest(
                    stableId = "reminder:${reminder.homeworkId}:${reminder.delayHours}h",
                    channelId = BetaNotificationChannels.HOMEWORK,
                    title = "Devoir à rendre dans ${reminder.delayHours} h",
                    body = "${item.title} · ${item.subjectId}",
                    homeworkId = reminder.homeworkId,
                ),
                reminder.triggerAt,
            )
        }
        for (summary in BetaSummaryPlanner.plan(prefs, now, parisZone)) {
            val day = Instant.ofEpochMilli(summary.triggerAt).atZone(parisZone).toLocalDate()
            BetaNotificationScheduler.schedule(
                context,
                BetaNotificationRequest(
                    stableId = "summary:${summary.kind}:$day",
                    channelId = BetaNotificationChannels.SUMMARY,
                    title = BetaSummaryPlanner.title(summary.kind),
                    body = BetaSummaryPlanner.body(summary.kind),
                ),
                summary.triggerAt,
            )
        }
    }

    private suspend fun notifyChanges(
        changes: List<DetectedChange>,
        homework: Map<String, HomeworkEntity>,
        notificationPrefs: BetaNotificationPreferences,
        now: Long,
    ) {
        val minute = java.time.ZonedDateTime.now(parisZone).let { it.hour * 60 + it.minute }
        val quiet = notificationPrefs.quietEnabled && BetaSilentHours(notificationPrefs.quietStartHour * 60, notificationPrefs.quietEndHour * 60).contains(minute)
        for (change in changes) {
            val category = BetaNotificationPolicy.categoryFor(change.type)
            if (!BetaNotificationPolicy.shouldNotifyChange(change.type, notificationPrefs)) continue
            val relatedId = if (category == "homework") homework.keys.firstOrNull { change.stableId.startsWith("homework:$it:") } else null
            if (category == "homework" && relatedId != null && homework[relatedId]?.status in setOf("DONE", "IGNORED")) continue
            val (title, message, channel) = notificationText(change)
            database.notifications().insert(NotificationEntity(change.stableId, category, title, message, relatedId, now))
            if (!quiet) BetaLocalNotifications.show(
                context,
                BetaNotificationRequest(
                    change.stableId,
                    channel,
                    title,
                    message,
                    relatedId,
                    silent = BetaNotificationPolicy.silentDelivery(notificationPrefs),
                ),
            )
        }
    }

    private fun notificationText(change: DetectedChange): Triple<String, String, String> = when (change.type) {
        ChangeType.GRADE_ADDED -> Triple("Nouvelle note", "Une nouvelle note est disponible.", BetaNotificationChannels.GRADES)
        ChangeType.GRADE_MODIFIED -> Triple("Note modifiée", "Une note a été modifiée.", BetaNotificationChannels.GRADES)
        ChangeType.GRADE_REMOVED -> Triple("Note supprimée", "Une note n’apparaît plus.", BetaNotificationChannels.GRADES)
        ChangeType.HOMEWORK_ADDED -> Triple("Nouveau devoir", "Un devoir a été ajouté.", BetaNotificationChannels.HOMEWORK)
        ChangeType.HOMEWORK_DUE_CHANGED -> Triple("Échéance modifiée", "La date d’un devoir a changé.", BetaNotificationChannels.HOMEWORK)
        ChangeType.HOMEWORK_ATTACHMENT_ADDED -> Triple("Pièce jointe ajoutée", "Un devoir contient une nouvelle pièce jointe.", BetaNotificationChannels.HOMEWORK)
        ChangeType.HOMEWORK_MODIFIED -> Triple("Devoir modifié", "La consigne d’un devoir a changé.", BetaNotificationChannels.HOMEWORK)
        ChangeType.COURSE_CANCELLED -> Triple("Cours annulé", "Un cours vient d’être annulé.", BetaNotificationChannels.TIMETABLE)
        ChangeType.ROOM_CHANGED -> Triple("Changement de salle", "${change.oldValue} → ${change.newValue}", BetaNotificationChannels.TIMETABLE)
        ChangeType.TIME_CHANGED -> Triple("Changement d’horaire", "L’horaire d’un cours a changé.", BetaNotificationChannels.TIMETABLE)
        ChangeType.TEACHER_CHANGED -> Triple("Changement d’enseignant", "${change.oldValue} → ${change.newValue}", BetaNotificationChannels.TIMETABLE)
        ChangeType.COURSE_ADDED -> Triple("Cours ajouté", "Un cours a été ajouté.", BetaNotificationChannels.TIMETABLE)
        ChangeType.COURSE_REMOVED -> Triple("Cours supprimé", "Un cours a été retiré.", BetaNotificationChannels.TIMETABLE)
    }
}

internal fun GradeEntity.toDomain() = Grade(id, subjectId, score, scale, coefficient, period, timestamp, title, excluded, subjectWeight = subjectWeight, publishedAt = publishedAt, comment = comment, reportedSubjectAverage = reportedSubjectAverage, reportedGeneralAverage = reportedGeneralAverage)
private fun Grade.toEntity(now: Long) = GradeEntity(id, subjectId, score, scale, coefficient, period, timestamp, category, excluded, now, subjectWeight, publishedAt, comment, reportedSubjectAverage, reportedGeneralAverage)
private fun ClassComparison.toEntity() = ClassComparisonEntity(scope.name, period, subject, gradeId, mean, min, max, personal, rank, group)
private fun HomeworkEntity.snapshot() = HomeworkSnapshot(id, dueAt, fingerprint, attachmentCount)
private fun RemoteHomework.snapshot() = HomeworkSnapshot(id, dueAt, fingerprint, attachmentCount)
private fun CourseEntity.toDomain() = Course(id, subject, startAt, endAt, room, teacher, cancelled)
private fun Course.toEntity(now: Long) = CourseEntity(id, subject, startAt, endAt, room, teacher, cancelled, listOf(subject, startAt, endAt, room, teacher, cancelled).joinToString("|").hashCode().toString(), now)

private object BetaHomeworkActionReceiverBridge {
    /** Returns how many actions were applied. */
    suspend fun consume(context: Context, database: BetaSapiensDatabase, now: Long): Int {
        val pending = uk.nathanwhite.betasapiens.notifications.BetaHomeworkActionReceiver.consumePending(context)
        pending.forEach { (id, status) -> database.homework().setStatus(id, status, if (status == "DONE") 100 else 0, now) }
        return pending.size
    }
}

internal const val GENERAL_GOAL_ID = "general:current"
