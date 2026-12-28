package uk.nathanwhite.betasapiens.data.remote

/** Why an authentication did not succeed; the UI words each case differently. */
enum class AuthFailureKind {
    /** ÉcoleDirecte said the identifier or password is wrong (code 505). */
    INVALID_CREDENTIALS,
    /** The device could not reach ÉcoleDirecte, or the exchange was cut. */
    NETWORK,
    /** ÉcoleDirecte answered but refused this access (HTTP 403, blocked account, other code). */
    PROVIDER_REFUSED,
    /** ÉcoleDirecte is unavailable or answered something unreadable. */
    PROVIDER_UNAVAILABLE,
    /** ÉcoleDirecte asked for a second-factor mode this app does not support (e.g. TOTP). */
    MFA_UNSUPPORTED,
    /** ÉcoleDirecte refused the verification answer. */
    MFA_REJECTED,
    /** The verification expired, was already answered, or was interrupted. */
    MFA_EXPIRED,
    /** The authenticated student is not the one whose data is cached on this device. */
    ACCOUNT_MISMATCH,
    /** Local storage or input problem. */
    LOCAL,
}

/**
 * What a sign-in or renewal reply contained about the device access. A category only: the access
 * itself is never part of it, which is why it may be shown and logged.
 */
enum class DeviceAccessFinding(val key: String, val label: String) {
    NOT_REQUESTED("not_requested", "non demandé"),
    ISSUED("issued", "fourni pour cet élève"),
    ABSENT("absent", "absent de la réponse"),
    /** Never used: the account that holds it does not cover the signed-in student. */
    OTHER_ACCOUNT("other_account", "présent uniquement sur un compte sans lien avec cet élève"),
    OVERSIZED("oversized", "présent mais trop long"),
    UNREADABLE("unreadable", "présent mais dans un format inattendu"),
}

sealed interface AuthResult {
    data class Authenticated(
        val displayName: String,
        val remembered: Boolean,
        val secondFactor: Boolean,
        val deviceAccess: DeviceAccessFinding = if (remembered) DeviceAccessFinding.ISSUED else DeviceAccessFinding.NOT_REQUESTED,
    ) : AuthResult

    /** [question] and [choices] are ÉcoleDirecte's own decoded wording; nothing is invented. */
    data class Challenge(val challengeId: String, val question: String, val choices: List<String>) : AuthResult

    data class Failure(val message: String, val kind: AuthFailureKind) : AuthResult
}
