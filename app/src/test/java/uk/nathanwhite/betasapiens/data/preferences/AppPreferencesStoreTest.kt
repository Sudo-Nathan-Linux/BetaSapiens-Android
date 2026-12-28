package uk.nathanwhite.betasapiens.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.time.Duration.Companion.minutes
import org.junit.Assert.*
import org.junit.Test
import uk.nathanwhite.betasapiens.data.remote.SecondFactorStatus
import uk.nathanwhite.betasapiens.data.remote.SessionEvent
import uk.nathanwhite.betasapiens.domain.DueRange
import uk.nathanwhite.betasapiens.domain.HomeworkFilters
import uk.nathanwhite.betasapiens.domain.HomeworkStatus
import uk.nathanwhite.betasapiens.ui.theme.AppearanceSettings
import uk.nathanwhite.betasapiens.ui.theme.BetaPalette
import uk.nathanwhite.betasapiens.ui.theme.CardStyle
import uk.nathanwhite.betasapiens.ui.theme.CornerStyle
import uk.nathanwhite.betasapiens.ui.theme.CustomThemeColors
import uk.nathanwhite.betasapiens.ui.theme.Density
import uk.nathanwhite.betasapiens.ui.theme.TextScale
import uk.nathanwhite.betasapiens.ui.theme.ThemeMode

