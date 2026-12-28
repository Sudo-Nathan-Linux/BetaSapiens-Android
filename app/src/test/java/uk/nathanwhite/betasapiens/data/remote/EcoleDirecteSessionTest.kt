package uk.nathanwhite.betasapiens.data.remote

import java.net.CookieHandler
import java.net.CookieManager
import java.net.SocketTimeoutException
import java.time.LocalDate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reads, X-Token rotation and remembered-device renewal against a scripted, socket-free provider. */
class EcoleDirecteSessionTest {
    private val password = "s3cret-pass"
    private val server = FakeEcoleDirecte()
    private val vault = InMemoryVault()
    @Volatile private var now = 10_000_000L

    private fun client() = EcoleDirecteSessionClient(server, vault, clock = { now })

    /** Provider tokens are opaque strings of at least 8 characters. */
    private fun tok(n: Int) = "token-%04d".format(n)

    private suspend fun storeSession(token: String = tok(1), access: String? = "access-1", renewedAt: Long? = null) {
        val remembered = access?.let { RememberedDevice("camille", "device-1", it) }
        vault.replace(StoredSession(SessionStamp("epoch-1", 0), DirectSession(4242, "Camille", token, "", remembered), renewedAt))
    }

    private fun grades(vararg headers: Pair<String, String>) =
        reply(JSONObject().put("code", 200).put("data", JSONObject().put("notes", JSONArray())), *headers)

    /**
     * Provider where only the X-Token returned by [valid] is accepted (anything else: 520) and a
     * renewal POST is answered by [renewal].
     */
    private fun provider(valid: () -> String, renewal: (EdRequest) -> EdResponse) {
        server.handler = { request ->
            when {
                request.isBootstrap() -> gtkBootstrap("gtk-renew")
                request.isLogin() -> renewal(request)
                request.headers["X-Token"] == valid() -> grades()
                else -> reply(code(520, "Token invalide !"))
            }
        }
    }

    private suspend fun failure(block: suspend () -> Unit): ApiException =
        runCatching { block() }.exceptionOrNull() as? ApiException ?: throw AssertionError("ApiException attendue")

    @Test fun `the official remembered-device renewal contains no verification answer field`() = runTest {
        storeSession()
        provider({ tok(2) }) { request ->
            if (request.json().has("fa")) reply(code(505))
            else reply(studentAccount(access = "access-2"), "X-Token" to tok(2))
        }
        assertEquals(200, client().grades().getInt("code"))
        assertEquals("access-2", vault.read()?.session?.remembered?.accessToken)
        assertEquals(1, server.renewals().size)
    }

    @Test fun `an explicit provider expiry on HTTP 401 renews a saved device`() = runTest {
        storeSession()
        for ((http, providerCode) in listOf(401 to 525, 401 to 401, 200 to 401, 520 to 520)) {
            storeSession()
            server.handler = { request ->
                when {
                    request.isBootstrap() -> gtkBootstrap()
                    request.isLogin() -> reply(studentAccount(access = "access-2"), "X-Token" to tok(2))
                    request.headers["X-Token"] == tok(2) -> grades()
                    else -> reply(null, "X-Code" to "$providerCode", status = http)
                }
            }
            assertEquals(200, client().grades().getInt("code"))
        }
        assertEquals(4, server.renewals().size)
    }

    @Test fun `a cancelled sync persists the device credential returned by an already submitted renewal`() = runTest {
        storeSession()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        provider({ tok(2) }) {
            entered.countDown()
            check(release.await(5, TimeUnit.SECONDS))
            reply(studentAccount(access = "access-2"), "X-Token" to tok(2))
        }
        val pending = async(Dispatchers.Default) { client().grades() }
        try {
            withContext(Dispatchers.IO) { assertTrue(entered.await(5, TimeUnit.SECONDS)) }
            pending.cancel()
        } finally {
            release.countDown()
        }
        pending.join()
        assertTrue(pending.isCancelled)
        assertEquals("access-2", vault.read()?.session?.remembered?.accessToken)
        assertEquals(1, server.renewals().size)
    }

