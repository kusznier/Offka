package app.kusz.offka.core.turn

import app.kusz.offka.core.port.AudioSink
import app.kusz.offka.core.port.AudioSource
import app.kusz.offka.core.port.EventLog
import app.kusz.offka.core.port.RecordingResult
import kotlin.time.Duration
import kotlin.time.Duration.Companion.nanoseconds
import kotlin.time.TimeSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The [phone]'s microphone for one listening outside the car. Once it gives sound, the sink is told and the start sound
 * is played while the recording goes on. What is recorded until that has ended is left out, and the rest is passed on,
 * however long the sink takes for it.
 */
internal class SoundFirstMicrophone(
    private val phone: AudioSource,
    private val eventLog: EventLog,
    private val clock: TimeSource,
    /** Called once, on the thread that records, before [playSound]. */
    private val onSound: () -> Unit,
    /** Called once the start sound has ended, on any thread. From then on the user is heard. */
    private val onSoundEnded: () -> Unit,
    /** Returns once the start sound has ended, whether or not it could be heard. */
    private val playSound: suspend () -> Unit,
) : AudioSource {
    override suspend fun record(sink: AudioSink): RecordingResult = coroutineScope {
        Recording(CompletableDeferred(sink), this).run()
    }

    /** Drain the phone during speech, then keep the reply even before recognition attaches. */
    inner class Prepared(owner: CoroutineScope) : AudioSource {
        private val destination = CompletableDeferred<AudioSink>()
        val started = clock.markNow()
        val start = CompletableDeferred<Boolean>()
        @Volatile
        var framesReceived = false
        @Volatile
        var silentBoundary: Duration? = null
            private set
        val job = owner.async { coroutineScope { Recording(destination, this, this@Prepared).run() } }

        fun listen(play: Boolean, answerEnded: Duration = started.elapsedNow()) {
            if (!play) silentBoundary = answerEnded
            start.complete(play)
        }

        override suspend fun record(sink: AudioSink): RecordingResult {
            destination.complete(sink)
            return try {
                val result = job.await()
                // A short answer can end before Android has finished looking up the capture clock.
                if (result == RecordingResult.Unavailable && !framesReceived) {
                    coroutineScope { Recording(destination, this, playOnOpen = start.await()).run() }
                } else result
            } finally {
                job.cancel()
                withContext(NonCancellable) { job.join() }
            }
        }
    }

    private inner class Recording(
        private val destination: Deferred<AudioSink>,
        private val scope: CoroutineScope,
        private val prepared: Prepared? = null,
        private val playOnOpen: Boolean = true,
    ) : AudioSink {
        private val started = prepared?.started ?: clock.markNow()
        private val firstSound = FirstSound()
        private lateinit var microphone: Deferred<RecordingResult>
        private var playing: Job? = null
        private var passing: Job? = null

        /** Since [started]. */
        @Volatile
        private var soundEnded: Duration? = null

        /** The sink wants no more. */
        @Volatile
        private var refused = false

        /** Bytes that the microphone has given. */
        private var given = 0L

        /**
         * How far what was given has been ahead of the clock at most, in bytes. It is negative by the time the
         * microphone took to start. What is given late only seems further behind, so the most is the truest.
         */
        private var ahead = Long.MIN_VALUE

        /** The start sound has been left out, and all that comes now is passed on. */
        private var leftOut = false

        /** Without a limit, because the recognizer can take long to get ready. Listening ends it soon enough. */
        private val speech = Channel<ByteArray>(Channel.UNLIMITED)

        suspend fun run(): RecordingResult {
            var ending = "cancelled"
            try {
                microphone = scope.async(start = CoroutineStart.LAZY) { phone.record(this@Recording) }
                // Starts it only now that it is known here.
                microphone.join()
                playing?.cancel()
                if (!destination.isCompleted) passing?.cancel()
                speech.close()
                val result = if (refused) RecordingResult.SinkClosed else microphone.await()
                ending = result.kind
                return when {
                    firstSound.givenUp -> RecordingResult.Unavailable
                    // A slow recognizer still gets what was said before the microphone broke.
                    result == RecordingResult.Unavailable -> {
                        passing?.join()
                        if (refused) RecordingResult.SinkClosed else result
                    }
                    else -> result
                }
            } finally {
                playing?.cancel()
                passing?.cancel()
                eventLog.note("Phone microphone: $ending, ${firstSound.text}, after ${millis()} ms")
            }
        }

        private fun millis() = started.elapsedNow().inWholeMilliseconds

        override fun needsCaptureTime() = prepared != null

        override fun captureTime(frame: Long, ageNanos: Long) {
            val captured = (started.elapsedNow() - ageNanos.nanoseconds).coerceAtLeast(Duration.ZERO)
            ahead = maxOf(ahead, frame * 2 - bytesIn(captured))
        }

        override suspend fun write(buffer: ByteArray, length: Int): Boolean {
            prepared?.framesReceived = true
            given += length
            val heard = firstSound.isHeard(buffer, length)
            if (!heard && (prepared == null || firstSound.givenUp)) return !firstSound.givenUp
            ahead = maxOf(ahead, given - bytesIn(started.elapsedNow()))
            if (playing == null) begin()
            val ended = prepared?.silentBoundary ?: soundEnded ?: return true
            if (leftOut) {
                speech.trySend(buffer.copyOf(length))
                return true
            }
            // Counted by when it was recorded, because it may have been given late. Whole samples of two bytes.
            val end = (bytesIn(ended) + ahead + 1) / 2 * 2
            val kept = given - end
            if (kept > 0) {
                leftOut = true
                val from = (length - kept).coerceAtLeast(0).toInt()
                val duration = (given - length + from) * 1000 / AudioSource.BYTES_PER_SECOND
                eventLog.note("Phone microphone: the first $duration ms left out")
                speech.trySend(buffer.copyOfRange(from, length))
            }
            return true
        }

        /** Beside the recording, and not on the caller's thread, which may be busy when the start sound ends. */
        private suspend fun begin() {
            eventLog.note("Phone microphone: first sound after ${millis()} ms")
            val here = currentCoroutineContext().minusKey(Job)
            if (prepared == null) {
                this@SoundFirstMicrophone.onSound()
                destination.await().onSound()
            }
            playing = scope.launch(here) {
                val play = prepared?.start?.await() ?: playOnOpen
                if (prepared != null) this@SoundFirstMicrophone.onSound()
                if (play) playSound()
                soundEnded = started.elapsedNow()
                eventLog.note("Phone microphone: start sound ended after ${millis()} ms")
                onSoundEnded()
            }
            passing = scope.launch(here) {
                val sink = destination.await()
                if (prepared != null) sink.onSound()
                for (chunk in speech) {
                    if (!sink.write(chunk, chunk.size)) {
                        refused = true
                        // At once, also while the microphone gives nothing.
                        microphone.cancel()
                        break
                    }
                }
            }
        }
    }

    private companion object {
        fun bytesIn(duration: Duration) = duration.inWholeMicroseconds * AudioSource.BYTES_PER_SECOND / 1_000_000
    }
}
