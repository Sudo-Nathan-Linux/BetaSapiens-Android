package uk.nathanwhite.betasapiens.data.remote

import java.io.File
import java.net.SocketTimeoutException
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import uk.nathanwhite.betasapiens.ui.DiagnosticPresenter

/**
 * Enrolment candidate, beyond [DeviceEnrollmentContractTest]: what the top-level proof leads to and what
 * must not move. The provider below requires that form because this fixture says so; whether
 * ÉcoleDirecte does is unknown. Synthetic replies only, every private value contains SENTINEL.
 */
class DeviceEnrollmentCandidateTest {
    @get:Rule val folder = TemporaryFolder()
    private val now = 1_796_000_000_000L
    // Characters that the `data=` envelope escapes: the proof must arrive exactly as it was issued.
    private val cn = "SENTINEL-cn+/%&="
    private val cv = "SENTINEL-cv+/%&="
    private val server = FakeEcoleDirecte()
    private val vault = InMemoryVault()

    private fun JSONObject.fields(): Set<String> = keys().asSequence().toSet()
    private fun logins() = server.posts("/v3/login.awp")
    private fun answers() = server.posts("doubleauth.awp").filter { it.query().contains("verbe=post") }

    /** Asks for a verification at the first login, then hands the final one to [finalLogin]. */
    private fun provider(finalLogin: (EdRequest) -> EdResponse) {
        server.handler = { request ->
            when {
                request.isBootstrap() -> gtkBootstrap("SENTINEL-gtk")
                request.isLogin() && logins().size == 1 -> reply(code(250), "2FA-Token" to "SENTINEL-2fa")
                request.isLogin() -> finalLogin(request)
                request.query().contains("verbe=get") -> reply(JSONObject().put("code", 200).put("data", JSONObject()
                    .put("question", b64("SENTINEL-question")).put("propositions", JSONArray(listOf(b64("SENTINEL-a"), b64("SENTINEL-b"))))))
                else -> reply(JSONObject().put("code", 200).put("data", JSONObject().put("cn", cn).put("cv", cv)), "2FA-Token" to "SENTINEL-answer")
            }
        }
    }

    /** Gives an access for the top-level form alone: `fa`, both forms or any other field are refused. */
    private fun enrol(request: EdRequest): EdResponse {
        val body = request.json()
        val accepted = body.fields() == ENROLMENT && body.opt("cn") == cn && body.opt("cv") == cv &&
            body.opt("sesouvenirdemoi") == true && body.opt("uuid") == "SENTINEL-device" &&
            request.headers["2FA-Token"] == "SENTINEL-answer"
        return if (accepted) reply(studentAccount(access = "SENTINEL-access"), "X-Token" to "SENTINEL-session") else reply(code(505))
    }

    private fun flow(sink: DiagnosticSink = DiagnosticSink.None) = SchoolAuthFlow(
        EcoleDirecteAuthenticator(DiagnosticTransport(server, sink, { now }, { 0L }), clock = { now }), vault,
        FakeAccount(device = "SENTINEL-device"), FakeCredentials(), clock = { now }, diagnostics = sink,
    )

    private suspend fun ask(flow: SchoolAuthFlow, remember: Boolean) =
        flow.login("SENTINEL-user", "SENTINEL-p&ss+%é".toCharArray(), remember, saveCredentials = false) as AuthResult.Challenge

    /** What the user does: the password, then the second proposed answer. */
    private suspend fun signIn(flow: SchoolAuthFlow, remember: Boolean): AuthResult = flow.verify(ask(flow, remember).challengeId, 1)

    // --- Enrolment ----------------------------------------------------------------------------

    @Test fun `with the opt-in, a provider that requires the top-level proof enrols the device, then renews it`() = runTest {
        provider { enrol(it) }
        val result = signIn(flow(), remember = true) as AuthResult.Authenticated
        assertTrue(result.remembered)
        assertTrue(result.secondFactor)
        assertEquals(DeviceAccessFinding.ISSUED, result.deviceAccess)

        val first = logins().first().json()
        assertEquals("the first login does not move", COMMON + "fa" + "sesouvenirdemoi", first.fields())
        assertEquals(0, first.getJSONArray("fa").length())
        assertEquals("the proof is sent once", 1, logins().count { it.json().hasProof() })
        val stored = vault.read()!!
        assertEquals("SENTINEL-access", stored.session.remembered!!.accessToken)
        assertEquals("SENTINEL-device", stored.session.remembered!!.deviceId)
        listOf("SENTINEL-cn", "SENTINEL-cv").forEach { assertFalse("the proof is never stored", SessionCodec.encode(stored).contains(it)) }

        server.handler = { request ->
            when {
                request.isBootstrap() -> gtkBootstrap()
                request.isLogin() -> reply(studentAccount(access = "SENTINEL-access-2"), "X-Token" to "SENTINEL-session-2")
                request.headers["X-Token"] == "SENTINEL-session-2" -> reply(JSONObject().put("code", 200).put("data", JSONObject()))
                else -> reply(code(525))
            }
        }
        EcoleDirecteSessionClient(server, vault, clock = { now }).grades()
        val renewal = server.renewals().single().json()
        assertEquals("the renewal does not move", COMMON + "typeCompte" + "accesstoken", renewal.fields())
        assertEquals("SENTINEL-access", renewal.getString("accesstoken"))
        assertEquals("SENTINEL-access-2", vault.read()!!.session.remembered!!.accessToken)
    }