    @Test fun `a renewed session still refused by a feed keeps the rotated device credential for later`() = runTest {
        storeSession()
        val valid = AtomicReference("never-valid")
        provider({ valid.get() }) { request ->
            if (request.json().getString("accesstoken") == "access-1") {
                reply(studentAccount(access = "access-2"), "X-Token" to tok(2))
            } else {
                assertEquals("access-2", request.json().getString("accesstoken"))
                valid.set(tok(3))
                reply(studentAccount(access = "access-3"), "X-Token" to tok(3))
            }
        }
        val c = client()
        assertFalse(failure { c.grades() }.sessionRejected)
        assertFalse(failure { c.grades() }.sessionRejected)
        assertEquals(1, server.renewals().size)
        assertEquals("access-2", vault.read()?.session?.remembered?.accessToken)
        now += 60_001L
        assertEquals(200, c.grades().getInt("code"))
        assertEquals("access-3", vault.read()?.session?.remembered?.accessToken)
        assertEquals(2, server.renewals().size)
    }

    @Test fun `renewal across a restart uses only the provider credential, never the password`() = runTest {
        // First process: an ordinary direct login that the provider chose to remember.
        server.handler = { request -> if (request.isBootstrap()) gtkBootstrap() else reply(studentAccount(access = "access-1"), "X-Token" to tok(1)) }
        val login = SchoolAuthFlow(EcoleDirecteAuthenticator(server), vault, FakeAccount(), FakeCredentials(), newEpoch = { "epoch-1" })
            .login("camille", password.toCharArray(), rememberDevice = true, saveCredentials = false)
        assertTrue(login is AuthResult.Authenticated)
        val afterLogin = server.seen.size

        // Second process: a brand-new client over the same persisted vault. tok(1) has expired.
        server.handler = { request ->
            when {
                request.isBootstrap() -> gtkBootstrap("gtk-renew")
                request.isLogin() -> reply(studentAccount(access = "access-2"), "X-Token" to tok(2))
                request.headers["X-Token"] == tok(2) -> grades("X-Token" to tok(3))
                else -> reply(code(520))
            }
        }
        val payload = client().grades()
        assertEquals(200, payload.getInt("code"))
        assertFalse("the provider's body token is never handed to the app", payload.has("token"))

        val renewal = server.renewals().single()
        val body = renewal.json()
        assertTrue(body.getBoolean("isReLogin"))
        assertEquals("access-1", body.getString("accesstoken"))
        assertEquals("device-1", body.getString("uuid"))
        assertEquals("???", body.getString("motdepasse"))
        assertEquals("gtk-renew", renewal.headers["X-GTK"])
        server.seen.drop(afterLogin).forEach { request ->
            assertFalse("no password after sign-in", request.form.orEmpty().contains(password) || request.headers.values.any { it.contains(password) })
        }
        val stored = vault.read()!!
        assertEquals(tok(3), stored.session.xToken)
        assertEquals("access-2", stored.session.remembered!!.accessToken)
        assertEquals(now, stored.renewedAt)
        assertEquals(SessionStamp("epoch-1", 2), stored.stamp)
    }

    @Test fun `a definitive renewal refusal asks for reconnection and keeps no stale session`() = runTest {
        storeSession()
        provider({ "never" }) { reply(code(505, "Identifiant et/ou mot de passe invalide !")) }
        val error = failure { client().grades() }
        assertTrue(error.sessionRejected)
        assertEquals(EcoleDirecteSessionClient.RENEWAL_REFUSED, error.message)
        assertNull(vault.read())
        assertEquals(1, server.renewals().size)
    }

    @Test fun `an explicit revocation during renewal is final without a second attempt`() = runTest {
        storeSession()
        provider({ "never" }) { reply(code(526, "Session révoquée")) }
        val c = client()
        assertTrue(failure { c.grades() }.sessionRejected)
        assertNull(vault.read())
        now += 2 * EcoleDirecteSessionClient.RENEW_RETRY_MS
        assertTrue(failure { c.grades() }.sessionRejected)
        assertEquals(1, server.renewals().size)
    }

