package uk.nathanwhite.betasapiens.data.remote

import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.CookieHandler
import java.net.NoRouteToHostException
import java.net.PortUnreachableException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URL
import java.net.UnknownHostException
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLException
import kotlinx.coroutines.CancellationException


private const val MAX_RESPONSE_CHARS = 4_000_000

/**
 * The single network origin the school client may reach: the official ÉcoleDirecte API, over
 * HTTPS with the platform's own TLS stack. There is no BetaSapiens relay in between any more.
 */
internal object EcoleDirecteOrigin {
    const val HOST = "api.ecoledirecte.com"
    const val ORIGIN = "https://$HOST"

    /** `packageVersion` published by the current official web client. */
    const val API_VERSION = "4.104.7"

    // Keep the 1.0.2 transport identity across APK upgrades: a provider credential may be bound to it.
    const val CLIENT_USER_AGENT = "BetaSapiens-Android/1.0.2 (client non officiel)"

    fun url(pathAndQuery: String): String {
        require(pathAndQuery.startsWith("/v3/") && !pathAndQuery.contains("..")) { "Chemin ÉcoleDirecte invalide" }
        return ORIGIN + pathAndQuery
    }

    /** True only for `https://api.ecoledirecte.com/v3/…` with no port, user info or fragment. */
    fun isAllowed(raw: String): Boolean = try {
        val uri = URI(raw)
        uri.scheme == "https" && uri.host == HOST && uri.port == -1 && uri.rawUserInfo == null &&
            uri.rawFragment == null && uri.rawPath.orEmpty().startsWith("/v3/") && !uri.rawPath.contains("..")
    } catch (_: Exception) { false }
}

/** Timeouts for direct provider calls. Authentication is never retried automatically. */
data class ApiTimeouts(
    val connectMs: Int = 15_000,
    val authReadMs: Int = 30_000,
    val readMs: Int = 30_000,
)

/** One provider request. `toString` deliberately omits headers and body (tokens, password). */
internal class EdRequest(
    val url: String,
    val method: String,
    val headers: Map<String, String>,
    val form: String?,
    val readTimeoutMs: Int,
    /** Name of this request in the opt-in diagnostic; never sent. */
    val step: DiagnosticStep? = null,
) {
    override fun toString(): String = "EdRequest($method ${url.substringBefore('?')})"
}

/** One provider response. Header names are lower-cased; `toString` never prints the body. */
internal class EdResponse(val status: Int, headers: Map<String, List<String>>, val body: String) {
    private val headers: Map<String, List<String>> = headers.entries.associate { (key, value) -> key.lowercase() to value }

    fun header(name: String): String? = headers[name.lowercase()]?.firstOrNull { it.isNotBlank() }?.trim()
    fun all(name: String): List<String> = headers[name.lowercase()].orEmpty()

    override fun toString(): String = "EdResponse($status)"
}

internal fun interface EdTransport {
    @Throws(IOException::class)
    fun execute(request: EdRequest): EdResponse
}

/**
 * [sessionRejected] is set only when ÉcoleDirecte definitively revoked the session; [transport] marks
 * failures of the network path itself (offline, timeout, TLS), as opposed to provider answers.
 */
class ApiException(
    val statusCode: Int,
    message: String,
    val sessionRejected: Boolean = false,
    val transport: Boolean = false,
    internal val feedRefused: Boolean = false,
) : IOException(message) {
    val retryable: Boolean get() = !sessionRejected && (statusCode == 408 || statusCode == 429 || statusCode >= 500)
}

/**
 * Production transport: `HttpsURLConnection` with the system trust store, no redirects, no HTTP
 * cache and no process-wide cookie store. Cookies are only ever sent from an explicit
 * [AttemptCookieJar]; bodies are neither logged nor kept beyond the call.
 */