    // --- Opt-out ------------------------------------------------------------------------------

    @Test fun `without the opt-in, the answer and the final login keep their previous form and no access is kept`() = runTest {
        provider { reply(studentAccount(access = "SENTINEL-access"), "X-Token" to "SENTINEL-session") }
        val result = signIn(flow(), remember = false) as AuthResult.Authenticated
        assertEquals(DeviceAccessFinding.NOT_REQUESTED, result.deviceAccess)
        assertNull(vault.read()!!.session.remembered)

        val answer = answers().single().json()
        assertEquals(setOf("choix"), answer.fields())
        assertEquals(b64("SENTINEL-b"), answer.getString("choix"))
        val bodies = logins().map { it.json() }
        assertEquals(2, bodies.size)
        bodies.forEach {
            assertEquals(COMMON + "fa", it.fields())
            assertEquals("", it.getString("uuid"))
        }
        assertEquals(listOf(0, 1), bodies.map { it.getJSONArray("fa").length() })
        val proof = bodies.last().getJSONArray("fa").getJSONObject(0)
        assertEquals(setOf("cn", "cv", "uniq"), proof.fields())
        assertEquals(cn, proof.getString("cn"))
        assertEquals(cv, proof.getString("cv"))
        assertFalse(proof.getBoolean("uniq"))
        assertEquals("SENTINEL-answer", logins().last().headers["2FA-Token"])
    }

    // --- Refusal ------------------------------------------------------------------------------

    @Test fun `a refused or lost final login ends the attempt, without another form or submission`() = runTest {
        endsThere("code 505", AuthFailureKind.MFA_REJECTED) { reply(code(505)) }
        endsThere("verification asked again", AuthFailureKind.MFA_REJECTED) { reply(code(250), "2FA-Token" to "SENTINEL-2fa-again") }
        endsThere("HTTP 403", AuthFailureKind.PROVIDER_REFUSED) { reply(null, status = 403) }
        endsThere("HTTP 503", AuthFailureKind.PROVIDER_UNAVAILABLE) { reply(null, status = 503) }
        endsThere("unreadable reply", AuthFailureKind.MFA_EXPIRED) { EdResponse(200, emptyMap(), "<html>maintenance</html>") }
        endsThere("lost reply", AuthFailureKind.MFA_EXPIRED) { throw SocketTimeoutException("Read timed out") }
    }

    private suspend fun endsThere(case: String, expected: AuthFailureKind, finalReply: () -> EdResponse) {
        server.seen.clear()
        provider { finalReply() }
        val flow = flow()
        val asked = ask(flow, remember = true)
        assertEquals(case, expected, (flow.verify(asked.challengeId, 1) as AuthResult.Failure).kind)
        assertEquals("$case, one answer", 1, answers().size)
        assertEquals("$case, one proof", 1, logins().count { it.json().hasProof() })
        assertEquals("$case, in the top-level form", ENROLMENT, logins().last().json().fields())
        // Bootstrap, first login, question, answer, bootstrap, final login.
        assertEquals(case, 6, server.seen.size)
        assertEquals(case, AuthFailureKind.MFA_EXPIRED, (flow.verify(asked.challengeId, 1) as AuthResult.Failure).kind)
        assertEquals("$case, nothing leaves afterwards", 6, server.seen.size)
        assertNull(case, vault.read())
    }

    // --- Journal ------------------------------------------------------------------------------

