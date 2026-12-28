package uk.nathanwhite.betasapiens.data.remote

import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class DirectLifecycleRegressionTest {
    private class Vault(var value: StoredSession?) : SessionVault {
        override suspend fun read() = value
        override suspend fun replace(next: StoredSession?) { value = next }
        override suspend fun swapIf(expected: SessionStamp, next: StoredSession?): Boolean {
            if (value?.stamp != expected) return false
            value = next
            return true
        }
    }
    private fun active() = StoredSession(SessionStamp("qp", 0), DirectSession(51, "Élève fictif", "synthetic-session-v1", "", null), null)
    private val date = LocalDate.of(2026, 12, 7)

    @Test fun successfulRenewalWithoutNewAccessCredentialKeepsTheExistingCredential() = runBlocking {
        val initial = active()
        val vault = Vault(StoredSession(initial.stamp, initial.session.rotated(initial.session.xToken, "",
            RememberedDevice("test-student", "test-device", "existing-provider-credential")), null))
        val client = EcoleDirecteSessionClient(EdTransport { req ->
            when {
                req.method == "GET" -> EdResponse(200, mapOf("Set-Cookie" to listOf("GTK=synthetic-cookie; Path=/; Secure")), "")
                req.url.contains("login.awp?") -> EdResponse(200, mapOf("X-Token" to listOf("synthetic-session-v2")), """{"code":200,"data":{"accounts":[{"id":51,"typeCompte":"E"}]}}""")
                req.headers["X-Token"] == "synthetic-session-v2" -> EdResponse(200, emptyMap(), """{"code":200,"data":{"notes":[],"periodes":[]}}""")
                else -> EdResponse(200, emptyMap(), """{"code":520}""")
            }
        }, vault)
        assertEquals(200, client.grades().getInt("code"))
        assertEquals("existing-provider-credential", vault.read()?.session?.remembered?.accessToken)
    }

    @Test fun rotatedTokenFromRefusedHomeworkDayIsUsedForNextDay() = runBlocking {
        val vault = Vault(active())
        val seen = mutableListOf<String?>()
        val client = EcoleDirecteSessionClient(EdTransport { req ->
            seen.add(req.headers["X-Token"])
            when {
                req.url.contains("cahierdetexte.awp?") -> EdResponse(200, emptyMap(), """{"code":200,"data":{"2026-12-07":[],"2026-12-08":[]}}""")
                req.url.contains("2026-12-07.awp?") -> EdResponse(200, mapOf("X-Token" to listOf("synthetic-session-v2")), """{"code":210,"message":"Détail indisponible"}""")
                req.url.contains("2026-12-08.awp?") -> EdResponse(200, emptyMap(), """{"code":200,"data":[]}""")
                else -> error("unexpected authorized read")
            }
        }, vault)
        assertEquals(1, client.homework(date).getJSONArray("details").length())
        assertEquals(listOf("synthetic-session-v1", "synthetic-session-v1", "synthetic-session-v2"), seen)
    }

    @Test fun rateLimitStopsRemainingHomeworkRequestsAndRetainsSession() = runBlocking {
        val vault = Vault(active())
        val seen = mutableListOf<String>()
        val client = EcoleDirecteSessionClient(EdTransport { req ->
            seen.add(req.url)
            when {
                req.url.contains("cahierdetexte.awp?") -> EdResponse(200, emptyMap(), """{"code":200,"data":{"2026-12-07":[],"2026-12-08":[]}}""")
                else -> EdResponse(429, emptyMap(), "")
            }
        }, vault)
        val failed = runCatching { client.homework(date) }.exceptionOrNull() as? ApiException
        assertEquals(429, failed?.statusCode)
        assertEquals(2, seen.size)
        assertEquals("synthetic-session-v1", vault.read()?.session?.xToken)
    }

    @Test fun successfulSignInWithoutPasswordOptInForgetsOldPassword() = runBlocking {
        val account = object : AccountState {
            override suspend fun fence() = AccountFence.fingerprint(51)
            override suspend fun deviceId() = "test-device"
            override suspend fun completeLogin(at: Long, secondFactor: Boolean, fence: String) = Unit
        }
        var retained = true
        val credentials = object : CredentialVault {
            override suspend fun save(identifier: String, password: CharArray) { retained = true }
            override suspend fun load(): SavedCredentials? = null
            override suspend fun forget() { retained = false }
        }
        val auth = EcoleDirecteAuthenticator(EdTransport { req ->
            if (req.method == "GET") EdResponse(200, mapOf("Set-Cookie" to listOf("GTK=synthetic-cookie; Path=/; Secure")), "")
            else EdResponse(200, mapOf("X-Token" to listOf("synthetic-session-v2")), """{"code":200,"data":{"accounts":[{"id":51,"typeCompte":"E","prenom":"Fixture"}]}}""")
        })
        val flow = SchoolAuthFlow(auth, Vault(null), account, credentials)
        val result = flow.login("test-student", "not-a-real-password".toCharArray(), false, false)
        assertTrue(result is AuthResult.Authenticated)
        assertFalse(retained)
    }
}
