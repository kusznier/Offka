package app.kusz.offka.voice

import app.kusz.offka.core.port.AudioSink
import app.kusz.offka.core.port.RecognitionResult
import kotlin.time.Duration

/** Opens requests to the recognizer app. Called on the main thread. */
interface RecognizerConnector {
    fun isInstalled(): Boolean

    /** Null when the request cannot be prepared. A pause of [endOfSpeech] ends what is said. */
    fun open(endOfSpeech: Duration): RecognizerSession?
}

/** One request to the recognizer app. Audio may be written before [start]. */
interface RecognizerSession : AudioSink {
    /** Called on the main thread. False when the request cannot be made. */
    fun start(listener: RecognizerListener): Boolean

    /** Ends the audio, so that the recognizer answers with what it has heard. Not concurrent with [write]. */
    fun finishAudio()

    /** Cancels the request if it is still running and releases everything. Main thread, not concurrent with [write]. */
    fun close()
}

/** Called on the main thread. */
interface RecognizerListener {
    fun onPartial(text: String) = Unit
    fun onReady()
    fun onEndOfSpeech()
    fun onResult(result: RecognitionResult)
}
