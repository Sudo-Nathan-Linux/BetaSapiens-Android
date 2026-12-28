package uk.nathanwhite.betasapiens.data.remote

import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Identifies one stored session version: [epoch] changes on every login, [seq] on every rotation. */
internal data class SessionStamp(val epoch: String, val seq: Long) {
    fun next() = copy(seq = seq + 1)
}

/**
 * [doubtedAt] is set when a renewal was answered "session expired": the device access is kept until
 * a second, fresh renewal confirms it. Persisted, so closing the app does not reset the doubt.
 */
internal class StoredSession(
    val stamp: SessionStamp,
    val session: DirectSession,
    val renewedAt: Long?,
    val doubtedAt: Long? = null,
) {
    override fun toString() = "StoredSession(${stamp.seq})"
}

/** What the encrypted store can say about the session right now. */
internal sealed interface VaultState {
    /** False only when signing in again is really the only way forward. */
    val usable: Boolean

    /** No session: never signed in, signed out, or refused by the provider. */
    data object Empty : VaultState { override val usable = false }

    class Present(val stored: StoredSession) : VaultState { override val usable = true }

    /**
     * A session is on disk but Android could not decrypt it. Unless [permanent], this is a passing
     * Keystore failure: the session must be neither erased nor reported as expired.
     */
    class Unreadable(val stamp: SessionStamp, val permanent: Boolean) : VaultState { override val usable get() = !permanent }
}

/**
 * Durable, encrypted home of the provider session. [swapIf] must be atomic: it writes [next] (or
 * clears when null) only when the stored stamp still equals [expected]. That is what keeps a late
 * response from resurrecting a session after logout or overwriting a newer login.
 */
internal interface SessionVault {
    suspend fun read(): StoredSession?
    suspend fun swapIf(expected: SessionStamp, next: StoredSession?): Boolean
    suspend fun replace(next: StoredSession?)

    suspend fun inspect(): VaultState = read()?.let { VaultState.Present(it) } ?: VaultState.Empty

    /** Stamp of the stored record, known even when its content cannot be decrypted. */
    suspend fun stamp(): SessionStamp? = read()?.stamp
}

/** The session was replaced or closed while a call was in flight; its result must be dropped. */
internal class SessionChangedException : CancellationException("Session ÉcoleDirecte modifiée pendant l’appel")

/**
 * Reads the four school feeds directly from ÉcoleDirecte.
 *
 * Every provider call — from the UI or from WorkManager, which share this process-wide instance —
 * goes through one [gate], so each call sees the previous X-Token rotation. Rotations are persisted
 * through [SessionVault.swapIf] before the data is handed back.
 *
 * Renewal uses only the provider-issued remembered-device credential; the password is never stored
 * here and never sent. At most one renewal happens per rejection burst. Transport failures, HTTP
 * errors, unreadable replies and local storage failures never erase the session: only an explicit
 * provider refusal does.
 */
