package uk.nathanwhite.betasapiens.data.remote

import java.io.IOException
import java.time.LocalDate
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.nathanwhite.betasapiens.data.fetchSchoolFeeds
import uk.nathanwhite.betasapiens.data.remote.SimulatedEcoleDirecte.RenewalVerdict

/**
 * "I have to sign in again every day": one sign-in must last as long as ÉcoleDirecte accepts the
 * device, across days, restarts, network cuts and concurrent syncs — and stop exactly when the
 * provider or the user says so. Time is simulated; nothing sleeps for hours and nothing is online.
 */
class DailyReconnectionRegressionTest {
    @Volatile private var now = 1_796_000_000_000L
    private val password = "s3cret-pass"
    private val today = LocalDate.of(2026, 12, 7)

    /** Disk whose next writes can be made to fail, like a full or busy storage. */
    private class FlakyVault(private val disk: InMemoryVault = InMemoryVault()) : SessionVault by disk {
        @Volatile var failingWrites = 0

        override suspend fun swapIf(expected: SessionStamp, next: StoredSession?): Boolean {
            if (failingWrites > 0) {
                failingWrites -= 1
                throw IOException("simulated storage failure")
            }
            return disk.swapIf(expected, next)
        }
    }

    /** One installed app: [disk] survives [restart], everything the process held does not. */
    private inner class Phone(private val provider: SimulatedEcoleDirecte) {
        val disk = FlakyVault()
        val events: MutableList<SessionEvent> = Collections.synchronizedList(mutableListOf())
        private val account = FakeAccount()
        private var epochs = 0
        var client = newClient()
            private set

        private fun newClient() = EcoleDirecteSessionClient(
            provider, disk, clock = { now }, journal = SessionJournal { event, _ -> events.add(event) },
        )

        fun restart() { client = newClient() }

        /** What a student does once: type the password and, if asked, answer the question. */
        suspend fun signIn(): AuthResult {
            val flow = SchoolAuthFlow(
                EcoleDirecteAuthenticator(provider, clock = { now }), disk, account, FakeCredentials(),
                clock = { now }, newEpoch = { epochs += 1; "epoch-$epochs" },
            )
            val first = client.exclusive { flow.login("camille", password.toCharArray(), rememberDevice = true, saveCredentials = false) }
            return if (first is AuthResult.Challenge) client.exclusive { flow.verify(first.challengeId, 0) } else first
        }

        /** The same four concurrent feeds as a real sync, from the UI or from WorkManager. */
        suspend fun sync() {
            val session = client
            fetchSchoolFeeds(
                grades = { session.grades() },
                homework = { session.homework(today) },
                timetable = { session.timetable(today, today.plusDays(7)) },
                schoolLife = { session.schoolLife() },
            )
        }

        suspend fun storedAccess(): String? = disk.read()?.session?.remembered?.accessToken
    }

    private suspend fun failure(block: suspend () -> Unit): ApiException =
        runCatching { block() }.exceptionOrNull() as? ApiException ?: throw AssertionError("ApiException attendue")

    // --- 24 to 72 hours, closing and restarting ----------------------------------------------

    @Test fun `one sign-in survives 72 hours of background syncs and a restart every day`() = runTest {
        val provider = SimulatedEcoleDirecte({ now }, secondFactorAtSignIn = true)
        val phone = Phone(provider)
        assertTrue(phone.signIn() is AuthResult.Authenticated)
        val typedPasswords = provider.passwordSignIns().size

        for (hour in 6..72 step 6) {
            now += 6 * HOUR_MS
            if (hour % 24 == 0) phone.restart()
            phone.sync()
        }

        assertEquals("the password is never needed again", typedPasswords, provider.passwordSignIns().size)
        assertEquals("the verification was answered once, by the user", 1, provider.answers())
        assertEquals("one silent renewal per expired session", 12, provider.renewals().size)
        assertTrue("no renewal carries the password", provider.renewals().none { it.form.orEmpty().contains(password) })
        assertEquals("the stored access is the one still accepted", provider.deviceAccess, phone.storedAccess())
    }

    @Test fun `a closed app opens signed in after 24 then 48 then 72 hours`() = runTest {
        val provider = SimulatedEcoleDirecte({ now })
        val phone = Phone(provider)
        phone.signIn()
        for (hours in listOf(24, 48, 72)) {
            now += hours * HOUR_MS
            phone.restart()
            assertTrue("nothing asks to reconnect at launch", phone.client.state().usable)
            phone.sync()
        }
        assertEquals(1, provider.passwordSignIns().size)
        assertEquals(3, provider.renewals().size)
    }

