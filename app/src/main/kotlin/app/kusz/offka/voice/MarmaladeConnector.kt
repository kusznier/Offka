package app.kusz.offka.voice

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import app.kusz.offka.ExternalApps
import app.kusz.offka.Log
import app.kusz.offka.core.port.AudioSource
import app.kusz.offka.core.port.RecognitionResult
import java.io.IOException
import kotlin.time.Duration
import kotlinx.coroutines.delay

/** Android's `SpeechRecognizer`, bound to Marmalade by name. No other recognizer is ever used. */
class MarmaladeConnector(private val context: Context) : RecognizerConnector {
    internal val component =
        ComponentName(ExternalApps.Marmalade.PACKAGE, ExternalApps.Marmalade.RECOGNITION_SERVICE)

    /** A disabled app or service counts as not installed. */
    override fun isInstalled(): Boolean = try {
        context.packageManager.getServiceInfo(component, PackageManager.ComponentInfoFlags.of(0))
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    override fun open(endOfSpeech: Duration): RecognizerSession? {
        val (readEnd, writeEnd) = try {
            ParcelFileDescriptor.createPipe()
        } catch (e: IOException) {
            Log.w(TAG, "Audio pipe could not be created: ${e.javaClass.simpleName}")
            return null
        }
        return try {
            // Marmalade holds its own copy of the read end, so closing ours cannot wake a blocked write.
            // Only this end is affected: Marmalade still reads normally.
            Os.fcntlInt(writeEnd.fileDescriptor, OsConstants.F_SETFL, OsConstants.O_NONBLOCK)
            MarmaladeSession(
                SpeechRecognizer.createSpeechRecognizer(context, component),
                readEnd,
                writeEnd,
                endOfSpeech,
            )
        } catch (e: ErrnoException) {
            Log.w(TAG, "Audio pipe could not be prepared: ${e.errno}")
            readEnd.closeQuietly()
            writeEnd.closeQuietly()
            null
        }
    }
}

private class MarmaladeSession(
    private val recognizer: SpeechRecognizer,
    private val readEnd: ParcelFileDescriptor,
    private val writeEnd: ParcelFileDescriptor,
    private val endOfSpeech: Duration,
) : RecognizerSession {

    override fun start(listener: RecognizerListener): Boolean = try {
        recognizer.setRecognitionListener(ListenerAdapter(listener))
        recognizer.startListening(recognitionIntent(readEnd, endOfSpeech))
        true
    } catch (e: RuntimeException) {
        Log.w(TAG, "Recognizer could not be started: ${e.javaClass.simpleName}")
        false
    }

    override suspend fun write(buffer: ByteArray, length: Int): Boolean {
        var offset = 0
        while (offset < length) {
            try {
                offset += Os.write(writeEnd.fileDescriptor, buffer, offset, length - offset)
            } catch (e: ErrnoException) {
                when (e.errno) {
                    // Full: Marmalade is still starting, or slow.
                    OsConstants.EAGAIN -> delay(FULL_PIPE_RETRY_MILLIS)
                    OsConstants.EINTR -> Unit
                    // Marmalade has closed its end.
                    else -> return false
                }
            } catch (_: IOException) {
                return false
            }
        }
        return true
    }

    override fun finishAudio() = writeEnd.closeQuietly()

    override fun close() {
        try {
            recognizer.cancel()
            recognizer.destroy()
        } catch (e: RuntimeException) {
            Log.w(TAG, "Recognizer could not be released: ${e.javaClass.simpleName}")
        }
        writeEnd.closeQuietly()
        readEnd.closeQuietly()
    }

    private inner class ListenerAdapter(private val listener: RecognizerListener) : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            // Marmalade has its own copy by now. Without ours, writing fails as soon as it closes that copy.
            readEnd.closeQuietly()
            listener.onReady()
        }

        override fun onEndOfSpeech() = listener.onEndOfSpeech()

        override fun onError(error: Int) {
            Log.i(TAG, "Recognizer error $error")
            listener.onResult(resultForError(error))
        }

        override fun onResults(results: Bundle?) =
            listener.onResult(resultForTexts(results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)))

        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onPartialResults(partialResults: Bundle?) {
            partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()?.takeIf { it.isNotBlank() }?.let(listener::onPartial)
        }
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }
}

/** What an answer means. Marmalade puts its one hypothesis first. */
internal fun resultForTexts(texts: List<String>?): RecognitionResult {
    val text = texts?.firstOrNull()?.trim()
    return if (text.isNullOrEmpty()) RecognitionResult.NothingHeard else RecognitionResult.Recognized(text)
}

/** What a `SpeechRecognizer.ERROR_*` code from Marmalade means. */
internal fun resultForError(error: Int): RecognitionResult = when (error) {
    SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE,
    SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
    -> RecognitionResult.PolishMissing

    SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
    SpeechRecognizer.ERROR_NO_MATCH,
    -> RecognitionResult.NothingHeard

    // ERROR_AUDIO too: it is about the stream given to Marmalade, not about the microphone.
    else -> RecognitionResult.Failed
}

private fun recognitionIntent(audio: ParcelFileDescriptor, endOfSpeech: Duration) =
    Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pl-PL")
        .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        .putExtra(
            RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS,
            endOfSpeech.inWholeMilliseconds.toInt(),
        )
        .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, audio)
        .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, AudioSource.SAMPLE_RATE_HZ)
        .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, AudioSource.CHANNEL_COUNT)
        .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)

private fun ParcelFileDescriptor.closeQuietly() {
    try {
        close()
    } catch (_: IOException) {
        // Nothing more can be done.
    }
}

private const val TAG = "MarmaladeConnector"
private const val FULL_PIPE_RETRY_MILLIS = 10L
