package app.kusz.offka.surface

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.ViewConfiguration
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.kusz.offka.FakeOptionsStore
import app.kusz.offka.OffkaApplication
import app.kusz.offka.core.calendar.CalendarText
import app.kusz.offka.core.home.HomeText
import app.kusz.offka.core.names.NamesText
import app.kusz.offka.core.options.OptionsText
import app.kusz.offka.core.port.ActionResult
import app.kusz.offka.core.port.App
import app.kusz.offka.core.port.AppOpener
import app.kusz.offka.core.port.Apps
import app.kusz.offka.core.port.AudioFocus
import app.kusz.offka.core.port.AudioSink
import app.kusz.offka.core.port.AudioSource
import app.kusz.offka.core.port.Battery
import app.kusz.offka.core.port.BatteryReading
import app.kusz.offka.core.port.CallLog
import app.kusz.offka.core.port.CallLogResult
import app.kusz.offka.core.port.Calls
import app.kusz.offka.core.port.CheckResult
import app.kusz.offka.core.port.ClockApp
import app.kusz.offka.core.port.ClockKind
import app.kusz.offka.core.port.ClockSetting
import app.kusz.offka.core.port.Coordinates
import app.kusz.offka.core.port.DoNotDisturb
import app.kusz.offka.core.port.DoNotDisturbOutcome
import app.kusz.offka.core.port.DoNotDisturbReading
import app.kusz.offka.core.port.EndOfSpeech
import app.kusz.offka.core.port.FailureReason
import app.kusz.offka.core.port.Flashlight
import app.kusz.offka.core.port.FocusResult
import app.kusz.offka.core.port.FocusUse
import app.kusz.offka.core.port.Headset
import app.kusz.offka.core.port.HeadsetResult
import app.kusz.offka.core.port.HomeResult
import app.kusz.offka.core.port.HomeStore
import app.kusz.offka.core.port.Messages
import app.kusz.offka.core.port.Music
import app.kusz.offka.core.port.Navigation
import app.kusz.offka.core.port.NavigationTarget
import app.kusz.offka.core.port.OpeningResult
import app.kusz.offka.core.port.Playback
import app.kusz.offka.core.port.PlaybackAction
import app.kusz.offka.core.port.PlaybackReading
import app.kusz.offka.core.port.ReadinessCheck
import app.kusz.offka.core.port.ReadinessItem
import app.kusz.offka.core.port.RecognitionProgress
import app.kusz.offka.core.port.RecognitionResult
import app.kusz.offka.core.port.RecordingResult
import app.kusz.offka.core.port.SaveResult
import app.kusz.offka.core.port.SendResult
import app.kusz.offka.core.port.SoundKind
import app.kusz.offka.core.port.SoundResult
import app.kusz.offka.core.port.Speech
import app.kusz.offka.core.port.SpeechRecognition
import app.kusz.offka.core.port.SpeechResult
import app.kusz.offka.core.port.StartSignal
import app.kusz.offka.core.port.StartSound
import app.kusz.offka.core.port.StreamVolume
import app.kusz.offka.core.port.Volume
import app.kusz.offka.core.readiness.ReadinessText
import app.kusz.offka.core.turn.Answer
import app.kusz.offka.core.turn.ConfirmedMessage
import app.kusz.offka.core.turn.Screen
import app.kusz.offka.core.turn.TurnAction
import app.kusz.offka.core.turn.TurnEvent
import app.kusz.offka.core.turn.TurnMachine
import app.kusz.offka.core.turn.TurnState
import app.kusz.offka.core.turn.carText
import app.kusz.offka.core.turn.displayText
import app.kusz.offka.core.turn.label
import app.kusz.offka.voice.ASSISTANT_VOLUME
import java.time.Instant
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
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
class MainActivityTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val application = RuntimeEnvironment.getApplication() as SilentApplication
    private val controller = Robolectric.buildActivity(MainActivity::class.java)

    private val state: TurnState
        get() {
            ShadowLooper.idleMainLooper()
            return application.turnMachine.state.value
        }

    @AfterTest
    fun tearDown() {
        controller.close()
    }

    private fun allowMicrophone() = shadowOf(application).grantPermissions(Manifest.permission.RECORD_AUDIO)

    @Test
    fun `the volume buttons are directed to the Assistant's volume`() {
        controller.setup()
        assertEquals(ASSISTANT_VOLUME, controller.get().volumeControlStream)
    }

    private fun press(action: TurnAction = TurnAction.LISTEN) = compose.onNodeWithText(action.label).performClick()

    private fun touchMenu() = compose.onNodeWithContentDescription("Menu", substring = true).performClick()

    private fun openFromMenu(name: String) {
        touchMenu()
        compose.onNodeWithText(name).performClick()
    }

    /** Leaves the screen for another one, and comes back. */
    private fun leaveAndReturn() {
        controller.pause().stop()
        // Not start, after which the next stop would do nothing.
        controller.restart().resume()
    }

    /** What Android was asked last, from the screen as it is now. */
    private val question get() = shadowOf(controller.get()).lastRequestedPermission

    /** Null as the answer closes the question without one, as when the icon opens the screen anew. */
    private fun answerQuestion(
        result: Int?,
        asked: ShadowActivity.PermissionsRequest = question,
        activity: MainActivity = controller.get(),
    ) {
        assertEquals(listOf(Manifest.permission.RECORD_AUDIO), asked.requestedPermissions.toList())
        if (result == PackageManager.PERMISSION_GRANTED) allowMicrophone()
        // Cleared by Android before it calls the method below. Otherwise the next request is refused as overlapping.
        ReflectionHelpers.setField(Activity::class.java, activity, "mHasCurrentPermissionsRequest", false)
        @Suppress("DEPRECATION")
        activity.onRequestPermissionsResult(
            asked.requestCode,
            if (result == null) emptyArray() else asked.requestedPermissions,
            listOfNotNull(result).toIntArray(),
        )
    }

    /** What Android tells after the microphone was refused once, but not for good. */
    private fun refusedOnce(refused: Boolean = true) = shadowOf(application.packageManager)
        .setShouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO, refused)

    private fun pass(millis: Long) = ShadowLooper.idleMainLooper(millis, TimeUnit.MILLISECONDS)

    private val offersListening
        get() = compose.onAllNodesWithText(TurnAction.LISTEN.label).fetchSemanticsNodes().isNotEmpty()

    private val offersSettings
        get() = compose.onAllNodesWithText(TurnAction.OPEN_APP_SETTINGS.label).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `opened ten times, it never asks for the sound and only shows its button`() {
        allowMicrophone()
        controller.setup()
        repeat(10) {
            assertEquals(TurnState.Idle, state)
            compose.onNodeWithText("Naciśnij, aby mówić.").assertIsDisplayed()
            compose.onNodeWithText(TurnAction.LISTEN.label).assertIsDisplayed()
            leaveAndReturn()
        }
        assertEquals(0, application.focusRequests)
    }

    @Test
    fun `an answer stays until the screen is left`() {
        allowMicrophone()
        application.heard = RecognitionResult.Recognized("Pauza")
        controller.setup()
        press()
        compose.onNodeWithText("Pauza.").assertIsDisplayed()
        controller.recreate()
        compose.onNodeWithText("Pauza.").assertIsDisplayed()
        leaveAndReturn()
        assertEquals(TurnState.Idle, state)
    }

    @Test
    fun `a Session of the car is shown when the screen is opened, and goes on`() {
        allowMicrophone()
        application.turnMachine.send(TurnEvent.Listen(Screen.CAR))
        val session = state
        controller.setup()
        assertEquals(session, state)
        compose.onNodeWithText(TurnAction.CANCEL.label).assertIsDisplayed()
        assertEquals(1, application.focusRequests)
    }

    @Test
    fun `opening does not ask for the microphone, the button does and then listens`() {
        controller.setup()
        leaveAndReturn()
        assertNull(shadowOf(controller.get()).lastRequestedPermission)
        assertEquals(TurnState.Idle, state)

        press()
        assertEquals(TurnState.Idle, state)
        assertEquals(0, application.focusRequests)
        answerQuestion(PackageManager.PERMISSION_GRANTED)
        assertEquals(Screen.MAIN, assertIs<TurnState.InSession>(state).screen)
    }

    @Test
    fun `a quick double tap asks for the microphone once, and nothing is left for returning`() {
        controller.setup()
        val button = compose.onNodeWithText(TurnAction.LISTEN.label)
        button.performClick()
        button.performClick()
        assertEquals(TurnState.Idle, state)
        answerQuestion(PackageManager.PERMISSION_GRANTED)
        assertIs<TurnState.InSession>(state)
        leaveAndReturn()
        assertEquals(TurnState.Idle, state)
        assertEquals(1, application.focusRequests)
    }

    @Test
    fun `a refusal is explained and leaves the sound alone, and the button asks again as long as Android can`() {
        controller.setup()
        press()
        refusedOnce()
        answerQuestion(PackageManager.PERMISSION_DENIED)
        assertEquals(Screen.MAIN, assertIs<TurnState.PermissionMissing>(state).screen)
        assertTrue(offersListening && offersSettings)

        // The second refusal is for good, however long the user took.
        val first = question
        press()
        assertNotSame(first, question)
        pass(5_000)
        refusedOnce(false)
        answerQuestion(PackageManager.PERMISSION_DENIED)
        assertIs<TurnState.PermissionMissing>(state)
        assertTrue(offersSettings)
        assertFalse(offersListening)
        assertEquals(0, application.focusRequests)
    }

    @Test
    fun `a microphone refused for good, which Android answers without a question, leads to the settings`() {
        controller.setup()
        repeat(2) {
            assertTrue(offersListening)
            press()
            answerQuestion(PackageManager.PERMISSION_DENIED)
            assertEquals(TurnState.PermissionMissing(Screen.MAIN), state)
            compose.onNodeWithText(state.displayText).assertIsDisplayed()
            assertTrue(offersSettings)
            assertFalse(offersListening)
            leaveAndReturn()
        }
        assertEquals(0, application.focusRequests)
    }

    @Test
    fun `a question the user closed without choosing can be asked again`() {
        controller.setup()
        press()
        pass(1_500)
        answerQuestion(PackageManager.PERMISSION_DENIED)
        assertIs<TurnState.PermissionMissing>(state)
        assertTrue(offersListening && offersSettings)
    }

    @Test
    fun `the late answer to a question that was left starts nothing and is no refusal`() {
        controller.setup()
        listOf(null, PackageManager.PERMISSION_DENIED, PackageManager.PERMISSION_GRANTED).forEach { answer ->
            press()
            controller.pause().stop()
            // Android delivers it before the screen is shown again, or once the user answers after all.
            if (answer == null) answerQuestion(answer)
            controller.restart().resume()
            if (answer != null) answerQuestion(answer)
            assertEquals(TurnState.Idle, state, "$answer")
            assertTrue(offersListening)
        }
        assertEquals(0, application.focusRequests)
        press()
        assertIs<TurnState.InSession>(state)
    }

    @Test
    fun `a question that was left stays left when Android makes the screen anew`() {
        controller.setup()
        press()
        val asked = question
        val saved = Bundle()
        controller.pause().stop().saveInstanceState(saved).destroy()
        Robolectric.buildActivity(MainActivity::class.java).use { anew ->
            anew.setup(saved)
            answerQuestion(PackageManager.PERMISSION_GRANTED, asked, anew.get())
            assertEquals(TurnState.Idle, state)
            assertEquals(0, application.focusRequests)
            press()
            assertIs<TurnState.InSession>(state)
        }
    }

    /** As when the icon is tapped before the screen was really gone. */
    @Test
    fun `a question that Android closed without an answer is no refusal`() {
        controller.setup()
        press()
        answerQuestion(null)
        assertEquals(TurnState.Idle, state)
        press()
        answerQuestion(PackageManager.PERMISSION_GRANTED)
        assertIs<TurnState.InSession>(state)
    }

    @Test
    fun `turning the screen while Android asks neither asks twice nor loses the answer`() {
        controller.setup()
        press()
        val asked = question
        controller.recreate()
        press()
        assertNull(question)
        answerQuestion(PackageManager.PERMISSION_GRANTED, asked)
        assertEquals(Screen.MAIN, assertIs<TurnState.InSession>(state).screen)
        assertEquals(1, application.focusRequests)
    }

    @Test
    fun `a refusal after turning the screen is explained`() {
        controller.setup()
        press()
        val asked = question
        controller.recreate()
        answerQuestion(PackageManager.PERMISSION_DENIED, asked)
        assertIs<TurnState.PermissionMissing>(state)
    }

    @Test
    fun `allowed in split screen, the text about the microphone goes once the user turns to OFFKA`() {
        controller.setup()
        press()
        answerQuestion(PackageManager.PERMISSION_DENIED)
        controller.topActivityResumed(false)
        controller.topActivityResumed(true)
        assertIs<TurnState.PermissionMissing>(state)
        controller.topActivityResumed(false)
        allowMicrophone()
        controller.topActivityResumed(true)
        assertEquals(TurnState.Idle, state)
        assertTrue(offersListening)
        assertEquals(0, application.focusRequests)
    }

    @Test
    fun `a microphone missing in the car leaves the main screen its button`() {
        application.turnMachine.send(TurnEvent.PermissionDenied(Screen.CAR))
        controller.setup()
        compose.onNodeWithText("Naciśnij, aby mówić.").assertIsDisplayed()
        assertTrue(offersListening)
        assertFalse(offersSettings)
        assertEquals(TurnState.PermissionMissing(Screen.CAR), state)
        press()
        answerQuestion(PackageManager.PERMISSION_GRANTED)
        assertIs<TurnState.InSession>(state)
    }

    @Test
    fun `the car's old text about the microphone is gone once it is allowed`() {
        application.turnMachine.send(TurnEvent.PermissionDenied(Screen.CAR))
        allowMicrophone()
        // Visible, but in split screen the other app is the one in use.
        controller.create().start()
        assertEquals(TurnState.Idle, state)
    }

    @Test
    fun `the car's last answer stays there, and the main screen shows its button`() {
        allowMicrophone()
        application.turnMachine.send(TurnEvent.Listen(Screen.CAR))
        ShadowLooper.idleMainLooper()
        application.turnMachine.send(TurnEvent.Cancel)
        controller.setup()
        compose.onNodeWithText("Naciśnij, aby mówić.").assertIsDisplayed()
        assertTrue(offersListening)
        assertEquals("Przerwano.", state.carText)
        assertEquals(1, application.focusRequests)
    }

    @Test
    fun `back from Dom and Kalendarz it does not listen`() {
        allowMicrophone()
        controller.setup()
        mapOf(HomeText.TITLE to HomeActivity::class.java, CalendarText.TITLE to CalendarActivity::class.java)
            .forEach { (button, screen) ->
                press()
                assertIs<TurnState.InSession>(state)
                val before = application.focusRequests
                openFromMenu(button)
                val intent = shadowOf(controller.get()).nextStartedActivity
                assertEquals(screen.name, intent.component?.className)
                controller.pause()
                Robolectric.buildActivity(screen, intent).use { opened ->
                    opened.setup()
                    controller.stop()
                    opened.get().onBackPressedDispatcher.onBackPressed()
                    assertTrue(opened.get().isFinishing)
                    controller.restart().resume()
                }
                assertEquals(TurnState.Idle, state)
                assertTrue(offersListening)
                assertEquals(before, application.focusRequests)
            }
    }

    @Test
    fun `a double tap starts one Session and does not cancel it`() {
        allowMicrophone()
        controller.setup()
        listOf(TurnAction.LISTEN, TurnAction.LISTEN_AGAIN).forEach { button ->
            press(button)
            val session = assertIs<TurnState.InSession>(state)
            pass(ViewConfiguration.getDoubleTapTimeout() - 50L)
            press(TurnAction.CANCEL)
            assertEquals(session, state)
            pass(100)
            press(TurnAction.CANCEL)
            assertEquals(TurnState.Ended(Answer.Cancelled), state)
        }
        assertEquals(2, application.focusRequests)
    }

    @Test
    fun `leaving the screen ends the Session and returning starts none`() {
        allowMicrophone()
        controller.setup()
        press()
        assertIs<TurnState.InSession>(state)
        leaveAndReturn()
        assertEquals(TurnState.Idle, state)
        assertEquals(1, application.focusRequests)
    }

    @Test
    fun `the button starts a Session, cancels it, and then starts another`() {
        allowMicrophone()
        controller.setup()
        press()
        val first = assertIs<TurnState.InSession>(state)
        pass(1_000)
        press(TurnAction.CANCEL)
        assertEquals(TurnState.Ended(Answer.Cancelled), state)
        press(TurnAction.LISTEN_AGAIN)
        assertNotEquals(first.id, assertIs<TurnState.InSession>(state).id)
    }

    @Test
    fun `the home button opens the home screen`() {
        controller.setup()
        openFromMenu(HomeText.TITLE)
        val opened = shadowOf(controller.get()).peekNextStartedActivityForResult().intent
        assertEquals(HomeActivity::class.java.name, opened.component?.className)
    }

    @Test
    fun `the button for names opens their screen`() {
        controller.setup()
        openFromMenu(NamesText.TITLE)
        val opened = shadowOf(controller.get()).peekNextStartedActivityForResult().intent
        assertEquals(NamesActivity::class.java.name, opened.component?.className)
    }

    @Test
    fun `the button for the calendar opens its screen`() {
        controller.setup()
        openFromMenu(CalendarText.TITLE)
        val opened = shadowOf(controller.get()).peekNextStartedActivityForResult().intent
        assertEquals(CalendarActivity::class.java.name, opened.component?.className)
    }

    @Test
    fun `the button for options opens their screen`() {
        controller.setup()
        openFromMenu(OptionsText.TITLE)
        val opened = shadowOf(controller.get()).peekNextStartedActivityForResult().intent
        assertEquals(OptionsActivity::class.java.name, opened.component?.className)
    }

    @Test
    fun `the readiness button opens the readiness screen, and a Session in the car goes on`() {
        allowMicrophone()
        application.turnMachine.send(TurnEvent.Listen(Screen.CAR))
        val session = assertIs<TurnState.InSession>(state)
        controller.setup()
        openFromMenu(ReadinessText.TITLE)
        val opened = shadowOf(controller.get()).peekNextStartedActivityForResult().intent
        assertEquals(ReadinessActivity::class.java.name, opened.component?.className)
        controller.pause().stop()
        assertEquals(session, state)
    }

    private val menuIsOpen
        get() = compose.onAllNodesWithText(HomeText.TITLE).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `the menu stays open when the screen is turned, and is closed on the way back from another screen`() {
        controller.setup()
        touchMenu()
        controller.recreate()
        assertTrue(menuIsOpen)
        compose.onNodeWithText(ReadinessText.TITLE).performClick()
        leaveAndReturn()
        assertFalse(menuIsOpen)
    }

    private val tellsProblem
        get() = compose.onAllNodesWithContentDescription("Menu, jest problem").fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `a problem of Gotowość is told at the menu, and is gone after it was fixed`() {
        application.readiness += ReadinessItem.CALENDAR to CheckResult.OFF
        controller.setup()
        assertFalse(tellsProblem)
        application.readiness += ReadinessItem.VOICE to CheckResult.NOT_SET_UP
        leaveAndReturn()
        assertTrue(tellsProblem)
        application.readiness += ReadinessItem.VOICE to CheckResult.READY
        leaveAndReturn()
        assertFalse(tellsProblem)
    }

    @Test
    fun `nothing is checked beside a Session, but after it`() {
        allowMicrophone()
        application.turnMachine.send(TurnEvent.Listen(Screen.CAR))
        controller.setup()
        assertIs<TurnState.InSession>(state)
        assertEquals(0, application.readinessChecked)
        application.turnMachine.send(TurnEvent.Cancel)
        assertIs<TurnState.Ended>(state)
        assertEquals(ReadinessItem.entries.size, application.readinessChecked)
    }

    @Test
    fun `recreation keeps the Session, and its result`() {
        allowMicrophone()
        controller.setup()
        press()
        val session = assertIs<TurnState.InSession>(state)
        val before = controller.get()

        controller.recreate()
        assertNotSame(before, controller.get())
        assertEquals(session, state)

        application.turnMachine.send(TurnEvent.Cancel)
        controller.recreate()
        assertEquals(TurnState.Ended(Answer.Cancelled), state)
    }

    @Test fun unissuedWakeCannotStartRecognition() {
        val app = org.robolectric.RuntimeEnvironment.getApplication() as SilentApplication
        app.capture = app.monitoring
        app.turnMachine.send(TurnEvent.Wake("unissued"))
        assertEquals(TurnState.Idle, app.turnMachine.state.value)
        assertEquals(0, app.focusRequests)
    }

    /** Its Sessions wait forever in the start sound, unless [heard] or [spoken] is set. */
    class SilentApplication : OffkaApplication() {
        override val optionsStore = FakeOptionsStore()

        /** What each item of "Gotowość" is. Asked again each time. */
        var readiness = ReadinessItem.entries.associateWith<ReadinessItem, CheckResult> { CheckResult.READY }
        var readinessChecked = 0

        override val readinessChecks = ReadinessItem.entries.associateWith { item ->
            ReadinessCheck {
                readinessChecked++
                readiness.getValue(item)
            }
        }

        var focusRequests = 0
        val focusUses = mutableListOf<FocusUse>()
        var focus: FocusResult = FocusResult.Granted

        /** How often the recognizer was asked to listen. */
        var recordings = 0
        var cues = 0
        var capture: app.kusz.offka.core.port.CaptureCoordinator? = null

        /** Without it a fault is recognized. */
        var heard: RecognitionResult.Recognized? = null

        /** How speaking the answer goes. Without it speaking never ends. */
        var spoken: SpeechResult? = null

        /** How often a Session tried to use a headset. */
        var headsetsOpened = 0

        /** With it the phone's microphone gives these sounds, and listening goes on. */
        var sounds: Channel<ByteArray>? = null

        /** Stands in for AARE. */
        var fakeCarNavigation: Navigation = Started

        override val turnMachine by lazy {
            TurnMachine(
                MainScope(), Focus(), Sound(), Voice(), Microphone(), Unused, NoHeadset(), Voice(), Unused, Started,
                fakeCarNavigation, Started, Started, FakeContacts(), FakeContacts(), NoCalls,
                callLog = NoCallLog, optionsStore = optionsStore, lockState = lockState,
                apps = NoApps, appNames = FakeAppNames(), appOpener = NoApps, carAppOpener = NoApps,
                calendars = FakeCalendars(), calendarChoice = FakeCalendars().choice, clockApp = NoClock,
                battery = NoBattery, volume = NoVolume, flashlight = NoFlashlight, doNotDisturb = NoDoNotDisturb,
                messages = NoMessages,
                capture = capture,
                now = ZonedDateTime::now,
            )
        }

        private inner class Focus : AudioFocus {
            override fun request(use: FocusUse, onLost: () -> Unit): FocusResult {
                focusRequests++
                focusUses += use
                return focus
            }

            override fun release() = Unit
        }

        private inner class Microphone : AudioSource {
            override suspend fun record(sink: AudioSink): RecordingResult {
                for (sound in checkNotNull(sounds)) sink.write(sound, sound.size)
                return RecordingResult.Stopped
            }
        }

        private inner class Sound : StartSound {
            override suspend fun play(inHeadset: Boolean): SoundResult {
                cues++
                if (heard == null && spoken == null && sounds == null) awaitCancellation()
                return SoundResult.Played
            }

            override suspend fun keepCarOpen(onOpen: () -> Unit) {
                onOpen()
                awaitCancellation()
            }

            override suspend fun playInCar(): SoundResult = play(inHeadset = false)
        }

        private inner class Voice : SpeechRecognition, Speech {
            override suspend fun recognize(
                audio: AudioSource,
                startSignal: StartSignal?,
                limit: Duration?,
                endOfSpeech: EndOfSpeech,
                onPartial: (String) -> Unit,
                onProgress: (RecognitionProgress) -> Unit,
            ): RecognitionResult {
                recordings++
                val result = heard ?: RecognitionResult.Failed
                if (sounds != null) audio.record { _, _ -> true }
                // Never gets ready.
                if (heard == null && spoken == null) awaitCancellation()
                if (startSignal != null) {
                    // Listening is impossible, which gives no signal.
                    if (heard == null) return result
                    startSignal.awaitReady()
                    onProgress(RecognitionProgress.LISTENING)
                    startSignal.give()
                }
                return result
            }

            override suspend fun speak(text: String): SpeechResult = spoken ?: awaitCancellation()
        }

        private object Started : Navigation, Playback, Music {
            override val available get() = true

            override fun notePlaying() = Unit

            override suspend fun control(action: PlaybackAction): ActionResult = ActionResult.Started

            override suspend fun nowPlaying(): PlaybackReading =
                PlaybackReading.Failed(FailureReason.NOTHING_PLAYING)

            override suspend fun play(name: String): ActionResult = ActionResult.Started

            override suspend fun navigate(target: NavigationTarget): ActionResult = ActionResult.Started
        }

        private inner class NoHeadset : Headset {
            override val microphone get() = Unused

            override suspend fun open(): HeadsetResult {
                headsetsOpened++
                return HeadsetResult.Unavailable
            }

            override fun close() = Unit

            override suspend fun awaitClosed() = Unit
        }

        private object NoCalls : Calls {
            override val contactsAllowed get() = error("Unused")
            override val allowed get() = error("Unused")

            override suspend fun place(number: String): ActionResult = error("Unused")

            override suspend fun awaitSound() = error("Unused")
        }

        private object NoCallLog : CallLog {
            override val allowed get() = false

            override suspend fun read(since: Instant): CallLogResult = CallLogResult.PermissionMissing
        }

        private object NoClock : ClockApp {
            override fun problem(kind: ClockKind) = error("Unused")

            override fun set(setting: ClockSetting) = error("Unused")
        }

        private object NoBattery : Battery {
            override suspend fun read(): BatteryReading = error("Unused")
        }

        private object NoVolume : Volume {
            override suspend fun read(kind: SoundKind): StreamVolume = error("Unused")

            override suspend fun set(kind: SoundKind, level: Int): StreamVolume = error("Unused")
        }

        private object NoFlashlight : Flashlight {
            override suspend fun set(on: Boolean): Boolean = error("Unused")
        }

        private object NoMessages : Messages {
            override val allowed = false
            override val simChosen = false

            override suspend fun send(message: ConfirmedMessage) = SendResult.NotAllowed
        }

        private object NoDoNotDisturb : DoNotDisturb {
            override suspend fun read(): DoNotDisturbReading = error("Unused")

            override suspend fun set(on: Boolean): DoNotDisturbOutcome = error("Unused")
        }

        private object NoApps : Apps, AppOpener {
            override val needsUnlock get() = false

            override suspend fun read(): List<App> = emptyList()

            override suspend fun open(app: App): OpeningResult = error("Unused")
        }

        private object Unused : AudioSource, HomeStore {
            override suspend fun record(sink: AudioSink): RecordingResult = error("Unused")

            override suspend fun read(): HomeResult = error("Unused")

            override suspend fun save(home: Coordinates): SaveResult = error("Unused")
        }
    }
}