    @Test fun `an explicit revocation from a feed never attempts silent renewal`() = runTest {
        storeSession()
        server.handler = { reply(code(526, "Session révoquée")) }
        assertTrue(failure { client().grades() }.sessionRejected)
        assertNull(vault.read())
        assertTrue(server.renewals().isEmpty())
    }

    @Test fun `a renewal that hits a second factor never bypasses it`() = runTest {
        storeSession()
        provider({ "never" }) { reply(code(250), "2FA-Token" to "2fa-token-x") }
        assertTrue(failure { client().grades() }.sessionRejected)
        assertTrue(server.seen.none { it.path().endsWith("doubleauth.awp") })
        assertNull(vault.read())
    }

    @Test fun `a renewal for another student is refused`() = runTest {
        storeSession()
        provider({ "never" }) { reply(studentAccount(studentId = 9999, access = "access-x"), "X-Token" to tok(9)) }
        assertTrue(failure { client().grades() }.sessionRejected)
        assertNull(vault.read())
    }

    @Test fun `a transient renewal failure keeps the session and does not hammer the provider`() = runTest {
        storeSession()
        provider({ "never" }) { reply(null, status = 503) }
        val c = client()
        assertFalse(failure { c.grades() }.sessionRejected)
        assertNotNull("session kept through the outage", vault.read())
        val today = LocalDate.of(2026, 12, 7)
        assertFalse(failure { c.timetable(today, today.plusDays(7)) }.sessionRejected)
        assertEquals("one renewal per burst", 1, server.renewals().size)
        now += EcoleDirecteSessionClient.RENEW_RETRY_MS + 1
        failure { c.grades() }
        assertEquals("retried only after the back-off", 2, server.renewals().size)
        assertNotNull(vault.read())
    }

    @Test fun `an offline renewal keeps the session`() = runTest {
        storeSession()
        server.handler = { request -> if (request.isBootstrap()) throw SocketTimeoutException("timeout") else reply(code(520)) }
        assertFalse(failure { client().grades() }.sessionRejected)
        assertEquals(tok(1), vault.read()!!.session.xToken)
    }

    @Test fun `concurrent feeds rejected together trigger a single renewal`() = runTest {
        storeSession()
        val valid = AtomicReference("not-yet-valid")
        provider({ valid.get() }) { reply(studentAccount(access = "access-2"), "X-Token" to tok(2)).also { valid.set(tok(2)) } }
        val c = client()
        val today = LocalDate.of(2026, 12, 7)
        withContext(Dispatchers.Default) {
            listOf(
                async { c.grades() },
                async { c.timetable(today, today.plusDays(7)) },
                async { c.schoolLife() },
                async { c.grades() },
            ).awaitAll()
        }
        assertEquals(1, server.renewals().size)
        assertEquals(tok(2), vault.read()!!.session.xToken)
    }

    @Test fun `a token rejected again right after its renewal is not renewed twice`() = runTest {
        storeSession()
        provider({ "never-valid" }) { reply(studentAccount(access = "access-2"), "X-Token" to tok(2)) }
        assertFalse(failure { client().grades() }.sessionRejected)
        assertEquals(1, server.renewals().size)
        assertEquals("access-2", vault.read()?.session?.remembered?.accessToken)
    }

    @Test fun `a session renewed moments ago and rejected again is not renewed`() = runTest {
        storeSession(renewedAt = now - 1_000)
        provider({ "never" }) { error("pas de second renouvellement dans la même rafale") }
        assertFalse(failure { client().grades() }.sessionRejected)
        assertTrue(server.renewals().isEmpty())
    }

    @Test fun `an expired session without a remembered credential requires reconnection`() = runTest {
        storeSession(access = null)
        provider({ "never" }) { error("pas de renouvellement sans accès fourni par ÉcoleDirecte") }
        val error = failure { client().grades() }
        assertTrue(error.sessionRejected)
        assertEquals(SessionNotice.EXPIRED, error.message)
        assertTrue(server.renewals().isEmpty())
        assertNull(vault.read())
    }