    // --- Network ----------------------------------------------------------------------------

    @Test fun `a weekend without network never costs the session`() = runTest {
        val provider = SimulatedEcoleDirecte({ now })
        val phone = Phone(provider)
        phone.signIn()
        provider.offline = true
        repeat(12) {
            now += 4 * HOUR_MS
            phone.restart()
            val error = failure { phone.sync() }
            assertFalse(error.sessionRejected)
            assertTrue("WorkManager may try again", error.retryable)
        }
        provider.offline = false
        phone.sync()
        assertEquals(1, provider.passwordSignIns().size)
    }

    @Test fun `a cut or an outage in the middle of a renewal is retried later with the same access`() = runTest {
        val provider = SimulatedEcoleDirecte({ now })
        val phone = Phone(provider)
        phone.signIn()
        now += 24 * HOUR_MS
        val access = phone.storedAccess()

        provider.signInUnreachable = true
        assertFalse(failure { phone.client.grades() }.sessionRejected)
        assertEquals(access, phone.storedAccess())

        provider.signInUnreachable = false
        provider.renewalVerdict = RenewalVerdict.OUTAGE
        now += 2 * EcoleDirecteSessionClient.RENEW_RETRY_MS
        assertFalse(failure { phone.client.grades() }.sessionRejected)
        assertEquals(access, phone.storedAccess())

        provider.renewalVerdict = RenewalVerdict.ACCEPT
        now += 2 * EcoleDirecteSessionClient.RENEW_RETRY_MS
        phone.sync()
        assertEquals(1, provider.passwordSignIns().size)
    }

    // --- Concurrent rotation ----------------------------------------------------------------

    @Test fun `WorkManager and the screen waking up together renew once a day and keep the last rotation`() = runTest {
        val provider = SimulatedEcoleDirecte({ now }, rotateOnRead = true)
        val phone = Phone(provider)
        phone.signIn()
        repeat(3) { day ->
            now += 24 * HOUR_MS
            if (day == 1) phone.restart()
            withContext(Dispatchers.Default) {
                listOf(async { phone.sync() }, async { phone.sync() }).awaitAll()
            }
            assertEquals("a single renewal for both", day + 1, provider.renewals().size)
            assertEquals(provider.deviceAccess, phone.storedAccess())
        }
        assertEquals(1, provider.passwordSignIns().size)
    }

    @Test fun `a sign-in waits for the renewal in flight so the last access issued is the stored one`() = runTest {
        val provider = SimulatedEcoleDirecte({ now })
        val phone = Phone(provider)
        phone.signIn()
        now += 24 * HOUR_MS
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        provider.beforeRenewalReply = {
            entered.countDown()
            check(release.await(5, TimeUnit.SECONDS))
        }
        val worker = async(Dispatchers.Default) { runCatching { phone.client.grades() } }
        withContext(Dispatchers.IO) { assertTrue(entered.await(5, TimeUnit.SECONDS)) }
        val signIn = async(Dispatchers.Default) { phone.signIn() }
        withContext(Dispatchers.IO) { Thread.sleep(50) }
        assertEquals("the sign-in has not overtaken the renewal", 1, provider.passwordSignIns().size)
        release.countDown()
        assertTrue(signIn.await() is AuthResult.Authenticated)
        worker.await()

        provider.beforeRenewalReply = {}
        assertEquals(provider.deviceAccess, phone.storedAccess())
        now += 24 * HOUR_MS
        phone.restart()
        phone.sync()
        assertEquals(2, provider.passwordSignIns().size)
    }

    /**
     * Root cause: the provider had already replaced the access when the local write failed. The new
     * one was dropped, so the next day's renewal presented a dead access and was refused.
     */
    @Test fun `a renewed access the storage could not write is kept and saved by the next read`() = runTest {
        val provider = SimulatedEcoleDirecte({ now })
        val phone = Phone(provider)
        phone.signIn()
        now += 24 * HOUR_MS
        phone.disk.failingWrites = 1
        assertEquals("the sync itself still succeeds", 200, phone.client.grades().getInt("code"))
        assertTrue(SessionEvent.SAVE_POSTPONED in phone.events)
        phone.client.grades()
        assertEquals(provider.deviceAccess, phone.storedAccess())

        now += 24 * HOUR_MS
        phone.restart()
        phone.sync()
        assertEquals(1, provider.passwordSignIns().size)
    }

