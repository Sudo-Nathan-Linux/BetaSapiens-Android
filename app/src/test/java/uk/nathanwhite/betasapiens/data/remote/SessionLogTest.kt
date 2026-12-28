package uk.nathanwhite.betasapiens.data.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionLogTest {
    @Test fun `the log round-trips and ignores anything it does not know`() {
        val log = listOf(SessionLogEntry(10, SessionEvent.SIGNED_IN), SessionLogEntry(20, SessionEvent.RENEWED))
        assertEquals(log, SessionLog.decode(SessionLog.encode(log)))
        assertEquals(emptyList<SessionLogEntry>(), SessionLog.decode(null))
        assertEquals(emptyList<SessionLogEntry>(), SessionLog.decode("nonsense;12|unknown;|renewed"))
    }

    /** Same text as the report sent from the S24 on 27 December 2026. */
    @Test fun `entries written by 1_1_1 are still read, next to the more precise ones`() {
        val log = SessionLog.append(
            SessionLog.decode("10|signed_in_without_device;20|no_device_access"),
            SessionLogEntry(30, SessionEvent.signedIn(DeviceAccessFinding.ABSENT)),
        )
        assertEquals(
            listOf(
                "Connexion réussie, sans accès d’appareil",
                "Session expirée, sans accès d’appareil pour la renouveler",
                "Connexion réussie, accès d’appareil demandé mais absent de la réponse d’ÉcoleDirecte",
            ),
            SessionLog.decode(SessionLog.encode(log)).map { it.event.label },
        )
        assertTrue("the vague entry is no longer written", DeviceAccessFinding.entries.none { SessionEvent.signedIn(it) == SessionEvent.SIGNED_IN_WITHOUT_DEVICE })
    }

    @Test fun `repeated events collapse into the latest one and the log stays bounded`() {
        var log = listOf(SessionLogEntry(1, SessionEvent.SIGNED_IN))
        log = SessionLog.append(log, SessionLogEntry(2, SessionEvent.RENEWED))
        log = SessionLog.append(log, SessionLogEntry(3, SessionEvent.RENEWED))
        assertEquals(listOf(1L, 3L), log.map { it.at })
        repeat(100) { index ->
            val event = if (index % 2 == 0) SessionEvent.RENEWAL_POSTPONED else SessionEvent.RENEWED
            log = SessionLog.append(log, SessionLogEntry(10L + index, event))
        }
        assertEquals(SessionLog.MAX_ENTRIES, log.size)
        assertEquals(109L, log.last().at)
    }

    @Test fun `keys are unique and labels never look like a secret`() {
        assertEquals(SessionEvent.entries.size, SessionEvent.entries.map { it.key }.toSet().size)
        assertTrue(SessionEvent.entries.all { it.label.isNotBlank() && it.key.matches(Regex("[a-z_]+")) })
    }

    @Test fun `notices fit the storage cap and only real sign-outs ask to reconnect`() {
        val notices = listOf(
            SessionNotice.EXPIRED, SessionNotice.KEY_LOST, SessionNotice.STORE_BUSY,
            SessionNotice.SECOND_FACTOR, EcoleDirecteSessionClient.RENEWAL_REFUSED,
        )
        assertTrue(notices.all { it.length <= 180 })
        assertEquals(notices - SessionNotice.STORE_BUSY, notices.filter(SessionNotice::asksReconnection))
    }
}