    @Test fun `the journal names the form of the proof, holds no value and changes no request`() = runTest {
        fun sent() = server.seen.map { Triple(it.url, it.headers, it.form) }
        provider { enrol(it) }
        assertTrue(signIn(flow(), remember = true) is AuthResult.Authenticated)
        val untraced = sent()
        server.seen.clear()
        val journal = DiagnosticJournal(clock = { now }) { File(folder.root, "diagnostic") }.apply { enable() }
        assertTrue(signIn(flow(journal), remember = true) is AuthResult.Authenticated)
        assertEquals(untraced, sent())

        val request = journal.entries().single { it.step == DiagnosticStep.FINAL_LOGIN_REQUEST }
        assertEquals(SHAPE_1_1_3 - LoginFact.PROOF_PRESENT + LoginFact.PROOF_ROOT, LoginFact.of(request.facts!!).toSet())
        val lines = File(folder.root, "diagnostic/journal.log").readLines()
        val report = DiagnosticPresenter.text("", journal.entries())
        assertTrue(report, report.contains("preuve de vérification présente au premier niveau"))
        val written = lines.joinToString("\n") + report
        listOf("SENTINEL", b64("SENTINEL").take(10), "p&ss", "camille", "4242", "ecoledirecte.com").forEach {
            assertFalse(it, written.contains(it, ignoreCase = true))
        }
        val grammar = Regex("\\d+ [a-z_]+( [a-z]=[a-z0-9_]+)*")
        lines.forEach { assertTrue(it, grammar.matches(it)) }
    }

    @Test fun `the proof is either at the top level, in fa or ambiguous, and always one fact`() {
        val proofs = LoginFact.entries.filter { it.name.startsWith("PROOF_") } - setOf(LoginFact.PROOF_HEADER_PRESENT, LoginFact.PROOF_HEADER_ABSENT)
        val cases = listOf(
            // Read as before.
            """{"fa":[]}""" to LoginFact.PROOF_NONE,
            """{"fa":[{"cn":"x","cv":"y","uniq":false}]}""" to LoginFact.PROOF_PRESENT,
            """{"fa":[{"cn":"x"}]}""" to LoginFact.PROOF_PARTIAL,
            """{"fa":{}}""" to LoginFact.PROOF_ODD,
            "{}" to LoginFact.PROOF_ODD,
            // New.
            """{"cn":"x","cv":"y"}""" to LoginFact.PROOF_ROOT,
            """{"cn":"x"}""" to LoginFact.PROOF_ROOT_PARTIAL,
            """{"cn":"x","cv":""}""" to LoginFact.PROOF_ROOT_PARTIAL,
            """{"cn":null,"cv":"y"}""" to LoginFact.PROOF_ROOT_PARTIAL,
            """{"cn":12,"cv":"y"}""" to LoginFact.PROOF_ROOT_PARTIAL,
            """{"cn":"x","cv":"y","fa":[{"cn":"x","cv":"y"}]}""" to LoginFact.PROOF_AMBIGUOUS,
            """{"cn":"x","cv":"y","fa":[]}""" to LoginFact.PROOF_AMBIGUOUS,
            """{"cn":"x","cv":"y","fa":null}""" to LoginFact.PROOF_AMBIGUOUS,
            """{"cv":"y","fa":[{"cn":"x","cv":"y"}]}""" to LoginFact.PROOF_AMBIGUOUS,
        )
        for ((json, expected) in cases) {
            val facts = LoginTrace.request(EdRequest(EcoleDirecteProtocol.loginUrl(), "POST", emptyMap(), "data=$json", 1)).facts
            assertEquals(json, listOf(expected), facts.filter { it in proofs })
        }
    }

    @Test fun `a line written by 1_1_3 keeps its bits and its wording`() {
        val line = "$now final_login_request s=448909"
        val entry = DiagnosticCodec.decode(line)!!
        assertEquals(SHAPE_1_1_3, LoginFact.of(entry.facts!!).toSet())
        assertEquals(line, DiagnosticCodec.encode(entry))
        assertTrue(DiagnosticPresenter.line(entry).contains("uuid identique au premier envoi, preuve de vérification présente dans fa, en-tête 2FA-Token présent"))
        assertEquals(
            listOf(18, 19, 20, 21),
            listOf(LoginFact.PROOF_PRESENT, LoginFact.PROOF_NONE, LoginFact.PROOF_PARTIAL, LoginFact.PROOF_ODD).map { it.bit },
        )
    }

    private companion object {
        val COMMON = setOf("identifiant", "motdepasse", "isReLogin", "uuid")
        val ENROLMENT = COMMON + "sesouvenirdemoi" + "cn" + "cv"

        /** What 1.1.3 noted for the final login of the real report. */
        val SHAPE_1_1_3 = setOf(
            LoginFact.BODY_FORM, LoginFact.REMEMBER_TRUE, LoginFact.RELOGIN_FALSE, LoginFact.DEVICE_PRESENT,
            LoginFact.DEVICE_SAME, LoginFact.PROOF_PRESENT, LoginFact.PROOF_HEADER_PRESENT,
        )
    }
}
