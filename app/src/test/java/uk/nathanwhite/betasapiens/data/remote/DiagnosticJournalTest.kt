package uk.nathanwhite.betasapiens.data.remote

import java.io.File
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import uk.nathanwhite.betasapiens.ui.DiagnosticPresenter

/** Detailed diagnostic: opt-in, bounded, erased when switched off, and unable to hold a secret. */
class DiagnosticJournalTest {
    @get:Rule val folder = TemporaryFolder()
    private var now = 1_796_000_000_000L
    private val day = 24 * HOUR_MS

    private val directory: File get() = File(folder.root, "diagnostic")
    private val file: File get() = File(directory, "journal.log")

    /** A new instance over the same directory is what an app restart does. */
    private fun journal(limits: DiagnosticLimits = DiagnosticLimits()) = DiagnosticJournal(limits, { now }) { directory }

    private fun read(at: Long = now) = DiagnosticEntry(at, DiagnosticStep.GRADES, DiagnosticOutcome.ANSWERED, http = 200, code = 200, durationMs = 120)
    private fun login(at: Long = now) = DiagnosticEntry(at, DiagnosticStep.LOGIN, DiagnosticOutcome.ANSWERED, http = 200, code = 250, durationMs = 412)

    // --- Opt-in, switching off, erasing -------------------------------------------------------

    @Test fun `off by default - nothing is written, not even a folder`() {
        val journal = journal()
        assertFalse(journal.enabled)
        journal.record(login())
        assertTrue(journal.entries().isEmpty())
        assertFalse(directory.exists())
        assertEquals(DiagnosticSummary(), journal.summary.value)
    }

    @Test fun `once switched on, entries survive a restart`() {
        journal().apply { enable(); record(login()) }
        val restarted = journal()
        assertTrue(restarted.enabled)
        assertEquals(2, restarted.summary.value.count)
        assertEquals(file.length(), restarted.summary.value.bytes)
        restarted.record(read())
        assertEquals(listOf(DiagnosticStep.STARTED, DiagnosticStep.LOGIN, DiagnosticStep.GRADES), journal().entries().map { it.step })
        restarted.enable()
        assertEquals("switching on twice erases nothing", 3, restarted.entries().size)
    }

    @Test fun `switching off stops at once, erases everything and stays off after a restart`() {
        val journal = journal().apply { enable(); record(login()) }
        val before = file.length()
        journal.halt()
        journal.record(login())
        assertEquals("nothing is collected before the file is even erased", before, file.length())
        journal.disable()
        journal.record(login())
        assertFalse(file.exists())
        assertEquals(DiagnosticSummary(), journal.summary.value)
        assertFalse(journal().enabled)
        journal.enable()
        assertEquals("a new start is empty", listOf(DiagnosticStep.STARTED), journal.entries().map { it.step })
    }

    @Test fun `erasing keeps the option on`() {
        val journal = journal().apply { enable(); record(login()); clear() }
        assertTrue(journal.enabled)
        assertEquals(listOf(DiagnosticStep.STARTED), journal.entries().map { it.step })
        journal.record(login())
        assertEquals(2, journal().entries().size)
    }

    // --- Limits -------------------------------------------------------------------------------

    @Test fun `the default limits are the ones shown on screen`() {
        val limits = DiagnosticLimits()
        assertEquals(2_000, limits.maxEntries)
        assertEquals(256L * 1024, limits.maxBytes)
        assertEquals(90 * day, limits.maxAgeMs)
        listOf("2 000", "90 jours", "256 Ko").forEach { assertTrue(it, DiagnosticPresenter.EXPLANATION.contains(it)) }
    }

    @Test fun `the number of entries never exceeds the cap and school reads leave before a sign-in`() {
        val limits = DiagnosticLimits(maxEntries = 50)
        val journal = journal(limits).apply { enable(); record(login()) }
        repeat(500) {
            now += 1_000
            journal.record(read())
            assertTrue(file.readLines().size <= 50)
        }
        assertEquals(file.readLines().size, journal.summary.value.count)
        val kept = journal.entries()
        assertEquals("the sign-in is still there", 1, kept.count { it.step == DiagnosticStep.LOGIN })
        assertEquals("and so is the latest read", now, kept.last().at)
        repeat(100) { journal.record(login()) }
        assertTrue("the cap also holds without anything routine to drop", journal.entries().size <= 50)
    }

    @Test fun `the file never exceeds its volume`() {
        val journal = journal(DiagnosticLimits(maxBytes = 2_000)).apply { enable() }
        repeat(300) {
            journal.record(login())
            assertTrue(file.length() <= 2_000)
            assertEquals(file.length(), journal.summary.value.bytes)
        }
        assertTrue(journal.entries().size > 10)
    }

