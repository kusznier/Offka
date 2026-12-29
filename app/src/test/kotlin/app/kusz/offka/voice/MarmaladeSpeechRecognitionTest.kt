package app.kusz.offka.voice

import app.kusz.offka.core.port.AudioSink
import app.kusz.offka.core.port.AudioSource
import app.kusz.offka.core.port.EndOfSpeech
import app.kusz.offka.core.port.RecognitionProgress
import app.kusz.offka.core.port.RecognitionProgress.LISTENING
import app.kusz.offka.core.port.RecognitionProgress.PROCESSING
import app.kusz.offka.core.port.RecognitionResult
import app.kusz.offka.core.port.RecordingResult
import app.kusz.offka.core.port.StartSignal
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowLog

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class MarmaladeSpeechRecognitionTest {
    private val events = mutableListOf<String>()
    private val progress = mutableListOf<RecognitionProgress>()
    private val microphone = FakeMicrophone()
    private val session = FakeSession()
    private val connector = FakeConnector()
    private var limit: Duration? = null
    private var memoryNotes = 0
    private val partials = mutableListOf<String>()

    private fun TestScope.recognize(endOfSpeech: EndOfSpeech = EndOfSpeech.USUAL): Deferred<RecognitionResult> {
        val recognition = MarmaladeSpeechRecognition(
            connector, StandardTestDispatcher(testScheduler), testScheduler.timeSource,
            noteMemory = { memoryNotes++ },
        )
        return async {
            recognition.recognize(microphone, endOfSpeech = endOfSpeech, onPartial = { partials += it }) {
                progress += it
            }
        }
            .also { runCurrent() }
    }

    @Test
    fun `Marmalade is asked to wait for the pause of the listening`() = runTest {
        val result = recognize(EndOfSpeech.DICTATION)
        assertEquals(listOf(1200.milliseconds), connector.pauses)
        result.cancel()
    }

    @Test
    fun `audio is streamed and the text returned`() = runTest {
        val result = recognize()
        assertTrue(progress.isEmpty(), "not listening before the recognizer is ready")
        session.listener!!.onReady()
        advanceTimeBy(100.milliseconds)
        assertEquals(listOf(LISTENING), progress)
        assertTrue(session.written > 0)

        session.listener!!.onPartial("Prowadź")
        session.listener!!.onEndOfSpeech()
        session.listener!!.onPartial("late")
        assertEquals(listOf("Prowadź"), partials)
        session.listener!!.onResult(RecognitionResult.Recognized("Prowadź do domu"))

        assertEquals(RecognitionResult.Recognized("Prowadź do domu"), result.await())
        assertEverythingReleased()
    }

    /** It plays the start sound itself, and gives nothing until that has ended. */
    @Test
    fun `a microphone that tells of its sound has Marmalade asked at once, and then all it gives is passed on`() =
        runTest {
            microphone.toldBefore = 430.milliseconds
            microphone.silentFor = 100.milliseconds
            val result = recognize()
            assertEquals(emptyList(), events)
            advanceTimeBy(101.milliseconds)
            assertEquals(listOf("start"), events)
            assertEquals(0, session.written)
            session.listener!!.onReady()
            advanceTimeBy(1.seconds)
            assertEquals(microphone.chunks * 640, session.written)
            result.cancel()
            runCurrent()
            assertContains(listeningEntries.last(), "first sound after 100 ms, recognizer ready after 101 ms")
        }

    private fun TestScope.recognizeWithSignal(): Deferred<RecognitionResult> {
        val recognition = MarmaladeSpeechRecognition(
            connector, StandardTestDispatcher(testScheduler), testScheduler.timeSource,
            noteMemory = { memoryNotes++ },
        )
        return async {
            recognition.recognize(microphone, signal, limit, onPartial = { partials += it }) { progress += it }
        }.also { runCurrent() }
    }

    @Test
    fun `the signal comes once the recognizer is ready and can be heard, together with the progress`() = runTest {
        recognizeWithSignal().also {
            advanceTimeBy(1.seconds)
            assertEquals(listOf("start"), events)
            session.listener!!.onReady()
            advanceTimeBy(1.seconds)
            assertEquals(listOf("start", "signal awaited"), events)
            assertTrue(progress.isEmpty())

            signal.ready.complete(Unit)
            runCurrent()
            assertEquals(listOf("start", "signal awaited", "signal"), events)
            assertEquals(listOf(LISTENING), progress)
            it.cancel()
        }
    }

    @Test
    fun `nothing recorded before the signal has ended is passed on, and everything after it is`() = runTest {
        signal.ready.complete(Unit)
        val result = recognizeWithSignal()
        session.listener!!.onReady()
        // Between two chunks.
        advanceTimeBy(1010.milliseconds)
        assertEquals(0, session.written)
        val before = microphone.chunks
        session.listener!!.onPartial("early")
        assertTrue(partials.isEmpty())

        signal.ended.complete(Unit)
        runCurrent()
        session.listener!!.onPartial("tak")
        assertEquals(listOf("tak"), partials)
        advanceTimeBy(1.seconds)
        assertTrue(microphone.chunks > before)
        assertEquals((microphone.chunks - before) * 640, session.written)

        session.listener!!.onEndOfSpeech()
        session.listener!!.onResult(RecognitionResult.Recognized("tak"))
        assertEquals(RecognitionResult.Recognized("tak"), result.await())
        assertEverythingReleased()
    }

    @Test
    fun `a recognizer that takes 12 s to get ready still hears the phrase after the signal`() = runTest {
        signal.ready.complete(Unit)
        signal.ended.complete(Unit)
        val result = recognizeWithSignal()
        advanceTimeBy(12.seconds)
        assertFalse(result.isCompleted)
        session.listener!!.onReady()
        advanceTimeBy(100.milliseconds)
        assertTrue("signal" in events)
        assertTrue(session.written > 0)
        session.listener!!.onResult(RecognitionResult.Recognized("tak"))
        assertEquals(RecognitionResult.Recognized("tak"), result.await())
    }

    @Test
    fun `a signal that never gets ready is given all the same`() = runTest {
        signal.ended.complete(Unit)
        val result = recognizeWithSignal()
        session.listener!!.onReady()
        advanceTimeBy(MarmaladeSpeechRecognition.SIGNAL_READY_LIMIT + 100.milliseconds)
        assertTrue("signal" in events)
        assertEquals(listOf(LISTENING), progress)
        assertTrue(session.written > 0)
        result.cancel()
    }

    /** Marmalade 1.3.1 gives up 6 s after it got ready with its model loaded. */
    @Test
    fun `a signal that never gets ready or ends is stopped while Marmalade still listens`() = runTest {
        val result = recognizeWithSignal()
        session.listener!!.onReady()
        advanceTimeBy(5.seconds)
        assertEquals(1, events.count { it == "signal stopped" })
        assertTrue(session.written > 0)
        assertFalse(result.isCompleted)
        result.cancel()
    }

    /** The recognizer is ready and the start signal has ended, both at once. */
    private fun TestScope.listenInCar(): Deferred<RecognitionResult> {
        signal.ready.complete(Unit)
        signal.ended.complete(Unit)
        return recognizeWithSignal().also {
            session.listener!!.onReady()
            runCurrent()
        }
    }

    @Test
    fun `in the car Marmalade is asked while the microphone is still being opened`() = runTest {
        microphone.silentFor = 1.seconds
        val result = listenInCar()
        assertEquals(listOf("start"), events)
        assertTrue(progress.isEmpty())
        advanceTimeBy(1001.milliseconds)
        assertEquals(listOf("start", "signal awaited", "signal"), events, "asked only once")
        result.cancel()
    }

    private val gaveUp = listOf<() -> Unit>(
        {
            session.listener!!.onEndOfSpeech()
            session.listener!!.onResult(RecognitionResult.NothingHeard)
        },
        { session.listener!!.onResult(RecognitionResult.Failed) },
    )

    /** The new request, which has just been made, gets ready and hears "tak". */
    private suspend fun TestScope.assertHeardBySecond(result: Deferred<RecognitionResult>) {
        assertEquals(listOf("closed", "start"), events.filter { it == "closed" || it == "start" }.takeLast(2))
        session.listener!!.onReady()
        runCurrent()
        assertEquals("signal", events.last())
        assertFalse(result.isCompleted)
        val before = session.written
        advanceTimeBy(1.seconds)
        assertTrue(session.written > before)
        assertFalse("audio finished" in events)
        session.listener!!.onEndOfSpeech()
        session.listener!!.onResult(RecognitionResult.Recognized("tak"))
        assertEquals(RecognitionResult.Recognized("tak"), result.await())
        assertEquals(2, events.count { it == "start" })
        events.clear()
        progress.clear()
    }

    @Test
    fun `Marmalade that gives up while the microphone is silent is asked again once there is sound`() = runTest {
        signal.ready.complete(Unit)
        signal.ended.complete(Unit)
        // Also well before it would have been waiting for long.
        listOf(1.seconds, 7.seconds).forEach { silence ->
            for (gotReady in listOf(true, false)) for (giveUp in gaveUp) {
                microphone.silentFor = silence
                val result = recognizeWithSignal()
                val first = session.listener!!
                if (gotReady) first.onReady()
                giveUp()
                runCurrent()
                assertEquals(1, events.count { it == "start" }, "not before there is sound")
                advanceTimeBy(silence + 1.milliseconds)
                assertTrue(progress.isEmpty(), "the new request is not ready yet")
                // Late news of the first one, which would end the listening.
                first.onEndOfSpeech()
                first.onResult(RecognitionResult.Failed)
                assertHeardBySecond(result)
            }
        }
    }

    @Test
    fun `late news of a replaced request does not end the listening either once the user speaks`() = runTest {
        microphone.silentFor = 1.seconds
        signal.ready.complete(Unit)
        signal.ended.complete(Unit)
        val result = recognizeWithSignal()
        val first = session.listener!!
        gaveUp.last()()
        advanceTimeBy(1001.milliseconds)
        session.listener!!.onReady()
        runCurrent()
        first.onEndOfSpeech()
        first.onResult(RecognitionResult.NothingHeard)
        advanceTimeBy(1.seconds)
        assertFalse(result.isCompleted)
        assertFalse("audio finished" in events)
        result.cancel()
    }

    @Test
    fun `Marmalade is asked again if it gives up after the first sound, before or during the signal`() = runTest {
        for (giveUp in gaveUp) {
            // Not ready yet.
            signal.ready = CompletableDeferred()
            signal.ended = CompletableDeferred()
            var result = recognizeWithSignal()
            advanceTimeBy(1.seconds)
            giveUp()
            runCurrent()
            signal.ready.complete(Unit)
            signal.ended.complete(Unit)
            assertHeardBySecond(result)

            // While the signal waits, and while it is given.
            listOf(false, true).forEach { given ->
                signal.ready = CompletableDeferred()
                signal.ended = CompletableDeferred()
                result = recognizeWithSignal()
                session.listener!!.onReady()
                runCurrent()
                if (given) signal.ready.complete(Unit)
                runCurrent()
                giveUp()
                runCurrent()
                assertEquals(given, "signal stopped" in events)
                signal.ready.complete(Unit)
                signal.ended.complete(Unit)
                assertHeardBySecond(result)
            }
        }
    }

    @Test
    fun `Marmalade that gives up just as the first sound comes is asked again`() = runTest {
        for (giveUp in gaveUp) {
            microphone.onFirstSound = giveUp
            val result = listenInCar()
            assertHeardBySecond(result)
        }
    }

    @Test
    fun `Marmalade that gives up twice has failed`() = runTest {
        val result = recognizeWithSignal()
        session.listener!!.onResult(RecognitionResult.NothingHeard)
        runCurrent()
        session.listener!!.onReady()
        runCurrent()
        session.listener!!.onResult(RecognitionResult.NothingHeard)
        assertEquals(RecognitionResult.Failed, result.await())
        assertEquals(2, events.count { it == "start" })
        assertEquals("closed", events.last())
    }

    @Test
    fun `a model being loaded is kept for a slow microphone, unless the stream is about to end`() = runTest {
        microphone.silentFor = 7.seconds
        val patient = listenInCar()
        advanceTimeBy(7001.milliseconds)
        assertEquals(1, events.count { it == "start" })
        assertEquals("signal", events.last())
        patient.cancel()
        runCurrent()
        events.clear()

        microphone.silentFor = 8100.milliseconds
        val late = listenInCar()
        advanceTimeBy(8101.milliseconds)
        assertHeardBySecond(late)
    }

    @Test
    fun `getting ready has 15 s in all, and at least 5 s after the first sound`() = runTest {
        mapOf(7 to 15, 9 to 15, 12 to 17).forEach { (silence, limit) ->
            microphone.silentFor = silence.seconds
            val before = currentTime
            val result = recognizeWithSignal()
            advanceTimeBy(limit.seconds - 1.milliseconds)
            assertFalse(result.isCompleted, "$silence s of silence")
            assertEquals(RecognitionResult.Failed, result.await())
            assertEquals(limit * 1000L, currentTime - before, "$silence s of silence")
        }
        // Ready just before that.
        microphone.silentFor = 7.seconds
        signal.ready.complete(Unit)
        signal.ended.complete(Unit)
        events.clear()
        val result = recognizeWithSignal()
        advanceTimeBy(14_900.milliseconds)
        session.listener!!.onReady()
        runCurrent()
        assertEquals("signal", events.last())
        result.cancel()
    }

    @Test
    fun `on the phone and with a headset sound that breaks off is a fault, whatever was heard`() = runTest {
        val result = recognize()
        session.listener!!.onReady()
        advanceTimeBy(3.seconds)
        microphone.failure.complete(RecordingResult.Unavailable)
        assertEquals(RecognitionResult.MicrophoneUnavailable, result.await())
        assertEquals(listOf(LISTENING), progress)
    }

    @Test
    fun `on the phone nothing is marked as cut off, and Marmalade is not asked again`() = runTest {
        val limited = recognize()
        session.listener!!.onReady()
        advanceTimeBy(MarmaladeSpeechRecognition.LISTENING_LIMIT + 1.seconds)
        session.listener!!.onResult(RecognitionResult.Recognized("tak"))
        assertEquals(RecognitionResult.Recognized("tak"), limited.await())
        events.clear()
        val failed = recognize()
        session.listener!!.onResult(RecognitionResult.Failed)
        assertEquals(RecognitionResult.Failed, failed.await())
        assertEquals(1, events.count { it == "start" })
    }

    @Test
    fun `the free memory is noted once, also if Marmalade is asked twice`() = runTest {
        val result = recognizeWithSignal()
        gaveUp.last()()
        runCurrent()
        assertEquals(2, events.count { it == "start" })
        assertEquals(1, memoryNotes)
        result.cancel()
    }

    @Test
    fun `what the microphone cannot change ends the listening before there is sound`() = runTest {
        microphone.silentFor = 7.seconds
        val result = listenInCar()
        session.listener!!.onResult(RecognitionResult.PolishMissing)
        assertEquals(RecognitionResult.PolishMissing, result.await())
        assertEquals(0, currentTime)
        assertEverythingReleased()
    }

    @Test
    fun `sound that breaks off is recognized if there was half a second of it after the signal`() = runTest {
        val result = listenInCar()
        advanceTimeBy(3.seconds)
        microphone.failure.complete(RecordingResult.Unavailable)
        advanceTimeBy(100.milliseconds)
        assertEquals(listOf(LISTENING, PROCESSING), progress)
        assertEquals("audio finished", events.last())
        session.listener!!.onResult(RecognitionResult.Recognized("Prowadź do domu"))
        assertEquals(RecognitionResult.Recognized("Prowadź do domu", cutOff = true), result.await())
        assertContains(listeningEntries.last(), "ended by the microphone, which gave no more sound")
    }

    @Test
    fun `less sound than that is no phrase, and neither is sound before the signal`() = runTest {
        val short = listenInCar()
        advanceTimeBy(200.milliseconds)
        microphone.failure.complete(RecordingResult.Unavailable)
        assertEquals(RecognitionResult.MicrophoneUnavailable, short.await())

        microphone.failure = CompletableDeferred()
        signal.ended = CompletableDeferred()
        val before = recognizeWithSignal()
        session.listener!!.onReady()
        advanceTimeBy(1.seconds)
        microphone.failure.complete(RecordingResult.Unavailable)
        assertEquals(RecognitionResult.MicrophoneUnavailable, before.await())
    }

    @Test
    fun `a given limit counts from the end of the signal, and what was heard is recognized`() = runTest {
        limit = 12.seconds
        signal.ready.complete(Unit)
        val result = recognizeWithSignal()
        session.listener!!.onReady()
        advanceTimeBy(1.seconds)
        signal.ended.complete(Unit)
        advanceTimeBy(11_990.milliseconds)
        assertEquals(listOf(LISTENING), progress)
        advanceTimeBy(20.milliseconds)
        assertEquals(listOf(LISTENING, PROCESSING), progress)
        session.listener!!.onResult(RecognitionResult.Recognized("tak"))
        assertEquals(RecognitionResult.Recognized("tak", cutOff = true), result.await())
        assertContains(listeningEntries.last(), "ended by the limit, 12")
    }

    @Test
    fun `the log tells how long each step took, how loud it was and who ended it`() = runTest {
        microphone.silentFor = 300.milliseconds
        val result = listenInCar()
        advanceTimeBy(1.seconds)
        session.listener!!.onEndOfSpeech()
        runCurrent()
        session.listener!!.onResult(RecognitionResult.Recognized("tajne"))
        result.await()
        assertEquals(
            "Listening: first sound after 300 ms, recognizer ready after 0 ms, start signal ended after 300 ms, " +
                "ended by the recognizer, 700 ms recorded, loudness -90/-90/-90 dB",
            listeningEntries.last(),
        )

        val cancelled = listenInCar()
        cancelled.cancel()
        runCurrent()
        assertContains(listeningEntries.last(), "ended by the user or another app")
        assertFalse(ShadowLog.getLogs().any { "tajne" in it.msg })
    }

    private val listeningEntries
        get() = ShadowLog.getLogsForTag("SpeechRecognition").map { it.msg }.filter { it.startsWith("Listening") }

    @Test
    fun `there is no signal when listening is impossible`() = runTest {
        signal.ready.complete(Unit)
        microphone.failure.complete(RecordingResult.PermissionMissing)
        assertEquals(RecognitionResult.PermissionMissing, recognizeWithSignal().await())
        connector.installed = false
        assertEquals(RecognitionResult.RecognizerMissing, recognizeWithSignal().await())
        assertFalse("signal awaited" in events)
    }

    @Test
    fun `there is no signal when the recognizer never gets ready`() = runTest {
        assertEquals(RecognitionResult.Failed, recognizeWithSignal().await())
        assertEquals(MarmaladeSpeechRecognition.READY_TIMEOUT.inWholeMilliseconds, currentTime)
        assertFalse("signal awaited" in events)
        assertEverythingReleased()
    }

    @Test
    fun `a failure or a cancel before or during the signal ends it`() = runTest {
        val result = recognizeWithSignal()
        session.listener!!.onReady()
        runCurrent()
        microphone.failure.complete(RecordingResult.Stopped)
        assertEquals(RecognitionResult.Stopped, result.await())
        signal.ready.complete(Unit)
        runCurrent()
        assertFalse("signal" in events)
        assertTrue(progress.isEmpty())

        listOf<(Deferred<RecognitionResult>) -> Unit>(
            { session.listener!!.onResult(RecognitionResult.PolishMissing) },
            { it.cancel() },
        ).forEach { end ->
            events.clear()
            microphone.failure = CompletableDeferred()
            val next = recognizeWithSignal()
            session.listener!!.onReady()
            runCurrent()
            assertEquals("signal", events.last())
            end(next)
            runCurrent()
            assertTrue(next.isCompleted)
            assertTrue("signal stopped" in events)
            assertEverythingReleased()
        }
    }

    @Test
    fun `the end of speech stops the recording before the result arrives`() = runTest {
        val result = recognize()
        session.listener!!.onReady()
        runCurrent()

        session.listener!!.onEndOfSpeech()
        runCurrent()

        assertEquals(listOf("start", "microphone released", "audio finished"), events)
        assertEquals(listOf(LISTENING, PROCESSING), progress)
        assertFalse(result.isCompleted)
        session.listener!!.onResult(RecognitionResult.Recognized("tak"))
        assertEquals(RecognitionResult.Recognized("tak"), result.await())
    }

    @Test
    fun `nothing is recorded when the request cannot be prepared`() = runTest {
        connector.openable = false
        assertEquals(RecognitionResult.Failed, recognize().await())
        assertEquals(emptyList(), events)
    }

    @Test
    fun `nothing is recorded when Marmalade is missing`() = runTest {
        connector.installed = false
        assertEquals(RecognitionResult.RecognizerMissing, recognize().await())
        assertEquals(emptyList(), events)
    }

    @Test
    fun `Marmalade is not asked when the microphone cannot start`() = runTest {
        microphone.failure.complete(RecordingResult.Unavailable)
        assertEquals(RecognitionResult.MicrophoneUnavailable, recognize().await())
        assertNull(session.listener)
        assertEverythingReleased()
    }

    @Test
    fun `a missing permission is reported`() = runTest {
        microphone.failure.complete(RecordingResult.PermissionMissing)
        assertEquals(RecognitionResult.PermissionMissing, recognize().await())
    }

    @Test
    fun `the request is cancelled when the microphone breaks`() = runTest {
        val result = recognize()
        session.listener!!.onReady()
        microphone.failure.complete(RecordingResult.Unavailable)
        assertEquals(RecognitionResult.MicrophoneUnavailable, result.await())
        assertEverythingReleased()
    }

    @Test
    fun `a microphone closed from outside ends the request`() = runTest {
        val result = recognize()
        session.listener!!.onReady()
        microphone.failure.complete(RecordingResult.Stopped)
        assertEquals(RecognitionResult.Stopped, result.await())
        assertEverythingReleased()
    }

    @Test
    fun `recording stops on a recognizer error`() = runTest {
        val result = recognize()
        session.listener!!.onResult(RecognitionResult.PolishMissing)
        assertEquals(RecognitionResult.PolishMissing, result.await())
        assertTrue(progress.isEmpty())
        assertEverythingReleased()
    }

    @Test
    fun `a request that cannot be made fails`() = runTest {
        session.startable = false
        assertEquals(RecognitionResult.Failed, recognize().await())
        assertEverythingReleased()
    }

    @Test
    fun `a recognizer that never gets ready fails in time`() = runTest {
        assertEquals(RecognitionResult.Failed, recognize().await())
        assertEquals(MarmaladeSpeechRecognition.READY_TIMEOUT.inWholeMilliseconds, currentTime)
        assertEverythingReleased()
    }

    @Test
    fun `endless listening is cut off and what was heard is still returned`() = runTest {
        val result = recognize()
        session.listener!!.onReady()
        advanceTimeBy(MarmaladeSpeechRecognition.LISTENING_LIMIT + 1.seconds)
        assertEquals(listOf(LISTENING, PROCESSING), progress)
        assertEquals(listOf("start", "microphone released", "audio finished"), events)

        session.listener!!.onResult(RecognitionResult.Recognized("tak"))
        assertEquals(RecognitionResult.Recognized("tak"), result.await())
    }

    @Test
    fun `a recognizer that stops taking audio and never answers fails in time`() = runTest {
        session.stalled = true
        val result = recognize()
        session.listener!!.onReady()
        assertEquals(RecognitionResult.Failed, result.await())
        val limit = MarmaladeSpeechRecognition.LISTENING_LIMIT + MarmaladeSpeechRecognition.RESULT_TIMEOUT
        assertEquals(limit.inWholeMilliseconds, currentTime)
        assertEverythingReleased()
    }

    @Test
    fun `recording stops when Marmalade closes the stream`() = runTest {
        val result = recognize()
        session.listener!!.onReady()
        session.acceptsAudio = false
        advanceTimeBy(100.milliseconds)
        assertTrue("microphone released" in events)
        assertFalse(result.isCompleted)
        session.listener!!.onResult(RecognitionResult.NothingHeard)
        assertEquals(RecognitionResult.NothingHeard, result.await())
    }

    @Test
    fun `cancelling releases everything at once even when a write is stuck`() = runTest {
        session.stalled = true
        val result = recognize()
        session.listener!!.onReady()
        runCurrent()
        val before = currentTime

        result.cancel()
        runCurrent()

        assertTrue(result.isCompleted)
        assertEquals(before, currentTime)
        assertEverythingReleased()
    }

    private fun assertEverythingReleased() {
        assertEquals(1, events.count { it == "microphone released" })
        assertEquals("closed", events.last(), "the session is closed after the microphone")
    }

    private val signal = object : StartSignal {
        var ready = CompletableDeferred<Unit>()
        var ended = CompletableDeferred<Unit>()

        override suspend fun awaitReady() {
            events += "signal awaited"
            ready.await()
        }

        override suspend fun give() {
            events += "signal"
            try {
                ended.await()
            } finally {
                if (!ended.isCompleted) events += "signal stopped"
            }
        }
    }

    private inner class FakeConnector : RecognizerConnector {
        var installed = true
        override fun isInstalled() = installed
        var openable = true
        val pauses = mutableListOf<Duration>()
        override fun open(endOfSpeech: Duration): RecognizerSession? {
            pauses += endOfSpeech
            return session.takeIf { openable }
        }
    }

    private inner class FakeSession : RecognizerSession {
        var listener: RecognizerListener? = null
        var startable = true
        var stalled = false
        var acceptsAudio = true
        var written = 0

        override fun start(listener: RecognizerListener): Boolean {
            events += "start"
            this.listener = listener
            return startable
        }

        override suspend fun write(buffer: ByteArray, length: Int): Boolean {
            if (stalled) awaitCancellation()
            written += length
            return acceptsAudio
        }

        override fun finishAudio() {
            events += "audio finished"
        }

        override fun close() {
            events += "closed"
        }
    }

    private inner class FakeMicrophone : AudioSource {
        var failure = CompletableDeferred<RecordingResult>()
        var chunks = 0

        /** Before its first sound. */
        var silentFor = Duration.ZERO

        /** How long before its first sound is handed over it tells of it. Null if it does not. */
        var toldBefore: Duration? = null

        /** Runs while the first sound is handed over. */
        var onFirstSound = {}

        override suspend fun record(sink: AudioSink): RecordingResult {
            try {
                delay(silentFor)
                toldBefore?.let {
                    sink.onSound()
                    delay(it)
                }
                while (!failure.isCompleted) {
                    chunks++
                    onFirstSound.also { onFirstSound = {} }()
                    if (!sink.write(ByteArray(640), 640)) return RecordingResult.SinkClosed
                    delay(20)
                }
                return failure.await()
            } finally {
                events += "microphone released"
            }
        }
    }
}