internal class EcoleDirecteSessionClient(
    private val transport: EdTransport,
    private val vault: SessionVault,
    private val timeouts: ApiTimeouts = ApiTimeouts(),
    private val clock: () -> Long = System::currentTimeMillis,
    private val journal: SessionJournal = SessionJournal.None,
    private val diagnostics: DiagnosticSink = DiagnosticSink.None,
) {
    /** A rotation the store refused to write: [base] is the stamp still on disk. Memory only. */
    private class Unsaved(val base: SessionStamp, val next: StoredSession)

    /** Internal signal: the renewal was answered "expired" for the first time. Never leaves this class. */
    private class RenewalDoubted : Exception()

    private val gate = Mutex()
    /** In memory only: after a transient renewal failure, no new renewal before this instant. */
    @Volatile private var renewBlockedUntil = 0L
    @Volatile private var unsaved: Unsaved? = null

    /** Local state only, for startup decisions: never contacts the provider. */
    suspend fun state(): VaultState {
        val pending = unsaved
        return if (pending != null && vault.stamp() == pending.base) VaultState.Present(pending.next) else vault.inspect()
    }

    /** Changes only with a sign-in or a sign-out, never with a rotation. Null when signed out. */
    suspend fun epoch(): String? = vault.stamp()?.epoch

    /** The current session, or the precise reason why there is none. Never contacts the provider. */
    suspend fun active(): StoredSession = gate.withLock { load() }

    /**
     * Runs a sign-in while no renewal is in flight. Otherwise both could be issued a device access
     * and the one stored last would not necessarily be the one the provider still accepts.
     */
    suspend fun <T> exclusive(block: suspend () -> T): T = gate.withLock { block() }

    suspend fun grades(): JSONObject =
        GradePeriodEnricher.enrich(read(DiagnosticStep.GRADES, EcoleDirecteProtocol::gradesPath, JSONObject().put("anneeScolaire", "")))

    suspend fun timetable(start: LocalDate, end: LocalDate): JSONObject = read(
        DiagnosticStep.TIMETABLE, EcoleDirecteProtocol::timetablePath,
        JSONObject().put("dateDebut", start.toString()).put("dateFin", end.toString()).put("avecTrous", false),
    )

    suspend fun schoolLife(): JSONObject {
        val payload = read(DiagnosticStep.SCHOOL_LIFE, EcoleDirecteProtocol::schoolLifePath, JSONObject(), acceptEmptySchoolLife = true)
        if (!EcoleDirecteProtocol.isEmptySchoolLife(payload)) return payload
        // Explicit "nothing to show": an empty but successful feed, never an error.
        val data = payload.optJSONObject("data")?.takeIf { it.length() > 0 }
            ?: JSONObject().put("absencesRetards", JSONArray()).put("sanctionsEncouragements", JSONArray())
        return JSONObject().put("code", 200).put("data", data)
    }

    /**
     * Homework summary plus the per-day details inside a bounded window: 7 days back, up to
     * [horizonDays] (1…90) ahead. Each detail is wrapped with its `forDate`. A refused day is
     * skipped; a revoked session or a session change aborts the whole feed.
     */
    suspend fun homework(today: LocalDate, horizonDays: Int = 21): JSONObject {
        val from = today.minusDays(PAST_DAYS)
        val to = today.plusDays(horizonDays.coerceIn(1, 90).toLong())
        val summary = read(DiagnosticStep.HOMEWORK, EcoleDirecteProtocol::homeworkPath, JSONObject())
        val dates = summary.optJSONObject("data")?.keys()?.asSequence().orEmpty()
            .filter { DAY.matches(it) }
            .filter { day -> runCatching { LocalDate.parse(day) }.getOrNull()?.let { !it.isBefore(from) && !it.isAfter(to) } == true }
            .sorted().take(MAX_DETAIL_DAYS).toList()
        val details = JSONArray()
        for (day in dates) {
            try {
                val detail = read(DiagnosticStep.HOMEWORK_DAY, { EcoleDirecteProtocol.homeworkDayPath(it, day) }, JSONObject())
                details.put(detail.put("forDate", day))
            } catch (error: ApiException) {
                if (!error.feedRefused) throw error
            }
        }
        return summary.put("details", details)
    }

    /** Local sign-out: unconditional and immediate, even while a call is in flight. */
    suspend fun logout() {
        renewBlockedUntil = 0L
        unsaved = null
        vault.replace(null)
    }

    private suspend fun read(
        step: DiagnosticStep,
        path: (Long) -> String,
        body: JSONObject,
        acceptEmptySchoolLife: Boolean = false,
    ): JSONObject = gate.withLock {
        var current = load()
        val url = EcoleDirecteProtocol.readUrl(path(current.session.studentId))
        var payload = readAndSaveRotation(step, url, body, current, acceptEmptySchoolLife)
        if (EcoleDirecteProtocol.code(payload) in EcoleDirecteProtocol.EXPIRED_CODES) {
            current = renewOrRevoke(current)
            payload = readAndSaveRotation(step, url, body, current, acceptEmptySchoolLife)
            if (EcoleDirecteProtocol.code(payload) in EcoleDirecteProtocol.EXPIRED_CODES) {
                if (!isCurrent(current)) throw SessionChangedException()
                // A failed read does not revoke the newly issued device credential.
                throw renewalUnavailable()
            }
        }
        payload
    }

    // --- Local store ----------------------------------------------------------------------------

    /** Newest session known to this process. First writes a rotation the store refused earlier. */
    private suspend fun load(): StoredSession {
        val pending = unsaved
        if (pending != null) {
            val written: Boolean? = try {
                vault.swapIf(pending.base, pending.next)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) { null }
            // Still failing: keep working from memory as long as the record below is the same one.
            if (written == true || (written == null && vault.stamp() == pending.base)) {
                if (written == true) unsaved = null
                return pending.next
            }
            unsaved = null // Signed out, or signed in again, in the meantime.
        }
        return when (val state = vault.inspect()) {
            is VaultState.Present -> state.stored
            VaultState.Empty -> throw reconnect(SessionNotice.EXPIRED)
            is VaultState.Unreadable -> if (state.permanent) {
                note(SessionEvent.KEY_LOST)
                throw reconnect(SessionNotice.KEY_LOST)
            } else {
                note(SessionEvent.STORE_BUSY)
                throw ApiException(503, SessionNotice.STORE_BUSY)
            }
        }
    }

    /** Stamp on disk under [current], which differs from its own while a rotation is unsaved. */
    private fun diskStamp(current: StoredSession): SessionStamp =
        unsaved?.takeIf { it.next.stamp == current.stamp }?.base ?: current.stamp

    private suspend fun isCurrent(current: StoredSession): Boolean = vault.stamp() == diskStamp(current)

    /**
     * Replaces [current] by [next]. When the store fails, the provider has already invalidated the
     * previous credential: [next] is kept in memory and written by the following read, instead of
     * being lost and costing a new sign-in at the next expiry.
     */
    private suspend fun commit(current: StoredSession, next: StoredSession) {
        val base = diskStamp(current)
        val written = try {
            vault.swapIf(base, next)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            unsaved = Unsaved(base, next)
            note(SessionEvent.SAVE_POSTPONED)
            return
        }
        unsaved = null
        if (!written) throw SessionChangedException()
    }

    /** Forgets [current] after an explicit provider refusal, unless it was replaced meanwhile. */
    private suspend fun discard(current: StoredSession) {
        val erased = vault.swapIf(diskStamp(current), null)
        unsaved = null
        if (!erased) throw SessionChangedException()
    }

    private suspend fun note(event: SessionEvent) {
        try {
            journal.record(event, clock())
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) { /* Diagnostic only: it never changes the outcome of a call. */ }
    }

    // --- Reads and rotation ---------------------------------------------------------------------

    /** A submitted, bounded read can rotate the session even if its owner cancels the sync. */
    private suspend fun readAndSaveRotation(
        step: DiagnosticStep, url: String, body: JSONObject, current: StoredSession, acceptEmptySchoolLife: Boolean,
    ): JSONObject {
        currentCoroutineContext().ensureActive()
        return withContext(NonCancellable) {
            val reply = call(step, url, body, current.session)
            val payload = readable(reply)
            val outcome = EcoleDirecteProtocol.code(payload) ?: throw ApiException(502, "Réponse d’ÉcoleDirecte incomplète.")
            if (outcome == EcoleDirecteProtocol.CODE_SESSION_REVOKED) refuse(current, SessionEvent.RENEWAL_REFUSED, SessionNotice.REVOKED)
            if (outcome in EcoleDirecteProtocol.EXPIRED_CODES) return@withContext payload
            val accepted = payload.opt("success") != false && (outcome == EcoleDirecteProtocol.CODE_OK ||
                (acceptEmptySchoolLife && EcoleDirecteProtocol.isEmptySchoolLife(payload)))
            // A readable refusal can carry a rotation in the header, never via the body fallback.
            persistRotation(current, reply, payload.takeIf { accepted })
            if (!accepted) throw ApiException(502, EcoleDirecteProtocol.safeProviderMessage(payload, "ÉcoleDirecte a refusé ces données pour le moment."), feedRefused = true)
            payload.apply { remove("token") }
        }.also { currentCoroutineContext().ensureActive() }
    }

    /** Persists a rotated X-Token/2FA-Token, or proves the session is still the same one. */
    private suspend fun persistRotation(current: StoredSession, reply: EdResponse, acceptedPayload: JSONObject?) {
        val xToken = EcoleDirecteProtocol.sessionToken(reply, acceptedPayload)
        val twoFa = reply.header("2FA-Token")
        val rotated = (xToken != null && xToken != current.session.xToken) || (twoFa != null && twoFa != current.session.twoFaToken)
        // A session the provider accepts again is no longer in doubt.
        val cleared = acceptedPayload != null && current.doubtedAt != null
        if (rotated || cleared) {
            commit(current, StoredSession(
                current.stamp.next(),
                current.session.rotated(xToken ?: current.session.xToken, twoFa ?: current.session.twoFaToken),
                current.renewedAt,
                current.doubtedAt.takeUnless { cleared },
            ))
        } else if (!isCurrent(current)) {
            throw SessionChangedException()
        }
    }

    // --- Renewal --------------------------------------------------------------------------------

    private suspend fun renewOrRevoke(current: StoredSession): StoredSession {
        val remembered = current.session.remembered
        val renewedRecently = current.renewedAt?.let { clock() - it in 0 until RENEW_BURST_MS } == true
        if (remembered == null) {
            // Explicit provider rejection with no remembered device to renew with.
            discard(current)
            note(SessionEvent.NO_DEVICE_ACCESS)
            throw reconnect(SessionNotice.EXPIRED)
        }
        // Persisted, unlike renewBlockedUntil: a new process must not confirm a doubt any sooner.
        val doubtedRecently = current.doubtedAt?.let { clock() - it in 0 until RENEW_RETRY_MS } == true
        if (renewedRecently || doubtedRecently || clock() < renewBlockedUntil) throw renewalUnavailable()
        return try {
            renew(current, remembered)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if (error is ApiException && error.sessionRejected) throw error
            renewBlockedUntil = clock() + RENEW_RETRY_MS
            note(if (error is RenewalDoubted) SessionEvent.RENEWAL_DOUBTED else SessionEvent.RENEWAL_POSTPONED)
            throw renewalUnavailable()
        }
    }

    /** Bootstrap is cancellable; one submitted renewal and its atomic commit form a single operation. */
    private suspend fun renew(current: StoredSession, remembered: RememberedDevice): StoredSession {
        val jar = AttemptCookieJar()
        try {
            val bootstrapUrl = EcoleDirecteProtocol.loginUrl(gtk = true)
            val bootstrap = send(EdRequest(bootstrapUrl, "GET", emptyMap(), null, timeouts.authReadMs, DiagnosticStep.RENEWAL_BOOTSTRAP))
            if (bootstrap.status !in 200..299) throw ApiException(bootstrap.status, "bootstrap")
            jar.absorb(bootstrapUrl, bootstrap)
            val gtk = jar.value("GTK") ?: throw ApiException(502, "bootstrap")
            val headers = buildMap {
                put("X-GTK", gtk)
                jar.header()?.let { put("Cookie", it) }
            }
            val url = EcoleDirecteProtocol.loginUrl()
            if (!isCurrent(current)) throw SessionChangedException()
            currentCoroutineContext().ensureActive()
            return withContext(NonCancellable) {
                val form = EcoleDirecteProtocol.form(EcoleDirecteProtocol.renewalBody(remembered))
                val reply = send(EdRequest(url, "POST", headers, form, timeouts.authReadMs, DiagnosticStep.RENEWAL))
                val payload = readable(reply)
                val code = EcoleDirecteProtocol.code(payload) ?: throw ApiException(502, "renewal")
                if (code == EcoleDirecteProtocol.CODE_SECOND_FACTOR) refuse(current, SessionEvent.SECOND_FACTOR_REQUIRED, SessionNotice.SECOND_FACTOR)
                if (code == EcoleDirecteProtocol.CODE_BAD_CREDENTIALS) refuse(current, SessionEvent.RENEWAL_REFUSED, RENEWAL_REFUSED)
                if (code == EcoleDirecteProtocol.CODE_SESSION_REVOKED) refuse(current, SessionEvent.RENEWAL_REFUSED, SessionNotice.REVOKED)
                if (code in EcoleDirecteProtocol.EXPIRED_CODES) doubtOrRefuse(current)
                if (code != EcoleDirecteProtocol.CODE_OK) throw ApiException(502, "renewal")
                val session = current.session
                val identity = EcoleDirecteProtocol.selectStudent(payload) { it == session.studentId }
                    ?: throw ApiException(502, "renewal")
                if (identity.id != session.studentId) refuse(current, SessionEvent.RENEWAL_REFUSED, RENEWAL_REFUSED)
                val token = EcoleDirecteProtocol.sessionToken(reply, payload) ?: throw ApiException(502, "renewal")
                // Keep the existing provider credential if no separate rotation was returned.
                val lookup = EcoleDirecteProtocol.deviceAccess(payload, session.studentId, remembered.accountType)
                val access = lookup.access?.let(remembered::withAccess) ?: remembered
                val renewed = session.rotated(token, reply.header("2FA-Token").orEmpty(), access)
                val next = StoredSession(current.stamp.next(), renewed, clock())
                commit(current, next)
                renewBlockedUntil = 0L
                note(SessionEvent.RENEWED)
                diagnostics.note(DiagnosticEntry(clock(), DiagnosticStep.ACCESS_RESULT, access = lookup.finding))
                next
            }.also { currentCoroutineContext().ensureActive() }
        } finally {
            jar.clear()
        }
    }

    /**
     * The sign-in page also answers "expired" about its own short-lived bootstrap, which says
     * nothing of the device access. The first such answer only marks the session; the next renewal,
     * with a fresh bootstrap and after the usual back-off, is final. The provider keeps the last word.
     */
    private suspend fun doubtOrRefuse(current: StoredSession): Nothing {
        if (current.doubtedAt != null) refuse(current, SessionEvent.RENEWAL_REFUSED, RENEWAL_REFUSED)
        commit(current, StoredSession(current.stamp.next(), current.session, current.renewedAt, doubtedAt = clock()))
        throw RenewalDoubted()
    }

    private suspend fun refuse(current: StoredSession, event: SessionEvent, message: String): Nothing {
        discard(current)
        note(event)
        throw reconnect(message)
    }

    // --- Transport ------------------------------------------------------------------------------

    private suspend fun call(step: DiagnosticStep, url: String, body: JSONObject, session: DirectSession): EdResponse {
        val headers = buildMap {
            put("X-Token", session.xToken)
            if (session.twoFaToken.isNotEmpty()) put("2FA-Token", session.twoFaToken)
        }
        return send(EdRequest(url, "POST", headers, EcoleDirecteProtocol.form(body), timeouts.readMs, step))
    }

    private suspend fun send(request: EdRequest): EdResponse = withContext(Dispatchers.IO) {
        val response = try {
            transport.execute(request)
        } catch (error: CancellationException) {
            throw error
        } catch (error: IOException) {
            throw NetworkFailure.toApiException(error)
        } catch (error: RuntimeException) {
            throw NetworkFailure.toApiException(error)
        }
        if (response.status in 300..399) throw ApiException(502, "Redirection ÉcoleDirecte refusée.")
        response
    }

    /**
     * HTTP status alone is never an expiry nor a revocation, even when its number is also a provider
     * code (520…526): only X-Code or the JSON code is. Either can arrive on 401, 403 or 52x.
     */
    private fun readable(reply: EdResponse): JSONObject {
        if (reply.status in 200..299 || reply.status == 401 || reply.status == 403 ||
            reply.status in EcoleDirecteProtocol.EXPIRED_CODES) {
            val payload = EcoleDirecteProtocol.parse(reply)
            val code = reply.header("X-Code")?.toIntOrNull()?.takeIf { it in 100..999 }
                ?: payload?.let(EcoleDirecteProtocol::code)
            if (code in EcoleDirecteProtocol.EXPIRED_CODES) return JSONObject().put("code", code)
            if (reply.status in 200..299 && payload != null) return payload
        }
        when {
            reply.status == 429 -> throw ApiException(429, "ÉcoleDirecte limite les requêtes. Réessaie plus tard ; tes données restent disponibles.")
            reply.status == 401 || reply.status == 403 -> throw ApiException(
                reply.status, "ÉcoleDirecte a refusé l’accès (HTTP ${reply.status}). Tes données en cache restent disponibles.",
            )
            reply.status !in 200..299 -> throw ApiException(
                if (reply.status >= 500) reply.status else 502,
                "ÉcoleDirecte est momentanément indisponible (HTTP ${reply.status}).",
            )
        }
        throw ApiException(502, "Réponse d’ÉcoleDirecte illisible. Réessaie plus tard.")
    }

    private fun reconnect(message: String) = ApiException(401, message, sessionRejected = true)

    private fun renewalUnavailable() = ApiException(
        503, "Renouvellement de la session ÉcoleDirecte momentanément impossible. Tes données en cache restent disponibles.",
    )

    companion object {
        const val RENEW_RETRY_MS = 60_000L
        /** A token issued by a renewal this recently and already rejected is not renewed again. */
        const val RENEW_BURST_MS = 60_000L
        const val PAST_DAYS = 7L
        const val MAX_DETAIL_DAYS = 100
        const val RENEWAL_REFUSED = "ÉcoleDirecte a refusé le renouvellement automatique. Reconnecte-toi (vérification comprise) ; tes données restent sur l’appareil."
        private val DAY = Regex("\\d{4}-\\d{2}-\\d{2}")
    }
}
