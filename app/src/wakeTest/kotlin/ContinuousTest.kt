package app.kusz.offka.voice

import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest

class ContinuousTest {
    @Test fun exactMarkerAndFailurePreservePrefixAndOldFiles() = runTest {
        val root = createTempDirectory().toFile()
        try {
            val old = File(root, "wake-samples/positive/previous.wav")
            old.parentFile.mkdirs()
            old.writeText("old")
            var now = 0L
            val cursor = TrainingCursor { now }
            val bytes = ByteArray(3200) { if (it % 2 == 0) 1 else -1 }
            assertFailsWith<IllegalStateException> {
                saveContinuous(root, cursor, { now }, { pcm, count ->
                    assertEquals(1600, count)
                    assertEquals(-255, pcm[0].toInt())
                }, {}) { sink ->
                    repeat(31) {
                        now += 100
                        sink.write(bytes, bytes.size)
                        if (it == 28 || it == 29) cursor.mark()
                    }
                    now += 300
                    sink.write(bytes, bytes.size)
                }
            }
            cursor.mark()
            assertEquals(1, cursor.marked.value)
            val dir = File(root, "wake-continuous-v1").listFiles()!!.single()
            assertEquals(99200L, File(dir, "audio.pcm").length())
            assertTrue(File(dir, "index.tsv").readText().endsWith("tap\t48000\nend\t49600\n"))
            assertTrue(deleteContinuous(root))
            assertFalse(dir.exists())
            assertEquals("old", old.readText())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun timeoutReleasesAndRequiresFreshConsent() = runTest {
        val monitor = Monitoring()
        var released = false
        var first = ""
        monitor.arm { token ->
            first = token
            monitor.attach(token, launch {
                try {
                    timedTraining { awaitCancellation() }
                } finally {
                    released = true
                    monitor.stop()
                }
            })
        }
        testScheduler.advanceTimeBy(1_800_000)
        assertFalse(released)
        testScheduler.runCurrent()
        assertTrue(released)
        assertFalse(monitor.current(first))
        assertNull(monitor.recording)
        monitor.arm { assertNotEquals(first, it) }
        monitor.stop()
    }
}
