package app.kusz.offka.voice

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import app.kusz.offka.Log
import app.kusz.offka.core.port.SpeechResult
import java.util.Locale
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** One connection to the default `TextToSpeech` engine. Created and used on the main thread. */
internal class SpeechEngine(context: Context, dispatcher: CoroutineDispatcher) {
    private val initialized = CompletableDeferred<Int>()

    // Without any engine it answers before the constructor returns.
    private val tts = TextToSpeech(context) { status -> initialized.complete(status) }
    private val name: String? = tts.defaultEngine

    /**
     * Calls into the engine's process can hang, so they never run on the main thread and the callers can stop
     * waiting for them. One at a time, so that a stop cannot overtake the speech it is meant to stop.
     */
    private val calls = CoroutineScope(SupervisorJob() + dispatcher.limitedParallelism(1))

    private var utteranceCount = 0

    /** It failed, or may still be speaking. Not to be used again. */
    var isBroken = false
        private set

    /** Null when the engine is ready. */
    suspend fun awaitReady(): SpeechResult? {
        if (initialized.await() == TextToSpeech.SUCCESS) return null
        Log.w(TAG, "Speech engine could not be started")
        return if (tts.engines.isEmpty()) SpeechResult.VoiceMissing else SpeechResult.Failed
    }

    fun isStillDefault() = tts.defaultEngine == name

    /** Null once a Polish voice is selected. Never settles for another language. */
    suspend fun selectPolish(): SpeechResult? {
        val support = call { tts.setLanguage(POLISH) } ?: return SpeechResult.Failed
        Log.i(TAG, "Polish voice: $support")
        // LANG_AVAILABLE is a Polish voice that does not state its country.
        return if (support >= TextToSpeech.LANG_AVAILABLE) null else SpeechResult.VoiceMissing
    }

    suspend fun speak(text: String): SpeechResult {
        val id = "answer-${++utteranceCount}"
        val ended = CompletableDeferred<SpeechResult>()
        tts.setOnUtteranceProgressListener(EndListener(id, ended))
        try {
            val accepted = call {
                tts.setAudioAttributes(ASSISTANT_AUDIO)
                tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)
            }
            if (accepted != TextToSpeech.SUCCESS) ended.complete(SpeechResult.Failed)
            return ended.await().also { if (it != SpeechResult.Spoken) isBroken = true }
        } finally {
            if (!ended.isCompleted) withContext(NonCancellable) { silence(ended) }
        }
    }

    /** Returns once the engine confirms that it is silent, or does not within [STOP_TIMEOUT]. */
    private suspend fun silence(ended: CompletableDeferred<SpeechResult>) {
        val confirmed = withTimeoutOrNull(STOP_TIMEOUT) {
            call { tts.stop() }
            ended.await()
        }
        if (confirmed == null) {
            Log.w(TAG, "Speech engine did not confirm the stop")
            isBroken = true
        }
    }

    fun shutdown() {
        calls.launch { guarded { tts.shutdown() } }
    }

    private suspend fun <T : Any> call(block: () -> T): T? = calls.async { guarded(block) }.await()

    private fun <T : Any> guarded(block: () -> T): T? = try {
        block()
    } catch (e: RuntimeException) {
        Log.w(TAG, "Speech engine call failed: ${e.javaClass.simpleName}")
        null
    }

    /** Called on other threads. */
    private class EndListener(
        private val id: String,
        private val ended: CompletableDeferred<SpeechResult>,
    ) : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) = Unit

        override fun onDone(utteranceId: String?) = end(utteranceId, SpeechResult.Spoken)

        override fun onStop(utteranceId: String?, interrupted: Boolean) = end(utteranceId, SpeechResult.Failed)

        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) = end(utteranceId, SpeechResult.Failed)

        override fun onError(utteranceId: String?, errorCode: Int) {
            Log.w(TAG, "Speech engine error $errorCode")
            val voiceMissing = errorCode == TextToSpeech.ERROR_NOT_INSTALLED_YET
            end(utteranceId, if (voiceMissing) SpeechResult.VoiceMissing else SpeechResult.Failed)
        }

        private fun end(utteranceId: String?, result: SpeechResult) {
            if (utteranceId == id) ended.complete(result)
        }
    }

    internal companion object {
        private const val TAG = "SpeechEngine"
        private val POLISH: Locale = Locale.forLanguageTag("pl-PL")
        val STOP_TIMEOUT = 1.seconds
    }
}