    @Test fun `several rotations in a row survive a storage that stays unavailable for a while`() = runTest {
        val provider = SimulatedEcoleDirecte({ now }, rotateOnRead = true)
        val phone = Phone(provider)
        phone.signIn()
        now += 24 * HOUR_MS
        phone.disk.failingWrites = 5
        repeat(4) { phone.client.grades() }
        assertEquals(1, provider.renewals().size)
        assertEquals(provider.deviceAccess, phone.storedAccess())
    }

    // --- Explicit refusal -------------------------------------------------------------------

    @Test fun `an explicit refusal ends the session once and is never hammered`() = runTest {
        val provider = SimulatedEcoleDirecte({ now })
        val phone = Phone(provider)
        phone.signIn()
        now += 48 * HOUR_MS
        provider.renewalVerdict = RenewalVerdict.BAD_CREDENTIAL
        val error = failure { phone.client.grades() }
        assertTrue(error.sessionRejected)
        assertEquals(EcoleDirecteSessionClient.RENEWAL_REFUSED, error.message)
        assertNull(phone.disk.read())
        assertEquals(SessionEvent.RENEWAL_REFUSED, phone.events.last())

        val contacted = provider.seen.size
        repeat(3) {
            now += 24 * HOUR_MS
            phone.restart()
            assertTrue(failure { phone.sync() }.sessionRejected)
        }
        assertEquals("a refused device leaves the provider alone", contacted, provider.seen.size)
    }

    @Test fun `a verification asked during a renewal goes back to the user, unanswered`() = runTest {
        val provider = SimulatedEcoleDirecte({ now }, secondFactorAtSignIn = true)
        val phone = Phone(provider)
        phone.signIn()
        val before = provider.verificationCalls().size
        now += 24 * HOUR_MS
        provider.renewalVerdict = RenewalVerdict.SECOND_FACTOR
        val error = failure { phone.client.grades() }
        assertTrue(error.sessionRejected)
        assertEquals(SessionNotice.SECOND_FACTOR, error.message)
        assertEquals("the question is not even opened in the background", before, provider.verificationCalls().size)
        assertNull(phone.disk.read())
    }

    /**
     * Root cause: an "expired" answer on the sign-in page can concern the short-lived bootstrap, yet
     * it erased the device access at once. A second, fresh and spaced renewal now has to confirm it.
     */
    @Test fun `an expiry answer to a renewal must be confirmed before the device is forgotten`() = runTest {
        val provider = SimulatedEcoleDirecte({ now })
        val phone = Phone(provider)
        phone.signIn()

        now += 24 * HOUR_MS
        provider.renewalVerdict = RenewalVerdict.EXPIRED
        assertFalse(failure { phone.client.grades() }.sessionRejected)
        assertNotNull(phone.disk.read())
        provider.renewalVerdict = RenewalVerdict.ACCEPT
        now += HOUR_MS
        phone.restart()
        phone.sync()
        assertEquals("a passing incident costs nothing", 1, provider.passwordSignIns().size)

        now += 24 * HOUR_MS
        provider.renewalVerdict = RenewalVerdict.EXPIRED
        assertFalse(failure { phone.client.grades() }.sessionRejected)
        phone.restart()
        now += HOUR_MS
        assertTrue("the doubt survives a restart and is then final", failure { phone.client.grades() }.sessionRejected)
        assertNull(phone.disk.read())
    }

    /**
     * The back-off lived in memory only: WorkManager's first retry (30 s) in a new process made the
     * second "expired" answer final well before the announced delay.
     */
    @Test fun `a restart does not shorten the delay before an expiry answer is confirmed`() = runTest {
        val provider = SimulatedEcoleDirecte({ now })
        val phone = Phone(provider)
        phone.signIn()
        val access = phone.storedAccess()
        now += 24 * HOUR_MS
        provider.renewalVerdict = RenewalVerdict.EXPIRED
        assertFalse(failure { phone.client.grades() }.sessionRejected)

        now += 30_000L
        phone.restart()
        val early = failure { phone.client.grades() }
        assertFalse("too early to be final", early.sessionRejected)
        assertTrue("WorkManager may try again", early.retryable)
        assertEquals("the sign-in page is left alone meanwhile", 1, provider.renewals().size)
        assertEquals(access, phone.storedAccess())

        provider.renewalVerdict = RenewalVerdict.ACCEPT
        now += EcoleDirecteSessionClient.RENEW_RETRY_MS
        phone.restart()
        phone.sync()
        assertEquals("the incident passed without a new sign-in", 1, provider.passwordSignIns().size)
    }

    // --- Sign-out ---------------------------------------------------------------------------

