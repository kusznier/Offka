package app.kusz.offka.voice

import android.speech.SpeechRecognizer
import app.kusz.offka.core.port.RecognitionResult
import kotlin.test.Test
import kotlin.test.assertEquals

class RecognizerAnswersTest {
    @Test
    fun `language errors mean that Polish is missing`() {
        assertEquals(RecognitionResult.PolishMissing, resultForError(SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE))
        assertEquals(RecognitionResult.PolishMissing, resultForError(SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED))
    }

    @Test
    fun `silence and unintelligible sound mean that nothing was heard`() {
        assertEquals(RecognitionResult.NothingHeard, resultForError(SpeechRecognizer.ERROR_SPEECH_TIMEOUT))
        assertEquals(RecognitionResult.NothingHeard, resultForError(SpeechRecognizer.ERROR_NO_MATCH))
    }

    @Test
    fun `every other error is a failed recognition`() {
        listOf(
            SpeechRecognizer.ERROR_AUDIO,
            SpeechRecognizer.ERROR_CLIENT,
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS,
            SpeechRecognizer.ERROR_NETWORK,
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
            SpeechRecognizer.ERROR_SERVER,
            SpeechRecognizer.ERROR_SERVER_DISCONNECTED,
            SpeechRecognizer.ERROR_TOO_MANY_REQUESTS,
            -1,
        ).forEach { assertEquals(RecognitionResult.Failed, resultForError(it), "error $it") }
    }

    @Test
    fun `the first hypothesis is the text`() {
        assertEquals(RecognitionResult.Recognized("Prowadź do domu"), resultForTexts(listOf(" Prowadź do domu ", "x")))
    }

    @Test
    fun `an answer without words means that nothing was heard`() {
        listOf(null, emptyList(), listOf(" ")).forEach {
            assertEquals(RecognitionResult.NothingHeard, resultForTexts(it))
        }
    }
}
