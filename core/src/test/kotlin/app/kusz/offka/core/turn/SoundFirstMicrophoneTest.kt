package app.kusz.offka.core.turn

import app.kusz.offka.core.port.AudioSink
import app.kusz.offka.core.port.AudioSource
import app.kusz.offka.core.port.RecordingResult
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext

@OptIn(ExperimentalCoroutinesApi::class)
class SoundFirstMicrophoneTest {
    private val phone = FakePhone()
    private val events = mutableListOf<String>()
    private val noted = mutableListOf<String>()
    private val passed = mutableListOf<Byte>()
    private val soundEnd = CompletableDeferred<Unit>()
    private var wanted = true

    /** How long the recognizer is not ready to take anything. */
    private var recognizerReady = CompletableDeferred(Unit)

    private val sink = object : AudioSink {
        override fun onSound() {
            events += "sink told"
        }

        override suspend fun write(buffer: ByteArray, length: Int): Boolean {
            recognizerReady.await()
            passed += buffer.take(length)
            return wanted
        }
    }

    private fun TestScope.record(): Deferred<RecordingResult> {
        val microphone = SoundFirstMicrophone(
            phone, { noted += it }, testScheduler.timeSource,
            onSound = { events += "sound heard" }, onSoundEnded = { events += "start sound ended" },
        ) {
            events += "start sound"
            try {
                soundEnd.await()
            } finally {
                if (!soundEnd.isCompleted) events += "start sound cancelled"
            }
        }
        return async { microphone.record(sink) }.also { runCurrent() }
    }

    private suspend fun TestScope.give(value: Byte, length: Int = CHUNK) =
        phone.sink.write(ByteArray(length) { value }, length).also { runCurrent() }

    private suspend fun TestScope.giveZeros(chunks: Int) = repeat(chunks) {
        assertTrue(give(0), "chunk ${it + 1}")
        advanceTimeBy(100.milliseconds)
    }

    @Test
    fun `first read can be the immediate reply when the prompt gave no frames`() = runTest {
        val source = SoundFirstMicrophone(phone, {}, testScheduler.timeSource, {}, {}) {
            error("Sound disabled")
        }.Prepared(this)
        runCurrent()
        source.listen(false)
        advanceTimeBy(100)
        give(5)
        val recording = launch { source.record(sink) }
        runCurrent()
        assertEquals(List(CHUNK) { 5.toByte() }, passed)
        recording.cancel()
    }

    @Test
    fun `clock failure after handoff retries once without requesting a timestamp`() = runTest {
        val source = SoundFirstMicrophone(phone, {}, testScheduler.timeSource, {}, {}) {
            error("Sound disabled")
        }.Prepared(this)
        runCurrent()
        source.listen(false)
        val recording = launch { source.record(sink) }
        runCurrent()
        assertTrue(phone.sink.needsCaptureTime())
        phone.end.complete(RecordingResult.Unavailable)
        phone.end = CompletableDeferred()
        runCurrent()
        assertFalse(phone.sink.needsCaptureTime())
        give(1)
        advanceTimeBy(100)
        give(6)
        assertEquals(List(CHUNK) { 6.toByte() }, passed)
        recording.cancel()
    }

    @Test
    fun `old capture timestamp cannot push the cutoff beyond the reply`() = runTest {
        val source = SoundFirstMicrophone(phone, {}, testScheduler.timeSource, {}, {}) {}.Prepared(this)
        runCurrent()
        phone.sink.captureTime(1600, 5_000_000_000)
        give(0)
        source.listen(false)
        advanceTimeBy(100)
        give(7)
        val recording = launch { source.record(sink) }
        runCurrent()
        assertEquals(List(CHUNK) { 7.toByte() }, passed)
        recording.cancel()
    }

