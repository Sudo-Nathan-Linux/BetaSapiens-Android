package uk.nathanwhite.betasapiens.data.remote

import java.io.IOException
import java.security.SecureRandom
import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Direct, ordinary ÉcoleDirecte sign-in: GTK bootstrap, credentials, and — only when the provider
 * asks — its own question answered by the human user. Nothing here is ever retried: a lost reply
 * could already have consumed a verification upstream, so ambiguity ends the attempt instead.
 *
 * Pending challenges live only in memory (process death simply means starting again); the
 * password is held in a char buffer until the final login and wiped on every exit path.
 */
internal class EcoleDirecteAuthenticator(
    private val transport: EdTransport,
    private val timeouts: ApiTimeouts = ApiTimeouts(),
    private val clock: () -> Long = System::currentTimeMillis,
    private val newId: () -> String = ::randomChallengeId,
) {
    sealed interface Step {
        class Authenticated(val session: DirectSession, val secondFactor: Boolean, val deviceAccess: DeviceAccessFinding) : Step {
            override fun toString() = "Authenticated(secondFactor=$secondFactor, deviceAccess=$deviceAccess)"
        }
        data class Challenge(val challengeId: String, val question: String, val choices: List<String>) : Step
        data class Failure(val message: String, val kind: AuthFailureKind) : Step
    }

    private class Pending(
        val identifier: String,
        val password: CharArray,
        val deviceId: String?,
        val prefer: (Long) -> Boolean,
        val twoFaToken: String,
        val encodedChoices: List<String>,
        val jar: AttemptCookieJar,
        val expiresAt: Long,
    ) {
        var answered = false
        fun wipe() { password.fill('\u0000'); jar.clear() }
        override fun toString() = "Pending(***)"
    }

    private val pending = mutableMapOf<String, Pending>()

    val hasPending: Boolean get() = synchronized(pending) { pending.isNotEmpty() }

    /**
     * Starts one sign-in. [password] is wiped before returning. [deviceId] is sent only when the
     * user asked to stay signed in, so that ÉcoleDirecte may issue a remembered-device credential.
     */
    suspend fun start(
        identifier: String,
        password: CharArray,
        deviceId: String?,
        prefer: (Long) -> Boolean = { false },
    ): Step {
        prune()
        val trimmed = identifier.trim()
        if (trimmed.isEmpty() || password.isEmpty()) {
            password.fill('\u0000')
            return Step.Failure("Saisis ton identifiant et ton mot de passe ÉcoleDirecte.", AuthFailureKind.LOCAL)
        }
        val jar = AttemptCookieJar()
        try {
            val gtk = bootstrap(jar)
            val login = send(DiagnosticStep.LOGIN, EcoleDirecteProtocol.loginUrl(),EcoleDirecteProtocol.loginBody(trimmed, password, null, deviceId), loginHeaders(gtk, jar), jar, timeouts.authReadMs)
            httpFailure(login.status)?.let { return it }
            val payload = EcoleDirecteProtocol.parse(login) ?: return unreadable()
            return when (EcoleDirecteProtocol.code(payload)) {
                null -> unreadable()
                EcoleDirecteProtocol.CODE_OK -> authenticated(login, payload, trimmed, deviceId, prefer, secondFactor = false)
                EcoleDirecteProtocol.CODE_BAD_CREDENTIALS ->
                    Step.Failure("ÉcoleDirecte a refusé la connexion (505). Vérifie les mêmes identifiants sur le site officiel : ce code ne suffit pas à dire pourquoi la connexion a échoué.", AuthFailureKind.INVALID_CREDENTIALS)
                EcoleDirecteProtocol.CODE_SECOND_FACTOR -> {
                    if (payload.optJSONObject("data")?.optBoolean("totp") == true) return Step.Failure(
                        "ÉcoleDirecte demande un code d’application d’authentification : ce mode n’est pas pris en charge par BetaSapiens.",
                        AuthFailureKind.MFA_UNSUPPORTED,
                    )
                    val twoFa = login.header("2FA-Token") ?: return Step.Failure(
                        "ÉcoleDirecte a demandé une vérification sans la transmettre. Relance la connexion.",
                        AuthFailureKind.PROVIDER_UNAVAILABLE,
                    )
                    val question = send(DiagnosticStep.QUESTION, EcoleDirecteProtocol.doubleAuthUrl("get"),JSONObject(), mapOf("2FA-Token" to twoFa), null, timeouts.authReadMs)
                    httpFailure(question.status)?.let { return it }
                    val challenge = EcoleDirecteProtocol.parse(question)?.let(EcoleDirecteProtocol::decodeChallenge)
                        ?: return Step.Failure(
                            "La question de vérification ÉcoleDirecte est incomplète ou illisible. Relance la connexion.",
                            AuthFailureKind.PROVIDER_UNAVAILABLE,
                        )
                    val id = newId()
                    val held = Pending(
                        trimmed, password.copyOf(), deviceId, prefer, question.header("2FA-Token") ?: twoFa,
                        challenge.encodedChoices, jar, clock() + CHALLENGE_TTL_MS,
                    )
                    synchronized(pending) { pending[id] = held }
                    Step.Challenge(id, challenge.question, challenge.choices)
                }
                else -> Step.Failure(
                    EcoleDirecteProtocol.safeProviderMessage(payload, "ÉcoleDirecte a refusé la connexion."),
                    AuthFailureKind.PROVIDER_REFUSED,
                )
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: ApiException) {
            val kind = when {
                error.transport -> AuthFailureKind.NETWORK
                error.statusCode >= 500 -> AuthFailureKind.PROVIDER_UNAVAILABLE
                else -> AuthFailureKind.PROVIDER_REFUSED
            }
            return Step.Failure(error.message ?: "Connexion à ÉcoleDirecte impossible.", kind)
        } catch (error: Exception) {
            return Step.Failure(error.safeUserMessage("Connexion à ÉcoleDirecte impossible."), AuthFailureKind.NETWORK)
        } finally {
            password.fill('\u0000')
        }
    }

    /**
     * Sends exactly one answer for [challengeId]. Whatever happens next — refusal, transport
     * incident, unreadable reply — the challenge is consumed: the answer and the resulting factor
     * are never sent twice, and the factor is never stored.
     */
    suspend fun verify(challengeId: String, answerIndex: Int): Step {
        prune()
        val entry = synchronized(pending) {
            val found = pending[challengeId] ?: return Step.Failure("Vérification expirée : relance la connexion.", AuthFailureKind.MFA_EXPIRED)
            if (found.answered) return Step.Failure("Une réponse a déjà été envoyée : relance la connexion.", AuthFailureKind.MFA_EXPIRED)
            if (answerIndex !in found.encodedChoices.indices) return Step.Failure("Choisis une des réponses proposées.", AuthFailureKind.LOCAL)
            found.answered = true
            pending.remove(challengeId)
            found
        }
        try {
            val answer = send(
                DiagnosticStep.ANSWER, EcoleDirecteProtocol.doubleAuthUrl("post"),
                JSONObject().put("choix", entry.encodedChoices[answerIndex]),
                mapOf("2FA-Token" to entry.twoFaToken), null, timeouts.authReadMs,
            )
            httpFailure(answer.status)?.let { return it }
            val payload = EcoleDirecteProtocol.parse(answer) ?: return interrupted()
            val data = payload.optJSONObject("data")
            val cn = data?.opt("cn") as? String
            val cv = data?.opt("cv") as? String
            if (EcoleDirecteProtocol.code(payload) != EcoleDirecteProtocol.CODE_OK || cn.isNullOrEmpty() || cv.isNullOrEmpty()) {
                return Step.Failure(
                    EcoleDirecteProtocol.safeProviderMessage(payload, "Réponse de vérification refusée par ÉcoleDirecte."),
                    AuthFailureKind.MFA_REJECTED,
                )
            }
            val gtk = bootstrap(entry.jar)
            val headers = loginHeaders(gtk, entry.jar) + ("2FA-Token" to (answer.header("2FA-Token") ?: entry.twoFaToken))
            val final = send(
                DiagnosticStep.FINAL_LOGIN, EcoleDirecteProtocol.loginUrl(),
                EcoleDirecteProtocol.loginBody(entry.identifier, entry.password, cn to cv, entry.deviceId),
                headers, entry.jar, timeouts.authReadMs,
            )
            httpFailure(final.status)?.let { return it }
            val finalPayload = EcoleDirecteProtocol.parse(final) ?: return interrupted()
            return when (EcoleDirecteProtocol.code(finalPayload)) {
                EcoleDirecteProtocol.CODE_OK -> authenticated(final, finalPayload, entry.identifier, entry.deviceId, entry.prefer, secondFactor = true)
                null -> interrupted()
                else -> Step.Failure(
                    EcoleDirecteProtocol.safeProviderMessage(finalPayload, "Vérification non confirmée par ÉcoleDirecte."),
                    AuthFailureKind.MFA_REJECTED,
                )
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            return interrupted()
        } finally {
            entry.wipe()
        }
    }

    /** Abandons a pending verification and wipes what it held. */
    fun cancel(challengeId: String) {
        synchronized(pending) { pending.remove(challengeId) }?.wipe()
    }

    fun cancelAll() {
        val all = synchronized(pending) { pending.values.toList().also { pending.clear() } }
        all.forEach(Pending::wipe)
    }

    private fun prune() {
        val now = clock()
        val expired = synchronized(pending) {
            val gone = pending.filterValues { it.expiresAt <= now }
            gone.keys.forEach(pending::remove)
            gone.values.toList()
        }
        expired.forEach(Pending::wipe)
    }

    private fun authenticated(
        response: EdResponse,
        payload: JSONObject,
        identifier: String,
        deviceId: String?,
        prefer: (Long) -> Boolean,
        secondFactor: Boolean,
    ): Step {
        val token = EcoleDirecteProtocol.sessionToken(response, payload)
            ?: return Step.Failure("ÉcoleDirecte n’a pas fourni de session exploitable. Réessaie plus tard.", AuthFailureKind.PROVIDER_UNAVAILABLE)
        val identity = EcoleDirecteProtocol.selectStudent(payload, prefer)
            ?: return Step.Failure("Aucun profil élève n’a été trouvé pour ce compte ÉcoleDirecte.", AuthFailureKind.PROVIDER_REFUSED)
        // An access the user did not ask for is never kept, nor even looked at.
        val lookup = deviceId?.let { EcoleDirecteProtocol.deviceAccess(payload, identity.id) }
        val remembered = deviceId?.let { device ->
            lookup?.access?.let { RememberedDevice(identifier, device, it.token, it.accountType ?: RememberedDevice.STUDENT_ACCOUNT) }
        }
        return Step.Authenticated(
            DirectSession(identity.id, identity.displayName, token, response.header("2FA-Token").orEmpty(), remembered),
            secondFactor,
            lookup?.finding ?: DeviceAccessFinding.NOT_REQUESTED,
        )
    }

    private suspend fun bootstrap(jar: AttemptCookieJar): String {
        val url = EcoleDirecteProtocol.loginUrl(gtk = true)
        val reply = send(DiagnosticStep.BOOTSTRAP, url, null, emptyMap(), jar, timeouts.authReadMs, method = "GET")
        if (reply.status !in 200..299) throw ApiException(reply.status, "ÉcoleDirecte a refusé l’ouverture de la connexion (HTTP ${reply.status}).")
        return jar.value("GTK") ?: throw ApiException(502, "ÉcoleDirecte n’a pas ouvert de connexion.")
    }

    private fun loginHeaders(gtk: String, jar: AttemptCookieJar): Map<String, String> = buildMap {
        put("X-GTK", gtk)
        jar.header()?.let { put("Cookie", it) }
    }

    private suspend fun send(
        step: DiagnosticStep,
        url: String,
        body: JSONObject?,
        headers: Map<String, String>,
        jar: AttemptCookieJar?,
        readTimeoutMs: Int,
        method: String = "POST",
    ): EdResponse = withContext(Dispatchers.IO) {
        val request = EdRequest(url, method, headers, body?.let(EcoleDirecteProtocol::form), readTimeoutMs, step)
        val response = try { transport.execute(request) } catch (error: IOException) { throw NetworkFailure.toApiException(error) }
        if (response.status in 300..399) throw ApiException(502, "Redirection ÉcoleDirecte refusée.")
        jar?.absorb(url, response)
        response
    }

    private fun httpFailure(status: Int): Step.Failure? = when {
        status in 200..299 -> null
        status == 429 -> Step.Failure("Trop de tentatives auprès d’ÉcoleDirecte. Réessaie plus tard.", AuthFailureKind.PROVIDER_REFUSED)
        status == 401 || status == 403 -> Step.Failure(
            "ÉcoleDirecte a refusé l’accès depuis cette application (HTTP $status). Utilise le site officiel en attendant.",
            AuthFailureKind.PROVIDER_REFUSED,
        )
        status >= 500 -> Step.Failure("ÉcoleDirecte est momentanément indisponible (HTTP $status).", AuthFailureKind.PROVIDER_UNAVAILABLE)
        else -> Step.Failure("ÉcoleDirecte a refusé la demande (HTTP $status).", AuthFailureKind.PROVIDER_REFUSED)
    }

    private fun unreadable() = Step.Failure("Réponse d’ÉcoleDirecte illisible. Réessaie plus tard.", AuthFailureKind.PROVIDER_UNAVAILABLE)

    private fun interrupted() = Step.Failure(
        "Vérification interrompue. Relance la connexion : la réponse n’est jamais renvoyée automatiquement.",
        AuthFailureKind.MFA_EXPIRED,
    )

    companion object {
        const val CHALLENGE_TTL_MS = 10 * 60 * 1000L
    }
}

private fun randomChallengeId(): String {
    val bytes = ByteArray(24).also(SecureRandom()::nextBytes)
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
}
