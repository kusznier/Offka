package app.kusz.offka.voice

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.speech.tts.TextToSpeech
import app.kusz.offka.core.port.CheckResult
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowTextToSpeech

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [SystemSpeechTest.ScriptedTextToSpeech::class])
class PolishVoiceCheckTest {
    private val application: Application = RuntimeEnvironment.getApplication()

    @AfterTest
    fun tearDown() {
        SystemSpeechTest.ScriptedTextToSpeech.setLanguage = null
    }

    /** A null [status] is an engine that never answers. Whatever the result, nothing is said or left connected. */
    private fun assertResult(expected: CheckResult, status: Int?, after: Long = 0) = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val result = async { PolishVoiceCheck(application, dispatcher, dispatcher).check() }
        runCurrent()
        val engine = shadowOf(ShadowTextToSpeech.getLastTextToSpeechInstance())
        status?.let(engine.onInitListener::onInit)
        assertEquals(expected, result.await())
        assertEquals(after, currentTime)
        runCurrent()
        assertTrue(engine.isShutdown)
        assertNull(engine.lastSpokenText)
    }

    private fun install(language: String) =
        ShadowTextToSpeech.addLanguageAvailability(Locale.forLanguageTag(language))

    private fun installEngine() {
        val component = ComponentName("engine", "engine.Service")
        val packages = shadowOf(application.packageManager)
        packages.addServiceIfNotPresent(component)
        val filter = IntentFilter(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE)
        filter.addCategory(Intent.CATEGORY_DEFAULT)
        packages.addIntentFilterForService(component, filter)
    }

    @Test
    fun `an engine with a Polish voice is ready`() {
        install("pl-PL")
        assertResult(CheckResult.READY, TextToSpeech.SUCCESS)
    }

    @Test
    fun `an engine without a Polish voice is not set up`() {
        install("en-US")
        assertResult(CheckResult.NOT_SET_UP, TextToSpeech.SUCCESS)
    }

    @Test
    fun `no engine is not set up`() = assertResult(CheckResult.NOT_SET_UP, TextToSpeech.ERROR)

    @Test
    fun `an engine that cannot start or fails is not checked`() {
        installEngine()
        assertResult(CheckResult.NOT_CHECKED, TextToSpeech.ERROR)
        SystemSpeechTest.ScriptedTextToSpeech.setLanguage = { throw IllegalStateException() }
        assertResult(CheckResult.NOT_CHECKED, TextToSpeech.SUCCESS)
    }

    @Test
    fun `an engine that never answers is given up on after 10 seconds`() =
        assertResult(CheckResult.NOT_CHECKED, status = null, after = 10_000)
}
