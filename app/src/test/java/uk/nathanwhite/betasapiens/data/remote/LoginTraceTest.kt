package uk.nathanwhite.betasapiens.data.remote

import java.io.File
import java.net.SocketTimeoutException
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import uk.nathanwhite.betasapiens.ui.DiagnosticPresenter

/** Shape of the two sign-in exchanges in the opt-in journal. Synthetic replies only, no account. */
class LoginTraceTest {
    @get:Rule val folder = TemporaryFolder()
    private val now = 1_796_000_000_000L
    private val server = FakeEcoleDirecte()
    private val vault = InMemoryVault()
    private val file: File get() = File(folder.root, "diagnostic/journal.log")

    /** A new instance over the same directory is what an app restart does. */
    private fun journal() = DiagnosticJournal(clock = { now }) { File(folder.root, "diagnostic") }

    private class ListSink(override var enabled: Boolean = true) : DiagnosticSink {
        val entries = mutableListOf<DiagnosticEntry>()
        override fun record(entry: DiagnosticEntry) { entries += entry }
    }

    private fun account(access: Any? = null) = JSONObject().put("id", 4242).put("typeCompte", "E")
        .put("prenom", "Camille").put("nom", "Essai").put("profile", JSONObject())
        .apply { if (access != null) put("accessToken", access) }

    private fun withData(data: Any?) = JSONObject().put("code", 200).apply { if (data != null) put("data", data) }
    private fun withAccounts(accounts: Any?) = withData(JSONObject().apply { if (accounts != null) put("accounts", accounts) })
    private fun signedIn(vararg accounts: JSONObject) = withAccounts(JSONArray(accounts.toList()))

    /** Every private value of the exchange contains SENTINEL. [answer] is the reply that ends the sign-in. */
    private fun provider(secondFactor: Boolean, vararg headers: Pair<String, String>, answer: () -> JSONObject?) {
        server.handler = { request ->
            when {
                request.isBootstrap() -> gtkBootstrap()
                request.isLogin() && secondFactor && !request.json().hasProof() -> reply(code(250), "2FA-Token" to "SENTINEL-2fa")
                request.isLogin() -> reply(answer(), "X-Token" to "SENTINEL-session", *headers)
                request.query().contains("verbe=get") -> reply(withData(JSONObject()
                    .put("question", b64("SENTINEL-question")).put("propositions", JSONArray(listOf(b64("SENTINEL-a"), b64("SENTINEL-b"))))))
                else -> reply(withData(JSONObject().put("cn", "SENTINEL-cn").put("cv", "SENTINEL-cv")))
            }
        }
    }

    private suspend fun signIn(sink: DiagnosticSink, remember: Boolean = true): AuthResult {
        val flow = SchoolAuthFlow(
            EcoleDirecteAuthenticator(DiagnosticTransport(server, sink, { now }, { 0L }), clock = { now }), vault,
            FakeAccount(device = "SENTINEL-device"), FakeCredentials(), clock = { now }, diagnostics = sink,
        )
        val first = flow.login("SENTINEL-user", "SENTINEL-p&ss+%\"\\é".toCharArray(), remember, saveCredentials = false)
        return if (first is AuthResult.Challenge) flow.verify(first.challengeId, 0) else first
    }

    private fun List<DiagnosticEntry>.shape(step: DiagnosticStep) = LoginFact.of(last { it.step == step }.facts!!).toSet()
    private fun lastReply(secondFactor: Boolean) = if (secondFactor) DiagnosticStep.FINAL_LOGIN_REPLY else DiagnosticStep.LOGIN_REPLY

    // --- Requests -----------------------------------------------------------------------------

