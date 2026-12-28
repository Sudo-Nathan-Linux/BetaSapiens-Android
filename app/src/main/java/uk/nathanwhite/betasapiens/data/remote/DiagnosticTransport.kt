package uk.nathanwhite.betasapiens.data.remote

import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.PortUnreachableException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * Notes how each tagged request of this app ended: named step, HTTP status, provider code, duration.
 * For the two sign-in steps only, it also notes the shape of the request and of the reply, through the
 * closed list of [LoginFact]. The request and the reply pass through unchanged, and nothing else is
 * read when the option is off.
 */
internal class DiagnosticTransport(
    private val delegate: EdTransport,
    private val sink: DiagnosticSink,
    private val clock: () -> Long = System::currentTimeMillis,
    private val nanos: () -> Long = System::nanoTime,
) : EdTransport {
    /** Device id of the last first login that was noted. Memory only: the journal just says "same" or not. */
    @Volatile private var firstDeviceId: String? = null

    override fun execute(request: EdRequest): EdResponse {
        val step = request.step
        if (step == null || !sink.enabled) {
            // A final login is never compared with the first login of an older attempt.
            if (step == DiagnosticStep.LOGIN) firstDeviceId = null
            return delegate.execute(request)
        }
        val started = nanos()
        val result = runCatching { delegate.execute(request) }
        val reply = result.getOrNull()
        val entry = DiagnosticEntry(
            clock(), step,
            outcome = result.exceptionOrNull()?.let(::failure) ?: DiagnosticOutcome.ANSWERED,
            http = reply?.status,
            code = reply?.let(::providerCode),
            durationMs = (nanos() - started) / 1_000_000,
        )
        // Looked at only now: the request left exactly when it would have without the option.
        noteRequest(request, step, entry.at)
        sink.record(entry)
        if (reply != null) noteReply(reply, step, entry.at)
        return result.getOrThrow()
    }

    private fun noteRequest(request: EdRequest, step: DiagnosticStep, at: Long) {
        val shape = when (step) {
            DiagnosticStep.LOGIN -> DiagnosticStep.LOGIN_REQUEST
            DiagnosticStep.FINAL_LOGIN -> DiagnosticStep.FINAL_LOGIN_REQUEST
            else -> return
        }
        val first = firstDeviceId
        firstDeviceId = null
        // Diagnostic only: a shape that cannot be read is left out, it never fails the sign-in.
        runCatching {
            val sent = LoginTrace.request(request)
            val compared = if (step == DiagnosticStep.FINAL_LOGIN) LoginTrace.comparison(first, sent.deviceId) else null
            if (step == DiagnosticStep.LOGIN) firstDeviceId = sent.deviceId
            sink.record(DiagnosticEntry(at, shape, facts = LoginFact.mask(sent.facts + listOfNotNull(compared))))
        }
    }

    private fun noteReply(reply: EdResponse, step: DiagnosticStep, at: Long) {
        val shape = when (step) {
            DiagnosticStep.LOGIN -> DiagnosticStep.LOGIN_REPLY
            DiagnosticStep.FINAL_LOGIN -> DiagnosticStep.FINAL_LOGIN_REPLY
            else -> return
        }
        runCatching { sink.record(DiagnosticEntry(at, shape, facts = LoginFact.mask(LoginTrace.reply(reply)))) }
    }

    private fun failure(error: Throwable): DiagnosticOutcome = when (error) {
        is ApiException -> DiagnosticOutcome.BLOCKED
        is SocketTimeoutException -> DiagnosticOutcome.TIMEOUT
        is UnknownHostException -> DiagnosticOutcome.NO_NETWORK
        is SSLException -> DiagnosticOutcome.TLS_FAILURE
        is ConnectException, is NoRouteToHostException, is PortUnreachableException -> DiagnosticOutcome.UNREACHABLE
        else -> DiagnosticOutcome.CUT
    }

    /**
     * Same reading as the client: X-Code, then the JSON code. A large reply is not parsed a second
     * time, only its leading `"code"` is looked at. Null means "not read", never "no code".
     */
    private fun providerCode(reply: EdResponse): Int? {
        val code = reply.header("X-Code")?.toIntOrNull()
            ?: if (reply.body.length <= MAX_PARSED_CHARS) EcoleDirecteProtocol.parse(reply.body)?.let(EcoleDirecteProtocol::code)
            else LEADING_CODE.find(reply.body.take(64))?.groupValues?.get(1)?.toIntOrNull()
        return code?.takeIf { it in 100..999 }
    }

    private companion object {
        const val MAX_PARSED_CHARS = 64 * 1024
        val LEADING_CODE = Regex("^\\s*\\{\\s*\"code\"\\s*:\\s*\"?(\\d{3})\"?\\s*[,}]")
    }
}
