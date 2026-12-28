package uk.nathanwhite.betasapiens.data.remote

import java.net.UnknownHostException
import org.json.JSONArray
import org.json.JSONObject

internal const val HOUR_MS = 3_600_000L

/** Tells the final login from the first one, whatever the form of the proof. */
internal fun JSONObject.hasProof() = has("cn") || has("cv") || (optJSONArray("fa")?.length() ?: 0) > 0

/**
 * Provider with expiry rules, driven by a simulated clock: no socket, no account, no waiting.
 *
 * It deliberately applies the strictest plausible contract, so the client cannot pass by luck:
 * the session token dies after one hour, the device access is replaced at every renewal and the
 * previous one is refused from then on, and a renewal carrying a verification answer or a
 * password is refused.
 */
internal class SimulatedEcoleDirecte(
    private val clock: () -> Long,
    private val password: String = "s3cret-pass",
    private val secondFactorAtSignIn: Boolean = false,
    private val rotateOnRead: Boolean = false,
    private val family: Boolean = false,
    private val issuesDeviceAccess: Boolean = true,
) : EdTransport {
    enum class RenewalVerdict { ACCEPT, BAD_CREDENTIAL, SECOND_FACTOR, EXPIRED, OUTAGE }

    /** The phone has no network at all. */
    @Volatile var offline = false

    /** Feeds still answer, but the sign-in page does not: the network drops between the two. */
    @Volatile var signInUnreachable = false
    @Volatile var renewalVerdict = RenewalVerdict.ACCEPT

    /** Runs once the provider has already replaced the device access, before its reply arrives. */
    @Volatile var beforeRenewalReply: () -> Unit = {}

    private val requests = mutableListOf<EdRequest>()
    private val openBootstraps = mutableSetOf<String>()
    private var serial = 0
    private var xToken = ""
    private var xTokenExpiresAt = 0L
    private var access = ""

    /** The only device access the provider still accepts. */
    val deviceAccess: String get() = synchronized(this) { access }
    val seen: List<EdRequest> get() = synchronized(this) { requests.toList() }

    fun renewals() = seen.filter { it.isRenewal() }
    fun passwordSignIns() = seen.filter { it.isLogin() && !it.isRenewal() }
    fun verificationCalls() = seen.filter { it.path().endsWith("doubleauth.awp") }
    fun answers() = verificationCalls().count { it.query().contains("verbe=post") }

    override fun execute(request: EdRequest): EdResponse {
        val renewal = request.isRenewal()
        val answer = synchronized(this) {
            if (offline) throw UnknownHostException("simulated offline")
            if (signInUnreachable && request.path() == "/v3/login.awp") throw UnknownHostException("simulated cut")
            requests += request
            when {
                request.isBootstrap() -> gtkBootstrap(next("gtk").also { openBootstraps += it })
                request.isLogin() && !openBootstraps.remove(request.headers["X-GTK"].orEmpty()) -> reply(code(505))
                renewal -> renew(request.json())
                request.isLogin() -> signIn(request.json())
                request.path().endsWith("doubleauth.awp") -> verification(request)
                else -> read(request)
            }
        }
        if (renewal) beforeRenewalReply()
        return answer
    }

    private fun signIn(body: JSONObject): EdResponse {
        if (body.getString("motdepasse") != password) return reply(code(505))
        if (secondFactorAtSignIn && !body.hasProof()) return reply(code(250), "2FA-Token" to "2fa-start")
        return openSession(remember = body.optBoolean("sesouvenirdemoi") && issuesDeviceAccess)
    }

    private fun renew(body: JSONObject): EdResponse = when (renewalVerdict) {
        RenewalVerdict.OUTAGE -> reply(null, status = 503)
        RenewalVerdict.BAD_CREDENTIAL -> reply(code(505, "Identifiant et/ou mot de passe invalide !"))
        RenewalVerdict.SECOND_FACTOR -> reply(code(250), "2FA-Token" to "2fa-renewal")
        RenewalVerdict.EXPIRED -> reply(code(525, "Session expirée"))
        RenewalVerdict.ACCEPT -> {
            val genuine = !body.has("fa") && body.getString("motdepasse") == "???" &&
                body.getString("accesstoken") == access && body.getString("uuid") == "device-1" &&
                body.getString("typeCompte") == (if (family) "1" else "E")
            if (genuine) openSession(remember = true) else reply(code(505))
        }
    }

    private fun verification(request: EdRequest): EdResponse =
        if (request.query().contains("verbe=get")) {
            reply(JSONObject().put("code", 200).put("data", JSONObject()
                .put("question", b64("Quelle est ta ville de naissance ?"))
                .put("propositions", JSONArray(listOf(b64("Lyon"), b64("Lille"))))))
        } else {
            reply(JSONObject().put("code", 200).put("data", JSONObject().put("cn", "cn-value").put("cv", "cv-value")))
        }

    private fun read(request: EdRequest): EdResponse {
        if (request.headers["X-Token"] != xToken || clock() >= xTokenExpiresAt) return reply(code(525, "Session expirée"))
        val body = JSONObject().put("code", 200).put("data", JSONObject())
        if (!rotateOnRead) return reply(body)
        xToken = next("session")
        return reply(body, "X-Token" to xToken)
    }

    private fun openSession(remember: Boolean): EdResponse {
        xToken = next("session")
        xTokenExpiresAt = clock() + HOUR_MS
        if (remember) access = next("access")
        return reply(account(access.takeIf { remember }), "X-Token" to xToken)
    }

    private fun account(issued: String?): JSONObject {
        if (!family) return studentAccount(STUDENT, issued)
        val child = JSONObject().put("id", STUDENT).put("prenom", "Camille").put("nom", "Essai")
        val parent = JSONObject().put("id", 900).put("typeCompte", "1").put("prenom", "Parent").put("nom", "Essai")
            .put("profile", JSONObject().put("eleves", JSONArray().put(child)))
        issued?.let { parent.put("accessToken", it) }
        return JSONObject().put("code", 200).put("token", "").put("message", "")
            .put("data", JSONObject().put("accounts", JSONArray().put(parent)))
    }

    private fun next(kind: String): String {
        serial += 1
        return "$kind-%05d".format(serial)
    }

    private fun EdRequest.isRenewal() = isLogin() && json().optBoolean("isReLogin")

    companion object { const val STUDENT = 4242L }
}
