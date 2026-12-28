package uk.nathanwhite.betasapiens.data.remote

import java.net.URLDecoder
import org.json.JSONArray
import org.json.JSONObject

/**
 * Everything the opt-in diagnostic can say about the shape of a sign-in request or reply. The list
 * is closed: a value, or the name of an unknown key or header, has no way in. [bit] is what the
 * journal stores, so a number already released is never given another meaning.
 */
internal enum class LoginFact(val bit: Int, val label: String) {
    // Request, as handed to the transport.
    BODY_FORM(0, "corps data= avec un objet JSON"),
    BODY_UNREADABLE(1, "corps d’une autre forme"),
    BODY_NONE(2, "aucun corps"),
    REMEMBER_TRUE(3, "sesouvenirdemoi vrai"),
    REMEMBER_FALSE(4, "sesouvenirdemoi faux"),
    REMEMBER_ABSENT(5, "sesouvenirdemoi absent"),
    REMEMBER_ODD(6, "sesouvenirdemoi ni vrai ni faux"),
    RELOGIN_TRUE(7, "isReLogin vrai"),
    RELOGIN_FALSE(8, "isReLogin faux"),
    RELOGIN_ABSENT(9, "isReLogin absent"),
    RELOGIN_ODD(10, "isReLogin ni vrai ni faux"),
    DEVICE_PRESENT(11, "uuid présent"),
    DEVICE_EMPTY(12, "uuid vide"),
    DEVICE_ABSENT(13, "uuid absent"),
    DEVICE_ODD(14, "uuid null ou d’un autre type"),
    DEVICE_SAME(15, "uuid identique au premier envoi"),
    DEVICE_CHANGED(16, "uuid différent du premier envoi"),
    DEVICE_NOT_COMPARED(17, "uuid non comparé au premier envoi"),
    PROOF_PRESENT(18, "preuve de vérification présente dans fa"),
    PROOF_NONE(19, "fa vide, sans preuve de vérification"),
    PROOF_PARTIAL(20, "preuve de vérification incomplète dans fa"),
    PROOF_ODD(21, "fa absent ou d’un autre type"),
    PROOF_ROOT(55, "preuve de vérification présente au premier niveau, sans fa"),
    PROOF_ROOT_PARTIAL(56, "preuve de vérification incomplète au premier niveau, sans fa"),
    PROOF_AMBIGUOUS(57, "forme ambiguë : preuve de vérification au premier niveau et champ fa"),
    PROOF_HEADER_PRESENT(22, "en-tête 2FA-Token présent"),
    PROOF_HEADER_ABSENT(23, "en-tête 2FA-Token absent"),

    // Reply: the structure that leads to the field BetaSapiens reads.
    REPLY_UNREADABLE(24, "réponse vide ou sans objet JSON"),
    REPLY_TOO_LONG(25, "réponse trop longue, non examinée"),
    DATA_ABSENT(26, "data absent"),
    DATA_NULL(27, "data null"),
    DATA_ODD(28, "data d’un autre type"),
    ACCOUNTS_ABSENT(29, "data.accounts absent"),
    ACCOUNTS_NULL(30, "data.accounts null"),
    ACCOUNTS_ODD(31, "data.accounts d’un autre type"),
    ACCOUNTS_EMPTY(32, "data.accounts vide"),
    ACCOUNTS_ODD_ITEMS(33, "data.accounts avec des éléments inattendus"),
    ACCOUNTS_EXPECTED(34, "data.accounts de forme attendue"),

    // Reply: that field itself. Several accounts can be in different states, all of them are said.
    ACCESS_ABSENT(35, "accounts[].accessToken absent"),
    ACCESS_NULL(36, "accounts[].accessToken null"),
    ACCESS_EMPTY(37, "accounts[].accessToken vide"),
    ACCESS_ODD(38, "accounts[].accessToken d’un autre type"),
    ACCESS_FILLED(39, "accounts[].accessToken non vide"),

