package uk.nathanwhite.betasapiens.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import uk.nathanwhite.betasapiens.data.remote.SecondFactorStatus
import uk.nathanwhite.betasapiens.data.remote.SessionEvent
import uk.nathanwhite.betasapiens.data.remote.SessionLog
import uk.nathanwhite.betasapiens.data.remote.SessionLogEntry
import uk.nathanwhite.betasapiens.notifications.BetaNotificationPreferences
import uk.nathanwhite.betasapiens.ui.theme.AppearanceSettings
import uk.nathanwhite.betasapiens.ai.AiProvider
import uk.nathanwhite.betasapiens.ai.AiSettings
import uk.nathanwhite.betasapiens.ai.AiPolicy
import uk.nathanwhite.betasapiens.domain.DueRange
import uk.nathanwhite.betasapiens.domain.HomeworkFilters
import uk.nathanwhite.betasapiens.domain.HomeworkStatus

private val Context.betaSapiensDataStore by preferencesDataStore(name = "betasapiens_preferences")

data class AppPreferences(
    val syncEnabled: Boolean = true,
    val syncFrequencyHours: Int = 6,
    val syncCursor: String? = null,
    val lastSyncAt: Long? = null,
    val lastSyncError: String? = null,
    val encryptedAuthToken: String? = null,
    val deviceId: String? = null,
    val appearance: AppearanceSettings = AppearanceSettings(),
    val notifications: BetaNotificationPreferences = BetaNotificationPreferences(),
    val lastLoginAt: Long? = null,
    val secondFactor: SecondFactorStatus = SecondFactorStatus.UNKNOWN,
    val ai: AiSettings = AiSettings(),
    val planner: PlannerSettings = PlannerSettings(),
    /** Only restored when [PlannerSettings.rememberHomeworkFilters] is on. */
    val homeworkFilters: HomeworkFilters = HomeworkFilters(),
    /** An encrypted direct ÉcoleDirecte session is stored (its content is never exposed here). */
    val hasSchoolSession: Boolean = false,
    /** The user explicitly chose to keep their ÉcoleDirecte identifiers on this device. */
    val hasSavedSchoolCredentials: Boolean = false,
    /** Install upgraded from the former relay: a one-time reconnection is pending. */
    val legacyReenrollment: Boolean = false,
    /** The user signed out themselves; startup then shows the sign-in form. */
    val signedOutExplicitly: Boolean = false,
    /** Dates and reasons of session changes, oldest first; never an identifier or a token. */
    val sessionLog: List<SessionLogEntry> = emptyList(),
)

/** Stored session record: [epoch] and [seq] in clear for atomic comparison, the rest encrypted. */
internal class SessionRecord(val epoch: String, val seq: Long, val encrypted: String) {
    override fun toString() = "SessionRecord($seq)"
}

class AppPreferencesStore(private val store: DataStore<Preferences>) {
    constructor(context: Context) : this(context.applicationContext.betaSapiensDataStore)

    val values: Flow<AppPreferences> = store.data.map { p ->
        AppPreferences(
            syncEnabled = p[SYNC_ENABLED] ?: true,
            syncFrequencyHours = p[SYNC_FREQUENCY]?.coerceIn(1, 24) ?: 6,
            syncCursor = p[SYNC_CURSOR],
            lastSyncAt = p[LAST_SYNC_AT],
            lastSyncError = p[LAST_SYNC_ERROR],
            encryptedAuthToken = p[AUTH_TOKEN],
            deviceId = p[DEVICE_ID],
            appearance = readAppearance(p),
            notifications = readNotifications(p),
            lastLoginAt = p[LAST_LOGIN_AT],
            secondFactor = SecondFactorStatus.fromKey(p[SECOND_FACTOR]),
            ai = AiSettings(
                enabled = p[AI_ENABLED] ?: false,
                provider = AiProvider.fromKey(p[AI_PROVIDER]),
                model = p[AI_MODEL] ?: AiProvider.fromKey(p[AI_PROVIDER]).defaultModel,
                encryptedApiKey = AiPolicy.boundKey(AiProvider.fromKey(p[AI_PROVIDER]), p[AI_KEY_PROVIDER], p[AI_API_KEY]),
            ).sanitized(),
            planner = readPlanner(p),
            homeworkFilters = readHomeworkFilters(p),
            hasSchoolSession = p[SCHOOL_SESSION] != null && p[SCHOOL_SESSION_EPOCH] != null,
            hasSavedSchoolCredentials = p[SCHOOL_CREDENTIALS] != null,
            legacyReenrollment = p[LEGACY_REENROLLMENT] ?: false,
            signedOutExplicitly = p[SIGNED_OUT] ?: false,
            sessionLog = SessionLog.decode(p[SESSION_JOURNAL]),
        )
    }

