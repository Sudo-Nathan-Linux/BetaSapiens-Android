package uk.nathanwhite.betasapiens.data.remote

import java.security.MessageDigest

/**
 * Non-sensitive login indicator. ÉcoleDirecte alone decides whether a second factor is required;
 * this app only records what really happened, and never simulates a verification.
 */
enum class SecondFactorStatus(val key: String) {
    UNKNOWN("unknown"), NOT_REQUESTED("not_requested"), REQUESTED("requested");

    companion object { fun fromKey(key: String?): SecondFactorStatus = entries.firstOrNull { it.key == key } ?: UNKNOWN }
}

/** Explains why a reconnection is needed, when it was not the user's own choice. */
object SessionNotice {
    const val EXPIRED = "Ta session ÉcoleDirecte a expiré. Reconnecte-toi pour la réactiver — tes données restent sur l’appareil."
    const val REVOKED = "ÉcoleDirecte a révoqué ta session. Reconnecte-toi ; tes données restent sur l’appareil."

    /** Shown once to installs that were signed in through the former BetaSapiens relay. */
    const val LEGACY_REENROLLMENT = "BetaSapiens se connecte désormais directement à ÉcoleDirecte. Reconnecte-toi une fois : tes notes, devoirs et objectifs restent sur l’appareil."

    const val SIGNED_OUT = "Tu n’es pas connecté à ÉcoleDirecte. Les données affichées sont celles de la dernière synchronisation."

    /** ÉcoleDirecte wants the user to answer again: the app never does it in their place. */
    const val SECOND_FACTOR = "ÉcoleDirecte demande une nouvelle vérification. Reconnecte-toi pour y répondre ; tes données restent sur l’appareil."

    /** The session is still on disk but Android cannot decrypt it any more. */
    const val KEY_LOST = "Android a perdu la clé qui protégeait ta session. Reconnecte-toi une fois ; tes données restent sur l’appareil."

    /** Temporary: the session is intact, so nobody is asked to sign in again. */
    const val STORE_BUSY = "Le stockage sécurisé d’Android est momentanément indisponible. Ta session est conservée : réessaie dans un instant."

    /** True for the messages that really mean "sign in again", as opposed to a temporary failure. */
    fun asksReconnection(message: String?): Boolean = message == EXPIRED || message == REVOKED || message == SECOND_FACTOR ||
        message == KEY_LOST || message == EcoleDirecteSessionClient.RENEWAL_REFUSED

    /** Only shown when no session is stored *and* the last recorded failure was that rejection. */
    fun startupMessage(hasSession: Boolean, lastSyncError: String?): String? =
        if (!hasSession && asksReconnection(lastSyncError)) lastSyncError else null
}

/** Where the app opens. Decided from local state only: no network call happens at startup. */
enum class StartupRoute {
    /** A direct session is stored: open the cached data and sync normally. */
    SESSION,
    /** No usable session but cached data exists: open it read-only with a visible reconnect action. */
    CACHED_RECONNECT,
    /** Nothing cached (or the user signed out explicitly): show the sign-in form. */
    LOGIN,
}

object StartupPolicy {
    fun route(hasSession: Boolean, hasCache: Boolean, signedOutExplicitly: Boolean, legacyReenrollment: Boolean): StartupRoute = when {
        hasSession -> StartupRoute.SESSION
        legacyReenrollment -> if (hasCache) StartupRoute.CACHED_RECONNECT else StartupRoute.LOGIN
        signedOutExplicitly -> StartupRoute.LOGIN
        hasCache -> StartupRoute.CACHED_RECONNECT
        else -> StartupRoute.LOGIN
    }
}

/**
 * Binds the local cache to one student. Only a salted digest of the provider's student id is
 * stored; a different student can only use this device after an explicit account reset.
 */
object AccountFence {
    enum class Decision { BIND, SAME, MISMATCH }

    fun fingerprint(studentId: Long): String = MessageDigest.getInstance("SHA-256")
        .digest("betasapiens:ecoledirecte:eleve:$studentId".toByteArray(Charsets.UTF_8))
        .take(16).joinToString("") { "%02x".format(it) }

    fun decide(storedFence: String?, studentId: Long): Decision = when (storedFence) {
        null -> Decision.BIND
        fingerprint(studentId) -> Decision.SAME
        else -> Decision.MISMATCH
    }

    const val MISMATCH_MESSAGE = "Ce compte ÉcoleDirecte ne correspond pas aux données enregistrées sur cet appareil. Pour changer de compte, efface d’abord les données locales."
}

object AuthIndicator {
    /** Only a real successful authentication updates the indicator; challenges and failures return null. */
    fun secondFactorStatus(result: AuthResult): SecondFactorStatus? =
        if (result is AuthResult.Authenticated) {
            if (result.secondFactor) SecondFactorStatus.REQUESTED else SecondFactorStatus.NOT_REQUESTED
        } else null

    fun label(status: SecondFactorStatus): String = when (status) {
        SecondFactorStatus.UNKNOWN -> "Aucune connexion récente enregistrée sur cet appareil"
        SecondFactorStatus.NOT_REQUESTED -> "Aucune vérification secondaire demandée lors de cette connexion"
        SecondFactorStatus.REQUESTED -> "Vérification secondaire ÉcoleDirecte validée lors de la dernière connexion"
    }
}