    @Test fun `a sign-in with verification adds four entries that say what each request carried`() = runTest {
        val sink = ListSink()
        provider(secondFactor = true) { signedIn(account("access-1")) }
        assertTrue((signIn(sink) as AuthResult.Authenticated).remembered)

        val options = setOf(LoginFact.BODY_FORM, LoginFact.REMEMBER_TRUE, LoginFact.RELOGIN_FALSE, LoginFact.DEVICE_PRESENT)
        assertEquals(options + LoginFact.PROOF_NONE + LoginFact.PROOF_HEADER_ABSENT, sink.entries.shape(DiagnosticStep.LOGIN_REQUEST))
        assertEquals(
            options + LoginFact.DEVICE_SAME + LoginFact.PROOF_ROOT + LoginFact.PROOF_HEADER_PRESENT,
            sink.entries.shape(DiagnosticStep.FINAL_LOGIN_REQUEST),
        )
        assertEquals(setOf(LoginFact.ACCOUNTS_ABSENT, LoginFact.OTHER_NONE), sink.entries.shape(DiagnosticStep.LOGIN_REPLY))
        assertEquals(
            setOf(LoginFact.ACCOUNTS_EXPECTED, LoginFact.ACCESS_FILLED, LoginFact.OTHER_NONE),
            sink.entries.shape(DiagnosticStep.FINAL_LOGIN_REPLY),
        )
        assertEquals("four new entries, no more", 4, sink.entries.count { it.facts != null })
        // What the journal already said is still there.
        assertEquals(listOf(250, 200), sink.entries.filter { it.step == DiagnosticStep.LOGIN || it.step == DiagnosticStep.FINAL_LOGIN }.map { it.code })
        assertEquals(DeviceAccessFinding.ISSUED, sink.entries.single { it.step == DiagnosticStep.ACCESS_RESULT }.access)
        assertEquals(true, sink.entries.single { it.step == DiagnosticStep.ACCESS_SAVED }.flag)
    }

    @Test fun `an unticked box shows as such in both requests`() = runTest {
        val sink = ListSink()
        provider(secondFactor = true) { signedIn(account("access-1")) }
        assertEquals(DeviceAccessFinding.NOT_REQUESTED, (signIn(sink, remember = false) as AuthResult.Authenticated).deviceAccess)
        for (step in listOf(DiagnosticStep.LOGIN_REQUEST, DiagnosticStep.FINAL_LOGIN_REQUEST)) {
            val shape = sink.entries.shape(step)
            assertTrue("$shape", shape.containsAll(setOf(LoginFact.REMEMBER_ABSENT, LoginFact.DEVICE_EMPTY)))
            assertFalse("nothing to compare", LoginFact.DEVICE_SAME in shape || LoginFact.DEVICE_CHANGED in shape || LoginFact.DEVICE_NOT_COMPARED in shape)
        }
    }

    @Test fun `with the journal off nothing is noted, and with it on the very same requests leave`() = runTest {
        provider(secondFactor = true) { signedIn(account("access-1")) }
        val journal = journal()
        signIn(journal)
        assertFalse(file.parentFile!!.exists())
        val untraced = server.seen.map { Triple(it.url, it.headers, it.form) }
        server.seen.clear()
        journal.enable()
        signIn(journal)
        assertEquals(untraced, server.seen.map { Triple(it.url, it.headers, it.form) })
        assertEquals(4, journal.entries().count { it.facts != null })
    }

    @Test fun `the device id is compared with the first login of the same attempt only`() {
        val sink = ListSink()
        val transport = DiagnosticTransport({ reply(code(200)) }, sink, { now }, { 0L })
        fun send(step: DiagnosticStep, device: String) {
            val body = EcoleDirecteProtocol.loginBody("camille", "secret".toCharArray(), null, device)
            transport.execute(EdRequest(EcoleDirecteProtocol.loginUrl(), "POST", emptyMap(), EcoleDirecteProtocol.form(body), 1, step))
        }
        fun finalShape(device: String): Set<LoginFact> {
            send(DiagnosticStep.FINAL_LOGIN, device)
            return sink.entries.shape(DiagnosticStep.FINAL_LOGIN_REQUEST)
        }
        assertTrue("no first login was noted", LoginFact.DEVICE_NOT_COMPARED in finalShape("device-1"))
        send(DiagnosticStep.LOGIN, "device-1")
        assertTrue(LoginFact.DEVICE_SAME in finalShape("device-1"))
        send(DiagnosticStep.LOGIN, "device-1")
        assertTrue(LoginFact.DEVICE_CHANGED in finalShape("device-2"))
        send(DiagnosticStep.LOGIN, "device-1")
        sink.enabled = false
        send(DiagnosticStep.LOGIN, "device-2")
        sink.enabled = true
        assertTrue("an older attempt does not count", LoginFact.DEVICE_NOT_COMPARED in finalShape("device-1"))
    }

