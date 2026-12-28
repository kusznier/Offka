package app.kusz.offka.core.turn

import app.kusz.offka.core.port.AudioSink
import app.kusz.offka.core.port.AudioSource
import app.kusz.offka.core.port.EventLog
import app.kusz.offka.core.port.RecordingResult
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.delay

/** How the phone's sound came to be used although the car's microphone was wanted. */
internal enum class PhoneSound {
    /** OFFKA opened the Phone Microphone, because the car's gave no sound. */
    RECORDED,

    /** The app that runs the car's screen sends it in place of the car's. */
    SUPPLIED,
}

/**
 * The microphones for one listening in the car: the [car]'s, up to [MOST_TRIES] times, and then the [phone]'s. Sound
 * that breaks off ends a recording. The next recording goes on with the tries that are left.
 *
 * Sound that the car's app takes from the phone is used, but does not show that the car's microphone works.
 */
internal class CarFirstMicrophone(
    private val car: AudioSource,
    private val phone: AudioSource,
    /** How often the car's is tried if it gives no sound of its own. With 0 only the phone's is used. */
    private val firstTries: Int,
    private val eventLog: EventLog,
    private val clock: TimeSource,
    /** The car's microphone works. Called on any thread, once that is certain or the try has ended. */
    private val onCarSound: () -> Unit,
    /** All tries of the car's microphone have failed. */
    private val onCarFailed: () -> Unit,
    /** Called before the first of the phone's sound, on the thread that records. */
    private val onPhoneSound: (PhoneSound) -> Unit,
) : AudioSource {
    private var mostTries = firstTries
    private var tries = 0

    /** The last recording ended because the sound from the car had begun and then broke off. */
    var carBrokeOff = false
        private set

    override suspend fun record(sink: AudioSink): RecordingResult {
        carBrokeOff = false
        while (tries < mostTries) {
            if (tries > 0) delay(PAUSES[tries - 1])
            tries++
            val attempt = CarAttempt(sink)
            val result = noted("Car microphone, try $tries of $mostTries", { if (attempt.heard) "with sound" else "without sound" }) {
                try {
                    car.record(attempt)
                } finally {
                    attempt.end()
                }
            }
            // It works after all, so it is worth all the tries.
            if (attempt.isCars) mostTries = MOST_TRIES
            when (result) {
                RecordingResult.SinkClosed, RecordingResult.PermissionMissing -> return result
                // After sound has arrived this is the user's or the car's wish, and not a refusal.
                RecordingResult.Stopped -> if (attempt.heard) return result
                RecordingResult.Unavailable -> if (attempt.heard) {
                    carBrokeOff = true
                    return result
                }
            }
        }
        if (firstTries > 0) onCarFailed()
        return recordPhone(sink)
    }

    /**
     * Passes the sound on and finds out whose it is. The car's app does not tell that it sends the phone's, which is
     * noticed only a moment later, so the car's counts as its own after [CERTAIN_BYTES] or at the end.
     */
    private inner class CarAttempt(private val sink: AudioSink) : AudioSink {
        @Volatile
        var heard = false
            private set

        /** The sound was the car's own. */
        @Volatile
        var isCars = false
            private set

        @Volatile
        private var isPhones = false
        private var bytes = 0

        override suspend fun write(buffer: ByteArray, length: Int): Boolean {
            heard = true
            bytes += length
            if (bytes >= CERTAIN_BYTES) end()
            return sink.write(buffer, length)
        }

        override fun onPhoneSound() {
            isPhones = true
            onPhoneSound(PhoneSound.SUPPLIED)
        }

        fun end() {
            if (!heard || isPhones || isCars) return
            isCars = true
            onCarSound()
        }
    }

    /**
     * Leaves out the zeros of a silenced microphone, as when OFFKA is not on the phone's screen. The user would be told
     * to speak.
     */
    private suspend fun recordPhone(sink: AudioSink): RecordingResult {
        val firstSound = FirstSound()
        val result = noted("Phone microphone", { firstSound.text }) {
            phone.record { buffer, length ->
                val wasHeard = firstSound.heard
                if (firstSound.isHeard(buffer, length)) {
                    if (!wasHeard && firstTries > 0) onPhoneSound(PhoneSound.RECORDED)
                    sink.write(buffer, length)
                } else {
                    !firstSound.givenUp
                }
            }
        }
        return if (firstSound.givenUp) RecordingResult.Unavailable else result
    }

    private suspend fun noted(
        what: String,
        sound: () -> String,
        record: suspend () -> RecordingResult,
    ): RecordingResult {
        val started = clock.markNow()
        var result: RecordingResult? = null
        try {
            return record().also { result = it }
        } finally {
            val duration = started.elapsedNow().inWholeMilliseconds
            eventLog.note("$what: ${result?.kind ?: "cancelled"}, ${sound()}, after $duration ms")
        }
    }

    internal companion object {
        const val MOST_TRIES = 3

        /** Before the second and the third try. */
        val PAUSES: List<Duration> = listOf(500.milliseconds, 1.seconds)

        /** A second. Whether the sound is the phone's is checked at its start and twice in that time. */
        private const val CERTAIN_BYTES = AudioSource.BYTES_PER_SECOND
    }
}