class AppPreferencesStoreTest {
    private fun TestScope.newStore(file: File): Pair<AppPreferencesStore, DataStore<Preferences>> {
        val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) { file }
        return AppPreferencesStore(dataStore) to dataStore
    }

    @Test fun preferencesPersistInDataStore() = runTest(timeout = STORE_TIMEOUT) {
        val file = File.createTempFile("betasapiens-preferences", ".preferences_pb").also { it.delete() }
        try {
            val (preferences, _) = newStore(file)
            preferences.setSyncEnabled(false)
            preferences.setSyncState("cursor-42", 1234L)
            preferences.setEncryptedAuthToken("ciphertext-only")
            preferences.setNotificationCategory("homework", false)
            preferences.setSyncFrequency(12)
            val device = preferences.deviceId()
            val snapshot = preferences.current()
            assertFalse(snapshot.syncEnabled)
            assertEquals("cursor-42", snapshot.syncCursor)
            assertEquals(1234L, snapshot.lastSyncAt)
            assertEquals("ciphertext-only", snapshot.encryptedAuthToken)
            assertEquals(device, snapshot.deviceId)
            assertEquals(12, snapshot.syncFrequencyHours)
            assertFalse("homework" in snapshot.notifications.categories)
        } finally { file.delete() }
    }

    @Test fun appearancePersistsAndResets() = runTest(timeout = STORE_TIMEOUT) {
        val file = File.createTempFile("betasapiens-appearance", ".preferences_pb").also { it.delete() }
        try {
            val (preferences, _) = newStore(file)
            val custom = AppearanceSettings(
                themeMode = ThemeMode.DARK, palette = BetaPalette.CORAL, dynamicColor = true,
                useCustomAccent = true, customAccent = "#C2185B", cornerStyle = CornerStyle.ROUNDED,
                density = Density.COMPACT, textScale = TextScale.LARGE, cardStyle = CardStyle.OUTLINED,
                showNavigationLabels = false, animationsEnabled = false,
                advancedColorsEnabled = true,
                customColors = CustomThemeColors(
                    primary = "#123456", secondary = "#28705D", tertiary = "#8A4520",
                    background = "#F5F7FA", surface = "#FFFFFF", outline = "#59636E", text = "#111820",
                ),
            )
            preferences.setAppearance(custom)
            assertEquals(custom, preferences.current().appearance)
            preferences.resetAppearance()
            assertEquals(AppearanceSettings(), preferences.current().appearance)
        } finally { file.delete() }
    }

    @Test fun corruptedStoredAppearanceFallsBackToDefaults() = runTest(timeout = STORE_TIMEOUT) {
        val file = File.createTempFile("betasapiens-corrupt", ".preferences_pb").also { it.delete() }
        try {
            val (preferences, dataStore) = newStore(file)
            dataStore.edit {
                it[stringPreferencesKey("theme")] = "neon"
                it[stringPreferencesKey("palette")] = "rainbow"
                it[stringPreferencesKey("accent")] = "javascript:alert(1)"
                it[stringPreferencesKey("corner_style")] = "wobbly"
            }
            val appearance = preferences.current().appearance
            assertEquals(ThemeMode.SYSTEM, appearance.themeMode)
            assertEquals(BetaPalette.INDIGO, appearance.palette)
            assertEquals(AppearanceSettings.DEFAULT_ACCENT, appearance.customAccent)
            assertEquals(CornerStyle.STANDARD, appearance.cornerStyle)
        } finally { file.delete() }
    }

    @Test fun notificationPreferencesPersistWithValidation() = runTest(timeout = STORE_TIMEOUT) {
        val file = File.createTempFile("betasapiens-notifs", ".preferences_pb").also { it.delete() }
        try {
            val (preferences, _) = newStore(file)
            preferences.updateNotifications {
                it.copy(
                    reminderHours = setOf(5, 12, 24, 99),
                    morningSummaryHour = 99, eveningSummaryHour = -3,
                    quietEnabled = false, quietStartHour = 23, quietEndHour = 6,
                    gradeModifications = false, homeworkModifications = false,
                    sound = false, vibration = false, importantOnly = true,
                    eveningSummary = true,
                )
            }
            val stored = preferences.current().notifications
            assertEquals(setOf(12, 24), stored.reminderHours)
            assertTrue(stored.morningSummaryHour in 0..23)
            assertTrue(stored.eveningSummaryHour in 0..23)
            assertFalse(stored.quietEnabled)
            assertEquals(23, stored.quietStartHour)
            assertEquals(6, stored.quietEndHour)
            assertFalse(stored.gradeModifications)
            assertFalse(stored.homeworkModifications)
            assertFalse(stored.sound)
            assertFalse(stored.vibration)
            assertTrue(stored.importantOnly)
            assertTrue(stored.eveningSummary)
        } finally { file.delete() }
    }

    /** Product rule: the assistant stays off until it is switched on in Réglages. */
    @Test fun artificialIntelligenceIsDisabledOnAFreshInstall() = runTest(timeout = STORE_TIMEOUT) {
        val file = File.createTempFile("betasapiens-ai-default", ".preferences_pb").also { it.delete() }
        try {
            val (preferences, _) = newStore(file)
            val ai = preferences.current().ai
            assertFalse(ai.enabled)
            assertFalse(ai.hasKey)
            assertNull(ai.encryptedApiKey)
        } finally { file.delete() }
    }

    @Test fun plannerSettingsPersistAndReset() = runTest(timeout = STORE_TIMEOUT) {
        val file = File.createTempFile("betasapiens-planner", ".preferences_pb").also { it.delete() }
        try {
            val (preferences, _) = newStore(file)
            assertEquals(PlannerSettings(), preferences.current().planner)
            val custom = PlannerSettings(
                defaultTimetableView = TimetableView.DAY, weekStart = WeekStart.SUNDAY, showWeekend = true,
                dayStartHour = 7, dayEndHour = 20, autoFitHours = false, slotDensity = SlotDensity.SPACIOUS,
                showCancelledCourses = false, colorBySubject = false, showCurrentTimeLine = false,
                homeworkGrouping = HomeworkGrouping.SUBJECT, homeworkSort = HomeworkSort.TITLE,
                homeworkCardSize = HomeworkCardSize.EXTRA, showHomeworkOnTimetable = false,
                rememberHomeworkFilters = true,
            )
            preferences.setPlanner(custom)
            assertEquals(custom, preferences.current().planner)
            preferences.resetPlanner()
            assertEquals(PlannerSettings(), preferences.current().planner)
        } finally { file.delete() }
    }

    @Test fun invalidPlannerHoursAreClampedBeforeBeingStored() = runTest(timeout = STORE_TIMEOUT) {
        val file = File.createTempFile("betasapiens-planner-hours", ".preferences_pb").also { it.delete() }
        try {
            val (preferences, _) = newStore(file)
            preferences.setPlanner(PlannerSettings(dayStartHour = 22, dayEndHour = 3))
            val stored = preferences.current().planner
            assertTrue(stored.visibleHours >= 1)
            assertTrue(stored.dayEndHour > stored.dayStartHour)
        } finally { file.delete() }
    }

    @Test fun homeworkFiltersOnlyPersistWhenTheUserAsksForIt() = runTest(timeout = STORE_TIMEOUT) {
        val file = File.createTempFile("betasapiens-filters", ".preferences_pb").also { it.delete() }
        try {
            val (preferences, _) = newStore(file)
            val filters = HomeworkFilters(
                query = "dissertation",
                subjects = setOf("Français"),
                statuses = setOf(HomeworkStatus.TODO),
                range = DueRange.CUSTOM,
                customFrom = LocalDate.of(2024, 8, 20),
                customTo = LocalDate.of(2024, 8, 30),
                withAttachmentsOnly = true,
            )
            preferences.setHomeworkFilters(filters)
            assertEquals(HomeworkFilters(), preferences.current().homeworkFilters)

            preferences.setPlanner(PlannerSettings(rememberHomeworkFilters = true))
            preferences.setHomeworkFilters(filters)
            assertEquals(filters, preferences.current().homeworkFilters)

            // Turning the option back off must also wipe what was already stored.
            preferences.setPlanner(PlannerSettings(rememberHomeworkFilters = false))
            assertEquals(HomeworkFilters(), preferences.current().homeworkFilters)
        } finally { file.delete() }
    }

    @Test fun corruptedStoredFiltersDegradeToUsableDefaults() = runTest(timeout = STORE_TIMEOUT) {
        val file = File.createTempFile("betasapiens-filters-corrupt", ".preferences_pb").also { it.delete() }
        try {
            val (preferences, dataStore) = newStore(file)
            preferences.setPlanner(PlannerSettings(rememberHomeworkFilters = true))
            dataStore.edit {
                it[stringPreferencesKey("homework_filter_range")] = "someday"
                it[stringSetPreferencesKey("homework_filter_statuses")] = setOf("TODO", "EXPLODED")
                it[stringPreferencesKey("homework_filter_from")] = "not-a-date"
            }
            val stored = preferences.current().homeworkFilters
            assertEquals(DueRange.UPCOMING, stored.range)
            assertEquals(setOf(HomeworkStatus.TODO), stored.statuses)
            assertNull(stored.customFrom)
        } finally { file.delete() }
    }

    /** Filters remembered by 0.3.x stored "all"; reading them back must not keep showing old work. */
    @Test fun rememberedLegacyAllRangeAdoptsTheUpcomingDefault() = runTest(timeout = STORE_TIMEOUT) {
        val file = File.createTempFile("betasapiens-filters-legacy", ".preferences_pb").also { it.delete() }
        try {
            val (preferences, dataStore) = newStore(file)
            preferences.setPlanner(PlannerSettings(rememberHomeworkFilters = true))
            dataStore.edit { it[stringPreferencesKey("homework_filter_range")] = "all" }
            assertEquals(HomeworkFilters(), preferences.current().homeworkFilters)

            // An explicit choice of the full history still survives a restart.
            preferences.setHomeworkFilters(HomeworkFilters(range = DueRange.ALL))
            assertEquals(DueRange.ALL, preferences.current().homeworkFilters.range)
        } finally { file.delete() }
    }

    @Test fun authStatusPersistsWithoutSecrets() = runTest(timeout = STORE_TIMEOUT) {
        val file = File.createTempFile("betasapiens-auth", ".preferences_pb").also { it.delete() }
        try {
            val (preferences, dataStore) = newStore(file)
            assertEquals(SecondFactorStatus.UNKNOWN, preferences.current().secondFactor)
            assertNull(preferences.current().lastLoginAt)
            preferences.setAuthStatus(1710000000000L, secondFactorRequested = true)
            var snapshot = preferences.current()
            assertEquals(1710000000000L, snapshot.lastLoginAt)
            assertEquals(SecondFactorStatus.REQUESTED, snapshot.secondFactor)
            preferences.setAuthStatus(1720000000000L, secondFactorRequested = false)
            snapshot = preferences.current()
            assertEquals(SecondFactorStatus.NOT_REQUESTED, snapshot.secondFactor)
            dataStore.edit { it[stringPreferencesKey("last_login_second_factor")] = "hacked" }
            assertEquals(SecondFactorStatus.UNKNOWN, preferences.current().secondFactor)
        } finally { file.delete() }
    }

    @Test fun schoolSessionSwapIsACompareAndSet() = runTest(timeout = STORE_TIMEOUT) {
        val file = File.createTempFile("betasapiens-session", ".preferences_pb").also { it.delete() }
        try {
            val (preferences, _) = newStore(file)
            assertNull(preferences.schoolSessionRecord())
            assertFalse(preferences.swapSchoolSession("e1", 0, SessionRecord("e1", 1, "blob-1")))
            preferences.replaceSchoolSession(SessionRecord("e1", 0, "blob-0"))
            assertTrue(preferences.current().hasSchoolSession)
            assertTrue(preferences.swapSchoolSession("e1", 0, SessionRecord("e1", 1, "blob-1")))
            // A late writer holding the old stamp loses.
            assertFalse(preferences.swapSchoolSession("e1", 0, SessionRecord("e1", 1, "stale")))
            assertEquals("blob-1", preferences.schoolSessionRecord()!!.encrypted)
            // Logout clears; a late rotation for that session can no longer resurrect it.
            preferences.clearSignInState()
            assertFalse(preferences.swapSchoolSession("e1", 1, SessionRecord("e1", 2, "late")))
            assertNull(preferences.schoolSessionRecord())
            assertFalse(preferences.current().hasSchoolSession)
        } finally { file.delete() }
    }

    @Test fun legacyRelayTokenIsDeletedAndNeverMigratedIntoASession() = runTest(timeout = STORE_TIMEOUT) {
        val file = File.createTempFile("betasapiens-legacy", ".preferences_pb").also { it.delete() }
        try {
            val (preferences, _) = newStore(file)
            preferences.setEncryptedAuthToken("old-relay-ciphertext")
            preferences.setSyncState("cursor-1", 99L)
            assertTrue(preferences.migrateLegacyGatewayToken())
            val snapshot = preferences.current()
            assertNull(snapshot.encryptedAuthToken)
            assertFalse(snapshot.hasSchoolSession)
            assertTrue(snapshot.legacyReenrollment)
            assertEquals("cached sync state is kept", 99L, snapshot.lastSyncAt)
            assertFalse("runs only once", preferences.migrateLegacyGatewayToken())
            preferences.completeDirectLogin(1L, secondFactorRequested = false, fence = "fence-a")
            assertFalse(preferences.current().legacyReenrollment)
            assertEquals("fence-a", preferences.accountFence())
            // An existing binding is never silently replaced.
            preferences.completeDirectLogin(2L, secondFactorRequested = false, fence = "fence-b")
            assertEquals("fence-a", preferences.accountFence())
        } finally { file.delete() }
    }

    @Test fun signOutDeletesSecretsButKeepsTheBinding() = runTest(timeout = STORE_TIMEOUT) {
        val file = File.createTempFile("betasapiens-signout", ".preferences_pb").also { it.delete() }
        try {
            val (preferences, _) = newStore(file)
            val device = preferences.deviceId()
            preferences.replaceSchoolSession(SessionRecord("e1", 0, "blob"))
            preferences.setEncryptedSchoolCredentials("credentials-ciphertext")
            preferences.completeDirectLogin(1L, secondFactorRequested = true, fence = "fence-a")
            assertTrue(preferences.current().hasSavedSchoolCredentials)
            preferences.clearSignInState()
            val snapshot = preferences.current()
            assertNull(preferences.encryptedSchoolCredentials())
            assertFalse(snapshot.hasSavedSchoolCredentials)
            assertTrue(snapshot.signedOutExplicitly)
            assertNull(snapshot.deviceId)
            assertNotEquals("a new device id after sign-out", device, preferences.deviceId())
            assertEquals("the cache stays bound to its student", "fence-a", preferences.accountFence())
            preferences.resetAccountState()
            assertNull(preferences.accountFence())
            assertNull(preferences.current().lastLoginAt)
        } finally { file.delete() }
    }

    @Test fun sessionJournalSurvivesASignOutButNotAnAccountReset() = runTest(timeout = STORE_TIMEOUT) {
        val file = File.createTempFile("betasapiens-journal", ".preferences_pb").also { it.delete() }
        try {
            val (preferences, _) = newStore(file)
            assertTrue(preferences.current().sessionLog.isEmpty())
            preferences.recordSessionEvent(SessionEvent.SIGNED_IN, 10L)
            preferences.recordSessionEvent(SessionEvent.RENEWED, 20L)
            preferences.clearSignInState()
            preferences.recordSessionEvent(SessionEvent.SIGNED_OUT, 30L)
            assertEquals(
                listOf(SessionEvent.SIGNED_IN, SessionEvent.RENEWED, SessionEvent.SIGNED_OUT),
                preferences.current().sessionLog.map { it.event },
            )
            preferences.resetAccountState()
            assertTrue(preferences.current().sessionLog.isEmpty())
        } finally { file.delete() }
    }

    private companion object {
        /** These cases do real DataStore file I/O; one minute is not enough on a loaded machine. */
        val STORE_TIMEOUT = 5.minutes
    }
}
