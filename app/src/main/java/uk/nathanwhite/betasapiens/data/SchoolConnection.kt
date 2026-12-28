package uk.nathanwhite.betasapiens.data

import android.content.Context
import kotlinx.coroutines.sync.Mutex
import uk.nathanwhite.betasapiens.data.preferences.AppPreferencesStore
import uk.nathanwhite.betasapiens.data.remote.ApiTimeouts
import uk.nathanwhite.betasapiens.data.remote.DiagnosticEntry
import uk.nathanwhite.betasapiens.data.remote.DiagnosticJournal
import uk.nathanwhite.betasapiens.data.remote.DiagnosticStep
import uk.nathanwhite.betasapiens.data.remote.DiagnosticTransport
import uk.nathanwhite.betasapiens.data.remote.EcoleDirecteAuthenticator
import uk.nathanwhite.betasapiens.data.remote.EcoleDirecteSessionClient
import uk.nathanwhite.betasapiens.data.remote.HttpsEdTransport
import uk.nathanwhite.betasapiens.data.remote.SchoolAuthFlow
import uk.nathanwhite.betasapiens.data.remote.SessionJournal
import uk.nathanwhite.betasapiens.data.remote.note
import uk.nathanwhite.betasapiens.security.DataStoreSessionVault
import uk.nathanwhite.betasapiens.security.KeystoreCredentialVault
import uk.nathanwhite.betasapiens.security.PreferencesAccountState

/**
 * One instance per process. The UI and WorkManager both obtain it here, so every provider call
 * goes through the same session gate and every X-Token rotation is serialized.
 *
 * Lock order is always [accountGate], then the session gate inside [sessions].
 */
internal class SchoolConnection private constructor(context: Context) {
    /** Orders sign-in, reset and cache publication for UI and Worker in the same process. */
    val accountGate = Mutex()
    val preferences = AppPreferencesStore(context)
    val diagnostics = DiagnosticJournal.get(context)
    /** The short journal is always kept; the detailed one receives the same events when it is on. */
    val journal = SessionJournal { event, at ->
        diagnostics.note(DiagnosticEntry(at, DiagnosticStep.SESSION, event = event))
        preferences.recordSessionEvent(event, at)
    }
    private val transport = DiagnosticTransport(HttpsEdTransport(ApiTimeouts()), diagnostics)
    private val vault = DataStoreSessionVault(preferences)
    val sessions = EcoleDirecteSessionClient(transport, vault, journal = journal, diagnostics = diagnostics)
    val credentials = KeystoreCredentialVault(preferences)
    val auth = SchoolAuthFlow(
        EcoleDirecteAuthenticator(transport), vault, PreferencesAccountState(preferences), credentials,
        journal = journal, diagnostics = diagnostics,
    )

    companion object {
        @Volatile private var instance: SchoolConnection? = null

        fun get(context: Context): SchoolConnection = instance ?: synchronized(this) {
            instance ?: SchoolConnection(context.applicationContext).also { instance = it }
        }
    }
}
