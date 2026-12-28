package app.kusz.offka.voice

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.provider.Settings
import android.speech.tts.TextToSpeech
import app.kusz.offka.core.port.SpeechResult
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowTextToSpeech

/** The looper stays paused, so the shadow engine does not report the end of speech unless a test does. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [SystemSpeechTest.ScriptedTextToSpeech::class])
class SystemSpeechTest {
    private val application: Application = RuntimeEnvironment.getApplication()
    private val engine get() = ShadowTextToSpeech.getLastTextToSpeechInstance()
    private val shadow get() = shadowOf(engine)

    private fun test(body: suspend TestScope.(SystemSpeech) -> Unit) = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        body(SystemSpeech(application, dispatcher, dispatcher))
    }

    private fun TestScope.speak(speech: SystemSpeech): Deferred<SpeechResult> =
        async { speech.speak("Nie rozumiem.") }.also { runCurrent() }

    private fun TestScope.connect(status: Int = TextToSpeech.SUCCESS) {
        shadow.onInitListener.onInit(status)
        runCurrent()
    }

    private fun installPolishVoice(locale: String = "pl-PL") =
        ShadowTextToSpeech.addLanguageAvailability(Locale.forLanguageTag(locale))

    private fun installEngine() {
        val component = ComponentName("engine", "engine.Service")
        val packages = shadowOf(application.packageManager)
        packages.addServiceIfNotPresent(component)
        val filter = IntentFilter(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE)
        filter.addCategory(Intent.CATEGORY_DEFAULT)
        packages.addIntentFilterForService(component, filter)
    }

    @Test
    fun `the voice gets times and dates in words`() = test { speech ->
        installPolishVoice()
        val result = async { speech.speak("Jest 19:13.") }.also { runCurrent() }
        connect()
        assertEquals("Jest dziewiętnasta trzynaście.", shadow.lastSpokenText)
        shadow.utteranceProgressListener.onDone("answer-1")
        assertEquals(SpeechResult.Spoken, result.await())
    }

    /** Speaks one answer over a new connection, which is then kept. */
    private suspend fun TestScope.speakOnce(speech: SystemSpeech) {
        installPolishVoice()
        val result = speak(speech)
        connect()
        shadow.utteranceProgressListener.onDone("answer-1")
        assertEquals(SpeechResult.Spoken, result.await())
    }

    @AfterTest
    fun tearDown() {
        ScriptedTextToSpeech.setLanguage = null
    }

    @Test
    fun `answers only once the text has been said, and keeps the engine`() = test { speech ->
        installPolishVoice()
        val first = speak(speech)
        connect()
        assertEquals("Nie rozumiem.", shadow.lastSpokenText)
        assertEquals("pl-PL", shadow.currentLanguage.toLanguageTag())
        assertFalse(first.isCompleted)
        shadow.utteranceProgressListener.onDone("answer-1")
        assertEquals(SpeechResult.Spoken, first.await())

        val used = engine
        val second = speak(speech)
        assertSame(used, engine)
        // A late event of the previous answer.
        shadow.utteranceProgressListener.onDone("answer-1")
        runCurrent()
        assertFalse(second.isCompleted)
        shadow.utteranceProgressListener.onDone("answer-2")
        assertEquals(SpeechResult.Spoken, second.await())
    }

    @Test
    fun `an engine without Polish says nothing in another language`() = test { speech ->
        installPolishVoice("en-US")
        val result = speak(speech)
        connect()
        assertEquals(SpeechResult.VoiceMissing, result.await())
        assertEquals(null, shadow.lastSpokenText)
        runCurrent()
        assertTrue(shadow.isShutdown)
    }

    @Test
    fun `no engine at all counts as a missing voice, a failing one does not`() = test { speech ->
        val missing = speak(speech)
        connect(TextToSpeech.ERROR)
        assertEquals(SpeechResult.VoiceMissing, missing.await())

        installEngine()
        val failing = speak(speech)
        connect(TextToSpeech.ERROR)
        assertEquals(SpeechResult.Failed, failing.await())
    }

    @Test
    fun `an engine error is reported and the next answer uses a new connection`() = test { speech ->
        installPolishVoice()
        val result = speak(speech)
        connect()
        val used = engine
        shadow.utteranceProgressListener.onError("answer-1", TextToSpeech.ERROR_SYNTHESIS)
        assertEquals(SpeechResult.Failed, result.await())
        speak(speech).cancel()
        assertNotSame(used, engine)
    }

    @Test
    fun `an engine that never gets ready is given up`() = test { speech ->
        assertEquals(SpeechResult.Failed, speak(speech).await())
        assertEquals(SystemSpeech.PREPARE_TIMEOUT.inWholeMilliseconds, currentTime)
        runCurrent()
        assertTrue(shadow.isShutdown)
    }

    @Test
    fun `speech that never ends is stopped and given up`() = test { speech ->
        installPolishVoice()
        val result = speak(speech)
        connect()
        assertEquals(SpeechResult.Failed, result.await())
        assertEquals((SystemSpeech.SPEECH_TIMEOUT + SpeechEngine.STOP_TIMEOUT).inWholeMilliseconds, currentTime)
        runCurrent()
        assertTrue(shadow.isStopped)
        assertTrue(shadow.isShutdown)
    }

    @Test
    fun `cancelling stops at once and waits for the engine to be silent`() = test { speech ->
        installPolishVoice()
        val result = speak(speech)
        connect()
        assertFalse(shadow.isStopped)
        result.cancel()
        runCurrent()
        assertTrue(shadow.isStopped)
        assertFalse(result.isCompleted)
        shadow.utteranceProgressListener.onStop("answer-1", true)
        runCurrent()
        assertTrue(result.isCompleted)

        val used = engine
        speak(speech).cancel()
        assertSame(used, engine)
    }

    @Test
    fun `a failed call is not taken for a missing voice`() = test { speech ->
        installPolishVoice()
        ScriptedTextToSpeech.setLanguage = { throw IllegalStateException() }
        val result = speak(speech)
        connect()
        assertEquals(SpeechResult.Failed, result.await())
        assertEquals(null, shadow.lastSpokenText)
    }

    @Test
    fun `a kept engine whose call fails is connected anew`() = test { speech ->
        speakOnce(speech)
        val used = engine
        ScriptedTextToSpeech.setLanguage = { throw IllegalStateException() }
        val result = speak(speech)
        assertNotSame(used, engine)
        ScriptedTextToSpeech.setLanguage = null
        connect()
        shadow.utteranceProgressListener.onDone("answer-1")
        assertEquals(SpeechResult.Spoken, result.await())
    }

    @Test
    fun `a kept engine is dropped when the user chooses another`() = test { speech ->
        speakOnce(speech)
        val used = engine
        installEngine()
        Settings.Secure.putString(application.contentResolver, Settings.Secure.TTS_DEFAULT_SYNTH, "engine")
        val result = speak(speech)
        assertNotSame(used, engine)
        assertTrue(shadowOf(used).isShutdown)
        connect()
        shadow.utteranceProgressListener.onDone("answer-1")
        assertEquals(SpeechResult.Spoken, result.await())
    }

    @Test
    fun `a kept engine that has lost its Polish voice does not speak`() = test { speech ->
        speakOnce(speech)
        val used = engine
        ScriptedTextToSpeech.setLanguage = { TextToSpeech.LANG_MISSING_DATA }
        val result = speak(speech)
        assertNotSame(used, engine)
        connect()
        assertEquals(SpeechResult.VoiceMissing, result.await())
        assertEquals(1, shadowOf(used).spokenTextList.size)
        assertEquals(null, shadow.lastSpokenText)
    }

    @Test
    fun `a Polish voice that states no country is used`() = test { speech ->
        installPolishVoice("pl")
        val result = speak(speech)
        connect()
        shadow.utteranceProgressListener.onDone("answer-1")
        assertEquals(SpeechResult.Spoken, result.await())
    }

    @Test
    fun `a voice that is not installed yet counts as missing`() = test { speech ->
        installPolishVoice()
        val result = speak(speech)
        connect()
        shadow.utteranceProgressListener.onError("answer-1", TextToSpeech.ERROR_NOT_INSTALLED_YET)
        assertEquals(SpeechResult.VoiceMissing, result.await())
    }

    /** Lets a test decide how the engine answers when asked for Polish. */
    @Implements(TextToSpeech::class)
    class ScriptedTextToSpeech : ShadowTextToSpeech() {
        @Implementation
        public override fun setLanguage(loc: Locale): Int = setLanguage?.invoke() ?: super.setLanguage(loc)

        companion object {
            var setLanguage: (() -> Int)? = null
        }
    }
}
