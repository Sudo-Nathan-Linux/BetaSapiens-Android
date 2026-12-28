package uk.nathanwhite.betasapiens.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncStatusPresenterTest {
    private val now = 1_765_000_000_000L
    private val minute = 60_000L
    private val hour = 60 * minute

    @Test
    fun `a first launch invites a first sync without claiming any data`() {
        val copy = SyncStatusPresenter.describe(lastSyncAt = null, lastError = null, syncing = false, now = now)
        assertEquals("Jamais synchronisé", copy.title)
        assertEquals(SyncTone.IDLE, copy.tone)
        assertEquals("Synchroniser", copy.action)
        assertFalse(copy.detail.contains("hors ligne"))
    }

    @Test
    fun `a recent sync is fresh and says the data stays available offline`() {
        val copy = SyncStatusPresenter.describe(now - 5 * minute, null, false, now)
        assertEquals("Synchronisé il y a 5 min", copy.title)
        assertEquals(SyncTone.FRESH, copy.tone)
        assertTrue(copy.detail.contains("hors ligne"))
    }

    @Test
    fun `data older than a day is flagged without being hidden`() {
        val copy = SyncStatusPresenter.describe(now - 30 * hour, null, false, now)
        assertEquals(SyncTone.IDLE, copy.tone)
        assertEquals("Synchronisé hier", copy.title)
        assertTrue(copy.detail.contains("plus d’un jour"))
    }

    @Test
    fun `a failed sync keeps the cached data visible and offers a retry`() {
        val copy = SyncStatusPresenter.describe(now - 2 * hour, "Passerelle introuvable : vérifie la connexion Internet de l’appareil.", false, now)
        assertEquals(SyncTone.PROBLEM, copy.tone)
        assertEquals("Réessayer", copy.action)
        assertTrue(copy.detail.startsWith("Passerelle introuvable"))
        assertTrue(copy.detail.contains("Dernier succès il y a 2 h. Données disponibles hors ligne."))
    }

    @Test
    fun `a failure before any sync does not mention offline data`() {
        val copy = SyncStatusPresenter.describe(null, "Erreur fictive", false, now)
        assertEquals(SyncTone.PROBLEM, copy.tone)
        assertEquals("Erreur fictive", copy.detail)
    }

    @Test
    fun `a blank stored error is ignored`() {
        assertEquals(SyncTone.FRESH, SyncStatusPresenter.describe(now - minute, "   ", false, now).tone)
    }

    @Test
    fun `an ongoing sync wins over a previous error and keeps data readable`() {
        val copy = SyncStatusPresenter.describe(now - 3 * hour, "Erreur fictive", syncing = true, now = now)
        assertEquals(SyncTone.BUSY, copy.tone)
        assertTrue(copy.detail.contains("restent consultables"))
        assertEquals("Premier chargement depuis ÉcoleDirecte.", SyncStatusPresenter.describe(null, null, true, now).detail)
    }

    @Test
    fun `relative ages are short, French and never negative`() {
        assertEquals("à l’instant", SyncStatusPresenter.age(now + 10 * minute, now))
        assertEquals("à l’instant", SyncStatusPresenter.age(now - 59_000L, now))
        assertEquals("il y a 59 min", SyncStatusPresenter.age(now - 59 * minute, now))
        assertEquals("il y a 23 h", SyncStatusPresenter.age(now - 23 * hour, now))
        assertEquals("hier", SyncStatusPresenter.age(now - 47 * hour, now))
        assertEquals("il y a 3 jours", SyncStatusPresenter.age(now - 72 * hour, now))
    }
}
