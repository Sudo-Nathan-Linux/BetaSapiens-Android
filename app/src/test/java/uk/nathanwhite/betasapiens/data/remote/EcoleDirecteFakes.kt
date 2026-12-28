package uk.nathanwhite.betasapiens.data.remote

import java.net.URI
import java.net.URLDecoder
import java.util.Collections
import org.json.JSONArray
import org.json.JSONObject

/**
 * In-memory stand-ins for the provider and the Android stores. Nothing here opens a socket: every
 * "request" is a plain object handed to [FakeEcoleDirecte.handler].
 */
internal class FakeEcoleDirecte : EdTransport {
    val seen: MutableList<EdRequest> = Collections.synchronizedList(mutableListOf())
    @Volatile var handler: (EdRequest) -> EdResponse = { error("Requête inattendue : $it") }

    override fun execute(request: EdRequest): EdResponse {
        seen += request
        return handler(request)
    }

    fun posts(pathSuffix: String) = seen.filter { it.method == "POST" && it.path().endsWith(pathSuffix) }
    fun renewals() = posts("/v3/login.awp").filter { it.json().optBoolean("isReLogin") }
}

internal fun EdRequest.path(): String = URI(url).path
internal fun EdRequest.query(): String = URI(url).query.orEmpty()
internal fun EdRequest.json(): JSONObject = JSONObject(URLDecoder.decode(form!!.removePrefix("data="), "UTF-8"))
internal fun EdRequest.isBootstrap() = method == "GET" && path() == "/v3/login.awp" && query().contains("gtk=1")
internal fun EdRequest.isLogin() = method == "POST" && path() == "/v3/login.awp"

internal fun reply(body: JSONObject?, vararg headers: Pair<String, String>, status: Int = 200) =
    EdResponse(status, headers.groupBy({ it.first }, { it.second }), body?.toString().orEmpty())

internal fun gtkBootstrap(value: String = "gtk-cookie-1") = EdResponse(
    200, mapOf("Set-Cookie" to listOf("GTK=$value; Path=/; Domain=.ecoledirecte.com; Secure; HttpOnly")), "",
)

internal fun studentAccount(studentId: Long = 4242, access: String? = "access-1"): JSONObject = JSONObject()
    .put("code", 200).put("token", "").put("message", "")
    .put("data", JSONObject().put("accounts", JSONArray().put(
        JSONObject().put("id", studentId).put("typeCompte", "E").put("prenom", "Camille").put("nom", "Essai")
            .apply { access?.let { put("accessToken", it) } }
            .put("profile", JSONObject()),
    )))

internal fun code(value: Int, message: String = "") = JSONObject().put("code", value).put("message", message).put("data", JSONObject())

internal fun b64(text: String): String = java.util.Base64.getEncoder().encodeToString(text.toByteArray(Charsets.UTF_8))

/** Stores the session through [SessionCodec] exactly like the encrypted DataStore vault does. */
internal class InMemoryVault : SessionVault {
    private var record: Pair<SessionStamp, String>? = null

    override suspend fun read(): StoredSession? = synchronized(this) { record?.let { SessionCodec.decode(it.second, it.first) } }

    override suspend fun swapIf(expected: SessionStamp, next: StoredSession?): Boolean = synchronized(this) {
        if (record?.first != expected) return@synchronized false
        record = next?.let { it.stamp to SessionCodec.encode(it) }
        true
    }

    override suspend fun replace(next: StoredSession?) = synchronized(this) { record = next?.let { it.stamp to SessionCodec.encode(it) } }
}

internal class FakeAccount(var fence: String? = null, private val device: String = "device-1") : AccountState {
    var logins = 0
    override suspend fun fence(): String? = fence
    override suspend fun deviceId(): String = device
    override suspend fun completeLogin(at: Long, secondFactor: Boolean, fence: String) {
        logins += 1
        if (this.fence == null) this.fence = fence
    }
}

internal class FakeCredentials(initial: Pair<String, String>? = null) : CredentialVault {
    var stored: Pair<String, String>? = initial
    var saves = 0
    override suspend fun save(identifier: String, password: CharArray) { saves += 1; stored = identifier to String(password) }
    override suspend fun load(): SavedCredentials? = stored?.let { SavedCredentials(it.first, it.second.toCharArray()) }
    override suspend fun forget() { stored = null }
}
