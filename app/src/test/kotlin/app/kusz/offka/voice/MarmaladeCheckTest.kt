package app.kusz.offka.voice

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ServiceInfo
import android.speech.RecognitionSupport
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import app.kusz.offka.core.port.CheckResult
import java.util.concurrent.Executor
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
import org.robolectric.annotation.ClassName
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowSpeechRecognizer
import org.robolectric.shadows.ShadowSpeechRecognizerImpl

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(shadows = [MarmaladeCheckTest.ScriptedRecognizer::class])
class MarmaladeCheckTest {
    private val application: Application = RuntimeEnvironment.getApplication()

    @AfterTest
    fun tearDown() {
        ScriptedRecognizer.asked = null
        ScriptedRecognizer.failure = null
    }

    private fun install() {
        shadowOf(application.packageManager).addOrUpdateService(
            ServiceInfo().apply {
                packageName = "app.marmalade.stt"
                name = "app.marmalade.stt.recognizer.MarmaladeRecognitionService"
            },
        )
    }

    /** Whatever the result, nothing is listened to and the recognizer is released. */
    private fun assertResult(expected: CheckResult, after: Long = 0, answer: ShadowSpeechRecognizer.() -> Unit) =
        runTest {
            install()
            val check = MarmaladeCheck(application, StandardTestDispatcher(testScheduler))
            val result = async { check.check() }
            runCurrent()
            val recognizer = shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer())
            recognizer.answer()
            assertEquals(expected, result.await())
            assertEquals(after, currentTime)
            assertTrue(recognizer.isDestroyed)
            assertNull(recognizer.lastRecognizerIntent)
        }

    private fun languages(vararg installed: String) =
        RecognitionSupport.Builder().setInstalledOnDeviceLanguages(installed.toList()).build()

    @Test
    fun `a missing Marmalade is not asked`() = runTest {
        val check = MarmaladeCheck(application, StandardTestDispatcher(testScheduler))
        assertEquals(CheckResult.APP_MISSING, check.check())
        assertNull(ShadowSpeechRecognizer.getLatestSpeechRecognizer())
    }

    @Test
    fun `Polish with or without its country is ready`() {
        listOf("pl", "pl-PL").forEach { polish ->
            assertResult(CheckResult.READY) { triggerSupportResult(languages("en-US", polish)) }
        }
    }

    @Test
    fun `no engine, or none for Polish, is not set up`() {
        assertResult(CheckResult.NOT_SET_UP) { triggerSupportResult(languages()) }
        assertResult(CheckResult.NOT_SET_UP) { triggerSupportResult(languages("en-US")) }
        // Offered, but not downloaded.
        val offered = RecognitionSupport.Builder().addSupportedOnDeviceLanguage("pl-PL").build()
        assertResult(CheckResult.NOT_SET_UP) { triggerSupportResult(offered) }
    }

    @Test
    fun `Marmalade is asked by name, and for Polish`() {
        assertResult(CheckResult.READY) { triggerSupportResult(languages("pl")) }
        assertEquals(
            ComponentName("app.marmalade.stt", "app.marmalade.stt.recognizer.MarmaladeRecognitionService"),
            boundComponent(ShadowSpeechRecognizer.getLatestSpeechRecognizer()),
        )
        assertEquals("pl-PL", ScriptedRecognizer.asked?.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE))
    }

    @Test
    fun `a call that fails is not checked`() {
        ScriptedRecognizer.failure = IllegalStateException()
        assertResult(CheckResult.NOT_CHECKED) {}
    }

    @Test
    fun `an error is not checked`() = assertResult(CheckResult.NOT_CHECKED) {
        triggerSupportError(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)
    }

    @Test
    fun `a silent Marmalade is given up on after 5 seconds`() =
        assertResult(CheckResult.NOT_CHECKED, after = 5_000) {}

    /** Keeps the question, or fails it if a test says so. */
    @Implements(className = "android.speech.SpeechRecognizerImpl", isInAndroidSdk = false)
    class ScriptedRecognizer : ShadowSpeechRecognizerImpl() {
        @Implementation
        public override fun checkRecognitionSupport(
            intent: Intent,
            executor: Executor,
            @ClassName("android.speech.RecognitionSupportCallback") callback: Any,
        ) {
            asked = intent
            failure?.let { throw it }
            super.checkRecognitionSupport(intent, executor, callback)
        }

        companion object {
            var asked: Intent? = null
            var failure: RuntimeException? = null
        }
    }
}
