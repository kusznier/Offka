package app.kusz.offka.data

import java.io.File
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.concurrent.Executor
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

class LogFileTest {
    private val root = kotlin.io.path.createTempDirectory("log").toFile()
    private val directory = File(root, "log")
    private val exported = File(root, "shared/OFFKA.txt")

    /** Close to the real time, because the shared copy's age is that of the file. */
    private var now = ZonedDateTime.now().with(LocalTime.of(12, 0))
    private var log = open()

    /** As after a restart of OFFKA. */
    private fun open(executor: Executor = Executor { it.run() }) = LogFile(directory, exported, executor) { now }

    @AfterTest
    fun tearDown() {
        root.deleteRecursively()
    }

    private fun entries() = runBlocking { log.read() }!!.map { it.substringAfter(' ').substringAfter(' ') }

    @Test
    fun `entries have their time, come the newest first, and outlast a restart`() {
        now = ZonedDateTime.parse("2026-12-27T14:55:01.120+01:00")
        log.add("I A: one")
        log = open()
        log.add("W B: two\nlines")
        assertEquals(
            listOf("2026-12-27 14:55:01.120+01:00 W B: two lines", "2026-12-27 14:55:01.120+01:00 I A: one"),
            runBlocking { log.read() },
        )
        assertEquals(1, directory.list()?.size)
    }

    @Test
    fun `today and the four days before it are kept`() {
        repeat(7) {
            log.add("day $it")
            now = now.plusDays(1)
        }
        now = now.minusDays(1)
        assertEquals(listOf("day 6", "day 5", "day 4", "day 3", "day 2"), entries())
        // Also without any new entry.
        now = now.plusDays(3)
        assertEquals(listOf("day 6", "day 5"), entries())
        // The clock was wrong, and is set right.
        now = now.minusDays(20)
        assertEquals(emptyList(), entries())
    }

    @Test
    fun `there is never more than a megabyte, and the newest entries stay`() {
        val text = "x".repeat(1_000)
        repeat(3_000) {
            log.add("$it $text")
            if (it % 100 == 0) assertTrue(size() <= LogFile.MOST_BYTES, "${size()}")
        }
        assertTrue(size() in LogFile.MOST_BYTES * 3 / 4..LogFile.MOST_BYTES, "${size()}")
        val numbers = entries().map { it.substringBefore(' ').toInt() }
        assertEquals((2_999 downTo 3_000 - numbers.size).toList(), numbers)
    }

    private fun size() = directory.listFiles().orEmpty().sumOf { it.length() }

    private val onlyFile get() = directory.listFiles()!!.single()

    @Test
    fun `an entry that was cut off does not swallow the next one`() {
        log.add("whole")
        onlyFile.appendText("2026-12-27 14:5")
        log = open()
        log.add("next")
        assertEquals("next", entries().first())
        assertEquals(3, entries().size)
    }

    @Test
    fun `control characters are replaced, so that an entry stays one line that can be read`() {
        log.add("a\nb\rc\u0000d\te\u0085f\u2028g\u001bh zażółć")
        assertEquals(listOf("a b c d e f g h zażółć"), entries())
        assertEquals(1, onlyFile.readLines().size)
    }

    @Test
    fun `only bad lines are left out, before and after new entries`() {
        val damages = listOf(
            // Android fills with zeros what it had not written when the phone went out.
            ByteArray(100),
            byteArrayOf(-1, -2, -3),
            "tab\there".toByteArray(),
            // Cut off within a letter.
            "2026-12-27 12:00:00.000+01:00 zaż".toByteArray().dropLast(1).toByteArray(),
        )
        damages.forEach { damage ->
            log.add("before")
            onlyFile.appendBytes(damage)
            assertEquals(listOf("before"), entries())
            log = open()
            log.add("after")
            assertEquals(listOf("after", "before"), entries())
            runBlocking { log.clear() }
        }
    }

    @Test
    fun `a file without any line that can be read is begun anew`() {
        log.add("before")
        onlyFile.writeBytes(byteArrayOf(-1, -2, -3))
        assertEquals(emptyList(), entries())
        assertEquals(emptyList(), directory.list()?.toList())
        log.add("again")
        assertEquals(listOf("again"), entries())

        directory.deleteRecursively()
        directory.writeText("not a directory")
        log.add("after all")
        assertEquals(listOf("after all"), entries())
    }

    @Test
    fun `a failure to read is told as such and deletes nothing`() {
        log.add("kept")
        val file = onlyFile
        listOf(file, directory).forEach { unreadable ->
            unreadable.setReadable(false)
            try {
                assertNull(runBlocking { log.read() })
                assertNull(runBlocking { log.export() })
                // Goes on meanwhile.
                log.add("also")
            } finally {
                unreadable.setReadable(true)
            }
            assertEquals("kept", entries().last())
        }
    }

    @Test
    fun `entries that could not be written are counted once writing works again`() {
        root.setWritable(false)
        try {
            log.add("lost")
            log.add("lost too")
            assertEquals(emptyList(), entries())
            assertNull(runBlocking { log.export() })
        } finally {
            root.setWritable(true)
        }
        log.add("kept")
        log.add("next")
        assertEquals(listOf("next", "kept", "W Log: 2 entries were lost"), entries())
        log.add { error("Cannot be found out") }
        log.add("last")
        assertEquals(listOf("last", "W Log: 1 entries were lost"), entries().take(2))
    }

    @Test
    fun `adding does not wait for the storage, and what is waiting is limited`() {
        val waiting = ArrayDeque<Runnable>()
        val slow = open { waiting += it }
        repeat(5_000) { slow.add("$it") }
        assertFalse(directory.exists())
        assertEquals(1_000, waiting.size)
        waiting.forEach { it.run() }
        assertEquals(1_001, entries().size)
        assertEquals(listOf("0", "W Log: 4000 entries were lost"), entries().takeLast(2))
        slow.add("goes on")
        assertEquals(1_001, waiting.size)
    }

    @Test
    fun `the copy for sharing holds all entries in order, and goes with the log or after a day`() = runBlocking {
        log.add("one")
        log.add("two")
        val file = assertNotNull(log.export())
        assertContentEquals(log.read()?.reversed(), file.readLines())
        log.clear()
        assertFalse(file.exists())
        assertEquals(emptyList(), log.read())

        log.add("three")
        log.export()
        now = now.plusDays(3)
        log.read()
        assertFalse(file.exists())
    }
}