    @Test fun `entries older than 90 days leave the disk, while running or at the next start`() {
        val journal = journal().apply { enable(); record(login()) }
        now += 91 * day
        journal.record(read())
        assertEquals(listOf(DiagnosticStep.GRADES), journal.entries().map { it.step })
        assertEquals(1, file.readLines().size)
        now += 91 * day
        val restarted = journal()
        assertTrue("the option outlives its old entries", restarted.enabled)
        assertEquals(0, restarted.summary.value.count)
        assertEquals(0L, file.length())
    }

    // --- Damaged files ------------------------------------------------------------------------

    @Test fun `a damaged or cut file stays usable and no foreign text is ever shown`() {
        journal().apply { enable(); record(login()) }
        file.appendText("camille s3cret-pass\n$now login o=password=abc h=x a=token-1\n$now logi")
        val journal = journal()
        assertEquals(listOf(DiagnosticStep.STARTED, DiagnosticStep.LOGIN, DiagnosticStep.LOGIN), journal.entries().map { it.step })
        journal.record(read())
        assertEquals("the cut line did not swallow the next one", DiagnosticStep.GRADES, journal().entries().last().step)
        listOf("camille", "s3cret", "password", "token-1").forEach { assertFalse(it, file.readText().contains(it)) }
    }

    @Test fun `an oversized file is read from its end and brought back within the limit`() {
        journal().enable()
        file.writeText("x".repeat(3_000) + "\n" + DiagnosticCodec.encode(login()) + "\n")
        val journal = journal(DiagnosticLimits(maxBytes = 1_000))
        assertEquals(listOf(login()), journal.entries())
        assertTrue(file.length() <= 1_000)
    }

    @Test fun `every field round-trips and every key is unique`() {
        val full = DiagnosticEntry(now, DiagnosticStep.RENEWAL_BOOTSTRAP, DiagnosticOutcome.TLS_FAILURE, 200, 525, 30_000, true, DeviceAccessFinding.OTHER_ACCOUNT, SessionEvent.SIGNED_IN_ACCESS_UNUSABLE, LoginFact.mask(LoginFact.entries))
        assertEquals(full, DiagnosticCodec.decode(DiagnosticCodec.encode(full)))
        assertTrue(DiagnosticCodec.encode(full).length <= DiagnosticCodec.MAX_LINE)
        for (keys in listOf(DiagnosticStep.entries.map { it.key }, DiagnosticOutcome.entries.map { it.key }, DeviceAccessFinding.entries.map { it.key })) {
            assertEquals(keys.size, keys.toSet().size)
            assertTrue(keys.all { it.matches(Regex("[a-z_]+")) })
        }
    }

    // --- Nothing personal ---------------------------------------------------------------------

    @Test fun `an entry has no field that could hold text`() {
        // Inspect data carried by an instance, not the Compose compiler's static $stable flag.
        val types = DiagnosticEntry::class.java.declaredFields
            .filterNot { java.lang.reflect.Modifier.isStatic(it.modifiers) }.map { it.type }
        assertTrue(types.isNotEmpty())
        // Accept primitive and boxed scalars, but never strings or other object types.
        val scalarTypes = setOf<Class<*>>(
            Int::class.java, Int::class.javaObjectType,
            Long::class.java, Long::class.javaObjectType,
            Boolean::class.java, Boolean::class.javaObjectType,
        )
        types.forEach { type -> assertTrue(type.name, type.isEnum || type in scalarTypes) }
    }

