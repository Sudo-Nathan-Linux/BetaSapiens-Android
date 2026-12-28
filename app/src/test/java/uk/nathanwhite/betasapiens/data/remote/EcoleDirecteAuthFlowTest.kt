package uk.nathanwhite.betasapiens.data.remote

import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Direct sign-in against a scripted provider: official flow, 2FA, refusals and binding. */
class EcoleDirecteAuthFlowTest {
    private val password = "s3cret-pass"
    private val server = FakeEcoleDirecte()
    private val vault = InMemoryVault()
    private var epochs = 0

    private fun flow(account: FakeAccount = FakeAccount(), credentials: FakeCredentials = FakeCredentials()) =
        SchoolAuthFlow(EcoleDirecteAuthenticator(server, clock = { 1_000L }, newId = { "challenge-${server.seen.size}" }), vault, account, credentials,
            clock = { 1_000L }, newEpoch = { "epoch-${++epochs}" })

    /** ÉcoleDirecte answering the plain login with [loginReply]. */
    private fun plainLogin(loginReply: () -> EdResponse) {
        server.handler = { request ->
            when {
                request.isBootstrap() -> gtkBootstrap()
                request.isLogin() -> loginReply()
                else -> error("unexpected ${request.path()}")
            }
        }
    }

    @Test fun `official flow without second factor stores a bound session and wipes the password`() = runTest {
        plainLogin { reply(studentAccount(access = null), "X-Token" to "token-session-1") }
        val account = FakeAccount()
        val typed = password.toCharArray()
        val result = flow(account).login("  camille.essai ", typed, rememberDevice = false, saveCredentials = false)

        assertEquals(AuthResult.Authenticated("Camille Essai", remembered = false, secondFactor = false), result)
        assertTrue("the caller's buffer is wiped", typed.all { it == '\u0000' })
        val stored = vault.read()!!
        assertEquals("token-session-1", stored.session.xToken)
        assertEquals(4242L, stored.session.studentId)
        assertNull(stored.session.remembered)
        assertEquals(AccountFence.fingerprint(4242), account.fence)

        val (bootstrap, login) = server.seen
        assertTrue(bootstrap.isBootstrap())
        assertEquals("gtk-cookie-1", login.headers["X-GTK"])
        assertEquals("GTK=gtk-cookie-1", login.headers["Cookie"])
        val body = login.json()
        assertEquals("camille.essai", body.getString("identifiant"))
        assertEquals(password, body.getString("motdepasse"))
        assertEquals("", body.getString("uuid"))
        assertFalse(body.has("sesouvenirdemoi"))
        assertEquals(0, body.getJSONArray("fa").length())
    }

    @Test fun `stay signed in sends the stable device id and keeps the provider access credential`() = runTest {
        plainLogin { reply(studentAccount(access = "access-1"), "X-Token" to "token-session-1") }
        val result = flow().login("camille", password.toCharArray(), rememberDevice = true, saveCredentials = false) as AuthResult.Authenticated
        assertTrue(result.remembered)
        val body = server.seen.last().json()
        assertEquals("device-1", body.getString("uuid"))
        assertTrue(body.getBoolean("sesouvenirdemoi"))
        assertEquals("access-1", vault.read()!!.session.remembered!!.accessToken)
    }

    @Test fun `invalid credentials are named as such and never overwrite saved identifiers`() = runTest {
        plainLogin { reply(code(505, "Identifiant et/ou mot de passe invalide !")) }
        val credentials = FakeCredentials(initial = "ancien" to "ancien-mdp")
        val result = flow(credentials = credentials).login("camille", password.toCharArray(), rememberDevice = false, saveCredentials = true) as AuthResult.Failure
        assertEquals(AuthFailureKind.INVALID_CREDENTIALS, result.kind)
        assertEquals("ancien" to "ancien-mdp", credentials.stored)
        assertEquals(0, credentials.saves)
        assertNull(vault.read())
    }

    @Test fun `saved identifiers are written only after a successful opt-in sign-in`() = runTest {
        plainLogin { reply(studentAccount(), "X-Token" to "token-session-1") }
        val credentials = FakeCredentials()
        flow(credentials = credentials).login("camille", password.toCharArray(), rememberDevice = false, saveCredentials = false)
        assertNull("no opt-in, nothing kept", credentials.stored)
        flow(credentials = credentials).login("camille", password.toCharArray(), rememberDevice = false, saveCredentials = true)
        assertEquals("camille" to password, credentials.stored)
    }

