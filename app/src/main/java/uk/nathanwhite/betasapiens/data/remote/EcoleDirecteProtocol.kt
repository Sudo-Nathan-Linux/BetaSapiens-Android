package uk.nathanwhite.betasapiens.data.remote

import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.util.Base64
import org.json.JSONArray
import org.json.JSONObject

/** Provider-issued remembered-device access, used only to renew a session without the password. */
internal class RememberedDevice(
    val identifier: String,
    val deviceId: String,
    val accessToken: String,
    /** Type of the account the access was issued to, as published by the provider. */
    val accountType: String = STUDENT_ACCOUNT,
) {
    /** The access and the type of the account that holds it always change together. */
    fun withAccess(access: DeviceAccess) = RememberedDevice(identifier, deviceId, access.token, access.accountType ?: accountType)
    override fun toString(): String = "RememberedDevice(***)"

    companion object { const val STUDENT_ACCOUNT = "E" }
}

/** Device access found in a reply, with the type of the account that holds it when it was published. */
internal class DeviceAccess(val token: String, val accountType: String?) {
    override fun toString(): String = "DeviceAccess(***)"
}

/** [access] is set exactly when [finding] is [DeviceAccessFinding.ISSUED]. */
internal class DeviceAccessLookup(val access: DeviceAccess?, val finding: DeviceAccessFinding) {
    override fun toString(): String = "DeviceAccessLookup($finding)"
}

/** Short opaque provider state for one authenticated student. Never logged; stored encrypted. */
internal class DirectSession(
    val studentId: Long,
    val displayName: String,
    val xToken: String,
    val twoFaToken: String,
    val remembered: RememberedDevice?,
) {
    fun rotated(xToken: String, twoFaToken: String, remembered: RememberedDevice? = this.remembered) =
        DirectSession(studentId, displayName, xToken, twoFaToken, remembered)

    override fun toString(): String = "DirectSession(student=***, remembered=${remembered != null})"
}

internal data class StudentIdentity(val id: Long, val displayName: String)

/** A decoded ÉcoleDirecte question; [encodedChoices] are kept index-aligned for the answer. */
internal class DecodedChallenge(val question: String, val choices: List<String>, val encodedChoices: List<String>)

/**
 * Pure description of the ordinary provider protocol, mirroring the accepted contract the old
 * gateway used (`reference/ecoledirecte-browser.ts`). No I/O happens here.
 */
internal object EcoleDirecteProtocol {
    const val CODE_OK = 200
    const val CODE_SECOND_FACTOR = 250
    const val CODE_BAD_CREDENTIALS = 505
    const val CODE_SESSION_REVOKED = 526
    val EXPIRED_CODES = setOf(401, 520, 521, 525, CODE_SESSION_REVOKED)

    private val version get() = URLEncoder.encode(EcoleDirecteOrigin.API_VERSION, "UTF-8")

    fun loginUrl(gtk: Boolean = false) = EcoleDirecteOrigin.url("/v3/login.awp?${if (gtk) "gtk=1&" else ""}v=$version")
    fun doubleAuthUrl(verb: String): String {
        require(verb == "get" || verb == "post")
        return EcoleDirecteOrigin.url("/v3/connexion/doubleauth.awp?verbe=$verb&v=$version")
    }
    fun readUrl(path: String): String {
        require(READ_PATH.matches(path)) { "Flux ÉcoleDirecte non autorisé" }
        return EcoleDirecteOrigin.url("/v3/$path?verbe=get&v=$version")
    }

    fun gradesPath(studentId: Long) = "eleves/$studentId/notes.awp"
    fun homeworkPath(studentId: Long) = "Eleves/$studentId/cahierdetexte.awp"
    fun homeworkDayPath(studentId: Long, day: String) = "Eleves/$studentId/cahierdetexte/$day.awp"
    fun timetablePath(studentId: Long) = "E/$studentId/emploidutemps.awp"
    fun schoolLifePath(studentId: Long) = "eleves/$studentId/viescolaire.awp"

    private val READ_PATH = Regex("(eleves|Eleves|E)/\\d{1,12}/(notes|cahierdetexte|emploidutemps|viescolaire|cahierdetexte/\\d{4}-\\d{2}-\\d{2})\\.awp")

    /** The official `data=<json>` envelope escapes form delimiters inside JSON strings once. */
    fun form(body: JSONObject): String = "data=" + formValue(body)

    private fun formValue(value: Any?): Any? = when (value) {
        is String -> value.replace("%", "%25").replace("&", "%26").replace("+", "%2B")
        is JSONObject -> JSONObject().also { out -> value.keys().forEach { key -> out.put(key, formValue(value.get(key))) } }
        is JSONArray -> JSONArray().also { out -> repeat(value.length()) { index -> out.put(formValue(value.get(index))) } }
        else -> value
    }

