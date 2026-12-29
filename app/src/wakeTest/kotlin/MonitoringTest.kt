package app.kusz.offka.voice

import app.kusz.offka.core.port.WakeWordDetector
import kotlinx.coroutines.*
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class MonitoringTest {
    @Test fun delayedReleaseBlocksSessionAndRearm() = runTest {
        val monitor = Monitoring()
        lateinit var token: String
        monitor.arm { token = it }
        val release = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        val job = launch(start = CoroutineStart.LAZY) {
            try {
                started.complete(Unit)
                awaitCancellation()
            } finally {
                withContext(NonCancellable) { release.await() }
            }
        }
        assertTrue(monitor.attach(token, job))
        started.await()
        monitor.sessionStarted()
        val handoff = async { monitor.awaitRelease() }
        yield()
        assertFalse(handoff.isCompleted)
        monitor.arm { fail() }
        release.complete(Unit)
        handoff.await()
        assertTrue(job.isCompleted)
        monitor.arm { fail() }
        monitor.sessionEnded()
        monitor.arm { assertNotEquals(token, it) }
        monitor.report(token, "late")
        assertEquals("", monitor.status.value.counters)
    }

    @Test fun interruptionWaitsAndThreeFailuresInARowPause() = runTest {
        val monitor = Monitoring()
        lateinit var token: String
        monitor.armWake { token = it }
        val passes = mutableListOf<Boolean>()
        val job = launch(start = CoroutineStart.LAZY) {
            monitor.listenWake(token, { fail("no hit") }, {}, { fail("no hit") }) { waitForClear ->
                passes += waitForClear
                if (passes.size == 1) awaitCancellation()
                false
            }
        }
        assertTrue(monitor.attach(token, job))
        runCurrent()
        monitor.interrupt()
        advanceUntilIdle()
        assertEquals(listOf(false, true, true, true), passes)
        assertTrue(job.isCompleted)
        assertTrue(monitor.paused)
        assertFalse(monitor.status.value.armed)
        monitor.armWake { fail("paused") }
        monitor.resume()
        monitor.armWake { assertNotEquals(token, it) }
    }

    @Test fun stopPausesAndDropsLateHits() {
        val monitor = Monitoring()
        lateinit var token: String
        monitor.armWake { token = it }
        val hit = Any()
        monitor.pause()
        assertFalse(monitor.claimWake(token, hit) { fail() })
        assertFalse(monitor.currentWake(token))
        monitor.armWake { fail("paused") }
        assertEquals(0, monitor.status.value.activations)
    }

    @Test fun trainingAndWakeListeningExcludeEachOther() {
        val monitor = Monitoring()
        monitor.armWake {}
        monitor.arm { fail("training during wake listening") }
        assertTrue(monitor.status.value.wake)
        monitor.stop()
        monitor.arm {}
        monitor.armWake { fail("wake listening during training") }
        assertFalse(monitor.status.value.wake)
        assertNotNull(monitor.recording)
        monitor.stop()
    }

    @Test fun deniedStartStopAndProcessDeathInvalidateCallbacks() {
        val monitor = Monitoring()
        monitor.arm { throw SecurityException() }
        assertFalse(monitor.status.value.armed)
        lateinit var token: String
        monitor.arm { token = it }
        assertFalse(Monitoring().current(token))
        monitor.stop()
        assertFalse(monitor.attach(token, Job()))
        monitor.report(token, "late")
        assertFalse(monitor.status.value.armed)
    }

    @Test fun gapResetsStreamAndFailureClosesDetector() = runTest {
        var now = 0L
        var resets = 0
        var closed = false
        var reports = 0
        val detector = object : WakeWordDetector {
            override var windows = 0
            override val hits = 0
            override fun feed(samples: ShortArray, count: Int) {
                assertEquals(1, count)
                assertEquals(-256, samples.first().toInt())
                if (windows++ > 0) error("inference")
            }
            override fun reset() { resets++ }
            override fun close() { closed = true }
        }
        val sink = CountingSink(detector, { now }) { reports++ }
        val chunk = byteArrayOf(0, -1)
        assertFailsWith<IllegalStateException> {
            detector.use {
                assertTrue(sink.write(chunk, 2))
                now += 500
                assertTrue(sink.write(chunk, 2))
                sink.write(chunk, 2)
            }
        }
        assertTrue(closed)
        assertEquals(1, resets)
        assertEquals(1, reports)
    }
}
