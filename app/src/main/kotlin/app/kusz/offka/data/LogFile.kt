package app.kusz.offka.data

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * OFFKA's own log. It holds the last [DAYS] days in at most [MOST_BYTES]: whole files of at most [FILE_BYTES] each
 * are deleted, the oldest first. All work is done in turn by [executor], and whatever fails there costs only entries.
 */
class LogFile(
    private val directory: File,
    private val exported: File,
    private val executor: Executor = oneThread(),
    private val now: () -> ZonedDateTime = ZonedDateTime::now,
) {
    private val waiting = AtomicInteger()

    /** Entries that were not written, and that the log does not tell of yet. */
    private val lost = AtomicInteger()

    /** The file that is written to, once its last line is known to be whole. */
    private var current: File? = null

    /** Returns at once. An entry is lost if too many are waiting. */
    fun add(entry: String) = add { entry }

    /** As above. [entry] is found out by the [executor]. */
    fun add(entry: () -> String) {
        val time = now()
        if (waiting.incrementAndGet() > MOST_WAITING) {
            waiting.decrementAndGet()
            lost.incrementAndGet()
            return
        }
        executor.execute {
            waiting.decrementAndGet()
            harmless { write(time, entry()) } ?: lost.incrementAndGet()
        }
    }

    /** Waits until everything added so far is written, but at most [millis]. Not to be called by the [executor]. */
    fun awaitWritten(millis: Long) {
        val written = CountDownLatch(1)
        executor.execute(written::countDown)
        written.await(millis, TimeUnit.MILLISECONDS)
    }

    /** All entries, the newest first. Null if they cannot be read. */
    suspend fun read(): List<String>? = inTurn {
        prune()
        files().flatMap(::entriesOf).asReversed()
    }

    /** Writes all entries, the oldest first, into one file for another app. Null if that is not possible. */
    suspend fun export(): File? = inTurn {
        prune()
        exported.parentFile?.mkdirs()
        exported.bufferedWriter().use { writer -> files().flatMap(::entriesOf).forEach { writer.appendLine(it) } }
        exported
    }

    suspend fun clear() {
        inTurn {
            current = null
            files().forEach(File::delete)
            exported.delete()
        }
    }

    private suspend fun <T : Any> inTurn(block: () -> T): T? =
        withContext(executor.asCoroutineDispatcher()) { harmless(block) }

    /** A log must never break what it tells about, whatever goes wrong with it. */
    private fun <T : Any> harmless(block: () -> T): T? = try {
        block()
    } catch (_: Exception) {
        // Looked at anew next time.
        current = null
        null
    }

    private fun write(time: ZonedDateTime, entry: String) {
        val missing = lost.get()
        val about = if (missing > 0) line(time, "W Log: $missing entries were lost") else ""
        val lines = (about + line(time, entry)).toByteArray()
        val file = current
            ?.takeIf { it.isFile && it.isOf(time.toLocalDate()) && it.length() + lines.size <= FILE_BYTES }
            ?: open(time.toLocalDate(), lines.size)
        FileOutputStream(file, true).use { it.write(lines) }
        lost.addAndGet(-missing)
        current = file
    }

    private fun line(time: ZonedDateTime, entry: String) =
        "${TIME.format(time)} ${entry.map { if (it.breaksLine) ' ' else it }.joinToString("")}\n"

    /** The file for the next entry. Goes on with the last one of that day if there is room. */
    private fun open(day: LocalDate, size: Int): File {
        if (!directory.isDirectory) {
            // Something else is in its place.
            directory.delete()
            directory.mkdirs()
        }
        prune()
        val last = files().lastOrNull { it.isOf(day) }
        if (last != null && last.length() + size <= FILE_BYTES) {
            last.endLine()
            return last
        }
        val number = last?.let { it.name.substringAfterLast('-').removeSuffix(SUFFIX).toInt() + 1 } ?: 0
        return File(directory, "$day-${number.toString().padStart(4, '0')}$SUFFIX")
    }

    /** An entry can be cut off if the phone goes out while it is written. The next one must not continue it. */
    private fun File.endLine() {
        if (length() == 0L) return
        RandomAccessFile(this, "rw").use {
            it.seek(it.length() - 1)
            if (it.read() != '\n'.code) it.write('\n'.code)
        }
    }

    /** Deletes what is too old, dated in the future after a change of the clock, damaged by name, or too much. */
    private fun prune() {
        val today = now().toLocalDate()
        contents()
            .filter { file -> file.day.let { it == null || it < today.minusDays(DAYS - 1) || it > today.plusDays(1) } }
            .forEach { it.deleteRecursively() }
        // Leaves room for one more file.
        files().dropLast(MOST_BYTES / FILE_BYTES - 1).forEach(File::delete)
        // It was handed to another app, which has had its time to read it.
        if (exported.lastModified() < now().minusDays(1).toInstant().toEpochMilli()) exported.delete()
    }

    /** The oldest first. */
    private fun files(): List<File> =
        contents().filter { it.day != null }.sortedBy { it.name }

    /** A directory that cannot be listed just now is not an empty one. */
    private fun contents(): List<File> =
        if (directory.isDirectory) directory.listFiles()?.toList() ?: throw IOException("Not listed") else emptyList()

    private val File.day: LocalDate?
        get() {
            if (!NAME.matches(name)) return null
            return try {
                LocalDate.parse(name.take(DAY_LENGTH))
            } catch (_: DateTimeParseException) {
                null
            }
        }

    private fun File.isOf(day: LocalDate) = this.day == day

    /**
     * The lines of [file] that are whole. Others are left out: one that was cut off within a letter, or that Android
     * filled with zeros when the phone went out. Only a file without any whole line is deleted. One that cannot be
     * read just now is not damaged, so that failure is passed on.
     */
    private fun entriesOf(file: File): List<String> {
        val bytes = file.readBytes()
        val entries = mutableListOf<String>()
        var start = 0
        for (end in 0..bytes.size) {
            if (end < bytes.size && bytes[end] != LINE_END) continue
            if (end > start) lineOf(ByteBuffer.wrap(bytes, start, end - start))?.let { entries += it }
            start = end + 1
        }
        if (entries.isEmpty() && bytes.isNotEmpty()) {
            file.delete()
            current = null
        }
        return entries
    }

    /** Null if it cannot be decoded, or holds what is never written. */
    private fun lineOf(bytes: ByteBuffer): String? = try {
        Charsets.UTF_8.newDecoder().decode(bytes).toString().takeUnless { line -> line.any { it.breaksLine } }
    } catch (_: CharacterCodingException) {
        null
    }

    companion object {
        /** Today and the days before it. */
        const val DAYS = 5L
        private const val MOST_WAITING = 1_000
        const val MOST_BYTES = 1024 * 1024
        internal const val FILE_BYTES = 128 * 1024
        private const val SUFFIX = ".txt"
        private const val DAY_LENGTH = 10
        private val NAME = Regex("""\d{4}-\d{2}-\d{2}-\d{4}\.txt""")
        private const val LINE_END = '\n'.code.toByte()

        /** Every control character, and Unicode's own ends of lines and paragraphs. */
        private val Char.breaksLine get() = isISOControl() || this == '\u2028' || this == '\u2029'
        private val TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSSxxx")

        /** The name under which other apps get the log. */
        private const val EXPORTED = "OFFKA.txt"

        fun of(context: Context) = LogFile(
            // Android leaves this directory out of every backup.
            directory = File(context.noBackupFilesDir, "log"),
            exported = File(File(context.cacheDir, "log"), EXPORTED),
        )

        /** Ends when idle. */
        private fun oneThread() = ThreadPoolExecutor(
            1, 1, 10, TimeUnit.SECONDS, LinkedBlockingQueue(),
            { Thread(it, "log").apply { priority = Thread.MIN_PRIORITY } },
        ).apply { allowCoreThreadTimeOut(true) }
    }
}