    // Reply: a known access name anywhere else. Only noted, never used to sign in.
    OTHER_NONE(40, "aucun autre champ d’accès connu"),
    OTHER_ROOT_FILLED(41, "champ d’accès non vide à la racine"),
    OTHER_ROOT_ODD(42, "champ d’accès sans texte à la racine"),
    OTHER_DATA_FILLED(43, "champ d’accès non vide dans data"),
    OTHER_DATA_ODD(44, "champ d’accès sans texte dans data"),
    OTHER_NAME_FILLED(45, "champ d’accès non vide sous un autre nom dans accounts[]"),
    OTHER_NAME_ODD(46, "champ d’accès sans texte sous un autre nom dans accounts[]"),
    OTHER_PROFILE_FILLED(47, "champ d’accès non vide dans accounts[].profile"),
    OTHER_PROFILE_ODD(48, "champ d’accès sans texte dans accounts[].profile"),
    OTHER_STUDENT_FILLED(49, "champ d’accès non vide dans profile.eleves[]"),
    OTHER_STUDENT_ODD(50, "champ d’accès sans texte dans profile.eleves[]"),
    OTHER_DEEP_FILLED(51, "champ d’accès non vide dans un autre conteneur"),
    OTHER_DEEP_ODD(52, "champ d’accès sans texte dans un autre conteneur"),
    OTHER_HEADER_FILLED(53, "en-tête d’accès non vide"),
    OTHER_HEADER_ODD(54, "en-tête d’accès vide");

    companion object {
        fun mask(facts: Collection<LoginFact>): Long = facts.fold(0L) { bits, fact -> bits or (1L shl fact.bit) }

        /** Facts of a stored mask; a bit this version does not know is ignored. */
        fun of(mask: Long): List<LoginFact> = entries.filter { (mask and (1L shl it.bit)) != 0L }
    }
}

/**
 * Reads the shape of one real sign-in exchange, on copies: the request and the reply are never
 * modified, and what is found here never reaches the sign-in itself.
 */
internal object LoginTrace {
    /** [deviceId] stays in memory, to say "same" or "different" at the final login. Empty when not sent. */
    class Sent(val facts: Set<LoginFact>, val deviceId: String) {
        override fun toString(): String = "Sent(***)"
    }

    private enum class FieldState { ABSENT, NULL, EMPTY, FILLED, ODD }

    /** Where a known access name was met. Containers without a place of their own share [DEEP]. */
    private enum class Place(val filled: LoginFact, val odd: LoginFact) {
        ROOT(LoginFact.OTHER_ROOT_FILLED, LoginFact.OTHER_ROOT_ODD),
        DATA(LoginFact.OTHER_DATA_FILLED, LoginFact.OTHER_DATA_ODD),
        ACCOUNTS(LoginFact.OTHER_DEEP_FILLED, LoginFact.OTHER_DEEP_ODD),
        ACCOUNT(LoginFact.OTHER_NAME_FILLED, LoginFact.OTHER_NAME_ODD),
        PROFILE(LoginFact.OTHER_PROFILE_FILLED, LoginFact.OTHER_PROFILE_ODD),
        STUDENTS(LoginFact.OTHER_DEEP_FILLED, LoginFact.OTHER_DEEP_ODD),
        STUDENT(LoginFact.OTHER_STUDENT_FILLED, LoginFact.OTHER_STUDENT_ODD),
        DEEP(LoginFact.OTHER_DEEP_FILLED, LoginFact.OTHER_DEEP_ODD);

        fun child(key: String): Place = when {
            this == ROOT && key == "data" -> DATA
            this == DATA && key == "accounts" -> ACCOUNTS
            this == ACCOUNT && key == "profile" -> PROFILE
            this == PROFILE && key == "eleves" -> STUDENTS
            else -> DEEP
        }

        fun item(): Place = when (this) {
            ACCOUNTS -> ACCOUNT
            STUDENTS -> STUDENT
            else -> DEEP
        }
    }