    @Test fun `a request that is not the expected one is said as it is`() {
        fun shape(form: String?) = LoginTrace.request(EdRequest(EcoleDirecteProtocol.loginUrl(), "POST", emptyMap(), form, 1)).facts
        assertEquals(setOf(LoginFact.BODY_NONE, LoginFact.PROOF_HEADER_ABSENT), shape(null))
        for (form in listOf("", "choix=1", "data=", "data=[]", "data=%zz", """data={"motdepasse":"a&b"}""")) {
            assertEquals(form, setOf(LoginFact.BODY_UNREADABLE, LoginFact.PROOF_HEADER_ABSENT), shape(form))
        }
        assertEquals(
            setOf(LoginFact.BODY_FORM, LoginFact.REMEMBER_ABSENT, LoginFact.RELOGIN_ABSENT, LoginFact.DEVICE_ABSENT, LoginFact.PROOF_ODD, LoginFact.PROOF_HEADER_ABSENT),
            shape("data={}"),
        )
        assertEquals(
            setOf(LoginFact.BODY_FORM, LoginFact.REMEMBER_FALSE, LoginFact.RELOGIN_TRUE, LoginFact.DEVICE_ODD, LoginFact.PROOF_PARTIAL, LoginFact.PROOF_HEADER_ABSENT),
            shape("""data={"sesouvenirdemoi":false,"isReLogin":true,"uuid":null,"fa":[{"cn":"x","cv":""}]}"""),
        )
        val textual = shape("""data={"sesouvenirdemoi":"true","isReLogin":0,"uuid":12,"fa":{}}""")
        assertTrue("$textual", textual.containsAll(setOf(LoginFact.REMEMBER_ODD, LoginFact.RELOGIN_ODD, LoginFact.DEVICE_ODD, LoginFact.PROOF_ODD)))
    }

    @Test fun `only the two sign-in steps have a shape, and a lost reply leaves the request alone`() {
        val sink = ListSink()
        val form = "data={}"
        for (step in listOf(DiagnosticStep.BOOTSTRAP, DiagnosticStep.QUESTION, DiagnosticStep.ANSWER, DiagnosticStep.RENEWAL, DiagnosticStep.GRADES)) {
            DiagnosticTransport({ reply(code(200)) }, sink).execute(EdRequest(EcoleDirecteProtocol.loginUrl(), "POST", emptyMap(), form, 1, step))
        }
        assertTrue(sink.entries.none { it.facts != null })
        sink.entries.clear()
        val error = SocketTimeoutException("192.0.2.4")
        val request = EdRequest(EcoleDirecteProtocol.loginUrl(), "POST", emptyMap(), form, 1, DiagnosticStep.LOGIN)
        assertSame(error, runCatching { DiagnosticTransport({ throw error }, sink).execute(request) }.exceptionOrNull())
        assertEquals(listOf(DiagnosticStep.LOGIN_REQUEST, DiagnosticStep.LOGIN), sink.entries.map { it.step })
    }

    // --- Replies ------------------------------------------------------------------------------

    @Test fun `each state of the expected field is told apart at both steps, and eligibility does not move`() = runTest {
        val cases = listOf<Triple<Any?, LoginFact, DeviceAccessFinding>>(
            Triple(null, LoginFact.ACCESS_ABSENT, DeviceAccessFinding.ABSENT),
            Triple(JSONObject.NULL, LoginFact.ACCESS_NULL, DeviceAccessFinding.ABSENT),
            Triple("", LoginFact.ACCESS_EMPTY, DeviceAccessFinding.ABSENT),
            Triple(12345, LoginFact.ACCESS_ODD, DeviceAccessFinding.UNREADABLE),
            Triple("access-1", LoginFact.ACCESS_FILLED, DeviceAccessFinding.ISSUED),
        )
        for (secondFactor in listOf(false, true)) for ((access, expected, finding) in cases) {
            val sink = ListSink()
            provider(secondFactor) { signedIn(account(access)) }
            val result = signIn(sink) as AuthResult.Authenticated
            val case = "2FA=$secondFactor, $expected"
            assertEquals(case, setOf(LoginFact.ACCOUNTS_EXPECTED, expected, LoginFact.OTHER_NONE), sink.entries.shape(lastReply(secondFactor)))
            assertEquals(case, finding, result.deviceAccess)
            assertEquals(case, finding, sink.entries.single { it.step == DiagnosticStep.ACCESS_RESULT }.access)
        }
    }