    @Test fun `after a sign-out no worker contacts the provider nor brings the session back`() = runTest {
        val provider = SimulatedEcoleDirecte({ now })
        val phone = Phone(provider)
        phone.signIn()
        phone.sync()
        phone.client.logout()
        val contacted = provider.seen.size
        repeat(3) {
            now += 24 * HOUR_MS
            phone.restart()
            assertTrue(failure { phone.sync() }.sessionRejected)
        }
        assertEquals(contacted, provider.seen.size)
        assertNull(phone.disk.read())
    }

    @Test fun `a sign-out also drops a renewed access still waiting to be written`() = runTest {
        val provider = SimulatedEcoleDirecte({ now })
        val phone = Phone(provider)
        phone.signIn()
        now += 24 * HOUR_MS
        phone.disk.failingWrites = 1
        phone.client.grades()
        phone.client.logout()
        assertTrue(failure { phone.client.grades() }.sessionRejected)
        assertNull(phone.disk.read())
        assertFalse(phone.client.state().usable)
    }

    @Test fun `a renewal answered after a sign-out is discarded`() = runTest {
        val provider = SimulatedEcoleDirecte({ now })
        val phone = Phone(provider)
        phone.signIn()
        now += 24 * HOUR_MS
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        provider.beforeRenewalReply = {
            entered.countDown()
            check(release.await(5, TimeUnit.SECONDS))
        }
        val worker = async(Dispatchers.Default) { runCatching { phone.client.grades() } }
        withContext(Dispatchers.IO) { assertTrue(entered.await(5, TimeUnit.SECONDS)) }
        phone.client.logout()
        release.countDown()
        assertTrue(worker.await().exceptionOrNull() is SessionChangedException)
        assertNull(phone.disk.read())
    }

    // --- Accounts ---------------------------------------------------------------------------

    /** Root cause: the access of a family account was ignored, so every expiry asked for the password. */
    @Test fun `a family account is renewed for its student with its own account type`() = runTest {
        val provider = SimulatedEcoleDirecte({ now }, family = true)
        val phone = Phone(provider)
        val result = phone.signIn() as AuthResult.Authenticated
        assertTrue("the provider did remember this device", result.remembered)
        assertEquals(SimulatedEcoleDirecte.STUDENT, phone.disk.read()?.session?.studentId)
        repeat(3) {
            now += 24 * HOUR_MS
            phone.restart()
            phone.sync()
        }
        assertEquals(1, provider.passwordSignIns().size)
        assertEquals("1", provider.renewals().last().json().getString("typeCompte"))
    }

    @Test fun `without a device access the app says so and only reconnects once the session is really over`() = runTest {
        val provider = SimulatedEcoleDirecte({ now }, issuesDeviceAccess = false)
        val phone = Phone(provider)
        assertFalse((phone.signIn() as AuthResult.Authenticated).remembered)
        now += HOUR_MS / 2
        phone.restart()
        phone.sync()
        now += HOUR_MS
        val error = failure { phone.client.grades() }
        assertTrue(error.sessionRejected)
        assertEquals(SessionEvent.NO_DEVICE_ACCESS, phone.events.last())
        assertTrue("no password is replayed", provider.renewals().isEmpty() && provider.passwordSignIns().size == 1)
    }

    // --- Upgrade ----------------------------------------------------------------------------

    @Test fun `a session stored by 1_0_5 is read as is and renewed without a new sign-in`() = runTest {
        val stamp = SessionStamp("epoch-old", 7)
        val stored = SessionCodec.decode(
            """{"v":1,"studentId":4242,"displayName":"Camille Essai","xToken":"token-0001","twoFaToken":"","renewedAt":55,
               "remembered":{"identifier":"camille","deviceId":"device-1","accessToken":"access-1"}}""",
            stamp,
        )!!
        assertEquals("E", stored.session.remembered!!.accountType)
        assertNull(stored.doubtedAt)
        val vault = InMemoryVault().apply { replace(stored) }
        val server = FakeEcoleDirecte()
        server.handler = { request ->
            when {
                request.isBootstrap() -> gtkBootstrap()
                request.isLogin() -> reply(studentAccount(access = "access-2"), "X-Token" to "token-0002")
                request.headers["X-Token"] == "token-0002" -> reply(org.json.JSONObject().put("code", 200).put("data", org.json.JSONObject()))
                else -> reply(code(525))
            }
        }
        EcoleDirecteSessionClient(server, vault, clock = { now }).grades()
        assertEquals("access-1", server.renewals().single().json().getString("accesstoken"))
        assertEquals("access-2", vault.read()?.session?.remembered?.accessToken)
        assertEquals("epoch-old", vault.read()?.stamp?.epoch)
    }
}