    @Test fun `temporary failures and malformed replies never erase the session`() = runTest {
        storeSession()
        val responses = listOf(
            reply(null, status = 500), reply(null, status = 401), reply(null, status = 403), reply(null, status = 429),
            EdResponse(200, emptyMap(), "<html>maintenance</html>"), EdResponse(200, emptyMap(), ""),
            reply(code(517, "Erreur interne")), EdResponse(302, mapOf("Location" to listOf("https://example.org/")), ""),
        )
        for (response in responses) {
            server.handler = { response }
            val error = failure { client().grades() }
            assertFalse("HTTP ${response.status}", error.sessionRejected)
            assertEquals(tok(1), vault.read()!!.session.xToken)
        }
        server.handler = { throw SocketTimeoutException("timeout") }
        assertTrue(failure { client().grades() }.transport)
        assertNotNull(vault.read())
        assertTrue("no renewal for non-revocation failures", server.renewals().isEmpty())
    }

    /**
     * 520, 521, 525 and 526 are provider codes, but also HTTP statuses an intermediary can answer on
     * its own. Without X-Code or a JSON code, ÉcoleDirecte decided nothing about the session.
     */
    @Test fun `a bare HTTP 52x on a feed is an outage, with or without a device access`() = runTest {
        for (http in listOf(520, 521, 525, 526)) for (access in listOf("access-1", null)) for (body in listOf("", "<html>$http</html>")) {
            storeSession(access = access)
            server.handler = { EdResponse(http, emptyMap(), body) }
            val error = failure { client().grades() }
            assertFalse("HTTP $http, access=${access != null}", error.sessionRejected)
            assertTrue("WorkManager may try again", error.retryable)
            assertEquals(tok(1), vault.read()?.session?.xToken)
            assertEquals(access, vault.read()?.session?.remembered?.accessToken)
        }
        assertTrue("the device access is not spent on an outage", server.renewals().isEmpty())
    }

    @Test fun `a bare HTTP 52x answered to renewals never costs the device access`() = runTest {
        for (http in listOf(520, 521, 525, 526)) {
            storeSession()
            provider({ "never" }) { EdResponse(http, emptyMap(), "<html>$http</html>") }
            val c = client()
            repeat(3) {
                assertFalse("HTTP $http", failure { c.grades() }.sessionRejected)
                now += EcoleDirecteSessionClient.RENEW_RETRY_MS + 1
            }
            assertEquals("access-1", vault.read()?.session?.remembered?.accessToken)
            assertNull("an outage is not a first expiry answer either", vault.read()?.doubtedAt)
        }
    }

    @Test fun `an explicit provider revocation is obeyed even on an HTTP 52x`() = runTest {
        for (refusal in listOf(reply(null, "X-Code" to "526", status = 526), reply(code(526, "Session révoquée"), status = 526))) {
            storeSession()
            server.handler = { refusal }
            val error = failure { client().grades() }
            assertTrue(error.sessionRejected)
            assertEquals(SessionNotice.REVOKED, error.message)
            assertNull(vault.read())
        }
    }

    @Test fun `a read without any session asks for reconnection without contacting the provider`() = runTest {
        assertTrue(failure { client().grades() }.sessionRejected)
        assertTrue(server.seen.isEmpty())
    }

    @Test fun `each read sees the previous X-Token rotation`() = runTest {
        storeSession(token = tok(1))
        var current = 1
        server.handler = { request ->
            if (request.headers["X-Token"] != tok(current)) reply(code(520)) else grades("X-Token" to tok(++current))
        }
        val c = client()
        c.grades(); c.grades(); c.grades()
        val stored = vault.read()!!
        assertEquals(tok(4), stored.session.xToken)
        assertEquals(3L, stored.stamp.seq)
        assertTrue(server.renewals().isEmpty())
    }

    @Test fun `a rotation is shared between two clients over the same vault`() = runTest {
        // Foreground and worker read the same vault; the second one must use the rotated token.
        storeSession(token = tok(1))
        var current = 1
        server.handler = { request ->
            if (request.headers["X-Token"] != tok(current)) reply(code(520)) else grades("X-Token" to tok(++current))
        }
        client().grades()
        client().grades()
        assertEquals(tok(3), vault.read()!!.session.xToken)
    }

