package app.kusz.offka.voice

import android.content.Context
import android.content.Intent
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import app.kusz.offka.Log
import app.kusz.offka.core.port.CheckResult
import app.kusz.offka.core.port.ReadinessCheck
import java.util.Locale
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Whether Marmalade is there and has an engine for Polish. Opens no microphone and recognizes nothing. */
class MarmaladeCheck(
    private val context: Context,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
) : ReadinessCheck {
    private val connector = MarmaladeConnector(context)

    override suspend fun check(): CheckResult = withContext(mainDispatcher) {
        if (connector.isInstalled()) askForLanguages() else CheckResult.APP_MISSING
    }

    private suspend fun askForLanguages(): CheckResult {
        val recognizer = SpeechRecognizer.createSpeechRecognizer(context, connector.component)
        try {
            val answer = Answer()
            recognizer.checkRecognitionSupport(
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pl-PL"),
                Runnable::run,
                answer,
            )
            return withTimeoutOrNull(TIMEOUT) { answer.result.await() } ?: CheckResult.NOT_CHECKED
        } catch (e: CancellationException) {
            throw e
        } catch (e: RuntimeException) {
            Log.w(TAG, "Marmalade could not be asked: ${e.javaClass.simpleName}")
            return CheckResult.NOT_CHECKED
        } finally {
            release(recognizer)
        }
    }

    private fun release(recognizer: SpeechRecognizer) {
        try {
            recognizer.destroy()
        } catch (e: RuntimeException) {
            Log.w(TAG, "Recognizer could not be released: ${e.javaClass.simpleName}")
        }
    }

    /** Called on any thread. */
    private class Answer : RecognitionSupportCallback {
        val result = CompletableDeferred<CheckResult>()

        override fun onSupportResult(support: RecognitionSupport) {
            val polish = support.installedOnDeviceLanguages.any { Locale.forLanguageTag(it).language == "pl" }
            result.complete(if (polish) CheckResult.READY else CheckResult.NOT_SET_UP)
        }

        override fun onError(error: Int) {
            Log.w(TAG, "Marmalade answered with error $error")
            result.complete(CheckResult.NOT_CHECKED)
        }
    }

    internal companion object {
        private const val TAG = "MarmaladeCheck"

        /** Starting Marmalade's process. */
        val TIMEOUT = 5.seconds
    }
}