    @Test fun `a network failure is reported as such and the credentials are sent at most once`() = runTest {
        server.handler = { request -> if (request.isBootstrap()) gtkBootstrap() else throw SocketTimeoutException("Read timed out from /192.0.2.4") }
        val result = flow().login("camille", password.toCharArray(), rememberDevice = false, saveCredentials = false) as AuthResult.Failure
        assertEquals(AuthFailureKind.NETWORK, result.kind)
        assertFalse(result.message.contains("192.0.2.4"))
        assertEquals(1, server.posts("/v3/login.awp").size)
    }

    @Test fun `offline device is a network failure, not a provider verdict`() = runTest {
        server.handler = { throw UnknownHostException("api.ecoledirecte.com") }
        val result = flow().login("camille", password.toCharArray(), rememberDevice = false, saveCredentials = false) as AuthResult.Failure
        assertEquals(AuthFailureKind.NETWORK, result.kind)
        assertEquals(1, server.seen.size)
    }

    @Test fun `an access refusal by the provider is surfaced safely`() = runTest {
        server.handler = { reply(null, status = 403) }
        val result = flow().login("camille", password.toCharArray(), rememberDevice = false, saveCredentials = false) as AuthResult.Failure
        assertEquals(AuthFailureKind.PROVIDER_REFUSED, result.kind)
        assertTrue(result.message.contains("403"))
        assertEquals("nothing else is attempted", 1, server.seen.size)
        assertNull(vault.read())
    }

    @Test fun `an unreadable provider reply is not mistaken for wrong credentials`() = runTest {
        plainLogin { EdResponse(200, emptyMap(), "<html>maintenance</html>") }
        val result = flow().login("camille", password.toCharArray(), rememberDevice = false, saveCredentials = false) as AuthResult.Failure
        assertEquals(AuthFailureKind.PROVIDER_UNAVAILABLE, result.kind)
    }

    @Test fun `a redirect is never followed`() = runTest {
        plainLogin { EdResponse(302, mapOf("Location" to listOf("https://elsewhere.example/")), "") }
        val result = flow().login("camille", password.toCharArray(), rememberDevice = false, saveCredentials = false) as AuthResult.Failure
        assertTrue(server.seen.none { !it.url.startsWith("https://api.ecoledirecte.com/v3/") })
        assertTrue(result.kind != AuthFailureKind.INVALID_CREDENTIALS)
    }

    // --- Second factor ---------------------------------------------------------------------

    private val question = "Quel est le prénom de ton professeur principal ?"
    private val choices = listOf("Aurélie", "Bruno", "Chloé")

    /** Provider requiring a second factor; [answer] scripts the doubleauth post. */
    private fun secondFactor(answer: (EdRequest) -> EdResponse, finalLogin: () -> EdResponse = { reply(studentAccount(), "X-Token" to "token-after-2fa", "2FA-Token" to "2fa-final") }) {
        server.handler = { request ->
            when {
                request.isBootstrap() -> gtkBootstrap()
                request.isLogin() && request.json().getJSONArray("fa").length() == 0 -> reply(code(250), "2FA-Token" to "2fa-start")
                request.isLogin() -> finalLogin()
                request.path().endsWith("doubleauth.awp") && request.query().contains("verbe=get") -> reply(
                    JSONObject().put("code", 200).put("data", JSONObject().put("question", b64(question)).put("propositions", JSONArray(choices.map(::b64)))),
                    "2FA-Token" to "2fa-question",
                )
                request.path().endsWith("doubleauth.awp") -> answer(request)
                else -> error("unexpected ${request.path()}")
            }
        }
    }