    @Test fun `a late response cannot resurrect a session after logout`() = runTest {
        storeSession()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        server.handler = {
            entered.countDown()
            release.await(5, TimeUnit.SECONDS)
            grades("X-Token" to "token-late-rotation")
        }
        val c = client()
        val pending = async(Dispatchers.Default) { runCatching { c.grades() } }
        withContext(Dispatchers.IO) { assertTrue(entered.await(5, TimeUnit.SECONDS)) }
        c.logout()
        release.countDown()
        assertTrue(pending.await().exceptionOrNull() is SessionChangedException)
        assertNull("logout wins over the in-flight rotation", vault.read())
    }

    @Test fun `a response for a replaced session is dropped even without rotation`() = runTest {
        storeSession()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        server.handler = { entered.countDown(); release.await(5, TimeUnit.SECONDS); grades() }
        val c = client()
        val pending = async(Dispatchers.Default) { runCatching { c.grades() } }
        withContext(Dispatchers.IO) { assertTrue(entered.await(5, TimeUnit.SECONDS)) }
        vault.replace(StoredSession(SessionStamp("epoch-2", 0), DirectSession(4242, "Camille", "fresh-token", "", null), null))
        release.countDown()
        assertTrue(pending.await().exceptionOrNull() is SessionChangedException)
        assertEquals("fresh-token", vault.read()!!.session.xToken)
    }

    @Test fun `a renewal finishing after logout is discarded`() = runTest {
        storeSession()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        server.handler = { request ->
            when {
                request.isBootstrap() -> gtkBootstrap()
                request.isLogin() -> {
                    entered.countDown()
                    release.await(5, TimeUnit.SECONDS)
                    reply(studentAccount(access = "access-2"), "X-Token" to tok(2))
                }
                else -> reply(code(520))
            }
        }
        val c = client()
        val pending = async(Dispatchers.Default) { runCatching { c.grades() } }
        withContext(Dispatchers.IO) { assertTrue(entered.await(5, TimeUnit.SECONDS)) }
        c.logout()
        release.countDown()
        assertTrue(pending.await().exceptionOrNull() is SessionChangedException)
        assertNull(vault.read())
    }

    // --- Feed contract ---------------------------------------------------------------------

    @Test fun `a body-only token rotation survives a restart and prevents unnecessary reauthentication`() = runTest {
        storeSession()
        var served = false
        server.handler = { request ->
            when {
                !served && request.headers["X-Token"] == tok(1) -> {
                    served = true
                    reply(JSONObject().put("code", 200).put("token", tok(2)).put("data", JSONObject()))
                }
                request.headers["X-Token"] == tok(2) -> reply(JSONObject().put("code", 200).put("data", JSONObject()))
                request.isBootstrap() || request.isLogin() -> error("A valid rotated session must not reauthenticate")
                else -> reply(code(520))
            }
        }
        val result = client().grades()
        assertFalse(result.has("token"))
        assertEquals(tok(2), vault.read()?.session?.xToken)
        now += 2 * 60 * 60 * 1_000L
        assertEquals(200, client().grades().getInt("code"))
        assertTrue(server.renewals().isEmpty())
    }

    @Test fun `notes sends the explicit current-school-year selector`() = runTest {
        storeSession()
        server.handler = { request ->
            if (request.json().opt("anneeScolaire") == "") grades()
            else reply(code(403))
        }
        assertEquals(200, client().grades().getInt("code"))
        assertEquals("/v3/eleves/4242/notes.awp", server.seen.single().path())
    }

    @Test fun `only accepted feed envelopes can supply a fallback token and the header takes priority`() = runTest {
        storeSession()
        val c = client()
        server.handler = { reply(JSONObject().put("code", 403).put("token", tok(4))) }
        assertTrue(failure { c.grades() }.feedRefused)
        assertEquals(tok(1), vault.read()?.session?.xToken)
        server.handler = { reply(JSONObject().put("code", 200).put("token", tok(4)), "X-Token" to tok(2)) }
        assertFalse(c.grades().has("token"))
        assertEquals(tok(2), vault.read()?.session?.xToken)
    }

