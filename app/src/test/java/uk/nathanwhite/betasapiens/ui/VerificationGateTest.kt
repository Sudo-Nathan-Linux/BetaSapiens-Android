package uk.nathanwhite.betasapiens.ui

import java.net.SocketTimeoutException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.nathanwhite.betasapiens.data.remote.AuthFailureKind
import uk.nathanwhite.betasapiens.data.remote.AuthResult
import uk.nathanwhite.betasapiens.data.remote.EcoleDirecteAuthenticator
import uk.nathanwhite.betasapiens.data.remote.FakeAccount
import uk.nathanwhite.betasapiens.data.remote.FakeCredentials
import uk.nathanwhite.betasapiens.data.remote.FakeEcoleDirecte
import uk.nathanwhite.betasapiens.data.remote.InMemoryVault
import uk.nathanwhite.betasapiens.data.remote.SchoolAuthFlow
import uk.nathanwhite.betasapiens.data.remote.b64
import uk.nathanwhite.betasapiens.data.remote.code
import uk.nathanwhite.betasapiens.data.remote.gtkBootstrap
import uk.nathanwhite.betasapiens.data.remote.isBootstrap
import uk.nathanwhite.betasapiens.data.remote.isLogin
import uk.nathanwhite.betasapiens.data.remote.json
import uk.nathanwhite.betasapiens.data.remote.query
import uk.nathanwhite.betasapiens.data.remote.reply

/** One tap answers the verification: exactly one submission, whatever is tapped or replayed next. */
class VerificationGateTest {
    private val gate = VerificationGate()
    private val challenge = AuthUiState.Challenge("challenge-1", "Ville ?", listOf("Lyon", "Lille"))

    @Test fun `the first tap submits its answer and shows the loading state at once`() {
        assertFalse("nothing is sent by showing the question", challenge.loading)
        val sending = gate.submit(challenge.copy(error = "ancienne erreur"), "challenge-1", 1)!!
        assertTrue(sending.loading)
        assertEquals(1, sending.submitted)
        assertNull(sending.error)
        assertEquals(challenge.choices, sending.choices)
    }

    @Test fun `a second tap is refused even before the screen was redrawn`() {
        assertNotNull(gate.submit(challenge, "challenge-1", 0))
        assertNull("same state object, as in a double tap", gate.submit(challenge, "challenge-1", 0))
        assertNull("nor the other answer", gate.submit(challenge, "challenge-1", 1))
        assertNull(gate.submit(challenge.copy(submitted = 0), "challenge-1", 1))
    }

    @Test fun `simultaneous taps let a single one through`() {
        repeat(50) { round ->
            val state = challenge.copy(id = "challenge-$round")
            val start = CountDownLatch(1)
            val accepted = AtomicInteger()
            val taps = List(4) { index -> thread { start.await(); if (gate.submit(state, state.id, index % 2) != null) accepted.incrementAndGet() } }
            start.countDown()
            taps.forEach { it.join() }
            assertEquals(1, accepted.get())
        }
    }

    @Test fun `a callback of an earlier verification cannot answer the new one, which has its own state`() {
        assertNotNull(gate.submit(challenge, "challenge-1", 0))
        val next = AuthUiState.Challenge("challenge-2", "Sport ?", listOf("Judo", "Tennis"))
        assertFalse(next.loading)
        assertNull(gate.submit(next, "challenge-1", 0))
        assertEquals(1, gate.submit(next, "challenge-2", 1)!!.submitted)
    }

    @Test fun `nothing is submitted outside a verification or for an unknown answer`() {
        assertNull(gate.submit(AuthUiState.LoggedOut(), "challenge-1", 0))
        assertNull(gate.submit(challenge, "challenge-1", 2))
        assertNull(gate.submit(challenge, "challenge-1", -1))
        assertNotNull("a refused tap does not use up the verification", gate.submit(challenge, "challenge-1", 0))
    }

    @Test fun `a local problem, where nothing was sent, lets the user answer again`() {
        val sending = gate.submit(challenge, "challenge-1", 0)!!
        val reopened = gate.reopen(sending, "Choisis une des réponses proposées.")
        assertFalse(reopened.loading)
        assertEquals("Choisis une des réponses proposées.", reopened.error)
        assertNotNull(gate.submit(reopened, "challenge-1", 1))
    }

    /** The whole chain below the screen, with an answer whose outcome is unknown. */
    @Test fun `an ambiguous failure never causes a second post`() = runTest {
        val server = FakeEcoleDirecte()
        server.handler = { request ->
            when {
                request.isBootstrap() -> gtkBootstrap()
                request.isLogin() -> reply(code(250), "2FA-Token" to "2fa-start")
                request.query().contains("verbe=get") -> reply(JSONObject().put("code", 200).put("data", JSONObject()
                    .put("question", b64("Ville ?")).put("propositions", JSONArray(listOf(b64("Lyon"), b64("Lille"))))))
                else -> throw SocketTimeoutException("Read timed out")
            }
        }
        val flow = SchoolAuthFlow(EcoleDirecteAuthenticator(server), InMemoryVault(), FakeAccount(), FakeCredentials())
        val asked = flow.login("camille", "s3cret-pass".toCharArray(), rememberDevice = true, saveCredentials = false) as AuthResult.Challenge
        val state = AuthUiState.Challenge(asked.challengeId, asked.question, asked.choices)

        val results = listOf(1, 1, 0).mapNotNull { index ->
            gate.submit(state, asked.challengeId, index)?.let { flow.verify(asked.challengeId, it.submitted!!) }
        }
        assertEquals(AuthFailureKind.MFA_EXPIRED, (results.single() as AuthResult.Failure).kind)
        // Even a caller that would ignore the gate finds the verification consumed.
        assertEquals(AuthFailureKind.MFA_EXPIRED, (flow.verify(asked.challengeId, 1) as AuthResult.Failure).kind)
        val answers = server.posts("doubleauth.awp").filter { it.query().contains("verbe=post") }
        assertEquals(b64("Lille"), answers.single().json().getString("choix"))
        assertEquals("no final login either", 1, server.posts("/v3/login.awp").size)
    }
}