internal class HttpsEdTransport(private val timeouts: ApiTimeouts = ApiTimeouts()) : EdTransport {
    override fun execute(request: EdRequest): EdResponse {
        if (!EcoleDirecteOrigin.isAllowed(request.url)) throw ApiException(500, "Destination réseau refusée.")
        // A process-wide CookieHandler would silently store and replay provider cookies.
        if (CookieHandler.getDefault() != null) throw ApiException(500, "Gestionnaire de cookies global détecté : connexion bloquée.")
        val connection = URL(request.url).openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = timeouts.connectMs
            connection.readTimeout = request.readTimeoutMs
            connection.requestMethod = request.method
            connection.setRequestProperty("Accept", "application/json, text/plain, */*")
            // Honest identification: this is not, and does not claim to be, the official app.
            connection.setRequestProperty("User-Agent", EcoleDirecteOrigin.CLIENT_USER_AGENT)
            request.headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
            request.form?.let { body ->
                val bytes = body.toByteArray(Charsets.UTF_8)
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                connection.setFixedLengthStreamingMode(bytes.size)
                connection.outputStream.use { it.write(bytes) }
            }
            val status = connection.responseCode
            val headers = connection.headerFields.filterKeys { it != null }.mapKeys { it.key!! }
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { reader ->
                val output = StringBuilder()
                val buffer = CharArray(8_192)
                while (true) {
                    val count = reader.read(buffer)
                    if (count < 0) break
                    output.append(buffer, 0, count)
                    if (output.length > MAX_RESPONSE_CHARS) throw ApiException(502, "Réponse ÉcoleDirecte trop volumineuse.")
                }
                output.toString()
            }.orEmpty()
            return EdResponse(status, headers, text)
        } finally {
            connection.disconnect()
        }
    }
}

/**
 * In-memory cookies for one authentication attempt (or one renewal), scoped to the provider host.
 * Never persisted, never shared between attempts and only attached to `login.awp` requests.
 */
internal class AttemptCookieJar {
    private val cookies = linkedMapOf<String, String>()

    fun absorb(requestUrl: String, response: EdResponse) {
        if (!EcoleDirecteOrigin.isAllowed(requestUrl)) return
        for (raw in response.all("set-cookie")) {
            val parts = raw.split(';')
            val pair = parts.first().trim()
            val separator = pair.indexOf('=')
            if (separator <= 0) continue
            val name = pair.substring(0, separator).trim()
            val value = pair.substring(separator + 1).trim()
            // The provider bootstrap supplies GTK plus an HttpOnly companion whose generated
            // name can be over 200 characters. Keep both, within a bounded cookie-pair size.
            if (name.length !in 1..512 || !COOKIE_NAME.matches(name) || name.length + value.length > 4_096) continue
            val attributes = parts.drop(1).map { it.trim() }
            val domain = attributes.firstOrNull { it.startsWith("domain=", ignoreCase = true) }
                ?.substringAfter('=')?.trim()?.removePrefix(".")?.lowercase()
            if (domain != null && domain != "ecoledirecte.com" && domain != EcoleDirecteOrigin.HOST) continue
            val maxAge = attributes.firstOrNull { it.startsWith("max-age=", ignoreCase = true) }?.substringAfter('=')?.trim()?.toLongOrNull()
            if (value.isEmpty() || (maxAge != null && maxAge <= 0)) cookies.remove(name) else cookies[name] = value
            if (cookies.size > MAX_COOKIES) cookies.remove(cookies.keys.first())
        }
    }

    fun value(name: String): String? = cookies[name]
    fun header(): String? = cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }.ifEmpty { null }
    fun clear() = cookies.clear()

    override fun toString(): String = "AttemptCookieJar(${cookies.size})"

    private companion object {
        val COOKIE_NAME = Regex("[A-Za-z0-9_.-]+")
        const val MAX_COOKIES = 16
    }
}

/**
 * Turns transport failures into wording a student can act on. Android's socket messages embed
 * local addresses and say nothing useful, so they are never shown.
 */
internal object NetworkFailure {
    fun toApiException(error: Throwable): ApiException = when (error) {
        is ApiException -> error
        is SocketTimeoutException -> ApiException(408, "ÉcoleDirecte n’a pas répondu à temps. Réessaie dans quelques instants.", transport = true)
        is UnknownHostException -> ApiException(503, "Pas de connexion Internet : vérifie le réseau de l’appareil.", transport = true)
        is SSLException -> ApiException(495, "La connexion sécurisée à ÉcoleDirecte a échoué.", transport = true)
        is ConnectException, is NoRouteToHostException, is PortUnreachableException ->
            ApiException(503, "ÉcoleDirecte est injoignable pour le moment.", transport = true)
        is InterruptedIOException -> ApiException(408, "La connexion a été interrompue avant la réponse d’ÉcoleDirecte.", transport = true)
        is IOException -> ApiException(504, "La connexion à ÉcoleDirecte a été coupée avant la réponse.", transport = true)
        else -> ApiException(500, "Erreur inattendue pendant l’échange avec ÉcoleDirecte.")
    }
}

/** Safe user-facing wording for any failure, without ever echoing a raw JDK message. */
internal fun Throwable.safeUserMessage(fallback: String): String =
    if (this is CancellationException) fallback else NetworkFailure.toApiException(this).message ?: fallback