    /** The name BetaSapiens reads in each account, then its known spellings. */
    private const val EXPECTED_NAME = "accessToken"
    private val ACCESS_NAMES = listOf(EXPECTED_NAME, "accesstoken", "AccessToken", "access_token")
    private val ACCESS_HEADERS = listOf("accesstoken", "access-token", "x-access-token")
    private const val FORM_PREFIX = "data="
    private const val MAX_REPLY_CHARS = 1_000_000

    // --- Request ------------------------------------------------------------------------------

    fun request(request: EdRequest): Sent {
        val header = if (request.headers["2FA-Token"].isNullOrBlank()) LoginFact.PROOF_HEADER_ABSENT else LoginFact.PROOF_HEADER_PRESENT
        val form = request.form ?: return Sent(setOf(LoginFact.BODY_NONE, header), "")
        val body = envelope(form) ?: return Sent(setOf(LoginFact.BODY_UNREADABLE, header), "")
        val device = when (state(body, "uuid")) {
            FieldState.FILLED -> LoginFact.DEVICE_PRESENT
            FieldState.EMPTY -> LoginFact.DEVICE_EMPTY
            FieldState.ABSENT -> LoginFact.DEVICE_ABSENT
            FieldState.NULL, FieldState.ODD -> LoginFact.DEVICE_ODD
        }
        val remember = when (body.opt("sesouvenirdemoi")) {
            null -> LoginFact.REMEMBER_ABSENT
            true -> LoginFact.REMEMBER_TRUE
            false -> LoginFact.REMEMBER_FALSE
            else -> LoginFact.REMEMBER_ODD
        }
        val again = when (body.opt("isReLogin")) {
            null -> LoginFact.RELOGIN_ABSENT
            true -> LoginFact.RELOGIN_TRUE
            false -> LoginFact.RELOGIN_FALSE
            else -> LoginFact.RELOGIN_ODD
        }
        return Sent(
            setOf(LoginFact.BODY_FORM, remember, again, device, proof(body), header),
            if (device == LoginFact.DEVICE_PRESENT) body.getString("uuid") else "",
        )
    }

    /** Null when the final login sent no device id, which its own shape already says. */
    fun comparison(first: String?, final: String): LoginFact? = when {
        final.isEmpty() -> null
        first == null -> LoginFact.DEVICE_NOT_COMPARED
        first == final -> LoginFact.DEVICE_SAME
        else -> LoginFact.DEVICE_CHANGED
    }

    /** The JSON object a form reader gets from [form]: a bare `&` would cut it, so it is refused. */
    private fun envelope(form: String): JSONObject? {
        if (!form.startsWith(FORM_PREFIX) || '&' in form) return null
        val json = try {
            URLDecoder.decode(form.substring(FORM_PREFIX.length), "UTF-8")
        } catch (_: IllegalArgumentException) { return null }
        return EcoleDirecteProtocol.parse(json)
    }

    /** Always one fact. Without `cn` nor `cv` at the top level, `fa` is read exactly as in 1.1.3. */
    private fun proof(body: JSONObject): LoginFact {
        val root = listOf("cn", "cv").map { state(body, it) }
        if (root.any { it != FieldState.ABSENT }) return when {
            body.has("fa") -> LoginFact.PROOF_AMBIGUOUS
            root.all { it == FieldState.FILLED } -> LoginFact.PROOF_ROOT
            else -> LoginFact.PROOF_ROOT_PARTIAL
        }
        val fa = body.opt("fa") as? JSONArray ?: return LoginFact.PROOF_ODD
        if (fa.length() == 0) return LoginFact.PROOF_NONE
        val pair = fa.optJSONObject(0)
        val complete = fa.length() == 1 && pair != null && listOf("cn", "cv").all { state(pair, it) == FieldState.FILLED }
        return if (complete) LoginFact.PROOF_PRESENT else LoginFact.PROOF_PARTIAL
    }

