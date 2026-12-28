package uk.nathanwhite.betasapiens.data.remote

import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Connexion réussie, sans accès d'appareil": what the client keeps, refuses and reports. Synthetic replies only. */
class DeviceAccessTest {
    private val password = "s3cret-pass"
    private val student = 4242L
    private val server = FakeEcoleDirecte()
    private val vault = InMemoryVault()
    private val events = mutableListOf<SessionEvent>()

    private fun JSONObject.holding(access: Any?) = apply { if (access != null) put("accessToken", access) }

    private fun own(access: Any? = null) = JSONObject().put("id", student).put("typeCompte", "E")
        .put("prenom", "Camille").put("nom", "Essai").put("profile", JSONObject()).holding(access)

    private fun family(access: Any? = null, child: Long = student) = JSONObject().put("id", 900).put("typeCompte", "1")
        .put("profile", JSONObject().put("eleves", JSONArray().put(JSONObject().put("id", child).put("prenom", "Camille").put("nom", "Essai"))))
        .holding(access)

    private fun signedIn(vararg accounts: JSONObject) =
        JSONObject().put("code", 200).put("data", JSONObject().put("accounts", JSONArray(accounts.toList())))

    private fun provider(secondFactor: Boolean, vararg accounts: JSONObject) {
        server.handler = { request ->
            when {
                request.isBootstrap() -> gtkBootstrap()
                request.isLogin() && secondFactor && !request.json().hasProof() -> reply(code(250), "2FA-Token" to "2fa-start")
                request.isLogin() -> reply(signedIn(*accounts), "X-Token" to "token-session-1")
                request.query().contains("verbe=get") -> reply(JSONObject().put("code", 200).put("data", JSONObject()
                    .put("question", b64("Ville ?")).put("propositions", JSONArray(listOf(b64("Lyon"), b64("Lille"))))))
                else -> reply(JSONObject().put("code", 200).put("data", JSONObject().put("cn", "cn-value").put("cv", "cv-value")))
            }
        }
    }

    private suspend fun signIn(remember: Boolean = true): AuthResult.Authenticated {
        val flow = SchoolAuthFlow(
            EcoleDirecteAuthenticator(server), vault, FakeAccount(fence = AccountFence.fingerprint(student)), FakeCredentials(),
            journal = SessionJournal { event, _ -> events += event },
        )
        val first = flow.login("camille", password.toCharArray(), remember, saveCredentials = false)
        return (if (first is AuthResult.Challenge) flow.verify(first.challengeId, 0) else first) as AuthResult.Authenticated
    }

    private suspend fun remembered() = vault.read()!!.session.remembered

    private fun lookup(vararg accounts: JSONObject, type: String? = null) = EcoleDirecteProtocol.deviceAccess(signedIn(*accounts), student, type)

    // --- Accounts of one reply ----------------------------------------------------------------

    /** Reproduced fault: the student's own account came first without access and hid the family one. */
    @Test fun `a mixed reply keeps the access of the family account that lists the student`() = runTest {
        for (secondFactor in listOf(false, true)) for (empty in listOf(null, "", JSONObject.NULL)) {
            provider(secondFactor, own(empty), family("access-family"))
            val result = signIn()
            assertTrue("2FA=$secondFactor, own=$empty", result.remembered)
            assertEquals(DeviceAccessFinding.ISSUED, result.deviceAccess)
            assertEquals("access-family", remembered()!!.accessToken)
            assertEquals("the access travels with the type of its own account", "1", remembered()!!.accountType)
            assertEquals(student, vault.read()!!.session.studentId)
            assertEquals(SessionEvent.SIGNED_IN, events.last())
        }
    }

    @Test fun `the student's own access still comes first, whatever the order`() {
        for (accounts in listOf(arrayOf(own("access-own"), family("access-family")), arrayOf(family("access-family"), own("access-own")))) {
            val access = lookup(*accounts).access!!
            assertEquals("access-own", access.token)
            assertEquals("E", access.accountType)
        }
        assertEquals("a repeated account does not hide its access", "access-own", lookup(own(), own("access-own")).access!!.token)
    }

    @Test fun `an access held by an account that does not cover the student is never used`() = runTest {
        provider(secondFactor = false, own(), family("access-of-someone-else", child = 7777))
        val result = signIn()
        assertFalse(result.remembered)
        assertEquals(DeviceAccessFinding.OTHER_ACCOUNT, result.deviceAccess)
        assertNull(remembered())
        assertEquals(SessionEvent.SIGNED_IN_ACCESS_UNUSABLE, events.last())
    }

