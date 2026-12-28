package uk.nathanwhite.betasapiens.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.nathanwhite.betasapiens.data.remote.DeviceAccessFinding
import uk.nathanwhite.betasapiens.data.remote.DiagnosticEntry
import uk.nathanwhite.betasapiens.data.remote.DiagnosticOutcome
import uk.nathanwhite.betasapiens.data.remote.DiagnosticStep
import uk.nathanwhite.betasapiens.data.remote.SessionEvent
import uk.nathanwhite.betasapiens.data.remote.SessionLogEntry
import uk.nathanwhite.betasapiens.data.remote.SessionNotice
import uk.nathanwhite.betasapiens.notifications.NotificationRouting

class SessionHealthTest {
    private val now = 1_796_000_000_000L
    private val hour = 3_600_000L

    private fun health(vararg events: Pair<Long, SessionEvent>, connected: Boolean = true, reconnect: String? = null) =
        SessionHealthPresenter.describe(connected, reconnect, events.map { SessionLogEntry(now - it.first * hour, it.second) }, now)

    @Test fun `a renewed session says when, and that no password was needed`() {
        val copy = health(48L to SessionEvent.SIGNED_IN, 3L to SessionEvent.RENEWED)
        assertEquals(SessionHealthLevel.GOOD, copy.level)
        assertTrue(copy.detail, copy.detail.contains("il y a 3 h") && copy.detail.contains("sans mot de passe"))
    }

    @Test fun `a postponed renewal is a wait, not a sign-out`() {
        val copy = health(48L to SessionEvent.SIGNED_IN, 1L to SessionEvent.RENEWAL_POSTPONED)
        assertEquals(SessionHealthLevel.ATTENTION, copy.level)
        assertTrue(copy.title.startsWith("Connecté"))
    }

    @Test fun `a sign-in without device access warns before the expiry`() {
        val copy = health(72L to SessionEvent.RENEWED, 1L to SessionEvent.SIGNED_IN_WITHOUT_DEVICE)
        assertEquals("an older renewal belongs to another sign-in", SessionHealthLevel.ATTENTION, copy.level)
        assertTrue(copy.title.contains("sans renouvellement"))
    }

    @Test fun `each sign-in without renewal says exactly why, and promises nothing`() {
        val reasons = mapOf(
            DeviceAccessFinding.NOT_REQUESTED to "n’était pas demandé",
            DeviceAccessFinding.ABSENT to "n’a pas fourni l’accès d’appareil demandé",
            DeviceAccessFinding.OVERSIZED to "n’a pas pu utiliser",
        )
        for ((finding, words) in reasons) {
            val copy = health(1L to SessionEvent.signedIn(finding))
            assertEquals("Connecté, sans renouvellement automatique", copy.title)
            assertTrue(copy.detail, copy.detail.contains(words) && copy.detail.contains("à l’expiration de la session"))
        }
        assertNull("nothing to announce when it was not asked", SessionHealthPresenter.signInNote(DeviceAccessFinding.NOT_REQUESTED))
        assertNull(SessionHealthPresenter.signInNote(DeviceAccessFinding.ISSUED))
        assertTrue(SessionHealthPresenter.signInNote(DeviceAccessFinding.ABSENT)!!.startsWith("ÉcoleDirecte n’a pas fourni"))
    }

    @Test fun `the detailed text follows the usual report and says when it is shortened`() {
        val entries = List(5) { DiagnosticEntry(now + it, DiagnosticStep.LOGIN, DiagnosticOutcome.ANSWERED, http = 200, code = 250, durationMs = 400L + it) }
        val text = DiagnosticPresenter.text("Rapport", entries, max = 2)
        assertTrue(text.startsWith("Rapport\n\nJournal détaillé (2 plus récents sur 5) :"))
        assertTrue(text.lines()[3].endsWith("Envoi des identifiants — réponse reçue, HTTP 200, code 250, 404 ms"))
        assertEquals(5, text.lines().size)
        assertTrue(DiagnosticPresenter.text("Rapport", entries).contains("Journal détaillé (5) :"))
    }

    @Test fun `a disconnection keeps its precise reason, and an upgrade without journal stays calm`() {
        val refused = health(connected = false, reconnect = SessionNotice.SECOND_FACTOR)
        assertEquals(SessionHealthLevel.DISCONNECTED, refused.level)
        assertEquals(SessionNotice.SECOND_FACTOR, refused.detail)
        assertEquals(SessionHealthLevel.GOOD, health().level)
    }

    @Test fun `the shared report lists reasons, newest first, and nothing else`() {
        val log = listOf(SessionLogEntry(now - hour, SessionEvent.SIGNED_IN), SessionLogEntry(now, SessionEvent.RENEWED))
        val report = SessionHealthPresenter.report("1.1.0", 35, health(), log, null)
        assertTrue(report.startsWith("BetaSapiens 1.1.0 · Android API 35"))
        assertTrue(report.indexOf(SessionEvent.RENEWED.label) < report.indexOf(SessionEvent.SIGNED_IN.label))
        assertTrue(report.contains("Dernière synchronisation réussie : aucune"))
        assertFalse(report.contains("@"))
    }

    @Test fun `a notification opens the tab it talks about`() {
        assertEquals(AppDestination.GRADES, NotificationRouting.destination("grade:42:added"))
        assertEquals(AppDestination.HOMEWORK, NotificationRouting.destination("reminder:42:24h"))
        assertEquals(AppDestination.HOMEWORK, NotificationRouting.destination("homework:42:added"))
        assertEquals(AppDestination.TIMETABLE, NotificationRouting.destination("course:7:cancelled"))
        assertEquals(AppDestination.HOME, NotificationRouting.destination("summary:morning:2026-12-07"))
        assertNull(NotificationRouting.destination("unknown"))
        assertNull(NotificationRouting.destination(null))
    }
}
