package uk.nathanwhite.betasapiens.ui

import java.time.format.DateTimeFormatter
import java.util.Locale
import uk.nathanwhite.betasapiens.data.remote.DeviceAccessFinding
import uk.nathanwhite.betasapiens.data.remote.SessionEvent
import uk.nathanwhite.betasapiens.data.remote.SessionLogEntry
import uk.nathanwhite.betasapiens.data.remote.SessionNotice

internal enum class SessionHealthLevel { GOOD, ATTENTION, DISCONNECTED }

internal data class SessionHealthCopy(val title: String, val detail: String, val level: SessionHealthLevel)

/** Plain-language state of the session, from the local journal only. Pure so each case is tested. */
internal object SessionHealthPresenter {
    private val waiting = setOf(
        SessionEvent.RENEWAL_POSTPONED, SessionEvent.RENEWAL_DOUBTED, SessionEvent.STORE_BUSY, SessionEvent.SAVE_POSTPONED,
    )
    private const val AT_EXPIRY = "une reconnexion sera demandée à l’expiration de la session."

    /** Sign-ins that cannot be renewed, each with its exact reason. The first one is from 1.1.1 and before. */
    private val withoutAccess = mapOf(
        SessionEvent.SIGNED_IN_WITHOUT_DEVICE to "Cette connexion n’a pas d’accès d’appareil : $AT_EXPIRY",
        SessionEvent.SIGNED_IN_NOT_REMEMBERED to "« Rester connecté » n’était pas demandé lors de cette connexion : $AT_EXPIRY",
        SessionEvent.SIGNED_IN_ACCESS_ABSENT to "ÉcoleDirecte n’a pas fourni l’accès d’appareil demandé : $AT_EXPIRY",
        SessionEvent.SIGNED_IN_ACCESS_UNUSABLE to "ÉcoleDirecte a envoyé un accès d’appareil que BetaSapiens n’a pas pu utiliser : $AT_EXPIRY",
    )
    private val signIns = withoutAccess.keys + SessionEvent.SIGNED_IN
    private val stamp = DateTimeFormatter.ofPattern("d MMM · HH:mm", Locale.FRENCH)

    fun describe(connected: Boolean, reconnect: String?, log: List<SessionLogEntry>, now: Long): SessionHealthCopy {
        if (!connected) return SessionHealthCopy("Reconnexion nécessaire", reconnect ?: SessionNotice.SIGNED_OUT, SessionHealthLevel.DISCONNECTED)
        val latest = log.lastOrNull()
        val signIn = log.lastOrNull { it.event in signIns }
        val renewal = log.lastOrNull { it.event == SessionEvent.RENEWED }?.takeIf { signIn == null || it.at >= signIn.at }
        return when {
            latest != null && latest.event in waiting -> SessionHealthCopy(
                "Connecté, renouvellement en attente",
                "${latest.event.label}. Nouvel essai à la prochaine synchronisation, sans mot de passe.",
                SessionHealthLevel.ATTENTION,
            )
            renewal != null -> SessionHealthCopy(
                "Connecté",
                "Session renouvelée automatiquement ${SyncStatusPresenter.age(renewal.at, now)}, sans mot de passe.",
                SessionHealthLevel.GOOD,
            )
            signIn != null && signIn.event in withoutAccess -> SessionHealthCopy(
                "Connecté, sans renouvellement automatique",
                withoutAccess.getValue(signIn.event),
                SessionHealthLevel.ATTENTION,
            )
            signIn != null -> SessionHealthCopy(
                "Connecté",
                "ÉcoleDirecte a reconnu cet appareil : la session se renouvellera sans mot de passe.",
                SessionHealthLevel.GOOD,
            )
            else -> SessionHealthCopy(
                "Connecté",
                "Le renouvellement automatique sera confirmé à la prochaine expiration de la session.",
                SessionHealthLevel.GOOD,
            )
        }
    }

    /** Said right after a sign-in that asked to stay connected without obtaining a usable access. */
    fun signInNote(access: DeviceAccessFinding): String? = when (access) {
        DeviceAccessFinding.ISSUED, DeviceAccessFinding.NOT_REQUESTED -> null
        else -> withoutAccess[SessionEvent.signedIn(access)]
    }

    fun date(at: Long): String = at.atParis().format(stamp)

    /** Text the user may choose to share: versions, dates and reasons, nothing personal. */
    fun report(version: String, androidSdk: Int, health: SessionHealthCopy, log: List<SessionLogEntry>, lastSyncAt: Long?): String = buildString {
        appendLine("BetaSapiens $version · Android API $androidSdk")
        appendLine("Session : ${health.title}")
        appendLine("Dernière synchronisation réussie : ${lastSyncAt?.let(::date) ?: "aucune"}")
        appendLine("Journal :")
        if (log.isEmpty()) appendLine("- vide")
        log.asReversed().forEach { appendLine("- ${date(it.at)} : ${it.event.label}") }
    }.trimEnd()
}
