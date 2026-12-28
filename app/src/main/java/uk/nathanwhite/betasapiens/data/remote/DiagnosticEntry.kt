package uk.nathanwhite.betasapiens.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Named steps of the detailed diagnostic. [feed] marks the ordinary, frequent school reads. */
internal enum class DiagnosticStep(val key: String, val label: String, val feed: Boolean = false) {
    STARTED("started", "Début du journal détaillé"),
    REMEMBER_CHOICE("remember_choice", "« Rester connecté » demandé"),
    BOOTSTRAP("bootstrap", "Ouverture de la connexion"),
    LOGIN("login", "Envoi des identifiants"),
    QUESTION("question", "Lecture de la question de vérification"),
    ANSWER("answer", "Envoi de la réponse de vérification"),
    FINAL_LOGIN("final_login", "Connexion après vérification"),
    LOGIN_REQUEST("login_request", "Forme de la demande d’identification"),
    LOGIN_REPLY("login_reply", "Forme de la réponse d’identification"),
    FINAL_LOGIN_REQUEST("final_login_request", "Forme de la demande de connexion après vérification"),
    FINAL_LOGIN_REPLY("final_login_reply", "Forme de la réponse de connexion après vérification"),
    ACCESS_RESULT("access_result", "Accès d’appareil"),
    ACCESS_SAVED("access_saved", "Accès d’appareil relu dans le stockage chiffré"),
    RENEWAL_BOOTSTRAP("renewal_bootstrap", "Ouverture du renouvellement"),
    RENEWAL("renewal", "Renouvellement par accès d’appareil"),
    GRADES("grades", "Lecture des notes", feed = true),
    HOMEWORK("homework", "Lecture des devoirs", feed = true),
    HOMEWORK_DAY("homework_day", "Lecture d’un jour de devoirs", feed = true),
    TIMETABLE("timetable", "Lecture de l’emploi du temps", feed = true),
    SCHOOL_LIFE("school_life", "Lecture de la vie scolaire", feed = true),
    SESSION("session", "Session"),
}

/** How one request ended on the network side; the provider verdict is in the HTTP status and code. */
internal enum class DiagnosticOutcome(val key: String, val label: String) {
    ANSWERED("answered", "réponse reçue"),
    TIMEOUT("timeout", "délai dépassé"),
    NO_NETWORK("no_network", "pas de réseau"),
    TLS_FAILURE("tls_failure", "échec de la connexion sécurisée"),
    UNREACHABLE("unreachable", "serveur injoignable"),
    CUT("cut", "connexion coupée"),
    BLOCKED("blocked", "bloqué par l’application"),
}

/**
 * One line of the detailed diagnostic. It holds no text at all, only numbers, booleans and closed
 * lists: an identifier, a token, an address, a question or a school value has nowhere to go.
 */
internal data class DiagnosticEntry(
    val at: Long,
    val step: DiagnosticStep,
    val outcome: DiagnosticOutcome? = null,
    val http: Int? = null,
    val code: Int? = null,
    val durationMs: Long? = null,
    val flag: Boolean? = null,
    val access: DeviceAccessFinding? = null,
    val event: SessionEvent? = null,
    /** Set of [LoginFact], as its bits: the shape of one sign-in request or reply. */
    val facts: Long? = null,
) {
    /** A school read that simply worked: the first thing to drop when the journal is full. */
    val routine: Boolean get() = step.feed && http == 200 && code == EcoleDirecteProtocol.CODE_OK
}

/** Receives diagnostic entries. [record] may write to disk, never throws and does nothing when off. */
internal interface DiagnosticSink {
    val enabled: Boolean
    fun record(entry: DiagnosticEntry)

    object None : DiagnosticSink {
        override val enabled = false
        override fun record(entry: DiagnosticEntry) = Unit
    }
}

/** For callers that may be on the main thread. */
internal suspend fun DiagnosticSink.note(entry: DiagnosticEntry) = withContext(Dispatchers.IO) { record(entry) }

/** One entry per line: date, step, then `x=value` pairs that are either numbers or known keys. */
internal object DiagnosticCodec {
    const val MAX_LINE = 160

    fun encode(entry: DiagnosticEntry): String = buildString {
        append(entry.at).append(' ').append(entry.step.key)
        entry.outcome?.let { append(" o=").append(it.key) }
        entry.http?.let { append(" h=").append(it) }
        entry.code?.let { append(" c=").append(it) }
        entry.durationMs?.let { append(" d=").append(it) }
        entry.flag?.let { append(" f=").append(if (it) 1 else 0) }
        entry.access?.let { append(" a=").append(it.key) }
        entry.event?.let { append(" e=").append(it.key) }
        entry.facts?.let { append(" s=").append(it.toString(16)) }
    }

    /** Null for a damaged line. An unknown pair is ignored, and no text of the file is ever kept. */
    fun decode(line: String): DiagnosticEntry? {
        if (line.length > MAX_LINE) return null
        val parts = line.split(' ')
        val at = parts[0].toLongOrNull() ?: return null
        val step = DiagnosticStep.entries.firstOrNull { it.key == parts.getOrNull(1) } ?: return null
        val pairs = parts.drop(2).associate { it.substringBefore('=') to it.substringAfter('=', "") }
        return DiagnosticEntry(
            at, step,
            outcome = DiagnosticOutcome.entries.firstOrNull { it.key == pairs["o"] },
            http = pairs["h"]?.toIntOrNull(),
            code = pairs["c"]?.toIntOrNull(),
            durationMs = pairs["d"]?.toLongOrNull(),
            flag = when (pairs["f"]) { "1" -> true; "0" -> false; else -> null },
            access = DeviceAccessFinding.entries.firstOrNull { it.key == pairs["a"] },
            event = pairs["e"]?.let(SessionEvent::fromKey),
            facts = pairs["s"]?.toLongOrNull(16)?.let { LoginFact.mask(LoginFact.of(it)) }?.takeIf { it != 0L },
        )
    }
}

internal data class DiagnosticLimits(
    val maxEntries: Int = 2_000,
    val maxBytes: Long = 256L * 1024,
    val maxAgeMs: Long = 90L * 24 * 60 * 60 * 1000,
) {
    /** Slightly lower limits used when making room, so that a full journal is not rewritten at every entry. */
    fun withRoom() = DiagnosticLimits(
        maxEntries - maxOf(1, maxEntries / 20),
        maxBytes - maxOf(DiagnosticCodec.MAX_LINE.toLong(), maxBytes / 10),
        maxAgeMs - maxAgeMs / 90,
    )

    /**
     * Applies the three limits to [entries], oldest first. Successful school reads go before anything
     * else, so weeks of syncs never push out the sign-in one is trying to explain.
     */
    fun prune(entries: List<DiagnosticEntry>, now: Long): List<DiagnosticEntry> {
        val recent = entries.filter { now - it.at <= maxAgeMs }
        var count = recent.size
        var bytes = recent.sumOf { size(it) }
        fun dropOldest(from: List<DiagnosticEntry>, droppable: (DiagnosticEntry) -> Boolean) = buildList {
            for (entry in from) {
                if ((count > maxEntries || bytes > maxBytes) && droppable(entry)) {
                    count -= 1
                    bytes -= size(entry)
                } else add(entry)
            }
        }
        return dropOldest(dropOldest(recent) { it.routine }) { true }
    }

    private fun size(entry: DiagnosticEntry): Long = DiagnosticCodec.encode(entry).length + 1L
}
