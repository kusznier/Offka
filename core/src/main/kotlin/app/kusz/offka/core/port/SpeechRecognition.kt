package app.kusz.offka.core.port

import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/** Turns one spoken Polish phrase into text. */
interface SpeechRecognition {
    /**
     * Listens to [audio] for one phrase. Always answers in bounded time and never throws a failure.
     * Cancelling releases the microphone and the recognizer.
     *
     * [startSignal] is given once there is sound and the recognizer is ready. What arrives before it has ended is
     * left out. It is not given if listening turns out to be impossible, and is cancelled if that happens meanwhile.
     * With it the recognizer is asked at the same time as the microphone, and not only once there is sound. If the
     * sound breaks off after having lasted long enough for a phrase, what was heard until then is recognized.
     *
     * Listening ends after [limit] at the latest, and what was heard until then is recognized. It counts from the end
     * of the signal, or without one from when the recognizer was ready. Null stands for the longest listening the
     * adapter allows, which dictated texts need.
     *
     * [endOfSpeech] is how long a pause ends the phrase.
     */
    suspend fun recognize(
        audio: AudioSource,
        startSignal: StartSignal? = null,
        limit: Duration? = null,
        endOfSpeech: EndOfSpeech = EndOfSpeech.USUAL,
        onPartial: (String) -> Unit = {},
        onProgress: (RecognitionProgress) -> Unit,
    ): RecognitionResult
}

/** How long a pause ends a phrase. */
enum class EndOfSpeech(val pause: Duration) {
    /** For commands and answers. */
    USUAL(500.milliseconds),

    /** For a dictated text, in which the user stops to think. */
    DICTATION(1200.milliseconds),
}

/**
 * Tells the user to speak. Neither function throws a failure. One that takes too long is cancelled, and listening goes
 * on.
 */
interface StartSignal {
    /** Waits until the signal can be heard. */
    suspend fun awaitReady()

    /** Returns once the signal has ended, whether or not it could be heard. */
    suspend fun give()
}

enum class RecognitionProgress {
    /** Recording, and the recognizer is ready. Reported just before the [StartSignal], if there is one. */
    LISTENING,

    /** Recording has ended and the text is awaited. */
    PROCESSING,
}

sealed interface RecognitionResult {
    data class Recognized(
        val text: String,
        /**
         * The recording ended before the recognizer had found the end of speech, because the sound broke off or the
         * limit was reached. The end of the phrase may be missing. Only told if there was a [StartSignal].
         */
        val cutOff: Boolean = false,
    ) : RecognitionResult {
        /** Leaves the text out, so that logging a result can never reveal what was said. */
        override fun toString() = "Recognized"
    }

    data object NothingHeard : RecognitionResult

    data object PermissionMissing : RecognitionResult

    data object MicrophoneUnavailable : RecognitionResult

    /** The microphone was closed from outside before the phrase ended, as when the user stops it in the car. */
    data object Stopped : RecognitionResult

    /** The recognizer app is not installed or is disabled. */
    data object RecognizerMissing : RecognitionResult

    /** The recognizer has no engine for Polish. */
    data object PolishMissing : RecognitionResult

    /** The recognizer failed, was busy, disconnected or did not answer in time. */
    data object Failed : RecognitionResult
}