    @Test fun `explicit unsuccessful feed cannot update the vault from its body`() = runTest {
        storeSession()
        val c = client()
        val failed = JSONObject().put("code", 200).put("success", false).put("token", tok(4))
        server.handler = { reply(failed) }
        assertTrue(failure { c.grades() }.feedRefused)
        assertEquals(tok(1), vault.read()?.session?.xToken)
        server.handler = { reply(failed, "X-Token" to tok(2)) }
        assertTrue(failure { c.grades() }.feedRefused)
        assertEquals(tok(2), vault.read()?.session?.xToken)
    }

    @Test fun `a cancelled read keeps an already received session rotation without publishing data`() = runTest {
        storeSession()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        server.handler = {
            entered.countDown()
            check(release.await(5, TimeUnit.SECONDS))
            grades("X-Token" to tok(2))
        }
        val pending = async(Dispatchers.Default) { client().grades() }
        try {
            withContext(Dispatchers.IO) { assertTrue(entered.await(5, TimeUnit.SECONDS)) }
            pending.cancel()
        } finally {
            release.countDown()
        }
        pending.join()
        assertTrue(pending.isCancelled)
        assertEquals(tok(2), vault.read()?.session?.xToken)
    }

    @Test fun `homework wraps each day detail with forDate inside a bounded window`() = runTest {
        storeSession()
        val today = LocalDate.of(2026, 12, 7)
        val days = listOf("2026-11-20", "2026-11-30", "2026-12-08", "2026-12-09", "2027-06-01", "not-a-date")
        server.handler = { request ->
            val path = request.path()
            when {
                path.endsWith("/cahierdetexte.awp") ->
                    reply(JSONObject().put("code", 200).put("data", JSONObject().also { data -> days.forEach { day -> data.put(day, JSONArray()) } }))
                path.endsWith("/2026-12-09.awp") -> reply(code(403, "Refusé"))
                path.contains("/cahierdetexte/") -> reply(JSONObject().put("code", 200).put("data", JSONObject().put("matieres", JSONArray())))
                else -> error(path)
            }
        }
        val payload = client().homework(today, horizonDays = 500)
        val details = payload.getJSONArray("details")
        assertEquals(listOf("2026-11-30", "2026-12-08"), (0 until details.length()).map { details.getJSONObject(it).getString("forDate") })
        assertEquals(200, details.getJSONObject(0).getInt("code"))
        val fetched = server.seen.map { it.path() }.filter { it.contains("/cahierdetexte/") }
        assertEquals("out-of-window days are never requested", 3, fetched.size)
        assertTrue(fetched.all { it.startsWith("/v3/Eleves/4242/cahierdetexte/") })
    }

    @Test fun `homework stops when the session is revoked mid-feed`() = runTest {
        storeSession(access = null)
        val today = LocalDate.of(2026, 12, 7)
        server.handler = { request ->
            if (request.path().endsWith("/cahierdetexte.awp")) {
                reply(JSONObject().put("code", 200).put("data", JSONObject().put("2026-12-08", JSONArray()).put("2026-12-09", JSONArray())))
            } else reply(code(520))
        }
        assertTrue(failure { client().homework(today) }.sessionRejected)
        assertEquals("no further day after the revocation", 2, server.seen.size)
    }

    @Test fun `an explicitly empty school life is an empty success`() = runTest {
        storeSession()
        server.handler = { reply(JSONObject().put("code", 210).put("message", "Aucune donnée à afficher !")) }
        val payload = client().schoolLife()
        assertEquals(200, payload.getInt("code"))
        assertEquals(0, payload.getJSONObject("data").getJSONArray("absencesRetards").length())
        assertEquals(0, payload.getJSONObject("data").getJSONArray("sanctionsEncouragements").length())
        server.handler = { reply(JSONObject().put("code", 210).put("message", "Accès refusé")) }
        assertFalse(failure { client().schoolLife() }.sessionRejected)
        assertNotNull(vault.read())
    }