    @Test
    fun `sound starts at answer end while the recognizer has no sink yet`() = runTest {
        val source = SoundFirstMicrophone(phone, {}, testScheduler.timeSource, {}, {}) {
            events += "start"
        }.Prepared(this)
        runCurrent()
        give(0)
        source.listen(true)
        runCurrent()
        assertEquals(listOf("start"), events)
        source.job.cancel()
    }

    @Test
    fun `prepared phone excludes delayed question frames and keeps the reply before the sink attaches`() = runTest {
        val source = SoundFirstMicrophone(phone, {}, testScheduler.timeSource, {}, {}) {
            error("Sound disabled")
        }.Prepared(this)
        runCurrent()
        assertTrue(phone.sink.needsCaptureTime())
        advanceTimeBy(150)
        // Android has already captured 150 ms, but only delivered the first 100 ms.
        phone.sink.captureTime(2400, 0)
        give(1)
        source.listen(false)
        runCurrent()
        advanceTimeBy(100)
        give(2, CHUNK / 2)
        give(3, CHUNK / 2)
        val recording = launch { source.record(sink) }
        runCurrent()
        assertEquals(List(CHUNK / 2) { 3.toByte() }, passed)
        recording.cancel()
        recording.join()
        assertTrue(phone.released)
    }

    @Test
    fun `two seconds of zeros end it, and not less`() = runTest {
        val result = record()
        giveZeros(19)
        assertFalse(give(0))
        phone.end.complete(RecordingResult.SinkClosed)
        assertEquals(RecordingResult.Unavailable, result.await())
        assertEquals(emptyList(), events)
        assertEquals(listOf("Phone microphone: no more wanted, with only zeros, after 1900 ms"), noted)
    }

    @Test
    fun `sound just before that limit is enough, and zeros after it count no more`() = runTest {
        val result = record()
        giveZeros(19)
        assertTrue(give(1))
        assertEquals(listOf("sound heard", "sink told", "start sound"), events)
        repeat(30) { assertTrue(give(0)) }
        result.cancel()
    }

    @Test
    fun `the log tells a microphone that breaks from one that gives only zeros`() = runTest {
        val result = record()
        phone.end.complete(RecordingResult.Unavailable)
        assertEquals(RecordingResult.Unavailable, result.await())
        assertEquals(listOf("Phone microphone: unavailable, without sound, after 0 ms"), noted)
    }

    @Test
    fun `the log tells when the start sound came and ended, and how much was left out`() = runTest {
        val result = record()
        advanceTimeBy(100.milliseconds)
        give(1)
        advanceTimeBy(400.milliseconds)
        repeat(4) { give(1) }
        soundEnd.complete(Unit)
        runCurrent()
        advanceTimeBy(100.milliseconds)
        give(1)
        result.cancel()
        runCurrent()
        assertEquals(
            listOf(
                "Phone microphone: first sound after 100 ms",
                "Phone microphone: start sound ended after 500 ms",
                "Phone microphone: the first 500 ms left out",
                "Phone microphone: cancelled, with sound, after 600 ms",
            ),
            noted,
        )
    }

    @Test
    fun `a sink that wants no more ends the recording, also if the microphone gives nothing more`() = runTest {
        val result = record()
        give(1)
        soundEnd.complete(Unit)
        runCurrent()
        assertFalse(result.isCompleted)
        wanted = false
        advanceTimeBy(100.milliseconds)
        give(1)
        assertEquals(RecordingResult.SinkClosed, result.await())
        assertTrue(phone.released)
    }

    @Test
    fun `a recording that is ended while the start sound plays silences it, and tells why`() = runTest {
        listOf(
            RecordingResult.Stopped,
            RecordingResult.PermissionMissing,
            RecordingResult.Unavailable,
        ).forEach { reason ->
            events.clear()
            phone.end = CompletableDeferred()
            val result = record()
            give(1)
            phone.end.complete(reason)
            assertEquals(reason, result.await())
            assertEquals("start sound cancelled", events.last())
            assertEquals(emptyList(), passed)
        }
    }

