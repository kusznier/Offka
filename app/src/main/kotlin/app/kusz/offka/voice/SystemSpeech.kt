package app.kusz.offka.voice

import android.content.Context
import app.kusz.offka.Log
import app.kusz.offka.core.answer.readAloud
import app.kusz.offka.core.port.Speech
import app.kusz.offka.core.port.SpeechResult
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Speech by the user's default engine, always with a Polish voice. The engine stays connected between answers,
 * because starting one can take seconds.
 */
class SystemSpeech(
    private val context: Context,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
    private val engineDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : Speech {
    /** Main thread only. */
    private var connected: SpeechEngine? = null

    override suspend fun speak(text: String): SpeechResult = withContext(mainDispatcher) {
        val started = TimeSource.Monotonic.markNow()
        val result = prepareAndSpeak(text)
        Log.i(TAG, "Speech ended: $result after ${started.elapsedNow().inWholeMilliseconds} ms")
        result
    }

    private suspend fun prepareAndSpeak(text: String): SpeechResult {
        var ready = false
        try {
            // Null once an engine is ready.
            val problem = withTimeoutOrNull(PREPARE_TIMEOUT) { Prepared(prepare()) }
                ?: return SpeechResult.Failed.also { Log.w(TAG, "Speech engine did not get ready in time") }
            problem.failure?.let { return it }
            ready = true
        } finally {
            if (!ready) disconnect()
        }

        val engine = connected ?: return SpeechResult.Failed
        try {
            return withTimeoutOrNull(SPEECH_TIMEOUT) { engine.speak(readAloud(text)) }
                ?: SpeechResult.Failed.also { Log.w(TAG, "Speech did not end in time") }
        } finally {
            if (engine.isBroken) disconnect()
        }
    }

    private class Prepared(val failure: SpeechResult?)

    /** Leaves an engine with a Polish voice in [connected], or returns why there is none. */
    private suspend fun prepare(): SpeechResult? {
        connected?.let { kept ->
            // The engine may have been replaced, updated or stopped since the last answer.
            if (kept.isStillDefault() && kept.selectPolish() == null) return null
            disconnect()
        }
        val engine = SpeechEngine(context, engineDispatcher).also { connected = it }
        return engine.awaitReady() ?: engine.selectPolish()
    }

    private fun disconnect() {
        connected?.shutdown()
        connected = null
    }

    internal companion object {
        private const val TAG = "SystemSpeech"

        /** Starting the engine's process and loading its voice. */
        val PREPARE_TIMEOUT = 10.seconds

        /** Enough for the longest answer. */
        val SPEECH_TIMEOUT = 20.seconds
    }
}
