package app.kusz.offka.voice

import app.kusz.offka.Log
import app.kusz.offka.core.port.AudioSink
import app.kusz.offka.core.port.AudioSource
import app.kusz.offka.core.port.EndOfSpeech
import app.kusz.offka.core.port.RecognitionProgress
import app.kusz.offka.core.port.RecognitionResult
import app.kusz.offka.core.port.RecordingResult
import app.kusz.offka.core.port.SpeechRecognition
import app.kusz.offka.core.port.StartSignal
import kotlin.time.ComparableTimeMark
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Recognition by Marmalade STT, which is given the audio and never opens a microphone.
 * Progress is reported on [mainDispatcher].
 */
class MarmaladeSpeechRecognition(
    private val connector: RecognizerConnector,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
    private val clock: TimeSource.WithComparableMarks = TimeSource.Monotonic,
    /** Notes in the log how much memory is free. Returns at once. */
    private val noteMemory: () -> Unit = {},
) : SpeechRecognition {

    override suspend fun recognize(
        audio: AudioSource,
        startSignal: StartSignal?,
        limit: Duration?,
        endOfSpeech: EndOfSpeech,
        onPartial: (String) -> Unit,
        onProgress: (RecognitionProgress) -> Unit,
    ): RecognitionResult = withContext(mainDispatcher) {
        noteMemory()
        val started = clock.markNow()
        val result = if (connector.isInstalled()) {
            request(audio, startSignal, limit ?: LISTENING_LIMIT, endOfSpeech, onPartial, onProgress)
        } else {
            RecognitionResult.RecognizerMissing
        }
        Log.i(TAG, "Recognition ended: $result after ${started.elapsedNow().inWholeMilliseconds} ms")
        result
    }

    private suspend fun request(
        audio: AudioSource,
        startSignal: StartSignal?,
        limit: Duration,
        endOfSpeech: EndOfSpeech,
        onPartial: (String) -> Unit,
        onProgress: (RecognitionProgress) -> Unit,
    ): RecognitionResult {
        val session = connector.open(endOfSpeech.pause) ?: return RecognitionResult.Failed
        val listening = Listening(audio, startSignal, limit, endOfSpeech, onPartial, onProgress, session)
        // The scope inside ends only after the microphone is released, also when cancelled.
        return try {
            listening.run()
        } finally {
            listening.close()
        }
    }

    /** One request to Marmalade. */
    private inner class Request(val session: RecognizerSession) {
        val ready = CompletableDeferred<Unit>()
        var askedAt = clock.markNow()
        var readyAt: ComparableTimeMark? = null

        /** It has answered before the start signal had ended, so without any sound to answer about. */
        val gaveUp = CompletableDeferred<Unit>()
    }

    /** What the log tells about one listening. */
    private inner class Notes {
        val started = clock.markNow()
        var firstSound: Duration? = null
        var signalEnded: Duration? = null
        val loudness = Loudness()

        /** The first reason counts. Without one the listening was cancelled. */
        var end: String? = null
            set(value) {
                if (field == null) field = value
            }

        fun write(readyAt: ComparableTimeMark?, recorded: Int) {
            fun Duration?.text() = this?.let { "$inWholeMilliseconds ms" } ?: "never"
            val length = recorded * 1000L / AudioSource.BYTES_PER_SECOND
            Log.i(
                TAG,
                "Listening: first sound after ${firstSound.text()}, " +
                    "recognizer ready after ${readyAt?.minus(started).text()}, " +
                    "start signal ended after ${signalEnded.text()}, " +
                    "ended by ${end ?: "the user or another app"}, $length ms recorded, " +
                    "loudness $loudness",
            )
        }
    }

    private inner class Listening(
        private val audio: AudioSource,
        private val startSignal: StartSignal?,
        private val limit: Duration,
        private val endOfSpeech: EndOfSpeech,
        private val onPartial: (String) -> Unit,
        private val onProgress: (RecognitionProgress) -> Unit,
        session: RecognizerSession,
    ) {
        private val notes = Notes()

        /** Replaced only before any sound is passed on. */
        @Volatile
        private var request = Request(session)
        private val firstAudio = CompletableDeferred<Unit>()

        /** Until then the sound is left out. Without a signal none of it is. */
        private val signalEnded = CompletableDeferred<Unit>()

        /** Recording is over, for this reason, and what was recorded is to be recognized. */
        private val audioEnded = CompletableDeferred<String>()

        /** The first outcome wins; whatever arrives later is ignored. */
        private val outcome = CompletableDeferred<RecognitionResult>()

        @Volatile
        private var acceptingPartials = false

        /** What was passed on to Marmalade, in bytes. */
        @Volatile
        private var recorded = 0

        fun close() {
            request.session.close()
            notes.write(request.readyAt, recorded)
        }

        suspend fun run(): RecognitionResult = coroutineScope {
            if (startSignal == null) signalEnded.complete(Unit)
            val recording = launch { record() }
            try {
                if (startSignal == null) {
                    prepare()?.let { return@coroutineScope it }
                    onProgress(RecognitionProgress.LISTENING)
                } else {
                    prepareWithSignal(startSignal)?.let { return@coroutineScope it }
                    notes.signalEnded = notes.started.elapsedNow()
                    signalEnded.complete(Unit)
                }

                acceptingPartials = true
                val early = withTimeoutOrNull(limit) { outcomeOr(audioEnded) }
                acceptingPartials = false
                if (early != null) return@coroutineScope early
                val end = if (audioEnded.isCompleted) audioEnded.await() else "the limit"
                notes.end = end
                recording.cancelAndJoin()
                request.session.finishAudio()
                onProgress(RecognitionProgress.PROCESSING)

                val result = withTimeoutOrNull(RESULT_TIMEOUT) { outcome.await() } ?: run {
                    Log.w(TAG, "Recognizer did not answer in time")
                    RecognitionResult.Failed
                }
                // Marmalade itself has not found the end of speech.
                val cutOff = startSignal != null && end != RECOGNIZER
                if (cutOff && result is RecognitionResult.Recognized) result.copy(cutOff = true) else result
            } finally {
                acceptingPartials = false
                recording.cancel()
            }
        }

        private suspend fun record() {
            val result = audio.record(object : AudioSink {
                override fun onSound() {
                    if (firstAudio.complete(Unit)) notes.firstSound = notes.started.elapsedNow()
                }

                override suspend fun write(buffer: ByteArray, length: Int): Boolean {
                    onSound()
                    // Dropped and not kept for later. What was recorded before but is delivered late still gets through.
                    if (!signalEnded.isCompleted) return true
                    notes.loudness.add(buffer, length)
                    recorded += length
                    return request.session.write(buffer, length)
                }
            })
            when (result) {
                RecordingResult.SinkClosed -> audioEnded.complete(RECOGNIZER)
                RecordingResult.Stopped -> end(RecognitionResult.Stopped, "whoever provides the microphone")
                RecordingResult.PermissionMissing -> end(RecognitionResult.PermissionMissing, "the missing permission")
                RecordingResult.Unavailable ->
                    if (startSignal != null && recorded >= SHORTEST_PHRASE) {
                        audioEnded.complete(BROKE_OFF)
                    } else {
                        end(RecognitionResult.MicrophoneUnavailable, BROKE_OFF)
                    }
            }
        }

        private fun end(result: RecognitionResult, by: String) {
            if (outcome.complete(result)) notes.end = by
        }

        /** The outcome, or null once the step has completed. */
        private suspend fun outcomeOr(step: CompletableDeferred<*>): RecognitionResult? = select {
            outcome.onAwait { it }
            step.onAwait { null }
        }

        /**
         * Null once there is sound and Marmalade is ready. It is asked only once the microphone is known to work. The
         * audio source limits this wait.
         */
        private suspend fun prepare(): RecognitionResult? =
            outcomeOr(firstAudio) ?: ask() ?: awaitReady(READY_TIMEOUT)

        /**
         * Null once the user has been told to speak. Marmalade is asked at once, because it can take long, and the
         * microphone may need several tries meanwhile. If it gives up before the signal has ended, it is asked once
         * more, but not before there is sound.
         */
        private suspend fun CoroutineScope.prepareWithSignal(signal: StartSignal): RecognitionResult? {
            val asked = clock.markNow()
            (ask() ?: outcomeOr(firstAudio))?.let { return it }
            val atLeast = clock.markNow() + READY_AFTER_SOUND
            fun left() = maxOf(READY_TIMEOUT - asked.elapsedNow(), -atLeast.elapsedNow())

            val waited = request.readyAt?.elapsedNow() ?: Duration.ZERO
            if (!request.gaveUp.isCompleted && waited <= LONGEST_WAIT) {
                val result = awaitReady(left()) ?: give(signal)
                if (result != null || !request.gaveUp.isCompleted) return result
            }
            Log.i(TAG, "Recognizer asked again after waiting ${waited.inWholeMilliseconds} ms")
            val next = Request(connector.open(endOfSpeech.pause) ?: return failed())
            request.session.close()
            request = next
            val result = ask() ?: awaitReady(left()) ?: give(signal)
            return if (result == null && request.gaveUp.isCompleted) failed() else result
        }

        private fun ask(): RecognitionResult? {
            val asked = request
            val accepted = asked.session.start(object : RecognizerListener {
                override fun onReady() {
                    asked.readyAt = clock.markNow()
                    asked.ready.complete(Unit)
                }

                override fun onEndOfSpeech() {
                    // Before the signal has ended there was nothing to hear, and it is only giving up.
                    if (asked === request && signalEnded.isCompleted) audioEnded.complete(RECOGNIZER)
                }

                override fun onPartial(text: String) {
                    if (asked === request && acceptingPartials && !audioEnded.isCompleted && !outcome.isCompleted) {
                        this@Listening.onPartial(text)
                    }
                }

                override fun onResult(result: RecognitionResult) {
                    val temporary = result == RecognitionResult.NothingHeard || result == RecognitionResult.Failed
                    when {
                        asked !== request -> Unit
                        temporary && !signalEnded.isCompleted -> asked.gaveUp.complete(Unit)
                        else -> end(result, RECOGNIZER)
                    }
                }
            })
            return if (accepted) null else failed()
        }

        private fun failed(): RecognitionResult {
            notes.end = RECOGNIZER
            return RecognitionResult.Failed
        }

        /** Null once Marmalade is ready or has given up. */
        private suspend fun awaitReady(limit: Duration): RecognitionResult? {
            val current = request
            return try {
                withTimeout(limit) {
                    select {
                        outcome.onAwait { it }
                        current.ready.onAwait { null }
                        current.gaveUp.onAwait { null }
                    }
                }
            } catch (_: TimeoutCancellationException) {
                // It may have come long before there was sound, or just now.
                when {
                    outcome.isCompleted -> outcome.await()
                    current.ready.isCompleted || current.gaveUp.isCompleted -> null
                    else -> {
                        Log.w(TAG, "Recognizer did not get ready in time")
                        failed()
                    }
                }
            }
        }

        /** Null once the signal has ended or Marmalade has given up. */
        private suspend fun CoroutineScope.give(signal: StartSignal): RecognitionResult? {
            limited(SIGNAL_READY_LIMIT) { signal.awaitReady() }?.let { return it }
            if (request.gaveUp.isCompleted) return null
            onProgress(RecognitionProgress.LISTENING)
            return limited(SIGNAL_LIMIT) { signal.give() }
        }

        /** Listening can fail or Marmalade give up in the meantime, and then the signal must stop. */
        private suspend fun CoroutineScope.limited(limit: Duration, step: suspend () -> Unit): RecognitionResult? {
            val done = CompletableDeferred<Unit>()
            val job = launch {
                step()
                done.complete(Unit)
            }
            return try {
                withTimeoutOrNull(limit) {
                    select {
                        outcome.onAwait { it }
                        request.gaveUp.onAwait { null }
                        done.onAwait { null }
                    }
                }
            } finally {
                if (!done.isCompleted && !outcome.isCompleted) Log.w(TAG, "Start signal cut short")
                job.cancel()
            }
        }
    }

    companion object {
        private const val TAG = "SpeechRecognition"

        /** Binding Marmalade and starting its process. It may first have to finish loading a model for a cancelled request. */
        val READY_TIMEOUT = 15.seconds

        /** How long Marmalade has at least after the first sound, however long the microphone took. */
        val READY_AFTER_SOUND = 5.seconds

        /** How long the signal may take to be heard, and then to end. Marmalade gets no sound meanwhile. */
        val SIGNAL_READY_LIMIT = 2.seconds
        val SIGNAL_LIMIT = 2.seconds

        /**
         * How long Marmalade may have been ready before there was sound. After more it is asked again, because it is
         * about to give up.
         *
         * That is known from the source of 1.3.1. It reports to be ready (`SttEvent.Listening`) when it begins to read
         * the stream, before it loads its model. From then on `StreamCapture.IDLE_TIMEOUT_MS` runs: it closes the
         * stream after waiting 10 s without having got 1 s of sound, also while the model is being loaded. The signal
         * usually takes half a second, so after 8 s there would hardly be time left.
         *
         * Its other limit, `ListenTimeouts.NO_SPEECH_TIMEOUT_MS`, is 6 s without speech, but only from when the model
         * is loaded (`SttEvent.Ready`), which it does not tell. So after 6 s it has either given up by itself, or is
         * still loading the model, and asking again could throw that away.
         */
        val LONGEST_WAIT = 8.seconds

        /** Half a second after the start signal, in bytes. Less cannot hold a phrase. */
        private const val SHORTEST_PHRASE = AudioSource.BYTES_PER_SECOND / 2
        private const val RECOGNIZER = "the recognizer"
        private const val BROKE_OFF = "the microphone, which gave no more sound"

        /** Leaves room for loading the model and Marmalade's own 6 s limit on silence. */
        val LISTENING_LIMIT = 25.seconds

        val RESULT_TIMEOUT = 10.seconds
    }
}