    // --- Reply --------------------------------------------------------------------------------

    fun reply(reply: EdResponse): Set<LoginFact> {
        val headers = headers(reply)
        if (reply.body.length > MAX_REPLY_CHARS) return headers + LoginFact.REPLY_TOO_LONG
        val root = EcoleDirecteProtocol.parse(reply.body) ?: return headers + LoginFact.REPLY_UNREADABLE
        // "Nothing elsewhere" is only said once the whole reply was looked at.
        return structure(root) + (headers + search(root)).ifEmpty { setOf(LoginFact.OTHER_NONE) }
    }

    /** The way to the expected field, then its state in every account. */
    private fun structure(root: JSONObject): Set<LoginFact> {
        val data = when (val raw = root.opt("data")) {
            null -> return setOf(LoginFact.DATA_ABSENT)
            JSONObject.NULL -> return setOf(LoginFact.DATA_NULL)
            is JSONObject -> raw
            else -> return setOf(LoginFact.DATA_ODD)
        }
        val accounts = when (val raw = data.opt("accounts")) {
            null -> return setOf(LoginFact.ACCOUNTS_ABSENT)
            JSONObject.NULL -> return setOf(LoginFact.ACCOUNTS_NULL)
            is JSONArray -> raw
            else -> return setOf(LoginFact.ACCOUNTS_ODD)
        }
        if (accounts.length() == 0) return setOf(LoginFact.ACCOUNTS_EMPTY)
        val items = (0 until accounts.length()).map { accounts.optJSONObject(it) }
        val list = if (items.any { it == null }) LoginFact.ACCOUNTS_ODD_ITEMS else LoginFact.ACCOUNTS_EXPECTED
        return setOf(list) + items.filterNotNull().map(::expected)
    }

    private fun expected(account: JSONObject): LoginFact = when (state(account, EXPECTED_NAME)) {
        FieldState.ABSENT -> LoginFact.ACCESS_ABSENT
        FieldState.NULL -> LoginFact.ACCESS_NULL
        FieldState.EMPTY -> LoginFact.ACCESS_EMPTY
        FieldState.ODD -> LoginFact.ACCESS_ODD
        FieldState.FILLED -> LoginFact.ACCESS_FILLED
    }

    /** Looks for the known names in every container of the reply. Other names are only walked through. */
    private fun search(root: JSONObject): Set<LoginFact> {
        val found = mutableSetOf<LoginFact>()
        val left = ArrayDeque<Pair<Any, Place>>()
        left.addLast(Pair(root, Place.ROOT))
        while (left.isNotEmpty()) {
            val (node, place) = left.removeLast()
            if (node is JSONObject) {
                for (name in ACCESS_NAMES) {
                    if (place == Place.ACCOUNT && name == EXPECTED_NAME) continue // Said by [structure].
                    val state = state(node, name)
                    if (state != FieldState.ABSENT) found.add(if (state == FieldState.FILLED) place.filled else place.odd)
                }
                for (key in node.keys()) node.opt(key)?.let { left.addLast(Pair(it, place.child(key))) }
            } else if (node is JSONArray) {
                for (index in 0 until node.length()) node.opt(index)?.let { left.addLast(Pair(it, place.item())) }
            }
        }
        return found
    }

    private fun headers(reply: EdResponse): Set<LoginFact> = ACCESS_HEADERS.filter { reply.all(it).isNotEmpty() }
        .map { if (reply.header(it) != null) LoginFact.OTHER_HEADER_FILLED else LoginFact.OTHER_HEADER_ODD }.toSet()

    private fun state(holder: JSONObject, name: String): FieldState = when (val raw = holder.opt(name)) {
        null -> FieldState.ABSENT
        JSONObject.NULL -> FieldState.NULL
        is String -> if (raw.isBlank()) FieldState.EMPTY else FieldState.FILLED
        else -> FieldState.ODD
    }
}