    private fun readPlanner(p: Preferences): PlannerSettings = PlannerSettings.fromKeys(
        defaultTimetableView = p[TIMETABLE_VIEW],
        weekStart = p[WEEK_START],
        showWeekend = p[SHOW_WEEKEND] ?: false,
        dayStartHour = p[DAY_START_HOUR],
        dayEndHour = p[DAY_END_HOUR],
        autoFitHours = p[AUTO_FIT_HOURS] ?: true,
        slotDensity = p[SLOT_DENSITY],
        showCancelledCourses = p[SHOW_CANCELLED] ?: true,
        colorBySubject = p[COLOR_BY_SUBJECT] ?: true,
        showCurrentTimeLine = p[CURRENT_TIME_LINE] ?: true,
        homeworkGrouping = p[HOMEWORK_GROUPING],
        homeworkSort = p[HOMEWORK_SORT],
        homeworkCardSize = p[HOMEWORK_CARD_SIZE],
        showHomeworkOnTimetable = p[HOMEWORK_ON_TIMETABLE] ?: true,
        rememberHomeworkFilters = p[REMEMBER_FILTERS] ?: false,
    )

    /** Unknown stored statuses are dropped rather than crashing an otherwise valid filter set. */
    private fun readHomeworkFilters(p: Preferences): HomeworkFilters = HomeworkFilters(
        query = p[FILTER_QUERY].orEmpty(),
        subjects = p[FILTER_SUBJECTS].orEmpty(),
        statuses = p[FILTER_STATUSES].orEmpty()
            .mapNotNull { key -> HomeworkStatus.entries.firstOrNull { it.name == key } }.toSet(),
        range = DueRange.fromKey(p[FILTER_RANGE]),
        customFrom = parseDate(p[FILTER_FROM]),
        customTo = parseDate(p[FILTER_TO]),
        withAttachmentsOnly = p[FILTER_ATTACHMENTS] ?: false,
    ).normalized()

