package app.kusz.offka.voice

import android.app.Application
import android.content.ComponentName
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.os.ParcelFileDescriptor
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import app.kusz.offka.core.port.RecognitionResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowSpeechRecognizer
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
class MarmaladeConnectorTest {
    private val context: Application = RuntimeEnvironment.getApplication()
    private val connector = MarmaladeConnector(context)

    // Spelled out rather than taken from ExternalApps: these must match Marmalade.
    private val marmalade =
        ComponentName("app.marmalade.stt", "app.marmalade.stt.recognizer.MarmaladeRecognitionService")

    @Test
    fun `Marmalade is asked by name and always given the audio`() {
        val session = assertNotNull(connector.open(500.milliseconds))
        assertTrue(session.start(NoListener))
        ShadowLooper.idleMainLooper()

        val recognizer = ShadowSpeechRecognizer.getLatestSpeechRecognizer()
        assertEquals(marmalade, boundComponent(recognizer))

        val intent = shadowOf(recognizer).lastRecognizerIntent
        assertNotNull(
            intent.getParcelableExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, ParcelFileDescriptor::class.java),
            "without the stream Marmalade would open the microphone itself",
        )
        assertEquals(16_000, intent.getIntExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, 0))
        assertEquals(1, intent.getIntExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 0))
        assertEquals(
            AudioFormat.ENCODING_PCM_16BIT,
            intent.getIntExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, 0),
        )
        assertTrue(intent.getBooleanExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false))
        assertEquals("pl-PL", intent.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE))
        assertEquals(
            500,
            intent.getIntExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 0),
        )
        session.close()
    }

    @Test
    fun `Marmalade waits for the pause it is given`() {
        val session = assertNotNull(connector.open(1200.milliseconds))
        assertTrue(session.start(NoListener))
        ShadowLooper.idleMainLooper()

        val intent = shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer()).lastRecognizerIntent
        assertEquals(
            1200,
            intent.getIntExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 0),
        )
        session.close()
    }

    @Test
    fun `Marmalade is installed only when its service is present`() {
        assertFalse(connector.isInstalled())
        shadowOf(context.packageManager).addOrUpdateService(
            ServiceInfo().apply {
                packageName = marmalade.packageName
                name = marmalade.className
            },
        )
        assertTrue(connector.isInstalled())
    }

    private object NoListener : RecognizerListener {
        override fun onReady() = Unit
        override fun onEndOfSpeech() = Unit
        override fun onResult(result: RecognitionResult) = Unit
    }
}

/** Android offers no way to read it: the recognizer may be a proxy around the one that holds the name. */
internal fun boundComponent(recognizer: SpeechRecognizer): ComponentName? {
    val holder = if (recognizer.javaClass.simpleName == "SpeechRecognizerProxy") {
        ReflectionHelpers.getField<SpeechRecognizer>(recognizer, "mDelegate")
    } else {
        recognizer
    }
    return ReflectionHelpers.getField(holder, "mServiceComponent")
}
