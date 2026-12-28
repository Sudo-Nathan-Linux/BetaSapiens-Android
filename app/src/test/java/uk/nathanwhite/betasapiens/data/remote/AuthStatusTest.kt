package uk.nathanwhite.betasapiens.data.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthStatusTest {
    @Test
    fun `second factor indicator derives only from real results`() {
        assertEquals(SecondFactorStatus.NOT_REQUESTED, AuthIndicator.secondFactorStatus(AuthResult.Authenticated("Camille", remembered = false, secondFactor = false)))
        assertEquals(SecondFactorStatus.REQUESTED, AuthIndicator.secondFactorStatus(AuthResult.Authenticated("Camille", remembered = true, secondFactor = true)))
        assertNull(AuthIndicator.secondFactorStatus(AuthResult.Challenge("c", "Question ?", listOf("a"))))
        assertNull(AuthIndicator.secondFactorStatus(AuthResult.Failure("nope", AuthFailureKind.INVALID_CREDENTIALS)))
    }

    @Test
    fun `second factor status keys are stable and sanitized`() {
        assertEquals(SecondFactorStatus.REQUESTED, SecondFactorStatus.fromKey("requested"))
        assertEquals(SecondFactorStatus.NOT_REQUESTED, SecondFactorStatus.fromKey("not_requested"))
        assertEquals(SecondFactorStatus.UNKNOWN, SecondFactorStatus.fromKey("hacked"))
        assertEquals(SecondFactorStatus.UNKNOWN, SecondFactorStatus.fromKey(null))
    }

    @Test
    fun `an unrequested sign-out is explained at launch, and only that one`() {
        assertEquals(SessionNotice.EXPIRED, SessionNotice.startupMessage(hasSession = false, lastSyncError = SessionNotice.EXPIRED))
        assertNull(SessionNotice.startupMessage(hasSession = true, lastSyncError = SessionNotice.EXPIRED))
        assertNull(SessionNotice.startupMessage(hasSession = false, lastSyncError = "ÉcoleDirecte est injoignable pour le moment."))
        assertNull(SessionNotice.startupMessage(hasSession = false, lastSyncError = null))
        // It must survive the 180-character cap applied when the sync error is stored.
        assertTrue(SessionNotice.EXPIRED.length <= 180)
    }

    @Test
    fun `startup is decided offline and keeps cached data reachable`() {
        assertEquals(StartupRoute.SESSION, StartupPolicy.route(hasSession = true, hasCache = true, signedOutExplicitly = false, legacyReenrollment = false))
        assertEquals(StartupRoute.SESSION, StartupPolicy.route(hasSession = true, hasCache = false, signedOutExplicitly = false, legacyReenrollment = false))
        // Expired session or outage: cached data stays visible with a reconnect action.
        assertEquals(StartupRoute.CACHED_RECONNECT, StartupPolicy.route(hasSession = false, hasCache = true, signedOutExplicitly = false, legacyReenrollment = false))
        // Former relay installs keep their data and are asked to re-enrol once.
        assertEquals(StartupRoute.CACHED_RECONNECT, StartupPolicy.route(hasSession = false, hasCache = true, signedOutExplicitly = false, legacyReenrollment = true))
        assertEquals(StartupRoute.LOGIN, StartupPolicy.route(hasSession = false, hasCache = false, signedOutExplicitly = false, legacyReenrollment = true))
        // An explicit sign-out goes back to the form.
        assertEquals(StartupRoute.LOGIN, StartupPolicy.route(hasSession = false, hasCache = true, signedOutExplicitly = true, legacyReenrollment = false))
        assertEquals(StartupRoute.LOGIN, StartupPolicy.route(hasSession = false, hasCache = false, signedOutExplicitly = false, legacyReenrollment = false))
    }

    @Test
    fun `the account fence binds one student and refuses another`() {
        val fence = AccountFence.fingerprint(4242)
        assertEquals(fence, AccountFence.fingerprint(4242))
        assertNotEquals(fence, AccountFence.fingerprint(4243))
        assertTrue("the raw id is never stored", !fence.contains("4242"))
        // Pinned: changing the digest would lock every existing install out of its own cache.
        assertEquals("bac2fea7365e09d5bcd54bdf229076a1", fence)
        assertEquals(AccountFence.Decision.BIND, AccountFence.decide(null, 4242))
        assertEquals(AccountFence.Decision.SAME, AccountFence.decide(fence, 4242))
        assertEquals(AccountFence.Decision.MISMATCH, AccountFence.decide(fence, 9999))
    }

    @Test
    fun `indicator labels never pretend a verification happened`() {
        assertTrue(AuthIndicator.label(SecondFactorStatus.NOT_REQUESTED).contains("Aucune vérification secondaire demandée"))
        assertTrue(AuthIndicator.label(SecondFactorStatus.REQUESTED).isNotBlank())
        assertTrue(AuthIndicator.label(SecondFactorStatus.UNKNOWN).isNotBlank())
        assertEquals(3, SecondFactorStatus.entries.map { AuthIndicator.label(it) }.toSet().size)
    }
}