    private fun parseDate(value: String?): java.time.LocalDate? =
        value?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }

    private fun readAppearance(p: Preferences): AppearanceSettings = AppearanceSettings.fromKeys(
        themeMode = p[THEME],
        palette = p[PALETTE],
        dynamicColor = p[DYNAMIC_COLOR] ?: false,
        useCustomAccent = p[USE_CUSTOM_ACCENT] ?: false,
        customAccent = p[ACCENT],
        cornerStyle = p[CORNER_STYLE],
        density = p[DENSITY],
        textScale = p[TEXT_SCALE],
        cardStyle = p[CARD_STYLE],
        showNavigationLabels = p[NAV_LABELS] ?: true,
        animationsEnabled = p[ANIMATIONS] ?: true,
        advancedColorsEnabled = p[ADVANCED_COLORS] ?: false,
        customPrimary = p[CUSTOM_PRIMARY],
        customSecondary = p[CUSTOM_SECONDARY],
        customTertiary = p[CUSTOM_TERTIARY],
        customBackground = p[CUSTOM_BACKGROUND],
        customSurface = p[CUSTOM_SURFACE],
        customOutline = p[CUSTOM_OUTLINE],
        customText = p[CUSTOM_TEXT],
    )

    private fun readNotifications(p: Preferences): BetaNotificationPreferences {
        val defaults = BetaNotificationPreferences()
        return BetaNotificationPreferences(
            categories = p[NOTIFICATION_CATEGORIES] ?: defaults.categories,
            gradeModifications = p[GRADE_MODIFICATIONS] ?: defaults.gradeModifications,
            homeworkModifications = p[HOMEWORK_MODIFICATIONS] ?: defaults.homeworkModifications,
            remindersEnabled = p[REMINDERS_ENABLED] ?: defaults.remindersEnabled,
            reminderHours = p[REMINDER_HOURS]?.mapNotNull { it.toIntOrNull() }?.toSet() ?: defaults.reminderHours,
            quietEnabled = p[QUIET_ENABLED] ?: defaults.quietEnabled,
            quietStartHour = p[QUIET_START] ?: defaults.quietStartHour,
            quietEndHour = p[QUIET_END] ?: defaults.quietEndHour,
            morningSummary = p[MORNING_SUMMARY] ?: defaults.morningSummary,
            morningSummaryHour = p[MORNING_SUMMARY_HOUR] ?: defaults.morningSummaryHour,
            eveningSummary = p[EVENING_SUMMARY] ?: defaults.eveningSummary,
            eveningSummaryHour = p[EVENING_SUMMARY_HOUR] ?: defaults.eveningSummaryHour,
            sound = p[SOUND] ?: defaults.sound,
            vibration = p[VIBRATION] ?: defaults.vibration,
            importantOnly = p[IMPORTANT_ONLY] ?: defaults.importantOnly,
        ).sanitized()
    }

    suspend fun current(): AppPreferences = values.first()
    suspend fun setSyncEnabled(enabled: Boolean) { store.edit { it[SYNC_ENABLED] = enabled } }
    suspend fun setSyncFrequency(hours: Int) { store.edit { it[SYNC_FREQUENCY] = hours.coerceIn(1, 24) } }
    suspend fun setSyncState(cursor: String?, syncedAt: Long) { store.edit { if (cursor == null) it.remove(SYNC_CURSOR) else it[SYNC_CURSOR] = cursor; it[LAST_SYNC_AT] = syncedAt; it.remove(LAST_SYNC_ERROR) } }
    suspend fun setSyncError(message: String?) { store.edit { if (message.isNullOrBlank()) it.remove(LAST_SYNC_ERROR) else it[LAST_SYNC_ERROR] = message.take(180) } }
    suspend fun setEncryptedAuthToken(value: String?) { store.edit { if (value == null) it.remove(AUTH_TOKEN) else it[AUTH_TOKEN] = value } }
    suspend fun clearEncryptedAuthTokenIfCurrent(expected: String): Boolean {
        var cleared = false
        store.edit {
            if (it[AUTH_TOKEN] == expected) {
                it.remove(AUTH_TOKEN)
                cleared = true
            }
        }
        return cleared
    }
    suspend fun setAiSettings(settings: AiSettings, replacement: String?, clearKey: Boolean) {
        val safe = settings.sanitized()
        store.edit {
            val encrypted = if (clearKey) null else (
                replacement ?: AiPolicy.boundKey(safe.provider, it[AI_KEY_PROVIDER], it[AI_API_KEY])
            )
            it[AI_ENABLED] = safe.enabled
            it[AI_PROVIDER] = safe.provider.key
            it[AI_MODEL] = safe.model
            if (encrypted == null) {
                it.remove(AI_API_KEY)
                it.remove(AI_KEY_PROVIDER)
            } else {
                it[AI_API_KEY] = encrypted
                it[AI_KEY_PROVIDER] = safe.provider.key
            }
        }
    }

    suspend fun setAppearance(settings: AppearanceSettings) {
        store.edit {
            it[THEME] = settings.themeMode.key
            it[PALETTE] = settings.palette.key
            it[DYNAMIC_COLOR] = settings.dynamicColor
            it[USE_CUSTOM_ACCENT] = settings.useCustomAccent
            it[ACCENT] = settings.customAccent
            it[CORNER_STYLE] = settings.cornerStyle.key
            it[DENSITY] = settings.density.key
            it[TEXT_SCALE] = settings.textScale.key
            it[CARD_STYLE] = settings.cardStyle.key
            it[NAV_LABELS] = settings.showNavigationLabels
            it[ANIMATIONS] = settings.animationsEnabled
            it[ADVANCED_COLORS] = settings.advancedColorsEnabled
            it[CUSTOM_PRIMARY] = settings.customColors.primary
            it[CUSTOM_SECONDARY] = settings.customColors.secondary
            it[CUSTOM_TERTIARY] = settings.customColors.tertiary
            it[CUSTOM_BACKGROUND] = settings.customColors.background
            it[CUSTOM_SURFACE] = settings.customColors.surface
            it[CUSTOM_OUTLINE] = settings.customColors.outline
            it[CUSTOM_TEXT] = settings.customColors.text
        }
    }

    suspend fun setPlanner(settings: PlannerSettings) {
        val safe = settings.sanitized()
        store.edit {
            it[TIMETABLE_VIEW] = safe.defaultTimetableView.key
            it[WEEK_START] = safe.weekStart.key
            it[SHOW_WEEKEND] = safe.showWeekend
            it[DAY_START_HOUR] = safe.dayStartHour
            it[DAY_END_HOUR] = safe.dayEndHour
            it[AUTO_FIT_HOURS] = safe.autoFitHours
            it[SLOT_DENSITY] = safe.slotDensity.key
            it[SHOW_CANCELLED] = safe.showCancelledCourses
            it[COLOR_BY_SUBJECT] = safe.colorBySubject
            it[CURRENT_TIME_LINE] = safe.showCurrentTimeLine
            it[HOMEWORK_GROUPING] = safe.homeworkGrouping.key
            it[HOMEWORK_SORT] = safe.homeworkSort.key
            it[HOMEWORK_CARD_SIZE] = safe.homeworkCardSize.key
            it[HOMEWORK_ON_TIMETABLE] = safe.showHomeworkOnTimetable
            it[REMEMBER_FILTERS] = safe.rememberHomeworkFilters
        }
        if (!safe.rememberHomeworkFilters) clearHomeworkFilters()
    }

    suspend fun resetPlanner() {
        store.edit { preferences ->
            listOf(TIMETABLE_VIEW, WEEK_START, SLOT_DENSITY, HOMEWORK_GROUPING, HOMEWORK_SORT, HOMEWORK_CARD_SIZE)
                .forEach(preferences::remove)
            listOf(SHOW_WEEKEND, AUTO_FIT_HOURS, SHOW_CANCELLED, COLOR_BY_SUBJECT, CURRENT_TIME_LINE, HOMEWORK_ON_TIMETABLE, REMEMBER_FILTERS)
                .forEach(preferences::remove)
            listOf(DAY_START_HOUR, DAY_END_HOUR).forEach(preferences::remove)
        }
        clearHomeworkFilters()
    }

    /** Filters survive a restart only while the user asked for it; otherwise nothing is written. */
    suspend fun setHomeworkFilters(filters: HomeworkFilters) {
        if (!current().planner.rememberHomeworkFilters) return
        val safe = filters.normalized()
        store.edit {
            it[FILTER_QUERY] = safe.query.take(120)
            it[FILTER_SUBJECTS] = safe.subjects
            it[FILTER_STATUSES] = safe.statuses.map(HomeworkStatus::name).toSet()
            it[FILTER_RANGE] = safe.range.key
            if (safe.customFrom == null) it.remove(FILTER_FROM) else it[FILTER_FROM] = safe.customFrom.toString()
            if (safe.customTo == null) it.remove(FILTER_TO) else it[FILTER_TO] = safe.customTo.toString()
            it[FILTER_ATTACHMENTS] = safe.withAttachmentsOnly
        }
    }

    suspend fun clearHomeworkFilters() {
        store.edit { preferences ->
            listOf(FILTER_QUERY, FILTER_RANGE, FILTER_FROM, FILTER_TO).forEach(preferences::remove)
            listOf(FILTER_SUBJECTS, FILTER_STATUSES).forEach(preferences::remove)
            preferences.remove(FILTER_ATTACHMENTS)
        }
    }

    suspend fun resetAppearance() {
        store.edit {
            listOf(THEME, PALETTE, CORNER_STYLE, DENSITY, TEXT_SCALE, CARD_STYLE, ACCENT, CUSTOM_PRIMARY, CUSTOM_SECONDARY, CUSTOM_TERTIARY, CUSTOM_BACKGROUND, CUSTOM_SURFACE, CUSTOM_OUTLINE, CUSTOM_TEXT).forEach(it::remove)
            listOf(DYNAMIC_COLOR, USE_CUSTOM_ACCENT, NAV_LABELS, ANIMATIONS, ADVANCED_COLORS).forEach(it::remove)
        }
    }

    suspend fun updateNotifications(transform: (BetaNotificationPreferences) -> BetaNotificationPreferences) {
        val updated = transform(current().notifications).sanitized()
        store.edit {
            it[NOTIFICATION_CATEGORIES] = updated.categories
            it[GRADE_MODIFICATIONS] = updated.gradeModifications
            it[HOMEWORK_MODIFICATIONS] = updated.homeworkModifications
            it[REMINDERS_ENABLED] = updated.remindersEnabled
            it[REMINDER_HOURS] = updated.reminderHours.map(Int::toString).toSet()
            it[QUIET_ENABLED] = updated.quietEnabled
            it[QUIET_START] = updated.quietStartHour
            it[QUIET_END] = updated.quietEndHour
            it[MORNING_SUMMARY] = updated.morningSummary
            it[MORNING_SUMMARY_HOUR] = updated.morningSummaryHour
            it[EVENING_SUMMARY] = updated.eveningSummary
            it[EVENING_SUMMARY_HOUR] = updated.eveningSummaryHour
            it[SOUND] = updated.sound
            it[VIBRATION] = updated.vibration
            it[IMPORTANT_ONLY] = updated.importantOnly
        }
    }

    suspend fun setNotificationCategory(category: String, enabled: Boolean) {
        updateNotifications { it.copy(categories = if (enabled) it.categories + category else it.categories - category) }
    }

    suspend fun setAuthStatus(at: Long, secondFactorRequested: Boolean) {
        store.edit {
            it[LAST_LOGIN_AT] = at
            it[SECOND_FACTOR] = (if (secondFactorRequested) SecondFactorStatus.REQUESTED else SecondFactorStatus.NOT_REQUESTED).key
        }
    }

    /** Stable per-install identifier, generated locally and independent of any former relay. */
    suspend fun deviceId(): String {
        current().deviceId?.let { return it }
        val generated = UUID.randomUUID().toString()
        store.edit { if (it[DEVICE_ID] == null) it[DEVICE_ID] = generated }
        return current().deviceId ?: generated
    }

    // --- Direct ÉcoleDirecte session -------------------------------------------------------

    internal suspend fun schoolSessionRecord(): SessionRecord? {
        val p = store.data.first()
        val epoch = p[SCHOOL_SESSION_EPOCH] ?: return null
        val encrypted = p[SCHOOL_SESSION] ?: return null
        return SessionRecord(epoch, p[SCHOOL_SESSION_SEQ] ?: 0L, encrypted)
    }

    /**
     * Atomic compare-and-set inside one DataStore transaction: writes [next] (or clears when null)
     * only if the stored epoch and sequence are still the expected ones.
     */
    internal suspend fun swapSchoolSession(expectedEpoch: String, expectedSeq: Long, next: SessionRecord?): Boolean {
        var swapped = false
        store.edit {
            if (it[SCHOOL_SESSION_EPOCH] == expectedEpoch && (it[SCHOOL_SESSION_SEQ] ?: 0L) == expectedSeq) {
                writeSession(it, next)
                swapped = true
            }
        }
        return swapped
    }

    internal suspend fun replaceSchoolSession(next: SessionRecord?) {
        store.edit { writeSession(it, next) }
    }

    private fun writeSession(p: MutablePreferences, next: SessionRecord?) {
        if (next == null) {
            p.remove(SCHOOL_SESSION_EPOCH); p.remove(SCHOOL_SESSION_SEQ); p.remove(SCHOOL_SESSION)
        } else {
            p[SCHOOL_SESSION_EPOCH] = next.epoch; p[SCHOOL_SESSION_SEQ] = next.seq; p[SCHOOL_SESSION] = next.encrypted
        }
    }

    /** Appends one dated reason to the bounded session journal shown in Diagnostic. */
    internal suspend fun recordSessionEvent(event: SessionEvent, at: Long) {
        store.edit { it[SESSION_JOURNAL] = SessionLog.encode(SessionLog.append(SessionLog.decode(it[SESSION_JOURNAL]), SessionLogEntry(at, event))) }
    }

    // --- Saved identifiers (explicit opt-in, encrypted with their own Keystore alias) ------

    internal suspend fun encryptedSchoolCredentials(): String? = store.data.first()[SCHOOL_CREDENTIALS]
    internal suspend fun setEncryptedSchoolCredentials(value: String?) {
        store.edit { if (value == null) it.remove(SCHOOL_CREDENTIALS) else it[SCHOOL_CREDENTIALS] = value }
    }

    // --- Account binding and migration -----------------------------------------------------

    suspend fun accountFence(): String? = store.data.first()[ACCOUNT_FENCE]

    /** Records a successful direct sign-in, binding the cache to the student if it was unbound. */
    suspend fun completeDirectLogin(at: Long, secondFactorRequested: Boolean, fence: String) {
        store.edit {
            it[LAST_LOGIN_AT] = at
            it[SECOND_FACTOR] = (if (secondFactorRequested) SecondFactorStatus.REQUESTED else SecondFactorStatus.NOT_REQUESTED).key
            if (it[ACCOUNT_FENCE] == null) it[ACCOUNT_FENCE] = fence
            it.remove(LEGACY_REENROLLMENT)
            it.remove(SIGNED_OUT)
            it.remove(AUTH_TOKEN)
        }
    }

    /**
     * One-time upgrade from the former relay: its opaque token can never become an ÉcoleDirecte
     * session and is never sent anywhere again. It is deleted locally and a re-enrollment is
     * flagged; cached school data, goals and homework tracking stay untouched.
     */
    suspend fun migrateLegacyGatewayToken(): Boolean {
        var migrated = false
        store.edit {
            if (it[AUTH_TOKEN] != null) {
                it.remove(AUTH_TOKEN)
                if (it[SCHOOL_SESSION] == null) it[LEGACY_REENROLLMENT] = true
                migrated = true
            }
        }
        return migrated
    }

    suspend fun setSignedOutExplicitly(value: Boolean) {
        store.edit { if (value) it[SIGNED_OUT] = true else it.remove(SIGNED_OUT) }
    }

    /** Explicit sign-out: session, remembered-device state and saved identifiers are deleted. */
    suspend fun clearSignInState() {
        store.edit {
            writeSession(it, null)
            it.remove(SCHOOL_CREDENTIALS)
            it.remove(DEVICE_ID)
            it.remove(AUTH_TOKEN)
            it.remove(LEGACY_REENROLLMENT)
            it[SIGNED_OUT] = true
        }
    }

    /** Explicit account reset: everything tying this device to a student goes, settings stay. */
    suspend fun resetAccountState() {
        store.edit { p ->
            writeSession(p, null)
            for (key in listOf(SCHOOL_CREDENTIALS, ACCOUNT_FENCE, DEVICE_ID, AUTH_TOKEN, SYNC_CURSOR, LAST_SYNC_ERROR, SECOND_FACTOR, SESSION_JOURNAL)) p.remove(key)
            p.remove(LAST_SYNC_AT)
            p.remove(LAST_LOGIN_AT)
            p.remove(LEGACY_REENROLLMENT)
            p[SIGNED_OUT] = true
        }
    }

    private companion object {
        val SCHOOL_SESSION_EPOCH = stringPreferencesKey("school_session_epoch")
        val SCHOOL_SESSION_SEQ = longPreferencesKey("school_session_seq")
        val SCHOOL_SESSION = stringPreferencesKey("encrypted_school_session")
        val SESSION_JOURNAL = stringPreferencesKey("school_session_journal")
        val SCHOOL_CREDENTIALS = stringPreferencesKey("encrypted_school_credentials")
        val ACCOUNT_FENCE = stringPreferencesKey("school_account_fence")
        val LEGACY_REENROLLMENT = booleanPreferencesKey("legacy_reenrollment_pending")
        val SIGNED_OUT = booleanPreferencesKey("signed_out_explicitly")
        val SYNC_ENABLED = booleanPreferencesKey("sync_enabled")
        val SYNC_FREQUENCY = intPreferencesKey("sync_frequency_hours")
        val SYNC_CURSOR = stringPreferencesKey("sync_cursor")
        val LAST_SYNC_AT = longPreferencesKey("last_sync_at")
        val LAST_SYNC_ERROR = stringPreferencesKey("last_sync_error")
        val AUTH_TOKEN = stringPreferencesKey("encrypted_auth_token")
        val DEVICE_ID = stringPreferencesKey("device_id")
        val THEME = stringPreferencesKey("theme")
        val PALETTE = stringPreferencesKey("palette")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val USE_CUSTOM_ACCENT = booleanPreferencesKey("use_custom_accent")
        val ACCENT = stringPreferencesKey("accent")
        val CORNER_STYLE = stringPreferencesKey("corner_style")
        val DENSITY = stringPreferencesKey("density")
        val TEXT_SCALE = stringPreferencesKey("text_scale")
        val CARD_STYLE = stringPreferencesKey("card_style")
        val NAV_LABELS = booleanPreferencesKey("nav_labels")
        val ANIMATIONS = booleanPreferencesKey("animations")
        val ADVANCED_COLORS = booleanPreferencesKey("advanced_colors")
        val CUSTOM_PRIMARY = stringPreferencesKey("custom_primary")
        val CUSTOM_SECONDARY = stringPreferencesKey("custom_secondary")
        val CUSTOM_TERTIARY = stringPreferencesKey("custom_tertiary")
        val CUSTOM_BACKGROUND = stringPreferencesKey("custom_background")
        val CUSTOM_SURFACE = stringPreferencesKey("custom_surface")
        val CUSTOM_OUTLINE = stringPreferencesKey("custom_outline")
        val CUSTOM_TEXT = stringPreferencesKey("custom_text")
        val NOTIFICATION_CATEGORIES = stringSetPreferencesKey("notification_categories")
        val GRADE_MODIFICATIONS = booleanPreferencesKey("notify_grade_modifications")
        val HOMEWORK_MODIFICATIONS = booleanPreferencesKey("notify_homework_modifications")
        val REMINDERS_ENABLED = booleanPreferencesKey("homework_reminders_enabled")
        val REMINDER_HOURS = stringSetPreferencesKey("homework_reminder_hours")
        val QUIET_ENABLED = booleanPreferencesKey("quiet_enabled")
        val QUIET_START = intPreferencesKey("quiet_start")
        val QUIET_END = intPreferencesKey("quiet_end")
        val MORNING_SUMMARY = booleanPreferencesKey("morning_summary")
        val MORNING_SUMMARY_HOUR = intPreferencesKey("morning_summary_hour")
        val EVENING_SUMMARY = booleanPreferencesKey("evening_summary")
        val EVENING_SUMMARY_HOUR = intPreferencesKey("evening_summary_hour")
        val SOUND = booleanPreferencesKey("notification_sound")
        val VIBRATION = booleanPreferencesKey("notification_vibration")
        val IMPORTANT_ONLY = booleanPreferencesKey("important_only")
        val LAST_LOGIN_AT = longPreferencesKey("last_login_at")
        val SECOND_FACTOR = stringPreferencesKey("last_login_second_factor")
        val AI_ENABLED = booleanPreferencesKey("ai_enabled")
        val AI_PROVIDER = stringPreferencesKey("ai_provider")
        val AI_MODEL = stringPreferencesKey("ai_model")
        val AI_API_KEY = stringPreferencesKey("encrypted_ai_api_key")
        val AI_KEY_PROVIDER = stringPreferencesKey("ai_key_provider")
        val TIMETABLE_VIEW = stringPreferencesKey("planner_timetable_view")
        val WEEK_START = stringPreferencesKey("planner_week_start")
        val SHOW_WEEKEND = booleanPreferencesKey("planner_show_weekend")
        val DAY_START_HOUR = intPreferencesKey("planner_day_start_hour")
        val DAY_END_HOUR = intPreferencesKey("planner_day_end_hour")
        val AUTO_FIT_HOURS = booleanPreferencesKey("planner_auto_fit_hours")
        val SLOT_DENSITY = stringPreferencesKey("planner_slot_density")
        val SHOW_CANCELLED = booleanPreferencesKey("planner_show_cancelled")
        val COLOR_BY_SUBJECT = booleanPreferencesKey("planner_color_by_subject")
        val CURRENT_TIME_LINE = booleanPreferencesKey("planner_current_time_line")
        val HOMEWORK_GROUPING = stringPreferencesKey("planner_homework_grouping")
        val HOMEWORK_SORT = stringPreferencesKey("planner_homework_sort")
        val HOMEWORK_CARD_SIZE = stringPreferencesKey("planner_homework_card_size")
        val HOMEWORK_ON_TIMETABLE = booleanPreferencesKey("planner_homework_on_timetable")
        val REMEMBER_FILTERS = booleanPreferencesKey("planner_remember_filters")
        val FILTER_QUERY = stringPreferencesKey("homework_filter_query")
        val FILTER_SUBJECTS = stringSetPreferencesKey("homework_filter_subjects")
        val FILTER_STATUSES = stringSetPreferencesKey("homework_filter_statuses")
        val FILTER_RANGE = stringPreferencesKey("homework_filter_range")
        val FILTER_FROM = stringPreferencesKey("homework_filter_from")
        val FILTER_TO = stringPreferencesKey("homework_filter_to")
        val FILTER_ATTACHMENTS = booleanPreferencesKey("homework_filter_attachments")
    }
}