    /**
     * [factor] is the proof issued after the human answer. It travels in `fa`, except when the user also
     * asked to stay signed in ([deviceId] set): `cn` and `cv` then replace `fa` at the top level. That
     * second form is an interoperability hypothesis, not a known provider rule; the two are never mixed.
     */
    fun loginBody(identifier: String, password: CharArray, factor: Pair<String, String>?, deviceId: String?): JSONObject {
        val body = JSONObject()
            .put("identifiant", identifier.trim())
            .put("motdepasse", String(password))
            .put("isReLogin", false)
            .put("uuid", deviceId ?: "")
        if (factor != null && deviceId != null) {
            body.put("cn", factor.first).put("cv", factor.second)
        } else {
            val fa = JSONArray()
            if (factor != null) fa.put(JSONObject().put("cn", factor.first).put("cv", factor.second).put("uniq", false))
            body.put("fa", fa)
        }
        if (deviceId != null) body.put("sesouvenirdemoi", true)
        return body
    }

    /**
     * Remembered-device renewal: only the provider-issued access credential and device id travel.
     * The `motdepasse` field carries the provider's fixed placeholder, never the password.
     */
    fun renewalBody(remembered: RememberedDevice): JSONObject = JSONObject()
        .put("identifiant", remembered.identifier)
        .put("uuid", remembered.deviceId)
        .put("isReLogin", true)
        .put("motdepasse", "???")
        .put("typeCompte", remembered.accountType)
        .put("accesstoken", remembered.accessToken)

    /** The JSON object in [body], or null when the provider answered something unreadable. */
    fun parse(body: String): JSONObject? = try {
        if (body.isBlank()) null else JSONObject(body)
    } catch (_: Exception) { null }

    /** The official web client reads the upstream outcome from X-Code. Preserve JSON fallback. */
    fun parse(reply: EdResponse): JSONObject? = parse(reply.body)?.apply {
        reply.header("X-Code")?.toIntOrNull()?.takeIf { it in 100..999 }?.let { put("code", it) }
    }

    fun code(payload: JSONObject): Int? = when (val raw = payload.opt("code")) {
        is Number -> raw.toInt()
        is String -> raw.trim().toIntOrNull()
        else -> null
    }

    fun sessionToken(response: EdResponse, payload: JSONObject?): String? =
        response.header("X-Token")?.takeIf(::plausibleToken)
            ?: (payload?.opt("token") as? String)?.trim()?.takeIf(::plausibleToken)

    private fun plausibleToken(value: String) = value.length in 8..8_192 && value.none { it.isWhitespace() || it.isISOControl() }

    private fun isStudentType(account: JSONObject): Boolean {
        val type = (account.opt("typeCompte") ?: account.opt("type"))?.toString().orEmpty().uppercase()
        return type == "E" || type == "1" || type == "STUDENT"
    }

    private fun name(item: JSONObject) = listOf("prenom", "nom").mapNotNull { key ->
        (item.opt(key) as? String)?.trim()?.takeIf(String::isNotEmpty)
    }.joinToString(" ")

    private fun numericId(value: Any?): Long? = (value as? Number)?.toLong()?.takeIf { it > 0 }

    /**
     * Student profiles offered by the authenticated account, in provider order. When several are
     * offered (parent account), [prefer] selects the one already bound to the local cache.
     */
    fun selectStudent(payload: JSONObject, prefer: (Long) -> Boolean = { false }): StudentIdentity? {
        val accounts = payload.optJSONObject("data")?.optJSONArray("accounts") ?: return null
        val candidates = mutableListOf<StudentIdentity>()
        for (index in 0 until accounts.length()) {
            val students = accounts.optJSONObject(index)?.optJSONObject("profile")?.optJSONArray("eleves") ?: continue
            for (s in 0 until students.length()) {
                val student = students.optJSONObject(s) ?: continue
                numericId(student.opt("id"))?.let { candidates += StudentIdentity(it, name(student)) }
            }
        }
        for (index in 0 until accounts.length()) {
            val account = accounts.optJSONObject(index) ?: continue
            if (!isStudentType(account)) continue
            numericId(account.opt("id"))?.let { candidates += StudentIdentity(it, name(account)) }
        }
        return candidates.firstOrNull { prefer(it.id) } ?: candidates.firstOrNull()
    }