    @Test fun `accounts in different states are all said`() {
        val family = JSONObject().put("id", 900).put("typeCompte", "1").put("accessToken", "")
        val facts = LoginTrace.reply(reply(signedIn(account(JSONObject.NULL), family, account())))
        assertEquals(setOf(LoginFact.ACCOUNTS_EXPECTED, LoginFact.ACCESS_NULL, LoginFact.ACCESS_EMPTY, LoginFact.ACCESS_ABSENT, LoginFact.OTHER_NONE), facts)
    }

    @Test fun `a reply of another form says where the expected path stops, at both steps`() = runTest {
        val cases = listOf<Pair<JSONObject?, LoginFact>>(
            null to LoginFact.REPLY_UNREADABLE,
            withData(null) to LoginFact.DATA_ABSENT,
            withData(JSONObject.NULL) to LoginFact.DATA_NULL,
            withData("texte") to LoginFact.DATA_ODD,
            withAccounts(null) to LoginFact.ACCOUNTS_ABSENT,
            withAccounts(JSONObject.NULL) to LoginFact.ACCOUNTS_NULL,
            withAccounts(JSONObject()) to LoginFact.ACCOUNTS_ODD,
            withAccounts(JSONArray()) to LoginFact.ACCOUNTS_EMPTY,
            withAccounts(JSONArray().put("texte")) to LoginFact.ACCOUNTS_ODD_ITEMS,
        )
        for (secondFactor in listOf(false, true)) for ((answer, expected) in cases) {
            val sink = ListSink()
            provider(secondFactor) { answer }
            assertTrue("$expected", signIn(sink) is AuthResult.Failure)
            val facts = sink.entries.shape(lastReply(secondFactor))
            // A reply that was not examined never claims that there is nothing elsewhere.
            assertEquals(if (answer == null) setOf(expected) else setOf(expected, LoginFact.OTHER_NONE), facts)
        }
        val long = EdResponse(200, emptyMap(), """{"code":200,"data":"${"n".repeat(1_000_000)}"}""")
        assertEquals(setOf(LoginFact.REPLY_TOO_LONG), LoginTrace.reply(long))
    }

    @Test fun `an access met elsewhere is located but never used to sign in`() = runTest {
        fun holder(access: Any = "access-x") = JSONObject().put("accessToken", access)
        val cases = listOf(
            signedIn(account()).put("accessToken", "access-x") to LoginFact.OTHER_ROOT_FILLED,
            signedIn(account()).put("access_token", JSONObject.NULL) to LoginFact.OTHER_ROOT_ODD,
            signedIn(account()).apply { getJSONObject("data").put("accessToken", "access-x") } to LoginFact.OTHER_DATA_FILLED,
            signedIn(account().put("accesstoken", "access-x")) to LoginFact.OTHER_NAME_FILLED,
            signedIn(account().put("profile", holder())) to LoginFact.OTHER_PROFILE_FILLED,
            signedIn(account().put("profile", JSONObject().put("eleves", JSONArray().put(holder().put("id", 4242))))) to LoginFact.OTHER_STUDENT_FILLED,
            signedIn(account().put("modules", JSONArray().put(JSONObject().put("params", holder())))) to LoginFact.OTHER_DEEP_FILLED,
            signedIn(account().put("modules", JSONArray().put(holder("")))) to LoginFact.OTHER_DEEP_ODD,
        )
        for (secondFactor in listOf(false, true)) for ((answer, expected) in cases) {
            val sink = ListSink()
            provider(secondFactor) { answer }
            val result = signIn(sink) as AuthResult.Authenticated
            assertEquals(setOf(LoginFact.ACCOUNTS_EXPECTED, LoginFact.ACCESS_ABSENT, expected), sink.entries.shape(lastReply(secondFactor)))
            assertEquals("$expected", DeviceAccessFinding.ABSENT, result.deviceAccess)
            assertNull("$expected", vault.read()!!.session.remembered)
        }
        val sink = ListSink()
        provider(true, "AccessToken" to "access-x") { signedIn(account()) }
        assertFalse((signIn(sink) as AuthResult.Authenticated).remembered)
        assertTrue(LoginFact.OTHER_HEADER_FILLED in sink.entries.shape(DiagnosticStep.FINAL_LOGIN_REPLY))
        assertTrue(LoginFact.OTHER_HEADER_ODD in LoginTrace.reply(reply(signedIn(account()), "Access-Token" to " ")))
    }