    @Test fun `timetable sends the requested range to the student path`() = runTest {
        storeSession()
        server.handler = { reply(JSONObject().put("code", 200).put("data", JSONArray())) }
        client().timetable(LocalDate.of(2026, 12, 6), LocalDate.of(2027, 1, 4))
        val request = server.seen.single()
        assertEquals("/v3/E/4242/emploidutemps.awp", request.path())
        assertEquals("2026-12-06", request.json().getString("dateDebut"))
        assertEquals("2027-01-04", request.json().getString("dateFin"))
        assertFalse(request.json().getBoolean("avecTrous"))
        assertEquals(tok(1), request.headers["X-Token"])
    }

    // --- Transport scope -------------------------------------------------------------------

    @Test fun `every request targets the official HTTPS origin and reads carry no cookie`() = runTest {
        storeSession()
        provider({ tok(2) }) { reply(studentAccount(access = "access-2"), "X-Token" to tok(2)) }
        client().grades()
        assertTrue(server.seen.isNotEmpty())
        server.seen.forEach {
            assertTrue(it.url, it.url.startsWith("https://api.ecoledirecte.com/v3/"))
            assertTrue(EcoleDirecteOrigin.isAllowed(it.url))
        }
        server.seen.filterNot { it.path() == "/v3/login.awp" }.forEach { assertNull(it.headers["Cookie"]) }
        assertEquals("GTK=gtk-renew", server.renewals().single().headers["Cookie"])
    }

    @Test fun `origin and cookie scope reject anything else`() {
        assertFalse(EcoleDirecteOrigin.isAllowed("http://api.ecoledirecte.com/v3/login.awp"))
        assertFalse(EcoleDirecteOrigin.isAllowed("https://gateway.example.invalid/api/betasapiens/auth/start"))
        assertFalse(EcoleDirecteOrigin.isAllowed("https://api.ecoledirecte.com.evil.test/v3/login.awp"))
        assertFalse(EcoleDirecteOrigin.isAllowed("https://api.ecoledirecte.com:8443/v3/login.awp"))
        assertFalse(EcoleDirecteOrigin.isAllowed("https://user@api.ecoledirecte.com/v3/login.awp"))
        assertFalse(EcoleDirecteOrigin.isAllowed("https://api.ecoledirecte.com/v3/../admin"))
        assertFalse(EcoleDirecteOrigin.isAllowed("https://api.ecoledirecte.com/v2/login.awp"))
        val jar = AttemptCookieJar()
        val response = EdResponse(200, mapOf("set-cookie" to listOf("GTK=ok; Domain=.ecoledirecte.com", "TRACK=x; Domain=.example.com", "OLD=y; Max-Age=0")), "")
        jar.absorb("https://evil.test/v3/login.awp", response)
        assertNull("cookies from another origin are ignored", jar.header())
        jar.absorb(EcoleDirecteProtocol.loginUrl(gtk = true), response)
        assertEquals("GTK=ok", jar.header())
        jar.clear()
        assertNull(jar.header())
    }

    @Test fun `the production transport refuses foreign URLs and a global cookie store before any I-O`() {
        val transport = HttpsEdTransport()
        val foreign = runCatching { transport.execute(EdRequest("https://example.org/v3/login.awp", "GET", emptyMap(), null, 1)) }.exceptionOrNull()
        assertTrue(foreign is ApiException)
        val previous = CookieHandler.getDefault()
        try {
            CookieHandler.setDefault(CookieManager())
            val global = runCatching { transport.execute(EdRequest(EcoleDirecteProtocol.loginUrl(gtk = true), "GET", emptyMap(), null, 1)) }.exceptionOrNull()
            assertTrue(global is ApiException && global.message!!.contains("cookies"))
        } finally {
            CookieHandler.setDefault(previous)
        }
    }

    @Test fun `read paths are restricted to the four student feeds`() {
        assertTrue(runCatching { EcoleDirecteProtocol.readUrl("eleves/4242/messages.awp") }.isFailure)
        assertTrue(runCatching { EcoleDirecteProtocol.readUrl("eleves/4242/../../admin.awp") }.isFailure)
        assertTrue(runCatching { EcoleDirecteProtocol.readUrl("eleves/4242/notes.awp") }.isSuccess)
        assertTrue(runCatching { EcoleDirecteProtocol.readUrl("Eleves/4242/cahierdetexte/2026-12-07.awp") }.isSuccess)
    }
}