    @Test fun `each unusable reply has its own category`() {
        assertEquals(DeviceAccessFinding.ABSENT, lookup(own()).finding)
        assertEquals(DeviceAccessFinding.ABSENT, lookup(own("")).finding)
        assertEquals(DeviceAccessFinding.ABSENT, lookup(own(JSONObject.NULL), family()).finding)
        assertEquals(DeviceAccessFinding.OVERSIZED, lookup(own("a".repeat(8_193))).finding)
        assertEquals(DeviceAccessFinding.UNREADABLE, lookup(own(12345)).finding)
        assertEquals(DeviceAccessFinding.ABSENT, EcoleDirecteProtocol.deviceAccess(JSONObject().put("code", 200), student).finding)
        assertFalse(lookup(own("access-secret")).toString().contains("access-secret"))
    }

    // --- Request, opt-out and refusal ---------------------------------------------------------

    @Test fun `the choice and the same device id travel in both logins around a verification`() = runTest {
        provider(secondFactor = true, own("access-own"))
        assertTrue(signIn().secondFactor)
        val logins = server.posts("/v3/login.awp").map { it.json() }
        assertEquals(2, logins.size)
        logins.forEach {
            assertTrue(it.getBoolean("sesouvenirdemoi"))
            assertEquals("device-1", it.getString("uuid"))
        }
        assertEquals("device-1", remembered()!!.deviceId)
    }

    @Test fun `without the opt-in nothing is asked, and an access sent anyway is not kept`() = runTest {
        for (secondFactor in listOf(false, true)) {
            server.seen.clear()
            provider(secondFactor, own("access-own"))
            val result = signIn(remember = false)
            assertEquals(DeviceAccessFinding.NOT_REQUESTED, result.deviceAccess)
            assertNull(remembered())
            assertEquals(SessionEvent.SIGNED_IN_NOT_REMEMBERED, events.last())
            server.posts("/v3/login.awp").map { it.json() }.forEach {
                assertFalse(it.has("sesouvenirdemoi"))
                assertEquals("", it.getString("uuid"))
            }
        }
    }

    @Test fun `an access the provider does not give is said, never compensated by another submission`() = runTest {
        for (secondFactor in listOf(false, true)) {
            server.seen.clear()
            provider(secondFactor, own())
            val result = signIn()
            assertEquals(DeviceAccessFinding.ABSENT, result.deviceAccess)
            assertEquals("token-session-1", vault.read()!!.session.xToken)
            assertEquals(SessionEvent.SIGNED_IN_ACCESS_ABSENT, events.last())
            assertEquals(if (secondFactor) 2 else 1, server.posts("/v3/login.awp").size)
            assertEquals(if (secondFactor) 1 else 0, server.posts("doubleauth.awp").count { it.query().contains("verbe=post") })
        }
    }

    // --- Restart and renewal ------------------------------------------------------------------

    @Test fun `after a restart a family access is renewed as such and replaced by its own successor`() = runTest {
        provider(secondFactor = true, own(), family("access-family-1"))
        signIn()
        val afterSignIn = server.seen.size

        server.handler = { request ->
            when {
                request.isBootstrap() -> gtkBootstrap()
                request.isLogin() -> reply(signedIn(own("access-own"), family("access-family-2")), "X-Token" to "token-session-2")
                request.headers["X-Token"] == "token-session-2" -> reply(JSONObject().put("code", 200).put("data", JSONObject()))
                else -> reply(code(525))
            }
        }
        EcoleDirecteSessionClient(server, vault).grades()

        val renewal = server.renewals().single().json()
        assertEquals("access-family-1", renewal.getString("accesstoken"))
        assertEquals("1", renewal.getString("typeCompte"))
        assertEquals("device-1", renewal.getString("uuid"))
        assertEquals("access-family-2", remembered()!!.accessToken)
        assertEquals("1", remembered()!!.accountType)
        assertTrue(server.seen.drop(afterSignIn).none { it.form.orEmpty().contains(password) })
    }

    @Test fun `a renewed access without published type keeps the known type`() {
        val known = RememberedDevice("camille", "device-1", "access-1", "1")
        val untyped = family("access-2").apply { remove("typeCompte") }
        val next = known.withAccess(lookup(untyped, type = "1").access!!)
        assertEquals("access-2", next.accessToken)
        assertEquals("1", next.accountType)
    }
}
