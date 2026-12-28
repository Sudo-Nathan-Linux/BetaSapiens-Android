package uk.nathanwhite.betasapiens.data.remote

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** What the Diagnostic screen says about the detailed journal, without reading its content. */
internal data class DiagnosticSummary(
    val enabled: Boolean = false,
    val count: Int = 0,
    val bytes: Long = 0,
    val oldestAt: Long? = null,
    val newestAt: Long? = null,
)

/**
 * Opt-in detailed diagnostic, in one private file outside any backup.
 *
 * The file *is* the option: it exists only while the option is on, so the UI and WorkManager can
 * never disagree and switching off leaves nothing behind. An entry costs one short append; the file
 * is rewritten only to make room. Everything but [summary], [enabled] and [halt] belongs off the
 * main thread.
 */
internal class DiagnosticJournal(
    private val limits: DiagnosticLimits = DiagnosticLimits(),
    private val clock: () -> Long = System::currentTimeMillis,
    directory: () -> File,
) : DiagnosticSink {
    private val folder: File by lazy(directory)
    private val file: File get() = File(folder, "journal.log")
    private val draft: File get() = File(folder, "journal.tmp")
    private val lock = Any()

    /** Null until the file was looked at once in this process. */
    @Volatile private var collecting: Boolean? = null
    private val mutableSummary = MutableStateFlow(DiagnosticSummary())
    val summary: StateFlow<DiagnosticSummary> = mutableSummary

    override val enabled: Boolean get() = collecting ?: synchronized(lock) { load() }

    override fun record(entry: DiagnosticEntry) {
        try {
            if (!enabled) return
            // Checked again under the lock: nothing is written once the option is off.
            synchronized(lock) { if (collecting == true) append(entry) }
        } catch (_: Exception) { /* Diagnostic only: a full disk never changes the outcome of a call. */ }
    }

    /** Starts collecting. Does nothing when already on. */
    @Throws(IOException::class)
    fun enable() = synchronized(lock) {
        if (!load()) {
            rewrite(listOf(DiagnosticEntry(clock(), DiagnosticStep.STARTED)))
            collecting = true
        }
    }

    /** Stops collecting at once, without touching the disk. [disable] then erases the file. */
    fun halt() { collecting = false }

    /** Stops collecting and erases everything collected. */
    @Throws(IOException::class)
    fun disable() {
        halt()
        synchronized(lock) {
            draft.delete()
            file.delete()
            // Reported as still there, so that the screen offers to erase it again.
            if (file.exists()) throw IOException("Detailed diagnostic not erased")
            mutableSummary.value = DiagnosticSummary()
        }
    }

    /** Erases the entries but keeps collecting. */
    @Throws(IOException::class)
    fun clear() = synchronized(lock) {
        if (load()) rewrite(listOf(DiagnosticEntry(clock(), DiagnosticStep.STARTED)))
    }

    /** Entries within the limits, oldest first; empty when the option is off. */
    @Throws(IOException::class)
    fun entries(): List<DiagnosticEntry> = synchronized(lock) { if (load()) limits.prune(parse(readText()), clock()) else emptyList() }

    /** First look at the file: also drops what expired, or was damaged, while the app was closed. */
    private fun load(): Boolean {
        collecting?.let { return it }
        val present = file.isFile
        collecting = present
        if (present) try {
            val text = readText()
            val stored = parse(text)
            val kept = limits.prune(stored, clock())
            val intact = kept.size == stored.size && file.length() <= limits.maxBytes && (text.isEmpty() || text.endsWith("\n"))
            if (intact) publish(kept, file.length()) else rewrite(kept)
        } catch (_: IOException) {
            // Unreadable for now: still counted, so the volume limit holds.
            mutableSummary.value = DiagnosticSummary(enabled = true, bytes = file.length())
        }
        return present
    }

    private fun append(entry: DiagnosticEntry) {
        val line = DiagnosticCodec.encode(entry) + "\n"
        val before = mutableSummary.value
        val expired = before.oldestAt?.let { entry.at - it > limits.maxAgeMs } == true
        if (expired || before.count >= limits.maxEntries || before.bytes + line.length > limits.maxBytes) {
            rewrite(limits.withRoom().prune(parse(readText()), entry.at))
        }
        FileOutputStream(file, true).use { it.write(line.toByteArray(Charsets.US_ASCII)) }
        val current = mutableSummary.value
        mutableSummary.value = current.copy(
            count = current.count + 1, bytes = current.bytes + line.length,
            oldestAt = current.oldestAt ?: entry.at, newestAt = entry.at,
        )
    }

    /** Reads at most the allowed volume; a longer file is read from its first whole line near the end. */
    private fun readText(): String = RandomAccessFile(file, "r").use { input ->
        val length = input.length()
        val wanted = minOf(length, limits.maxBytes)
        input.seek(length - wanted)
        val text = String(ByteArray(wanted.toInt()).also(input::readFully), Charsets.US_ASCII)
        if (length > wanted) text.substringAfter('\n', "") else text
    }

    private fun parse(text: String): List<DiagnosticEntry> = text.lineSequence().mapNotNull(DiagnosticCodec::decode).toList()

    /** Written aside then moved into place: an interruption leaves the previous journal readable. */
    private fun rewrite(kept: List<DiagnosticEntry>) {
        folder.mkdirs()
        val bytes = kept.joinToString("") { DiagnosticCodec.encode(it) + "\n" }.toByteArray(Charsets.US_ASCII)
        draft.writeBytes(bytes)
        Files.move(draft.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        publish(kept, bytes.size.toLong())
    }

    private fun publish(kept: List<DiagnosticEntry>, bytes: Long) {
        mutableSummary.value = DiagnosticSummary(true, kept.size, bytes, kept.firstOrNull()?.at, kept.lastOrNull()?.at)
    }

    companion object {
        @Volatile private var instance: DiagnosticJournal? = null

        /** One instance per process, usable even when the encrypted database does not open. */
        fun get(context: Context): DiagnosticJournal = instance ?: synchronized(this) {
            val app = context.applicationContext
            instance ?: DiagnosticJournal { File(app.noBackupFilesDir, "diagnostic") }.also { instance = it }
        }
    }
}