    @Test fun `the session token is not taken for a device access`() {
        val facts = LoginTrace.reply(reply(signedIn(account()).put("token", "session-token"), "X-Token" to "session-token", "2FA-Token" to "2fa"))
        assertEquals(setOf(LoginFact.ACCOUNTS_EXPECTED, LoginFact.ACCESS_ABSENT, LoginFact.OTHER_NONE), facts)
    }

    // --- Storage and report -------------------------------------------------------------------

    @Test fun `facts keep distinct bits and nothing unknown is read back`() {
        assertEquals(LoginFact.entries.size, LoginFact.entries.map { it.bit }.toSet().size)
        assertTrue(LoginFact.entries.all { it.bit in 0..62 })
        assertEquals(LoginFact.entries.size, LoginFact.entries.map { it.label }.toSet().size)
        val full = DiagnosticEntry(now, DiagnosticStep.FINAL_LOGIN_REQUEST, facts = LoginFact.mask(LoginFact.entries))
        assertEquals(full, DiagnosticCodec.decode(DiagnosticCodec.encode(full)))
        assertEquals("a bit of a later version is dropped", full, DiagnosticCodec.decode("$now final_login_request s=${Long.MAX_VALUE.toString(16)}"))
        assertNull(DiagnosticCodec.decode("$now login_reply s=camille")!!.facts)
    }

    @Test fun `the entries of the previous version stay untouched and the report reads the same each time`() = runTest {
        val old = listOf(
            "$now started", "$now remember_choice f=1", "$now login o=answered h=200 c=250 d=412",
            "$now final_login o=answered h=200 c=200 d=530", "$now access_result a=absent", "$now session e=signed_in_access_absent",
        )
        file.parentFile!!.mkdirs()
        file.writeText(old.joinToString("") { "$it\n" })
        val before = DiagnosticPresenter.text("Rapport", journal().entries())
        assertTrue(before, before.contains("Connexion après vérification — réponse reçue, HTTP 200, code 200, 530 ms"))
        assertTrue(before, before.contains("Accès d’appareil — absent de la réponse"))

        val journal = journal()
        provider(secondFactor = true) { signedIn(account("")) }
        signIn(journal)
        assertEquals(old, file.readLines().take(old.size))
        val report = DiagnosticPresenter.text("Rapport", journal.entries())
        assertEquals("newest first, so the old lines close the report", before.lines().drop(3), report.lines().takeLast(old.size))
        assertTrue(report, report.contains("Forme de la réponse de connexion après vérification — data.accounts de forme attendue, accounts[].accessToken vide, aucun autre champ d’accès connu"))
        assertEquals("shared twice", report, DiagnosticPresenter.text("Rapport", journal.entries()))
        assertEquals("shared after a restart", report, DiagnosticPresenter.text("Rapport", journal().entries()))
    }

    @Test fun `no value, foreign key or header reaches the file or the report`() = runTest {
        val journal = journal().apply { enable() }
        val holder = account("SENTINEL-access").put("id", 987_654_321).put("prenom", "SENTINEL-prenom").put("nom", "SENTINEL-nom")
            .put("SENTINEL-key", JSONObject().put("accessToken", "SENTINEL-deep"))
            .put("accessToken-SENTINEL", "SENTINEL-near")
        provider(true, "X-SENTINEL" to "SENTINEL-header", "AccessToken" to "SENTINEL-named", "Set-Cookie" to "SENTINEL=SENTINEL-cookie; Path=/") {
            signedIn(holder).put("message", "SENTINEL-message").put("SENTINEL@example.org", "SENTINEL")
        }
        assertTrue(signIn(journal) is AuthResult.Authenticated)

        // The exchange really was looked at, including the containers behind foreign keys.
        val facts = journal.entries().shape(DiagnosticStep.FINAL_LOGIN_REPLY)
        assertEquals(
            setOf(LoginFact.ACCOUNTS_EXPECTED, LoginFact.ACCESS_FILLED, LoginFact.OTHER_DEEP_FILLED, LoginFact.OTHER_HEADER_FILLED), facts,
        )
        val written = file.readText() + DiagnosticPresenter.text("", journal.entries())
        listOf("SENTINEL", b64("SENTINEL").take(10), "987654321", "example.org", "ecoledirecte.com", "gtk-cookie", "p&ss").forEach {
            assertFalse(it, written.contains(it, ignoreCase = true))
        }
        val grammar = Regex("\\d+ [a-z_]+( [a-z]=[a-z0-9_]+)*")
        file.readLines().forEach { assertTrue(it, grammar.matches(it)) }
    }
}
