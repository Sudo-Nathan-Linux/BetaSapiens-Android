package uk.nathanwhite.betasapiens.data.remote

import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Contract of the enrolment candidate: with "Rester connecté", the final login carries the proof at
 * the top level instead of in `fa`. This is an interoperability hypothesis, not a known provider rule.
 * Expected to fail on 1.1.3, on the "pas à la racine" assertion and nowhere else. Synthetic replies only.
 */
class DeviceEnrollmentContractTest {
    // Characters that the `data=` envelope escapes: the proof must arrive exactly as it was issued.
    private val cn = "cn+fixture/="
    private val cv = "cv+fixture/="
    private val server = FakeEcoleDirecte()

    /** Tells the two logins apart by their order, never by the form of the proof under test. */
    private fun provider() {
        server.handler = { request ->
            when {
                request.isBootstrap() -> gtkBootstrap()
                request.isLogin() && server.posts("/v3/login.awp").size == 1 -> reply(code(250), "2FA-Token" to "2fa-start")
                request.isLogin() -> reply(studentAccount(access = null), "X-Token" to "token-session-1")
                request.query().contains("verbe=get") -> reply(JSONObject().put("code", 200).put("data", JSONObject()
                    .put("question", b64("Ville ?")).put("propositions", JSONArray(listOf(b64("Lyon"), b64("Lille"))))))
                else -> reply(JSONObject().put("code", 200).put("data", JSONObject().put("cn", cn).put("cv", cv)), "2FA-Token" to "2fa-answer")
            }
        }
    }

    @Test fun `with the opt-in, the final login carries the issued proof at the top level and not in fa`() = runTest {
        provider()
        val flow = SchoolAuthFlow(EcoleDirecteAuthenticator(server), InMemoryVault(), FakeAccount(), FakeCredentials())
        val challenge = flow.login("camille", "s3cret-pass".toCharArray(), rememberDevice = true, saveCredentials = false) as AuthResult.Challenge
        assertEquals("aucun login final avant la réponse humaine", 1, server.posts("/v3/login.awp").size)
        val result = flow.verify(challenge.challengeId, 1)

        // Already true on 1.1.3: a failure up to here is not the expected RED.
        assertTrue("la fixture accepte la connexion", result is AuthResult.Authenticated)
        val answer = server.posts("doubleauth.awp").single { it.query().contains("verbe=post") }
        assertEquals("la réponse choisie par l’utilisateur", b64("Lille"), answer.json().getString("choix"))
        val logins = server.posts("/v3/login.awp")
        assertEquals("un seul login final", 2, logins.size)
        val first = logins.first().json()
        val body = logins.last().json()
        assertEquals("le premier login garde fa vide", 0, first.getJSONArray("fa").length())
        assertEquals("en-tête 2FA-Token du login final", "2fa-answer", logins.last().headers["2FA-Token"])
        assertTrue("sesouvenirdemoi vrai au login final", body.getBoolean("sesouvenirdemoi"))
        assertEquals("uuid du premier login", "device-1", first.getString("uuid"))
        assertEquals("même uuid au login final", "device-1", body.getString("uuid"))

        // The contract under test. Messages give places and names, never the proof.
        assertTrue(
            "Contrat post-2FA (Rester connecté + uuid) : la preuve émise n’est pas à la racine du login final " +
                "[cn racine=${body.has("cn")}, cv racine=${body.has("cv")}, éléments dans fa=${body.optJSONArray("fa")?.length() ?: 0}]",
            body.opt("cn") == cn && body.opt("cv") == cv,
        )
        assertEquals(
            "Contrat post-2FA : la preuve remplace fa, sans double forme ni autre champ ajouté ou retiré",
            setOf("identifiant", "motdepasse", "isReLogin", "uuid", "sesouvenirdemoi", "cn", "cv"),
            body.keys().asSequence().toSet(),
        )
    }
}