    @Test fun `second factor shows the provider question and sends one human answer`() = runTest {
        secondFactor(answer = { reply(JSONObject().put("code", 200).put("data", JSONObject().put("cn", "cn-value").put("cv", "cv-value")), "2FA-Token" to "2fa-answer") })
        val credentials = FakeCredentials()
        val auth = flow(credentials = credentials)
        val challenge = auth.login("camille", password.toCharArray(), rememberDevice = false, saveCredentials = true) as AuthResult.Challenge
        assertEquals(question, challenge.question)
        assertEquals(choices, challenge.choices)
        assertNull("nothing stored while the verification is pending", vault.read())
        assertNull(credentials.stored)
        assertEquals("2fa-start", server.posts("doubleauth.awp").single().headers["2FA-Token"])

        val result = auth.verify(challenge.challengeId, 1)
        assertEquals(AuthResult.Authenticated("Camille Essai", remembered = false, secondFactor = true), result)

        val answer = server.posts("doubleauth.awp").last()
        assertEquals(b64("Bruno"), answer.json().getString("choix"))
        assertEquals("2fa-question", answer.headers["2FA-Token"])
        val final = server.posts("/v3/login.awp").last()
        val factor = final.json().getJSONArray("fa").getJSONObject(0)
        assertEquals("cn-value", factor.getString("cn"))
        assertEquals("cv-value", factor.getString("cv"))
        assertFalse(factor.getBoolean("uniq"))
        assertEquals("2fa-answer", final.headers["2FA-Token"])
        assertEquals("a fresh GTK is fetched before the final login", 2, server.seen.count { it.isBootstrap() })
        assertEquals("token-after-2fa", vault.read()!!.session.xToken)
        assertEquals("camille" to password, credentials.stored)
        assertFalse("the factor is never persisted", vault.read().toString().contains("cv-value"))
    }

    @Test fun `a challenge accepts exactly one answer`() = runTest {
        secondFactor(answer = { reply(JSONObject().put("code", 200).put("data", JSONObject().put("cn", "cn").put("cv", "cv"))) })
        val auth = flow()
        val challenge = auth.login("camille", password.toCharArray(), rememberDevice = false, saveCredentials = false) as AuthResult.Challenge
        auth.verify(challenge.challengeId, 0)
        val before = server.seen.size
        val again = auth.verify(challenge.challengeId, 0) as AuthResult.Failure
        assertEquals(AuthFailureKind.MFA_EXPIRED, again.kind)
        assertEquals("no request for a consumed challenge", before, server.seen.size)
    }

    @Test fun `an ambiguous verification is never replayed`() = runTest {
        secondFactor(answer = { throw SocketTimeoutException("Read timed out") })
        val auth = flow()
        val challenge = auth.login("camille", password.toCharArray(), rememberDevice = false, saveCredentials = true) as AuthResult.Challenge
        val result = auth.verify(challenge.challengeId, 2) as AuthResult.Failure
        assertEquals(AuthFailureKind.MFA_EXPIRED, result.kind)
        assertTrue(result.message.contains("jamais renvoyée"))
        val retry = auth.verify(challenge.challengeId, 2) as AuthResult.Failure
        assertEquals(AuthFailureKind.MFA_EXPIRED, retry.kind)
        assertEquals("the answer left exactly once", 1, server.posts("doubleauth.awp").count { it.query().contains("verbe=post") })
        assertEquals("no final login after an ambiguous answer", 1, server.posts("/v3/login.awp").size)
        assertNull(vault.read())
    }

    @Test fun `a refused answer ends the attempt without a final login`() = runTest {
        secondFactor(answer = { reply(code(520, "Réponse incorrecte")) })
        val auth = flow()
        val challenge = auth.login("camille", password.toCharArray(), rememberDevice = false, saveCredentials = false) as AuthResult.Challenge
        val result = auth.verify(challenge.challengeId, 0) as AuthResult.Failure
        assertEquals(AuthFailureKind.MFA_REJECTED, result.kind)
        assertEquals(1, server.posts("/v3/login.awp").size)
    }

    @Test fun `an out-of-range choice keeps the challenge open and sends nothing`() = runTest {
        secondFactor(answer = { error("must not be called") })
        val auth = flow()
        val challenge = auth.login("camille", password.toCharArray(), rememberDevice = false, saveCredentials = false) as AuthResult.Challenge
        val before = server.seen.size
        assertEquals(AuthFailureKind.LOCAL, (auth.verify(challenge.challengeId, 9) as AuthResult.Failure).kind)
        assertEquals(before, server.seen.size)
    }

    @Test fun `an authenticator-app second factor is explicitly unsupported`() = runTest {
        plainLogin { reply(JSONObject().put("code", 250).put("data", JSONObject().put("totp", true)), "2FA-Token" to "2fa") }
        val result = flow().login("camille", password.toCharArray(), rememberDevice = false, saveCredentials = false) as AuthResult.Failure
        assertEquals(AuthFailureKind.MFA_UNSUPPORTED, result.kind)
    }

