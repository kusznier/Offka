package app.kusz.offka.surface

import android.Manifest
import android.app.Activity
import android.app.KeyguardManager
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.provider.Settings
import android.speech.RecognitionService
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import app.kusz.offka.core.home.HomeText
import app.kusz.offka.core.options.LockBehavior
import app.kusz.offka.core.options.Options
import app.kusz.offka.core.port.FocusResult
import app.kusz.offka.core.port.FocusUse
import app.kusz.offka.core.port.RecognitionResult
import app.kusz.offka.core.port.SpeechResult
import app.kusz.offka.core.turn.Answer
import app.kusz.offka.core.turn.STARTING_TEXT
import app.kusz.offka.core.turn.Screen
import app.kusz.offka.core.turn.TurnAction
import app.kusz.offka.core.turn.TurnEvent
import app.kusz.offka.core.turn.TurnState
import app.kusz.offka.core.turn.displayText
import app.kusz.offka.core.turn.keepsPanel
import app.kusz.offka.core.turn.label
import app.kusz.offka.core.turn.needsOnlyGlance
import app.kusz.offka.core.turn.text
import app.kusz.offka.voice.ASSISTANT_VOLUME
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotSame
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowActivity
import org.robolectric.shadows.ShadowLooper
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@Config(application = MainActivityTest.SilentApplication::class)
class AssistActivityTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val application = RuntimeEnvironment.getApplication() as MainActivityTest.SilentApplication
    private val machine get() = application.turnMachine
    private val controller = Robolectric.buildActivity(AssistActivity::class.java)
    private val panel get() = controller.get()

    private val state: TurnState
        get() {
            ShadowLooper.idleMainLooper()
            return machine.state.value
        }

    private val closed: Boolean
        get() {
            ShadowLooper.idleMainLooper()
            return panel.isFinishing
        }

    @AfterTest
    fun tearDown() {
        controller.close()
    }

    private fun allowMicrophone() = shadowOf(application).grantPermissions(Manifest.permission.RECORD_AUDIO)

    private fun lock() =
        shadowOf(application.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(true)

    private fun answerPermission(
        result: Int,
        panel: AssistActivity = this.panel,
        asked: ShadowActivity.PermissionsRequest = shadowOf(panel).lastRequestedPermission,
    ) {
        // Cleared by Android before it calls the method below. Otherwise the next request is refused as overlapping.
        ReflectionHelpers.setField(Activity::class.java, panel, "mHasCurrentPermissionsRequest", false)
        @Suppress("DEPRECATION")
        panel.onRequestPermissionsResult(asked.requestCode, asked.requestedPermissions, intArrayOf(result))
    }

    @Test
    fun `the volume buttons are directed to the Assistant's volume, also over the lock`() {
        lock()
        controller.setup()
        assertEquals(ASSISTANT_VOLUME, panel.volumeControlStream)
    }

    @Test
    fun `the gesture opens the panel and listens, without a way to the home screen`() {
        allowMicrophone()
        controller.setup()
        assertEquals(Screen.PANEL, assertIs<TurnState.InSession>(state).screen)
        assertFalse(closed)
        compose.onNodeWithText(state.displayText).assertIsDisplayed()
        compose.onNodeWithText(HomeText.TITLE).assertDoesNotExist()
        assertTrue(panel.window.decorView.keepsScreenOn())
    }

    @Test
    fun `the gesture during a Session of the main screen ends it and leaves no panel`() {
        allowMicrophone()
        machine.send(TurnEvent.Listen(Screen.MAIN))
        controller.create().start()
        assertTrue(closed)
        assertEquals(TurnState.Ended(Answer.Cancelled), state)
    }

    @Test
    fun `the gesture on the open panel ends its Session and closes it`() {
        allowMicrophone()
        controller.setup()
        controller.newIntent(Intent(Intent.ACTION_ASSIST))
        assertTrue(closed)
        assertEquals(TurnState.Idle, state)
    }

    @Test
    fun `the panel closes once the answer has been spoken`() {
        allowMicrophone()
        application.spoken = SpeechResult.Spoken
        controller.setup()
        assertTrue(closed)
        assertEquals(TurnState.Idle, state)
    }

    private fun pause() {
        allowMicrophone()
        application.heard = RecognitionResult.Recognized("Pauza")
        controller.setup()
        assertEquals("Pauza.", state.displayText)
    }

    @Test
    fun `the panel closes 2 seconds after an answer that is only shown`() {
        pause()
        ShadowLooper.idleMainLooper(1_900, TimeUnit.MILLISECONDS)
        assertFalse(closed)
        compose.onNodeWithText("Pauza.").assertIsDisplayed()
        ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS)
        assertTrue(closed)
        assertEquals(TurnState.Idle, state)
    }

    @Test
    fun `the gesture made again while the answer is shown keeps the panel for the next Session`() {
        pause()
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
        application.heard = null
        controller.newIntent(Intent(Intent.ACTION_ASSIST))
        ShadowLooper.idleMainLooper(1, TimeUnit.MINUTES)
        assertIs<TurnState.InSession>(state)
        assertFalse(closed)
    }

    @Test
    fun `an answer that was not spoken stays, and the gesture then listens again`() {
        allowMicrophone()
        application.spoken = SpeechResult.VoiceMissing
        controller.setup()
        assertFalse(closed)
        compose.onNodeWithText(Answer.Fault(RecognitionResult.Failed).text).assertIsDisplayed()
        compose.onNodeWithText(TurnAction.LISTEN_AGAIN.label).assertIsDisplayed()

        application.spoken = null
        controller.newIntent(Intent(Intent.ACTION_ASSIST))
        assertIs<TurnState.InSession>(state)
        assertFalse(closed)
    }

    @Test
    fun `the button of a refused start listens in the panel`() {
        allowMicrophone()
        application.focus = FocusResult.Refused
        controller.setup()
        assertFalse(closed)
        application.focus = FocusResult.Granted
        compose.onNodeWithText(TurnAction.LISTEN_AGAIN.label).performClick()
        assertEquals(Screen.PANEL, assertIs<TurnState.InSession>(state).screen)
        // The second half of a double tap does not cancel.
        compose.onNodeWithText(TurnAction.CANCEL.label).performClick()
        assertIs<TurnState.InSession>(state)
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
        compose.onNodeWithText(TurnAction.CANCEL.label).performClick()
        assertTrue(closed)
    }

    @Test
    fun `a tap outside closes the panel and ends its Session, a tap on it does not`() {
        allowMicrophone()
        controller.setup()
        compose.onNodeWithText(state.displayText).performClick()
        assertFalse(closed)
        compose.onNode(isRoot()).performTouchInput { down(Offset(centerX, 5f)); up() }
        assertTrue(closed)
        assertEquals(TurnState.Idle, state)
    }

    private fun startWith(signal: String) = Robolectric.buildActivity(AssistActivity::class.java, Intent(signal))

    @Test
    fun `every signal of Android opens the listening panel, and a second one ends it`() {
        allowMicrophone()
        lock()
        (OPEN_SIGNALS + GESTURE).forEach { signal ->
            startWith(signal).use { opened ->
                opened.setup()
                val session = assertIs<TurnState.InSession>(state, signal)
                assertEquals(Screen.PANEL, session.screen)
                assertEquals(signal == HEADSET_BUTTON, session.fromHeadset)
                opened.newIntent(Intent(signal))
                assertEquals(TurnState.Idle, state)
                assertTrue(opened.get().isFinishing)
            }
        }
        assertEquals(1, application.headsetsOpened)
    }

    @Test
    fun `a touch outside does not close the panel opened by any signal but the gesture, also after a rotation`() {
        allowMicrophone()
        OPEN_SIGNALS.forEach { signal ->
            startWith(signal).use { opened ->
                opened.setup()
                repeat(2) {
                    compose.onNode(isRoot()).performTouchInput { down(Offset(centerX, 5f)); up() }
                    assertIs<TurnState.InSession>(state, signal)
                    assertFalse(opened.get().isFinishing)
                    opened.recreate()
                }
                opened.get().onBackPressedDispatcher.onBackPressed()
                assertEquals(TurnState.Idle, state)
            }
        }
    }

    @Test
    fun `OFFKA's own list of signals is that of Android`() {
        assertEquals(OPEN_SIGNALS, AssistSignal.OPEN_TO_ALL)
        assertEquals(OPEN_SIGNALS - "android.intent.action.VOICE_ASSIST", AssistSignal.FROM_HEADSETS)
        assertEquals(HEADSET_BUTTON, AssistSignal.BLUETOOTH_BUTTON)
    }

    private fun touchOutside() =
        compose.onNode(isRoot()).performTouchInput { down(Offset(centerX, 5f)); up() }

    @Test
    fun `the headset's button on a panel opened by the gesture starts a Session of the headset`() {
        allowMicrophone()
        application.spoken = SpeechResult.VoiceMissing
        startWith(GESTURE).use { opened ->
            opened.setup()
            assertIs<TurnState.Ended>(state)
            application.spoken = null
            opened.newIntent(Intent(HEADSET_BUTTON))
            assertTrue(assertIs<TurnState.InSession>(state).fromHeadset)
            touchOutside()
            assertIs<TurnState.InSession>(state)
            assertFalse(opened.get().isFinishing)
        }
    }

    @Test
    fun `the gesture on a panel opened by the headset starts a Session of the phone`() {
        allowMicrophone()
        application.spoken = SpeechResult.VoiceMissing
        startWith(HEADSET_BUTTON).use { opened ->
            opened.setup()
            assertIs<TurnState.Ended>(state)
            application.spoken = null
            opened.newIntent(Intent(GESTURE))
            assertFalse(assertIs<TurnState.InSession>(state).fromHeadset)
            touchOutside()
            assertEquals(TurnState.Idle, state)
            assertTrue(opened.get().isFinishing)
        }
    }

    /** What the README advises against strangers. */
    @Test
    fun `behind the lock no signal can listen without the permission for the microphone`() {
        lock()
        (OPEN_SIGNALS + GESTURE).forEach { signal ->
            startWith(signal).use { opened ->
                opened.setup()
                assertEquals(TurnState.PermissionMissing(Screen.PANEL, canAskAgain = true), state, signal)
                assertNull(shadowOf(opened.get()).lastRequestedPermission)
            }
        }
        assertEquals(0, application.focusRequests)
    }

    @Test
    fun `locked with nothing working, the refusal is said without listening and stays until dismissed`() {
        allowMicrophone()
        lock()
        application.optionsStore.options = Options(lockBehavior = LockBehavior.NONE)
        application.spoken = SpeechResult.Spoken
        controller.setup()
        assertEquals(
            TurnState.Ended(Answer.NeedsUnlock, screen = Screen.PANEL, startRefusal = true),
            state,
        )
        assertTrue(state.keepsPanel)
        assertFalse(state.needsOnlyGlance)
        assertEquals(0, application.recordings)
        assertEquals(listOf(FocusUse.SPEAKING), application.focusUses)
        compose.onNodeWithText(Answer.NeedsUnlock.text).assertIsDisplayed()

        ShadowLooper.idleMainLooper(5, TimeUnit.SECONDS)
        assertFalse(closed)
        panel.onBackPressedDispatcher.onBackPressed()
        assertTrue(closed)
        assertEquals(TurnState.Idle, state)
    }

    @Test
    fun `the headset is still used after Android asked for the microphone`() {
        startWith(Intent.ACTION_VOICE_COMMAND).use { opened ->
            opened.setup()
            // Ignored, because Android is still asking.
            opened.newIntent(Intent(Intent.ACTION_ASSIST))
            allowMicrophone()
            answerPermission(PackageManager.PERMISSION_GRANTED, opened.get())
            assertTrue(assertIs<TurnState.InSession>(state).fromHeadset)
        }
    }

    @Test
    fun `back closes the panel and ends its Session`() {
        allowMicrophone()
        controller.setup()
        panel.onBackPressedDispatcher.onBackPressed()
        assertTrue(closed)
        assertEquals(TurnState.Idle, state)
    }

    @Test
    fun `back ends the Session even after Vela was called`() {
        allowMicrophone()
        application.heard = RecognitionResult.Recognized("Nawiguj do Krakowa")
        controller.setup()
        assertTrue(assertIs<TurnState.InSession>(state).appOpened)
        panel.onBackPressedDispatcher.onBackPressed()
        assertTrue(closed)
        assertEquals(TurnState.Idle, state)
    }

    @Test
    fun `a closing panel keeps its last text and takes no gesture`() {
        allowMicrophone()
        application.spoken = SpeechResult.VoiceMissing
        controller.setup()
        ShadowLooper.idleMainLooper()
        compose.waitForIdle()
        panel.finish()
        assertEquals(TurnState.Idle, state)
        compose.onNodeWithText(Answer.Fault(RecognitionResult.Failed).text).assertIsDisplayed()

        application.spoken = null
        controller.newIntent(Intent(Intent.ACTION_ASSIST))
        assertEquals(TurnState.Idle, state)
    }

    @Test
    fun `leaving the screen closes the panel, and its late stop does not end the next Session`() {
        allowMicrophone()
        controller.setup()
        controller.pause()
        assertIs<TurnState.InSession>(state)
        panel.finish()
        assertEquals(TurnState.Idle, state)
        machine.send(TurnEvent.Assist(Screen.PANEL))
        val next = state
        controller.stop()
        assertEquals(next, state)
    }

    @Test
    fun `the display going off closes the panel`() {
        allowMicrophone()
        controller.setup()
        controller.pause().stop()
        assertTrue(closed)
        assertEquals(TurnState.Idle, state)
    }

    @Test
    fun `rotation keeps the panel and its Session, which the gesture can still end`() {
        allowMicrophone()
        controller.setup()
        val session = assertIs<TurnState.InSession>(state)
        val before = panel
        controller.recreate()
        assertNotSame(before, panel)
        assertEquals(session, state)
        assertFalse(closed)

        controller.newIntent(Intent(Intent.ACTION_ASSIST))
        assertTrue(closed)
    }

    @Test
    fun `after a rotation the panel is in its place at once`() {
        allowMicrophone()
        controller.setup()
        fun top() = compose.onNodeWithText(state.displayText).fetchSemanticsNode().positionInRoot.y
        compose.waitForIdle()
        val place = top()
        compose.mainClock.autoAdvance = false
        controller.recreate()
        compose.mainClock.advanceTimeByFrame()
        assertEquals(place, top())
    }

    @Test
    fun `rotation keeps an answer that can only be read`() {
        allowMicrophone()
        application.focus = FocusResult.Refused
        controller.setup()
        val ended = state
        controller.recreate()
        assertEquals(ended, state)
        assertFalse(closed)
        assertEquals(1, application.focusRequests)
    }

    @Test
    fun `Android asks for the microphone, and then listening starts`() {
        controller.setup()
        assertEquals(TurnState.Idle, state)
        assertFalse(closed)
        // Not the main screen's text and button.
        compose.onNodeWithText(STARTING_TEXT).assertIsDisplayed()
        compose.onNodeWithText(TurnAction.LISTEN.label).assertDoesNotExist()
        // Made again while Android is asking.
        controller.newIntent(Intent(Intent.ACTION_ASSIST))
        assertEquals(TurnState.Idle, state)
        allowMicrophone()
        answerPermission(PackageManager.PERMISSION_GRANTED)
        assertIs<TurnState.InSession>(state)
        assertFalse(closed)
    }

    @Test
    fun `a denied microphone is explained in the panel`() {
        controller.setup()
        answerPermission(PackageManager.PERMISSION_DENIED)
        assertEquals(TurnState.PermissionMissing(Screen.PANEL), state)
        assertFalse(closed)
        compose.onNodeWithText(state.displayText).assertIsDisplayed()
    }

    @Test
    fun `a gesture after a denial asks again, once`() {
        controller.setup()
        val first = shadowOf(panel).lastRequestedPermission
        answerPermission(PackageManager.PERMISSION_DENIED)
        controller.newIntent(Intent(Intent.ACTION_ASSIST))
        val second = shadowOf(panel).lastRequestedPermission
        assertNotSame(first, second)
        // Made again while Android is asking.
        controller.newIntent(Intent(Intent.ACTION_ASSIST))
        assertSame(second, shadowOf(panel).lastRequestedPermission)
        assertFalse(closed)
    }

    @Test
    fun `rotation while Android asks for the microphone keeps the panel`() {
        controller.setup()
        val asked = shadowOf(panel).lastRequestedPermission
        controller.recreate()
        assertEquals(TurnState.Idle, state)
        assertFalse(closed)
        // Android is asked only once, and its answer still counts.
        assertNull(shadowOf(panel).lastRequestedPermission)
        allowMicrophone()
        answerPermission(PackageManager.PERMISSION_GRANTED, asked = asked)
        assertEquals(Screen.PANEL, assertIs<TurnState.InSession>(state).screen)
        assertFalse(closed)
    }

    @Test
    fun `the button after a denial opens the app's settings`() {
        controller.setup()
        answerPermission(PackageManager.PERMISSION_DENIED)
        compose.onNodeWithText(TurnAction.OPEN_APP_SETTINGS.label).performClick()
        val opened = assertNotNull(shadowOf(panel).nextStartedActivity)
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, opened.action)
        assertEquals("package:${application.packageName}", opened.dataString)
    }

    @Test
    fun `what is behind the panel stays visible`() {
        controller.create()
        val attributes = intArrayOf(android.R.attr.windowIsTranslucent, android.R.attr.windowBackground).sortedArray()
        val values = panel.theme.obtainStyledAttributes(attributes)
        assertTrue(values.getBoolean(attributes.indexOf(android.R.attr.windowIsTranslucent), false))
        val background = values.getDrawable(attributes.indexOf(android.R.attr.windowBackground))
        assertEquals(Color.TRANSPARENT, assertIs<ColorDrawable>(background).color)
        values.recycle()
    }

    @Test
    fun `behind the lock the missing microphone is explained without asking`() {
        lock()
        controller.setup()
        assertNull(shadowOf(panel).lastRequestedPermission)
        assertEquals(TurnState.PermissionMissing(Screen.PANEL, canAskAgain = true), state)
        assertFalse(closed)
    }

    @Test
    fun `only the panel is offered as the assistant and shows over the lock`() {
        val packages = application.packageManager
        val panel = (OPEN_SIGNALS + GESTURE).map { signal ->
            packages.queryIntentActivities(
                Intent(signal).setPackage(application.packageName),
                PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()),
            ).single().activityInfo
        }.distinctBy { it.name }.single()
        assertTrue(panel.flags and FLAG_TURN_SCREEN_ON != 0)
        assertEquals(AssistActivity::class.java.name, panel.name)
        assertTrue(panel.exported)
        assertEquals(ActivityInfo.LAUNCH_SINGLE_TASK, panel.launchMode)
        assertTrue(panel.flags and ActivityInfo.FLAG_EXCLUDE_FROM_RECENTS != 0)
        assertNotEquals(application.packageName, panel.taskAffinity)

        val all = packages.getPackageInfo(
            application.packageName,
            PackageManager.PackageInfoFlags.of((PackageManager.GET_ACTIVITIES or PackageManager.GET_SERVICES).toLong()),
        )
        val overLock = all.activities.orEmpty().filter { it.flags and FLAG_SHOW_WHEN_LOCKED != 0 }
        assertEquals(listOf(AssistActivity::class.java.name), overLock.map { it.name })
        // Marmalade stays the phone's speech recognizer.
        val recognizers = packages.queryIntentServices(
            Intent(RecognitionService.SERVICE_INTERFACE).setPackage(application.packageName),
            PackageManager.ResolveInfoFlags.of(0),
        )
        assertEquals(emptyList(), recognizers)
    }

    private companion object {
        // Written out, because OFFKA has to match Android and not itself.
        const val GESTURE = "android.intent.action.ASSIST"
        const val HEADSET_BUTTON = "android.intent.action.VOICE_COMMAND"
        val OPEN_SIGNALS = listOf(
            HEADSET_BUTTON,
            "android.speech.action.VOICE_SEARCH_HANDS_FREE",
            "android.speech.action.WEB_SEARCH",
            "android.intent.action.VOICE_ASSIST",
        )

        /** Hidden in [ActivityInfo]. */
        const val FLAG_SHOW_WHEN_LOCKED = 0x800000

        /** Hidden in [ActivityInfo]. */
        const val FLAG_TURN_SCREEN_ON = 0x1000000
    }
}
