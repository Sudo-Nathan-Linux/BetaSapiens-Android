package uk.nathanwhite.betasapiens.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

enum class SyncTone { IDLE, FRESH, BUSY, PROBLEM }

/** What the home screen says about the cached data; pure so every state is unit-tested. */
data class SyncStatusCopy(val title: String, val detail: String, val tone: SyncTone, val action: String)

internal object SyncStatusPresenter {
    private const val MINUTE = 60_000L
    private const val HOUR = 60 * MINUTE
    private const val DAY = 24 * HOUR

    fun describe(lastSyncAt: Long?, lastError: String?, syncing: Boolean, now: Long): SyncStatusCopy {
        val error = lastError?.trim()?.takeIf { it.isNotEmpty() }
        return when {
            syncing -> SyncStatusCopy(
                "Synchronisation en cours…",
                if (lastSyncAt == null) "Premier chargement depuis ÉcoleDirecte."
                else "Tes données restent consultables pendant la synchronisation.",
                SyncTone.BUSY,
                "Synchronisation…",
            )
            error != null && lastSyncAt != null -> SyncStatusCopy(
                "Dernière synchronisation échouée",
                "$error\nDernier succès ${age(lastSyncAt, now)}. Données disponibles hors ligne.",
                SyncTone.PROBLEM,
                "Réessayer",
            )
            error != null -> SyncStatusCopy("Synchronisation impossible", error, SyncTone.PROBLEM, "Réessayer")
            lastSyncAt == null -> SyncStatusCopy(
                "Jamais synchronisé",
                "Lance une première synchronisation pour charger notes, devoirs et planning.",
                SyncTone.IDLE,
                "Synchroniser",
            )
            now - lastSyncAt >= DAY -> SyncStatusCopy(
                "Synchronisé ${age(lastSyncAt, now)}",
                "Les données datent de plus d’un jour ; elles restent consultables hors ligne.",
                SyncTone.IDLE,
                "Actualiser",
            )
            else -> SyncStatusCopy(
                "Synchronisé ${age(lastSyncAt, now)}",
                "Données enregistrées sur l’appareil, consultables hors ligne.",
                SyncTone.FRESH,
                "Actualiser",
            )
        }
    }

    /** Short French relative age; a clock moved backwards reads as "à l’instant", never negative. */
    fun age(from: Long, now: Long): String {
        val elapsed = (now - from).coerceAtLeast(0L)
        return when {
            elapsed < MINUTE -> "à l’instant"
            elapsed < HOUR -> "il y a ${elapsed / MINUTE} min"
            elapsed < DAY -> "il y a ${elapsed / HOUR} h"
            elapsed < 2 * DAY -> "hier"
            else -> "il y a ${elapsed / DAY} jours"
        }
    }
}

/**
 * Always-visible sync entry point on the home screen: freshness, last failure and a labelled action
 * reachable with one tap, rather than a lone icon in the header.
 */
@Composable
fun SyncStatusCard(lastSyncAt: Long?, lastError: String?, syncing: Boolean, onSync: () -> Unit, modifier: Modifier = Modifier) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(lastSyncAt, syncing) {
        while (true) {
            now = System.currentTimeMillis()
            delay(30_000)
        }
    }
    val copy = SyncStatusPresenter.describe(lastSyncAt, lastError, syncing, now)
    val colors = MaterialTheme.colorScheme
    val problem = copy.tone == SyncTone.PROBLEM
    val icon = when (copy.tone) {
        SyncTone.FRESH -> Icons.Rounded.CloudDone
        SyncTone.PROBLEM -> Icons.Rounded.CloudOff
        SyncTone.BUSY -> Icons.Rounded.Sync
        SyncTone.IDLE -> Icons.Rounded.History
    }
    // Quiet one-line status when all is well; a real card only when something needs attention.
    Surface(
        modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = if (problem) colors.errorContainer else Color.Transparent,
        contentColor = if (problem) colors.onErrorContainer else colors.onSurfaceVariant,
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = if (problem) 14.dp else 2.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(icon, null, Modifier.size(18.dp))
            // Only a problem interrupts TalkBack: a relative age changes every minute.
            val announced = if (problem) Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
                else Modifier.semantics(mergeDescendants = true) { }
            Column(Modifier.weight(1f).padding(vertical = if (problem) 10.dp else 4.dp).then(announced)) {
                Text(copy.title, style = MaterialTheme.typography.bodyMedium)
                if (problem || lastSyncAt == null) Text(copy.detail, style = MaterialTheme.typography.bodySmall)
            }
            if (syncing) CircularProgressIndicator(Modifier.padding(end = 12.dp).size(20.dp), strokeWidth = 2.dp)
            else TextButton(
                onClick = onSync,
                colors = if (problem) ButtonDefaults.textButtonColors(contentColor = colors.onErrorContainer) else ButtonDefaults.textButtonColors(),
            ) { Text(copy.action) }
        }
    }
}
