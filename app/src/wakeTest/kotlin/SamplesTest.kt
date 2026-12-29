package app.kusz.offka.voice

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.io.path.createTempDirectory
import kotlin.test.*

class SamplesTest {
    private var now = 0L
    private val samples = Samples { now }
    @Test fun microHopsStillRequireThreeSecondsAfterFirstRead() {
        samples.consent(true)
        repeat(300) {
            now += 10
            samples.feed(ShortArray(160), 160)
        }
        assertFalse(samples.ready())
        now += 10
        samples.feed(ShortArray(160), 160)
        assertTrue(samples.ready())
    }

    private fun fill(n: Int = 31) = repeat(n) { block ->
        now += 100
        samples.feed(ShortArray(1600) { (block * 1600 + it).toShort() }, 1600)
    }

    @Test fun rollingWaveAndNoReuse() {
        fill()
        assertNull(samples.take())
        samples.consent(true)
        fill(30)
        assertNull(samples.take())
        fill(2)
        val wav = assertNotNull(samples.take())
        assertEquals(96044, wav.size)
        val b = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("RIFF", String(wav, 0, 4))
        assertEquals(96036, b.getInt(4))
        assertEquals("WAVEfmt ", String(wav, 8, 8))
        assertEquals(16000, b.getInt(24))
        assertEquals(16, b.getShort(34).toInt())
        assertEquals(96000, b.getInt(40))
        repeat(48000) {
            assertEquals((if (it < 44800) it + 3200 else it - 44800).toShort(), b.getShort(44 + it*2))
        }
        assertNull(samples.take())
    }

    @Test fun reopeningUsesCurrentCursorAndStopRevokesIt() {
        val monitor = Monitoring()
        monitor.arm {}
        val cursor = assertNotNull(monitor.recording)
        cursor.advance(48000)
        monitor.arm { fail("duplicate start") }
        assertSame(cursor, monitor.recording)
        monitor.stop()
        cursor.mark()
        assertEquals(0, cursor.marked.value)
        monitor.arm {}
        assertNotSame(cursor, monitor.recording)
        monitor.stop()
    }

    @Test fun withdrawalGapResetAndStop() {
        samples.consent(true)
        fill()
        assertTrue(samples.ready())
        now += 251
        assertNull(samples.take())
        fill()
        samples.clear()
        assertNull(samples.take())
        fill()
        samples.consent(false)
        assertNull(samples.take())
        val monitor = Monitoring()
        monitor.scores.samples.consent(true)
        monitor.stop()
        assertFalse(monitor.scores.samples.enabled)
    }

    @Test fun labelsDeletionAndWriteFailure() {
        val root = createTempDirectory().toFile()
        try {
            val legacy = root.resolve("wake-samples")
            val store = SampleStore(legacy)
            samples.consent(true)
            val originals = Label.entries.map {
                legacy.resolve(it.name).apply { mkdirs() }.resolve("${java.util.UUID.randomUUID()}.wav")
                    .apply { writeText("original"); setLastModified(System.currentTimeMillis() + 100000) }
            }
            assertEquals(Label.entries.associateWith { 1 }, store.counts())
            assertFails { store.undo() }
            fill()
            store.save(samples.take()!!)
            assertEquals(2, store.counts()[Label.positive])
            store.undo()
            assertEquals(1, store.counts()[Label.positive])
            fill()
            store.save(samples.take()!!)
            store.save(ByteArray(96044), Candidate.HIT)
            assertEquals(1, store.totals().candidates[Candidate.HIT])
            assertEquals(6, store.counts().values.sum())
            store.deleteNew()
            assertEquals(0, store.totals().candidates.values.sum())
            var checks = 0
            val cancelled = ByteArray(96044) { 1 }
            store.save(cancelled, Candidate.HIT) { ++checks == 1 }
            assertEquals(2, checks)
            assertTrue(cancelled.all { it == 0.toByte() })
            assertEquals(0, store.totals().candidates.values.sum())
            assertFalse(root.walk().any { it.extension == "part" })
            originals.forEach { assertEquals("original", it.readText()) }
            val bad = root.resolve("file").apply { createNewFile() }
            val bytes = ByteArray(96044) { 1 }
            assertFails { SampleStore(bad).save(bytes) }
            assertTrue(bytes.all { it == 0.toByte() })
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun guardOnBothSidesAndRateLimit() {
        samples.consent(true)
        samples.optIn(true)
        fill()
        samples.consider(Candidate.HIT)
        fill(79)
        assertNull(samples.poll())
        assertNotNull(samples.take())
        fill(80) // first read discarded; only 7.9 seconds
        samples.consider(Candidate.NEAR)
        fill(81)
        assertNull(samples.poll())
        samples.consider(Candidate.SOUND)
        samples.consider(Candidate.HIT)
        fill(80)
        val clip = assertNotNull(samples.poll())
        assertEquals(Candidate.HIT, clip.kind)
        samples.consider(Candidate.NEAR)
        fill(80)
        assertNull(samples.poll())
        samples.optIn(false)
        assertFalse(samples.valid(clip))
    }

    @Test fun privateByDefaultSilenceDiscontinuityAndExpiry() {
        samples.consent(true)
        fill()
        samples.consider(Candidate.HIT)
        fill(81)
        assertNull(samples.poll())
        samples.optIn(true)
        repeat(31) { now += 100; samples.feed(ShortArray(1600), 1600) }
        samples.consider(Candidate.HIT)
        fill(81)
        assertNull(samples.poll())
        for (reset in listOf<() -> Unit>({ samples.clear() }, { now += 251 }, { samples.optIn(false); samples.optIn(true) })) {
            samples.consider(Candidate.NEAR)
            reset()
            fill(82)
            assertNull(samples.poll())
        }
        samples.consider(Candidate.HIT)
        now = 1_800_000
        assertNull(samples.poll())
        assertFalse(samples.enabled)
        assertFalse(samples.automatic)
    }

    @Test fun capSurvivesToggleAndSoundHasLongerCooldown() {
        samples.consent(true)
        samples.optIn(true)
        fill()
        samples.consider(Candidate.SOUND)
        fill(80)
        assertNotNull(samples.poll())
        fill(70)
        samples.consider(Candidate.SOUND)
        fill(80)
        assertNull(samples.poll())
        repeat(39) {
            samples.consider(Candidate.HIT)
            fill(80)
            assertNotNull(samples.poll())
            fill(70)
        }
        samples.optIn(false)
        samples.optIn(true)
        fill()
        samples.consider(Candidate.HIT)
        fill(80)
        assertNull(samples.poll())
    }
}
