package uk.nathanwhite.betasapiens.data.remote

/**
 * Why the ÉcoleDirecte session changed state. Only a date and one of these reasons are ever kept:
 * no identifier, no token, no provider wording. It is what makes an unexpected reconnection
 * explainable afterwards instead of guessed.
 */
enum class SessionEvent(val key: String, val label: String) {
    SIGNED_IN("signed_in", "Connexion réussie, accès d’appareil fourni"),
    /** Written up to 1.1.1, which did not note the reason. Still read, no longer written. */
    SIGNED_IN_WITHOUT_DEVICE("signed_in_without_device", "Connexion réussie, sans accès d’appareil"),
    SIGNED_IN_NOT_REMEMBERED("signed_in_not_remembered", "Connexion réussie, « Rester connecté » non demandé"),
    SIGNED_IN_ACCESS_ABSENT("signed_in_access_absent", "Connexion réussie, accès d’appareil demandé mais absent de la réponse d’ÉcoleDirecte"),
    SIGNED_IN_ACCESS_UNUSABLE("signed_in_access_unusable", "Connexion réussie, accès d’appareil reçu mais inutilisable par BetaSapiens"),
    RENEWED("renewed", "Session renouvelée automatiquement"),
    RENEWAL_POSTPONED("renewal_postponed", "Renouvellement reporté : ÉcoleDirecte injoignable ou indisponible"),
    RENEWAL_DOUBTED("renewal_doubted", "Renouvellement à confirmer : réponse « session expirée »"),
    RENEWAL_REFUSED("renewal_refused", "Renouvellement refusé par ÉcoleDirecte"),
    SECOND_FACTOR_REQUIRED("second_factor_required", "Nouvelle vérification demandée par ÉcoleDirecte"),
    NO_DEVICE_ACCESS("no_device_access", "Session expirée, sans accès d’appareil pour la renouveler"),
    STORE_BUSY("store_busy", "Stockage sécurisé Android momentanément indisponible"),
    KEY_LOST("key_lost", "Clé de sécurité Android perdue"),
    SAVE_POSTPONED("save_postponed", "Enregistrement de la session reporté"),
    SIGNED_OUT("signed_out", "Déconnexion demandée sur l’appareil");

    companion object {
        fun fromKey(key: String): SessionEvent? = entries.firstOrNull { it.key == key }

        /** The successful sign-in event that says exactly what became of the device access. */
        fun signedIn(access: DeviceAccessFinding): SessionEvent = when (access) {
            DeviceAccessFinding.ISSUED -> SIGNED_IN
            DeviceAccessFinding.NOT_REQUESTED -> SIGNED_IN_NOT_REMEMBERED
            DeviceAccessFinding.ABSENT -> SIGNED_IN_ACCESS_ABSENT
            DeviceAccessFinding.OTHER_ACCOUNT, DeviceAccessFinding.OVERSIZED, DeviceAccessFinding.UNREADABLE -> SIGNED_IN_ACCESS_UNUSABLE
        }
    }
}

data class SessionLogEntry(val at: Long, val event: SessionEvent)

internal fun interface SessionJournal {
    suspend fun record(event: SessionEvent, at: Long)

    companion object { val None = SessionJournal { _, _ -> } }
}

/** Bounded text form of the journal, stored with the other preferences. */
internal object SessionLog {
    const val MAX_ENTRIES = 20

    /** The same event in a row only moves its date, so a month of renewals does not hide a refusal. */
    fun append(log: List<SessionLogEntry>, entry: SessionLogEntry): List<SessionLogEntry> {
        val kept = if (log.lastOrNull()?.event == entry.event) log.dropLast(1) else log
        return (kept + entry).takeLast(MAX_ENTRIES)
    }

    fun encode(log: List<SessionLogEntry>): String = log.joinToString(";") { "${it.at}|${it.event.key}" }

    fun decode(raw: String?): List<SessionLogEntry> = raw.orEmpty().split(';').mapNotNull { part ->
        val at = part.substringBefore('|', "").toLongOrNull()
        val event = SessionEvent.fromKey(part.substringAfter('|', ""))
        if (at == null || event == null) null else SessionLogEntry(at, event)
    }
}