    /** What Marmalade once took on the phone, and much more than the pipe and Android's buffer hold. */
    @Test
    fun `a recognizer that is not ready for 10 s still gets all that follows the start sound`() = runTest {
        recognizerReady = CompletableDeferred()
        val result = record()
        give(1)
        assertTrue("sink told" in events, "told at once, so that the recognizer is asked")
        soundEnd.complete(Unit)
        runCurrent()
        repeat(100) {
            advanceTimeBy(100.milliseconds)
            assertTrue(give(it.toByte()), "the recording does not wait")
        }
        // Even if the microphone breaks.
        phone.end.complete(RecordingResult.Unavailable)
        runCurrent()
        recognizerReady.complete(Unit)
        assertEquals(RecordingResult.Unavailable, result.await())
        assertEquals((0 until 100).flatMap { value -> List(CHUNK) { value.toByte() } }, passed)
    }

    @Test
    fun `sound that is read late is left out by when it was recorded`() = readLate(firstRead = 90)

    @Test
    fun `that holds also if the first sound itself is read late`() = readLate(firstRead = 300)

    /** The microphone takes 70 ms to start. Its sound is read first at [firstRead], and then only long after the end. */
    private fun readLate(firstRead: Int) = runTest {
        val result = record()
        val end = 530
        var given = 0

        // Every sample tells whether it was recorded before the end of the start sound.
        suspend fun giveUntilNow() {
            val until = (currentTime.toInt() - 70) * BYTES_PER_MILLI
            while (given < until) {
                val length = minOf(CHUNK, until - given)
                val from = given
                phone.sink.write(ByteArray(length) { if (70 + (from + it) / BYTES_PER_MILLI < end) 1 else 2 }, length)
                given += length
            }
            runCurrent()
        }
        advanceTimeBy(firstRead.milliseconds)
        giveUntilNow()
        advanceTimeBy((end - firstRead).milliseconds)
        soundEnd.complete(Unit)
        runCurrent()
        advanceTimeBy(700.milliseconds)
        assertEquals(emptyList(), passed)
        giveUntilNow()
        assertEquals(List(700 * BYTES_PER_MILLI) { 2.toByte() }, passed)
        result.cancel()
    }

    @Test
    fun `the end of the start sound is noticed and speech passed on while the caller's thread is busy`() = runBlocking {
        val caller = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        val blocked = CompletableDeferred<Unit>()
        val ended = CountDownLatch(1)
        val heard = CountDownLatch(1)
        val free = CountDownLatch(1)
        val source = object : AudioSource {
            override suspend fun record(sink: AudioSink): RecordingResult = withContext(Dispatchers.IO) {
                while (sink.write(byteArrayOf(1, 1), 2)) delay(1)
                RecordingResult.SinkClosed
            }
        }
        val microphone = SoundFirstMicrophone(source, {}, TimeSource.Monotonic, {}, { ended.countDown() }) {
            blocked.await()
        }
        caller.use {
            val recording = launch(caller) {
                microphone.record { _, _ ->
                    heard.countDown()
                    true
                }
            }
            // After the recording has begun, which takes the caller's thread once.
            delay(100)
            launch(caller) {
                blocked.complete(Unit)
                free.await()
            }
            val noticed = withContext(Dispatchers.IO) {
                ended.await(5, TimeUnit.SECONDS) && heard.await(5, TimeUnit.SECONDS)
            }
            free.countDown()
            recording.cancel()
            recording.join()
            assertTrue(noticed)
        }
    }

    private class FakePhone : AudioSource {
        lateinit var sink: AudioSink
        var end = CompletableDeferred<RecordingResult>()
        var released = false

        override suspend fun record(sink: AudioSink): RecordingResult {
            this.sink = sink
            try {
                return end.await()
            } finally {
                released = true
            }
        }
    }

    private companion object {
        /** A tenth of a second, as the phone gives at most. */
        const val CHUNK = 3_200
        const val BYTES_PER_MILLI = 32
    }
}
