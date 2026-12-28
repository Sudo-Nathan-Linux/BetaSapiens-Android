package uk.nathanwhite.betasapiens.data.remote

import java.security.SecureRandom
import java.util.Base64
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

/** Identifiers the user explicitly asked to keep. `toString` never reveals them. */
class SavedCredentials(val identifier: String, val password: CharArray) {
    fun wipe() = password.fill('\u0000')
    override fun toString() = "SavedCredentials(***)"
}

/** Encrypted on-device store of opt-in identifiers. Never backed up, exported or logged. */
internal interface CredentialVault {
    suspend fun save(identifier: String, password: CharArray)
    suspend fun load(): SavedCredentials?
    suspend fun forget()
}

/** Local account state the sign-in flow needs: binding, device id and the login record. */
internal interface AccountState {
    suspend fun fence(): String?
    suspend fun deviceId(): String
    suspend fun completeLogin(at: Long, secondFactor: Boolean, fence: String)
}

/** JSON form of a [StoredSession] before encryption. Stamp fields are stored separately in clear. */
internal object SessionCodec {
    fun encode(stored: StoredSession): String = JSONObject()
        .put("v", 1)
        .put("studentId", stored.session.studentId)
        .put("displayName", stored.session.displayName)
        .put("xToken", stored.session.xToken)
        .put("twoFaToken", stored.session.twoFaToken)
        .apply { stored.renewedAt?.let { put("renewedAt", it) } }
        // Optional additions to version 1: absent from older records, ignored by older versions.
        .apply { stored.doubtedAt?.let { put("doubtedAt", it) } }
        .apply {
            stored.session.remembered?.let {
                put("remembered", JSONObject().put("identifier", it.identifier).put("deviceId", it.deviceId)
                    .put("accessToken", it.accessToken).put("accountType", it.accountType))
            }
        }
        .toString()

    fun decode(json: String, stamp: SessionStamp): StoredSession? = try {
        val root = JSONObject(json)
        if (root.optInt("v") != 1) null else {
            val studentId = root.getLong("studentId")
            val token = root.getString("xToken")
            val remembered = root.optJSONObject("remembered")?.let {
                RememberedDevice(
                    it.getString("identifier"), it.getString("deviceId"), it.getString("accessToken"),
                    it.optString("accountType").ifBlank { RememberedDevice.STUDENT_ACCOUNT },
                )
            }
            if (studentId <= 0 || token.isBlank()) null
            else StoredSession(
                stamp,
                DirectSession(studentId, root.optString("displayName"), token, root.optString("twoFaToken"), remembered),
                if (root.has("renewedAt")) root.getLong("renewedAt") else null,
                if (root.has("doubtedAt")) root.getLong("doubtedAt") else null,
            )
        }
    } catch (_: Exception) { null }
}

/**
 * Orchestrates one sign-in: authenticate directly, enforce the student binding, persist the new
 * session under a fresh epoch, and — only after success and only on explicit opt-in — keep the
 * identifiers. A failed or abandoned attempt never touches previously saved identifiers.
 */