    /**
     * The remembered-device access that covers [studentId], if the provider issued one: on the
     * student's own account first, else on a family account that lists this student. An account
     * without a usable access does not hide the next one that covers the same student; an account
     * that does not cover them is never used. A renewal passes [renewedType], the type of the account
     * its access came from, so that this access is replaced by its own successor.
     */
    fun deviceAccess(payload: JSONObject, studentId: Long, renewedType: String? = null): DeviceAccessLookup {
        val list = payload.optJSONObject("data")?.optJSONArray("accounts")
            ?: return DeviceAccessLookup(null, DeviceAccessFinding.ABSENT)
        val accounts = (0 until list.length()).mapNotNull { list.optJSONObject(it) }
        val (own, others) = accounts.partition { numericId(it.opt("id")) == studentId && isStudentType(it) }
        val (family, unrelated) = others.partition { listsStudent(it, studentId) }
        val covering = own + family
        val usable = covering.filter { accessFinding(it) == DeviceAccessFinding.ISSUED }
        val holder = usable.firstOrNull { renewedType != null && publishedType(it) == renewedType } ?: usable.firstOrNull()
        if (holder != null) {
            return DeviceAccessLookup(DeviceAccess(holder.getString("accessToken"), publishedType(holder)), DeviceAccessFinding.ISSUED)
        }
        val finding = covering.map(::accessFinding).firstOrNull { it != DeviceAccessFinding.ABSENT }
            ?: if (unrelated.any { accessFinding(it) != DeviceAccessFinding.ABSENT }) DeviceAccessFinding.OTHER_ACCOUNT
            else DeviceAccessFinding.ABSENT
        return DeviceAccessLookup(null, finding)
    }

    private fun accessFinding(account: JSONObject): DeviceAccessFinding {
        val raw = account.opt("accessToken")
        return when {
            raw == null || raw == JSONObject.NULL -> DeviceAccessFinding.ABSENT
            raw !is String -> DeviceAccessFinding.UNREADABLE
            raw.isBlank() -> DeviceAccessFinding.ABSENT
            raw.length > MAX_ACCESS_CHARS -> DeviceAccessFinding.OVERSIZED
            else -> DeviceAccessFinding.ISSUED
        }
    }

    private fun publishedType(account: JSONObject): String? =
        account.opt("typeCompte")?.toString()?.uppercase()?.takeIf(ACCOUNT_TYPE::matches)

    private fun listsStudent(account: JSONObject, studentId: Long): Boolean {
        val students = account.optJSONObject("profile")?.optJSONArray("eleves") ?: return false
        return (0 until students.length()).any { numericId(students.optJSONObject(it)?.opt("id")) == studentId }
    }

    private val ACCOUNT_TYPE = Regex("[A-Z0-9]{1,2}")
    private const val MAX_ACCESS_CHARS = 8_192

    /**
     * ÉcoleDirecte base64-encodes the question and every proposition. All of them must decode to
     * readable UTF-8; otherwise the challenge is refused rather than shown half-garbled.
     */
    fun decodeChallenge(payload: JSONObject): DecodedChallenge? {
        if (code(payload) != CODE_OK) return null
        val data = payload.optJSONObject("data") ?: return null
        val question = decodeBase64Text(data.opt("question")) ?: return null
        val raw = data.optJSONArray("propositions") ?: return null
        val encoded = (0 until raw.length()).map { raw.opt(it) as? String ?: return null }
        if (encoded.isEmpty() || encoded.size > 50) return null
        val decoded = encoded.map { decodeBase64Text(it) ?: return null }
        return DecodedChallenge(question, decoded, encoded)
    }

    private fun decodeBase64Text(value: Any?): String? {
        val text = (value as? String)?.trim()?.takeIf { it.isNotEmpty() && it.length <= 16_384 } ?: return null
        val bytes = try { Base64.getDecoder().decode(text) } catch (_: IllegalArgumentException) { return null }
        val decoded = try {
            StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: Exception) { return null }
        return decoded.trim().take(240).takeIf { it.isNotEmpty() && it.none(Char::isISOControl) }
    }

    /** ÉcoleDirecte answers 210 for an empty vie scolaire; only its explicit no-data message counts. */
    fun isEmptySchoolLife(payload: JSONObject): Boolean =
        code(payload) == 210 && Regex("^Aucune donnée à afficher\\s*!?$", RegexOption.IGNORE_CASE)
            .matches(payload.optString("message").trim())

    private val SECRET = Regex("(?i)(password|motdepasse|session|token|identifiant|accesstoken)\\s*[=:]\\s*\\S+")
    private val URL = Regex("(?i)https?://\\S+")

    /** Provider wording without URLs or anything that looks like a secret, bounded in length. */
    fun safeProviderMessage(payload: JSONObject?, fallback: String): String {
        val raw = (payload?.opt("message") as? String)?.trim().orEmpty()
        if (raw.isEmpty()) return fallback
        return raw.replace(URL, "").replace(SECRET, "[information masquée]").trim().take(220).ifEmpty { fallback }
    }
}
