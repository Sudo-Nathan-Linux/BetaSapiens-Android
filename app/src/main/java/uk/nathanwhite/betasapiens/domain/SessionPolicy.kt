package uk.nathanwhite.betasapiens.domain

import java.net.URI

object SessionPolicy {
    /** The only school origin the app may contact: the official ÉcoleDirecte API over HTTPS. */
    const val SCHOOL_ORIGIN = "https://api.ecoledirecte.com"

    fun isAllowedSchoolEndpoint(raw: String): Boolean = try {
        val uri = URI(raw)
        uri.scheme == "https" && uri.host == "api.ecoledirecte.com" && uri.port == -1 && uri.userInfo == null &&
            uri.rawPath.orEmpty().startsWith("/v3/")
    } catch (_: Exception) { false }

    fun safeError(raw: String): String = raw
        .replace(Regex("(?i)(password|motdepasse|session_id|token|accesstoken)=([^\\s]+)"), "$1=[REDACTED]")
        .take(240)
}