    @Test fun `a whole sign-in, sync and renewal is explained without any secret`() = runTest {
        val journal = journal().apply { enable() }
        val provider = SimulatedEcoleDirecte({ now }, secondFactorAtSignIn = true)
        val transport = DiagnosticTransport(provider, journal, { now }, { 0L })
        val events = SessionJournal { event, at -> journal.note(DiagnosticEntry(at, DiagnosticStep.SESSION, event = event)) }
        val vault = InMemoryVault()
        val flow = SchoolAuthFlow(
            EcoleDirecteAuthenticator(transport, clock = { now }), vault, FakeAccount(), FakeCredentials(),
            clock = { now }, journal = events, diagnostics = journal,
        )
        val challenge = flow.login("camille.essai", "s3cret-pass".toCharArray(), rememberDevice = true, saveCredentials = false) as AuthResult.Challenge
        assertTrue(flow.verify(challenge.challengeId, 0) is AuthResult.Authenticated)

        val signIn = journal.entries()
        assertEquals(
            listOf(
                DiagnosticStep.STARTED, DiagnosticStep.REMEMBER_CHOICE, DiagnosticStep.BOOTSTRAP,
                DiagnosticStep.LOGIN_REQUEST, DiagnosticStep.LOGIN, DiagnosticStep.LOGIN_REPLY, DiagnosticStep.QUESTION,
                DiagnosticStep.ANSWER, DiagnosticStep.BOOTSTRAP,
                DiagnosticStep.FINAL_LOGIN_REQUEST, DiagnosticStep.FINAL_LOGIN, DiagnosticStep.FINAL_LOGIN_REPLY,
                DiagnosticStep.ACCESS_RESULT, DiagnosticStep.SESSION, DiagnosticStep.ACCESS_SAVED,
            ),
            signIn.map { it.step },
        )
        assertEquals(true, signIn.single { it.step == DiagnosticStep.REMEMBER_CHOICE }.flag)
        assertEquals(250, signIn.single { it.step == DiagnosticStep.LOGIN }.code)
        assertEquals(DeviceAccessFinding.ISSUED, signIn.single { it.step == DiagnosticStep.ACCESS_RESULT }.access)
        assertEquals(true, signIn.single { it.step == DiagnosticStep.ACCESS_SAVED }.flag)

        val access = provider.deviceAccess
        now += 2 * HOUR_MS
        val client = EcoleDirecteSessionClient(transport, vault, clock = { now }, journal = events, diagnostics = journal)
        client.grades()
        client.schoolLife()
        val sync = journal.entries().drop(signIn.size)
        assertEquals(listOf(525, 200), sync.filter { it.step == DiagnosticStep.GRADES }.map { it.code })
        assertEquals(200, sync.single { it.step == DiagnosticStep.RENEWAL }.code)

        val session = vault.read()!!.session
        val written = file.readText() + DiagnosticPresenter.text("", journal.entries())
        listOf(
            "camille", "essai", "s3cret-pass", "4242", "device-1", access, session.remembered!!.accessToken, session.xToken, "session-0", "gtk-0",
            "2fa-start", "cn-value", "cv-value", "Quelle", "Lyon", "Lille", "http", "ecoledirecte.com", ".awp", "Session expirée",
        ).forEach { secret -> assertFalse(secret, written.contains(secret)) }
    }

    @Test fun `the transport returns replies and errors untouched and names how they ended`() {
        val journal = journal().apply { enable() }
        fun request(step: DiagnosticStep?) = EdRequest(EcoleDirecteProtocol.loginUrl(), "POST", emptyMap(), "data={}", 1, step)
        val refusal = reply(code(517, "Message privé du serveur"))
        val large = EdResponse(200, emptyMap(), """{"code":200,"data":"${"n".repeat(70_000)}"}""")
        assertSame(refusal, DiagnosticTransport({ refusal }, journal).execute(request(DiagnosticStep.LOGIN)))
        assertSame(large, DiagnosticTransport({ large }, journal).execute(request(DiagnosticStep.GRADES)))
        for (error in listOf(SocketTimeoutException("192.0.2.4"), UnknownHostException("host"))) {
            assertSame(error, runCatching { DiagnosticTransport({ throw error }, journal).execute(request(DiagnosticStep.RENEWAL)) }.exceptionOrNull())
        }
        DiagnosticTransport({ refusal }, journal).execute(request(null))

        val (shapes, seen) = journal.entries().drop(1).partition { it.facts != null }
        assertEquals("only the sign-in request has its shape noted", listOf(DiagnosticStep.LOGIN_REQUEST, DiagnosticStep.LOGIN_REPLY), shapes.map { it.step })
        assertEquals("a request without a name is not noted", 4, seen.size)
        assertEquals(listOf(517, 200, null, null), seen.map { it.code })
        assertEquals(
            listOf(DiagnosticOutcome.ANSWERED, DiagnosticOutcome.ANSWERED, DiagnosticOutcome.TIMEOUT, DiagnosticOutcome.NO_NETWORK),
            seen.map { it.outcome },
        )
        assertFalse(file.readText().contains("192.168") || file.readText().contains("privé"))
    }

    @Test fun `a journal that cannot write never disturbs the request`() {
        val journal = journal().apply { enable() }
        file.delete()
        assertTrue(file.mkdirs()) // A folder in place of the file makes every write fail.
        val answer = reply(JSONObject().put("code", 200))
        assertSame(answer, DiagnosticTransport({ answer }, journal).execute(EdRequest(EcoleDirecteProtocol.loginUrl(), "POST", emptyMap(), null, 1, DiagnosticStep.LOGIN)))
    }
}