internal class SchoolAuthFlow(
    private val authenticator: EcoleDirecteAuthenticator,
    private val vault: SessionVault,
    private val account: AccountState,
    private val credentials: CredentialVault,
    private val clock: () -> Long = System::currentTimeMillis,
    private val newEpoch: () -> String = ::randomEpoch,
    private val journal: SessionJournal = SessionJournal.None,
    private val diagnostics: DiagnosticSink = DiagnosticSink.None,
) {
    private class PendingSave(val identifier: String, val password: CharArray?)
    private val pendingSaves = mutableMapOf<String, PendingSave>()

    suspend fun login(identifier: String, password: CharArray, rememberDevice: Boolean, saveCredentials: Boolean): AuthResult {
        val save = PendingSave(identifier.trim(), if (saveCredentials) password.copyOf() else null)
        return try {
            val fence = account.fence()
            val deviceId = if (rememberDevice) account.deviceId() else null
            diagnostics.note(DiagnosticEntry(clock(), DiagnosticStep.REMEMBER_CHOICE, flag = deviceId != null))
            val step = authenticator.start(identifier, password, deviceId) { fence != null && AccountFence.fingerprint(it) == fence }
            if (step is EcoleDirecteAuthenticator.Step.Challenge) {
                synchronized(pendingSaves) { pendingSaves.put(step.challengeId, save) }?.password?.fill('\u0000')
                AuthResult.Challenge(step.challengeId, step.question, step.choices)
            } else finish(step, fence, save)
        } catch (error: Throwable) {
            save.password?.fill('\u0000')
            throw error
        } finally {
            password.fill('\u0000')
        }
    }

    suspend fun verify(challengeId: String, answerIndex: Int): AuthResult {
        val step = try { authenticator.verify(challengeId, answerIndex) } catch (error: Throwable) {
            cancel(challengeId)
            throw error
        }
        // A local input problem keeps the challenge open; every other outcome consumes it.
        if (step is EcoleDirecteAuthenticator.Step.Failure && step.kind == AuthFailureKind.LOCAL) return AuthResult.Failure(step.message, step.kind)
        val save = synchronized(pendingSaves) { pendingSaves.remove(challengeId) } ?: PendingSave("", null)
        return try { finish(step, account.fence(), save) } catch (error: Throwable) { save.password?.fill('\u0000'); throw error }
    }

    fun cancel(challengeId: String) {
        authenticator.cancel(challengeId)
        synchronized(pendingSaves) { pendingSaves.remove(challengeId) }?.password?.fill('\u0000')
    }

    fun cancelAll() {
        authenticator.cancelAll()
        synchronized(pendingSaves) {
            pendingSaves.values.forEach { it.password?.fill('\u0000') }
            pendingSaves.clear()
        }
    }

    private suspend fun finish(step: EcoleDirecteAuthenticator.Step, fence: String?, save: PendingSave): AuthResult {
        try {
            return when (step) {
                is EcoleDirecteAuthenticator.Step.Failure -> AuthResult.Failure(step.message, step.kind)
                is EcoleDirecteAuthenticator.Step.Challenge -> AuthResult.Challenge(step.challengeId, step.question, step.choices)
                is EcoleDirecteAuthenticator.Step.Authenticated -> {
                    val session = step.session
                    diagnostics.note(DiagnosticEntry(clock(), DiagnosticStep.ACCESS_RESULT, access = step.deviceAccess))
                    if (AccountFence.decide(fence, session.studentId) == AccountFence.Decision.MISMATCH) {
                        return AuthResult.Failure(AccountFence.MISMATCH_MESSAGE, AuthFailureKind.ACCOUNT_MISMATCH)
                    }
                    vault.replace(StoredSession(SessionStamp(newEpoch(), 0L), session, renewedAt = null))
                    account.completeLogin(clock(), step.secondFactor, AccountFence.fingerprint(session.studentId))
                    try {
                        journal.record(SessionEvent.signedIn(step.deviceAccess), clock())
                        if (session.remembered != null && diagnostics.enabled) {
                            val kept = vault.read()?.session?.remembered != null
                            diagnostics.note(DiagnosticEntry(clock(), DiagnosticStep.ACCESS_SAVED, flag = kept))
                        }
                    } catch (error: CancellationException) { throw error }
                    catch (_: Exception) { /* Diagnostic only: it never decides the outcome of a sign-in. */ }
                    // A successful sign-in with the box unticked revokes prior opt-in as well.
                    credentials.forget()
                    save.password?.let { password ->
                        try { credentials.save(save.identifier, password) }
                        catch (error: CancellationException) { throw error }
                        catch (_: Exception) { /* Signing in still succeeded; old credentials were erased. */ }
                    }
                    AuthResult.Authenticated(session.displayName, session.remembered != null, step.secondFactor, step.deviceAccess)
                }
            }
        } finally {
            save.password?.fill('\u0000')
        }
    }
}

private fun randomEpoch(): String {
    val bytes = ByteArray(16).also(SecureRandom()::nextBytes)
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
}