    @Test fun `a garbled question is refused instead of shown half-decoded`() = runTest {
        server.handler = { request ->
            when {
                request.isBootstrap() -> gtkBootstrap()
                request.isLogin() -> reply(code(250), "2FA-Token" to "2fa")
                else -> reply(JSONObject().put("code", 200).put("data", JSONObject().put("question", b64(question)).put("propositions", JSONArray(listOf(b64("Lyon"), "%%%")))))
            }
        }
        val result = flow().login("camille", password.toCharArray(), rememberDevice = false, saveCredentials = false) as AuthResult.Failure
        assertEquals(AuthFailureKind.PROVIDER_UNAVAILABLE, result.kind)
    }

    // --- Student binding -------------------------------------------------------------------

    @Test fun `another student cannot open this device's cache without an explicit reset`() = runTest {
        vault.replace(StoredSession(SessionStamp("epoch-old", 3), DirectSession(4242, "Camille", "old-token", "", null), null))
        plainLogin { reply(studentAccount(studentId = 9999), "X-Token" to "intruder-token") }
        val credentials = FakeCredentials()
        val result = flow(FakeAccount(fence = AccountFence.fingerprint(4242)), credentials)
            .login("autre", password.toCharArray(), rememberDevice = false, saveCredentials = true) as AuthResult.Failure
        assertEquals(AuthFailureKind.ACCOUNT_MISMATCH, result.kind)
        assertEquals("old-token", vault.read()!!.session.xToken)
        assertNull(credentials.stored)
    }

    @Test fun `a parent account selects the student already bound to the cache`() {
        val payload = JSONObject().put("code", 200).put("data", JSONObject().put("accounts", JSONArray().put(
            JSONObject().put("id", 1).put("typeCompte", "1").put("profile", JSONObject().put("eleves", JSONArray()
                .put(JSONObject().put("id", 11).put("prenom", "Aîné"))
                .put(JSONObject().put("id", 12).put("prenom", "Cadet")))),
        )))
        assertEquals(11L, EcoleDirecteProtocol.selectStudent(payload)!!.id)
        assertEquals(12L, EcoleDirecteProtocol.selectStudent(payload) { it == 12L }!!.id)
        assertEquals(AccountFence.Decision.SAME, AccountFence.decide(AccountFence.fingerprint(12), 12))
        assertEquals(AccountFence.Decision.BIND, AccountFence.decide(null, 12))
        assertEquals(AccountFence.Decision.MISMATCH, AccountFence.decide(AccountFence.fingerprint(12), 11))
    }

    @Test fun `secrets never appear in logs or string forms`() {
        val session = DirectSession(4242, "Camille", "token-secret", "2fa-secret", RememberedDevice("camille", "device", "access-secret"))
        val text = listOf(session.toString(), session.remembered.toString(), SavedCredentials("camille", "pw".toCharArray()).toString(),
            EdRequest("https://api.ecoledirecte.com/v3/login.awp?v=1", "POST", mapOf("X-Token" to "token-secret"), "data=secret", 1).toString(),
            StoredSession(SessionStamp("e", 1), session, null).toString()).joinToString()
        listOf("token-secret", "2fa-secret", "access-secret", "camille", "pw", "data=secret").forEach { assertFalse(it, text.contains(it)) }
    }

    @Test fun `session codec round-trips without losing the provider credential`() {
        val stored = StoredSession(SessionStamp("e", 7), DirectSession(4242, "Camille", "tok", "2fa", RememberedDevice("id", "dev", "acc")), 55L)
        val decoded = SessionCodec.decode(SessionCodec.encode(stored), stored.stamp)!!
        assertEquals("tok", decoded.session.xToken)
        assertEquals("acc", decoded.session.remembered!!.accessToken)
        assertEquals(55L, decoded.renewedAt)
        assertNull(SessionCodec.decode("{\"v\":2}", stored.stamp))
        assertNull(SessionCodec.decode("not json", stored.stamp))
        assertNotNull(SessionCodec.decode(SessionCodec.encode(StoredSession(stored.stamp, DirectSession(1, "", "tok", "", null), null)), stored.stamp))
    }
}
