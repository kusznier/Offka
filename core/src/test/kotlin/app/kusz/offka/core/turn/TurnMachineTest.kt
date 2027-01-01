package app.kusz.offka.core.turn

import app.kusz.offka.core.calendar.reference
import app.kusz.offka.core.interpret.Destination
import app.kusz.offka.core.port.ActionResult
import app.kusz.offka.core.port.AddingResult
import app.kusz.offka.core.port.App
import app.kusz.offka.core.port.AppName
import app.kusz.offka.core.port.AudioFocus
import app.kusz.offka.core.port.AudioSink
import app.kusz.offka.core.port.AudioSource
import app.kusz.offka.core.port.Battery
import app.kusz.offka.core.port.BatteryReading
import app.kusz.offka.core.port.CalendarEvent
import app.kusz.offka.core.port.CalendarEventTime
import app.kusz.offka.core.port.CalendarsResult
import app.kusz.offka.core.port.CallLogEntry
import app.kusz.offka.core.port.CallLogKind
import app.kusz.offka.core.port.CallLogResult
import app.kusz.offka.core.port.ChoiceResult
import app.kusz.offka.core.port.ClockKind
import app.kusz.offka.core.port.ClockProblem
import app.kusz.offka.core.port.ClockSetting
import app.kusz.offka.core.port.Contact
import app.kusz.offka.core.port.ContactNames
import app.kusz.offka.core.port.ContactReference
import app.kusz.offka.core.port.ContactsResult
import app.kusz.offka.core.port.Coordinates
import app.kusz.offka.core.port.DoNotDisturb
import app.kusz.offka.core.port.DoNotDisturbOutcome
import app.kusz.offka.core.port.DoNotDisturbReading
import app.kusz.offka.core.port.EndOfSpeech
import app.kusz.offka.core.port.EventRepetition
import app.kusz.offka.core.port.EventsResult
import app.kusz.offka.core.port.FailureReason
import app.kusz.offka.core.port.Flashlight
import app.kusz.offka.core.port.FocusResult
import app.kusz.offka.core.port.FocusUse
import app.kusz.offka.core.port.Headset
import app.kusz.offka.core.port.HeadsetResult
import app.kusz.offka.core.port.HomeResult
import app.kusz.offka.core.port.HomeStore
import app.kusz.offka.core.port.LockState
import app.kusz.offka.core.port.Music
import app.kusz.offka.core.port.Navigation
import app.kusz.offka.core.port.NavigationTarget
import app.kusz.offka.core.port.NewEvent
import app.kusz.offka.core.port.NewEventTime
import app.kusz.offka.core.port.NumberKind
import app.kusz.offka.core.port.OpeningResult
import app.kusz.offka.core.port.OptionsStore
import app.kusz.offka.core.port.PhoneCalendar
import app.kusz.offka.core.port.PhoneNumber
import app.kusz.offka.core.port.Playback
import app.kusz.offka.core.port.PlaybackAction
import app.kusz.offka.core.port.PlaybackReading
import app.kusz.offka.core.port.RecognitionProgress
import app.kusz.offka.core.port.RecognitionResult
import app.kusz.offka.core.port.RecordingResult
import app.kusz.offka.core.port.RememberedName
import app.kusz.offka.core.port.SaveResult
import app.kusz.offka.core.port.SoundKind
import app.kusz.offka.core.port.SoundResult
import app.kusz.offka.core.port.Speech
import app.kusz.offka.core.port.SpeechRecognition
import app.kusz.offka.core.port.SpeechResult
import app.kusz.offka.core.port.StartSignal
import app.kusz.offka.core.port.StartSound
import app.kusz.offka.core.port.StreamVolume
import app.kusz.offka.core.port.Volume
import app.kusz.offka.core.options.Options
import app.kusz.offka.core.options.Feature
import app.kusz.offka.core.options.LockBehavior
import app.kusz.offka.core.options.OptionsResult
import app.kusz.offka.core.options.OptionsText
import app.kusz.offka.core.options.access
import app.kusz.offka.core.interpret.Command
import app.kusz.offka.core.interpret.NewMessage
import app.kusz.offka.core.port.SendResult
import app.kusz.offka.core.interpret.interpret
import app.kusz.offka.core.interpret.kind
import app.kusz.offka.core.time.SpokenReminderTime
import java.time.Instant
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import app.kusz.offka.core.port.ExternalChat
import app.kusz.offka.core.port.ChatReply
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext

@OptIn(ExperimentalCoroutinesApi::class)
class TurnMachineTest {
    private val chat = object : ExternalChat {
        override var enabled = false
        override val words = 20
        val sent = mutableListOf<Pair<String, String?>>()
        var thread: String? = "secret"
        var beforeReply: () -> Unit = {}
        var wait = false
        override suspend fun ask(question: String, chatId: String?, words: Int): ChatReply {
            sent += question to chatId
            if (wait) kotlinx.coroutines.awaitCancellation()
            beforeReply()
            return ChatReply("Włącz latarkę " + "raz ".repeat(80), thread)
        }
    }

    private fun TestScope.beginChat() {
        chat.enabled = true
        send(TurnEvent.Listen(Screen.MAIN))
        endSound()
    }

    @Test fun `chat enforces personal lock at recognition dispatch reply and speech`() = test {
        optionsStore.options = Options(lockBehavior = LockBehavior.NO_PERSONAL)
        repeat(4) { stage ->
            lockState.locked = false
            beginChat()
            val sent = chat.sent.size
            val speeches = adapters.speeches.size
            chat.beforeReply = {
                if (stage == 2) lockState.locked = true
                if (stage == 3) headset.closed = CompletableDeferred()
            }
            adapters.recognitions.last().onPartial("secret")
            if (stage == 0) lockState.locked = true
            recognize(RecognitionResult.Recognized("Zapytaj czata secret"))
            assertNull(assertIs<TurnState.InSession>(state).partial)
            if (stage == 1) lockState.locked = true
            if (stage > 0) endSound()
            if (stage == 3) {
                assertIs<Answer.Chat>(assertIs<TurnState.InSession>(state).answer)
                lockState.locked = true
                headset.closed.complete(Unit)
                runCurrent()
            }
            assertEquals(Answer.NeedsUnlock.text, state.displayText)
            assertNull(assertIs<TurnState.InSession>(state).chatId)
            assertEquals(sent + (if (stage >= 2) 1 else 0), chat.sent.size)
            assertEquals(speeches + 1, adapters.speeches.size)
            endSpeech()
        }
        assertTrue(phrases.none { "secret" in it })
    }

    @Test fun `chat ignores unsolicited replies and failed speech ends without listening`() = test {
        beginChat()
        val listening = assertIs<TurnState.InSession>(state)
        send(AdapterEvent.ChatEnded(listening.id, ChatReply("fake", "foreign"), 40))
        assertEquals(listening, state)
        recognize(RecognitionResult.Recognized("Zapytaj czata gdzie"))
        endSound()
        endSpeech(SpeechResult.Failed)
        assertIs<TurnState.Ended>(state)
        assertEquals(1, adapters.recognitions.size)
        val blank = chatAnswered(listening.copy(chatId = "old"), ChatReply("** # `_ ", "bad"), 20)
        assertNull(assertIs<TurnState.InSession>(blank.state).chatId)
    }

    @Test fun `truncated and punctuated cancellations never dispatch and follow up tone is optional`() = test {
        optionsStore.options = Options(soundAfterAnswer = false)
        beginChat()
        recognize(cut("Zapytaj czata co"))
        assertIs<TurnState.Ended>(state)
        beginChat()
        recognize(RecognitionResult.Recognized("Zapytaj czata"))
        endSpeech()
        assertEquals(2, adapters.sounds.size)
        recognize(RecognitionResult.Recognized("„Anuluj”, …"))
        assertIs<TurnState.Ended>(state)
        assertTrue(chat.sent.isEmpty())
        beginChat()
        recognize(RecognitionResult.Recognized("Zapytaj czata gdzie"))
        endSound()
        endSpeech()
        assertEquals(4, adapters.sounds.size)
        assertEquals(Phase.LISTENING, phase)
    }

    @Test fun `inline and prompted questions share context only until silence`() = test {
        beginChat()
        recognize(RecognitionResult.Recognized("Zapytaj czata, stolica?"))
        endSound()
        assertEquals(20, state.displayText.split(' ').size)
        assertTrue(state.displayText.startsWith("Włącz latarkę"))
        endSpeech()
        endSound()
        recognize(RecognitionResult.Recognized("Zapytaj czata"))
        assertEquals("O co mam zapytać?", state.displayText)
        endSpeech()
        endSound()
        recognize(RecognitionResult.Recognized("Ilu mieszkańców?"))
        endSound()
        endSpeech()
        endSound()
        recognize(RecognitionResult.NothingHeard)
        assertIs<TurnState.Ended>(state)
        beginChat()
        recognize(RecognitionResult.Recognized("Zapytaj czata: gdzie?"))
        endSound()
        assertEquals(listOf("stolica?" to null, "Ilu mieszkańców?" to "secret", "gdzie?" to null), chat.sent)
        assertTrue(phrases.none { it.contains("stolica") || it.contains("mieszkańców") })
        send(TurnEvent.Cancel)
        assertIs<TurnState.Ended>(state)
    }

    @Test fun `silence and cancellation at prompt send nothing`() = test {
        for (result in listOf(RecognitionResult.NothingHeard, RecognitionResult.Recognized("anuluj"))) {
            beginChat()
            recognize(RecognitionResult.Recognized("Zapytaj czata"))
            endSpeech()
            endSound()
            recognize(result)
            assertIs<TurnState.Ended>(state)
        }
        assertTrue(chat.sent.isEmpty())
    }

    @Test fun `cancel and disable stop waiting and timeout gives local feedback`() = test {
        chat.wait = true
        repeat(3) {
            beginChat()
            recognize(RecognitionResult.Recognized("Zapytaj czata gdzie"))
            endSound()
            when (it) {
                0 -> send(TurnEvent.Cancel)
                1 -> { chat.enabled = false; machine.chatDisabled(); runCurrent() }
                else -> { advanceTimeBy(20001); runCurrent() }
            }
            if (it < 2) assertIs<TurnState.Ended>(state)
        }
        assertEquals(Answer.ChatFailed.text, state.displayText)
        assertEquals(1, adapters.speeches.size)
    }

    @Test fun `failed prompt never opens a question microphone`() = test {
        beginChat()
        recognize(RecognitionResult.Recognized("Zapytaj czata"))
        endSpeech(SpeechResult.Failed)
        assertIs<TurnState.Ended>(state)
        assertTrue(chat.sent.isEmpty())
    }

    @Test fun `missing chat id forces a new conversation and unprefixed follow up stays local`() = test {
        chat.thread = null
        beginChat()
        repeat(2) {
            recognize(RecognitionResult.Recognized("Zapytaj czata co dalej"))
            endSound()
            endSpeech()
            endSound()
        }
        recognize(RecognitionResult.Recognized("Która godzina?"))
        assertIs<Answer.Time>(assertIs<TurnState.InSession>(state).answer)
        assertEquals(listOf<String?>(null, null), chat.sent.map { it.second })
    }

    @Test fun `ordinary commands stay local with chat enabled`() = test {
        beginChat()
        recognize(RecognitionResult.Recognized("Która godzina?"))
        assertIs<Answer.Time>(assertIs<TurnState.InSession>(state).answer)
        assertTrue(chat.sent.isEmpty())
    }
    private val adapters = FakeAdapters()
    private val log get() = adapters.log

    private val phoneMicrophone = FakeMicrophone("phone")
    private val carMicrophone = FakeMicrophone("car")
    private val headset = FakeHeadset()
    private val carNavigation = FakeCarNavigation()
    private val playback = FakePlayback()
    private val music = FakeMusic()
    private val calling = FakeCalling(log)
    private var beforeNamesRead: suspend () -> Unit = {}
    private val contactNames = object : ContactNames by calling {
        override suspend fun read(): List<RememberedName>? {
            beforeNamesRead()
            return calling.names
        }
    }
    private val callLog = FakeCallLog(log)
    private val optionsStore = FakeOptionsStore()
    private val lockState = FakeLockState()
    private val apps = FakeApps(log)
    private val calendars = FakeCalendars(log)
    private val clockApp = FakeClockApp()
    private val battery = FakeBattery()
    private val volume = FakeVolume()
    private val flashlight = FakeFlashlight()
    private val doNotDisturb = FakeDoNotDisturb()
    private var now = ZonedDateTime.of(2026, 12, 27, 12, 0, 20, 0, ZoneId.of("Europe/Warsaw"))
    private val noted = mutableListOf<String>()
    private val phrases = mutableListOf<String>()
    private lateinit var machine: TurnMachine
    private val state get() = machine.state.value

    private var capture: app.kusz.offka.core.port.CaptureCoordinator? = null

    private fun wakeTest(body: suspend TestScope.(TurnEvent.Wake) -> Unit) {
        val hit = TurnEvent.Wake("armed")
        var available = true
        capture = object : app.kusz.offka.core.port.CaptureCoordinator {
            override fun claimWake(generation: String, request: Any, cancel: () -> Unit): Boolean {
                if (!available || request !== hit) return false
                available = false
                return true
            }
            override fun sessionStarted() { available = false }
            override suspend fun awaitRelease() = Unit
            override fun sessionEnded() = Unit
        }
        test { body(hit) }
    }

    @Test fun `screenless wake retains the first cue and ignores stale duplicate and speaking hits`() = wakeTest { hit ->
        send(TurnEvent.Wake("old"))
        assertEquals(TurnState.Idle, state)
        optionsStore.options = Options(soundAfterAnswer = false)
        send(hit)
        send(TurnEvent.Hidden(Screen.MAIN))
        send(hit)
        endSound()
        recognize(RecognitionResult.Recognized("Która godzina?"))
        assertEquals(Answer.Time(12, 0), assertIs<TurnState.InSession>(state).answer)
        send(hit)
        endSpeech()
        send(hit)
        assertIs<TurnState.Ended>(state)
        assertEquals(1, adapters.sounds.size)
        assertEquals(1, adapters.speeches.size)
    }

    @Test fun `attached panel shows the wake session without starting another`() = wakeTest { hit ->
        send(TurnEvent.ShowWake)
        assertEquals(TurnState.Idle, state)
        send(hit)
        send(TurnEvent.ShowWake)
        val shown = assertIs<TurnState.InSession>(state)
        assertEquals(Screen.PANEL, shown.screen)
        assertTrue(shown.wake === hit)
        assertTrue(shown.keepsPanel)
        send(TurnEvent.Hidden(Screen.PANEL))
        assertIs<TurnState.InSession>(state)
        endSound()
        recognize(RecognitionResult.Recognized("Która godzina?"))
        endSpeech()
        assertEquals(1, adapters.sounds.size)
        assertEquals(1, adapters.speeches.size)
        assertIs<TurnState.Ended>(state)
    }

    @Test fun `wake cannot confirm a call or reopen the prepared microphone`() = wakeTest { hit ->
        calling.contacts = listOf(nowak)
        send(hit)
        endSound()
        recognize(RecognitionResult.Recognized("Zadzwoń do Karoli"))
        assertEquals("Zadzwonić do: Karola Nowak?", lastSpoken)
        assertTrue(phoneMicrophone.isRecording)
        val openings = phoneMicrophone.recordings
        send(hit)
        endSpeech()
        endSound()
        val waiting = state
        send(TurnEvent.Wake("armed"))
        assertEquals(waiting, state)
        assertEquals(openings, phoneMicrophone.recordings)
        assertTrue(placed.isEmpty())
        send(TurnEvent.Cancel)
    }

    @Test fun `locked wake never inherits the car bypass`() = wakeTest { hit ->
        optionsStore.options = Options(lockBehavior = LockBehavior.NO_PERSONAL, carBypassLock = true)
        lockState.locked = true
        send(hit)
        endSound()
        recognize(RecognitionResult.Recognized("Zadzwoń do Kasi"))
        assertEquals(Answer.NeedsUnlock.text, lastSpoken)
        assertFalse("contacts" in log)
    }

    @Test fun `manual phone takes the same cue in either order`() {
        for (manualFirst in listOf(true, false)) wakeTest { hit ->
            val count = adapters.sounds.size
            val manual = TurnEvent.Listen(Screen.MAIN)
            send(if (manualFirst) manual else hit)
            send(if (manualFirst) hit else manual)
            assertEquals(null, assertIs<TurnState.InSession>(state).wake)
            send(TurnEvent.Cancel)
            send(hit)
            assertIs<TurnState.Ended>(state)
            assertEquals(count + 1, adapters.sounds.size)
        }
    }

    @Test fun `wake yields to headset car and focus loss`() {
        for (route in listOf(Screen.PANEL, Screen.CAR)) wakeTest { hit ->
            send(hit)
            send(TurnEvent.Assist(route, fromHeadset = route == Screen.PANEL))
            val current = assertIs<TurnState.InSession>(state)
            assertEquals(null, current.wake)
            assertEquals(route == Screen.PANEL, current.fromHeadset)
            assertEquals(route == Screen.CAR, current.inCar)
            send(TurnEvent.Cancel)
        }
        wakeTest { hit ->
            send(hit)
            adapters.losses.last()()
            runCurrent()
            assertEquals(TurnState.Ended(Answer.Cancelled), state)
        }
    }

    @Test fun `late wake command after cancellation cannot act or restart`() = wakeTest { hit ->
        send(hit)
        endSound()
        val id = assertIs<TurnState.InSession>(state).id
        send(TurnEvent.Cancel)
        send(AdapterEvent.RecognitionEnded(id, RecognitionResult.Recognized("Która godzina?"), false, false, now))
        send(hit)
        assertEquals(TurnState.Ended(Answer.Cancelled), state)
        assertTrue(adapters.speeches.isEmpty())
        assertFalse(phoneMicrophone.isRecording)
    }

    @Test fun `wake failures finish once and leave manual controls available`() {
        for (failure in listOf(RecognitionResult.RecognizerMissing, RecognitionResult.MicrophoneUnavailable)) wakeTest { hit ->
            send(hit)
            endSound()
            recognize(failure)
            endSpeech()
            assertEquals(Answer.Fault(failure), assertIs<TurnState.Ended>(state).answer)
            send(TurnEvent.Listen(Screen.MAIN))
            assertIs<TurnState.InSession>(state)
            send(TurnEvent.Cancel)
        }
        wakeTest { hit ->
            adapters.focus = FocusResult.Refused
            send(hit)
            assertEquals(TurnState.Ended(Answer.SoundInUse), state)
        }
    }

    @Test
    fun `manual listening waits for diagnostic release and holds ownership through speech`() {
        val released = CompletableDeferred<Unit>()
        var owned = false
        capture = object : app.kusz.offka.core.port.CaptureCoordinator {
            override fun sessionStarted() { owned = true }
            override suspend fun awaitRelease() { released.await() }
            override fun sessionEnded() { owned = false }
        }
        test {
            send(TurnEvent.Listen(Screen.MAIN))
            assertTrue(owned)
            assertTrue(adapters.recognitions.isEmpty())
            assertTrue(adapters.sounds.isEmpty())
            released.complete(Unit)
            runCurrent()
            endSound()
            recognize(PHRASE)
            assertTrue(owned)
            endSpeech()
            endSound()
            recognize(PHRASE)
            assertTrue(owned)
            endSpeech()
            assertFalse(owned)
        }
    }

    private fun test(body: suspend TestScope.() -> Unit) = runTest {
        machine = TurnMachine(
            backgroundScope, adapters, adapters, adapters, phoneMicrophone, carMicrophone, headset, adapters,
            adapters, adapters, carNavigation, playback, music, calling, contactNames, calling,
            callLog = callLog, optionsStore = optionsStore, lockState = lockState,
            apps = apps, appNames = apps.names, appOpener = apps.onPhone, carAppOpener = apps.inCar,
            calendars = calendars, calendarChoice = calendars.choice, clockApp = clockApp,
            battery = battery, volume = volume, flashlight = flashlight, doNotDisturb = doNotDisturb,
            messages = FakeMessages(),
            capture = capture,
            phraseLog = { phrases += it },
            chat = chat,
            now = { now },
            eventLog = { noted += it }, clock = testScheduler.timeSource,
        )
        body()
    }

    private fun TestScope.send(event: TurnEvent) {
        machine.send(event)
        runCurrent()
    }

    private fun TestScope.endSound(result: SoundResult = SoundResult.Played) {
        adapters.sounds.last().answer.complete(result)
        runCurrent()
    }

    private fun progress(progress: RecognitionProgress) {
        adapters.recognitions.last().onProgress(progress)
        assertEquals(progress.name, phase.name)
    }

    private fun TestScope.recognize(result: RecognitionResult) {
        adapters.recognitions.last().answer.complete(result)
        runCurrent()
    }

    private fun TestScope.endSpeech(result: SpeechResult = SpeechResult.Spoken) {
        adapters.speeches.last().answer.complete(result)
        runCurrent()
    }

    @Test fun `only current listening shows partial words and only the final result is logged`() = test {
        send(TurnEvent.Listen(Screen.MAIN))
        val call = adapters.recognitions.last()
        call.onPartial("early")
        endSound()
        val listening = assertIs<TurnState.InSession>(state)
        assertEquals(emptyList(), listening.details)
        for (text in listOf("Zadzwoń", "Zadzwoń do Ka")) {
            call.onPartial(text)
            assertEquals("Słucham", state.displayText)
            assertEquals(listOf(text), state.details)
            assertEquals(listening.carText, state.carText)
            assertFalse(text in state.toString())
            assertFalse(text in AdapterEvent.Partial(listening.id, text).toString())
            assertFalse(noted.any { text in it })
            assertTrue(phrases.isEmpty())
        }
        call.onPartial("  ")
        assertEquals(listOf("Zadzwoń do Ka"), state.details)
        progress(RecognitionProgress.PROCESSING)
        call.onPartial("late")
        assertEquals(null, assertIs<TurnState.InSession>(state).partial)
        assertTrue(state.details.isEmpty())
        recognize(RecognitionResult.Recognized("Zadzwoń do Karoli"))
        assertTrue("Usłyszano: Zadzwoń do Karoli" in state.details)
        assertEquals(listOf("Zadzwoń do Karoli"), phrases)
    }

    @Test fun `partials from an earlier session cannot replace current words`() = test {
        send(TurnEvent.Listen(Screen.MAIN))
        endSound()
        val call = adapters.recognitions.last()
        send(TurnEvent.Cancel)
        adapters.current.released.complete(Unit)
        listenInCar()
        adapters.recognitions.last().onPartial("current")
        call.onPartial("old session")
        assertEquals(Phase.LISTENING, phase)
        assertEquals(listOf("current"), state.details)
        assertEquals("Słucham", state.carText)
    }

    private fun TestScope.failFirstRound(speech: SpeechResult = SpeechResult.Spoken) {
        send(TurnEvent.Listen(Screen.MAIN))
        endSound()
        recognize(PHRASE)
        endSpeech(speech)
    }

    @Test
    fun `a Session asks to repeat once and then ends without recognizing its own answers`() = test {
        failFirstRound()
        endSound()
        recognize(RecognitionResult.Recognized("Nawiguj"))
        assertFalse(phoneMicrophone.isRecording)
        endSpeech()

        val round = listOf("focus LISTENING", "recording", "sound", "sound ended", "recording ended", "focus SPEAKING")
        assertEquals(
            round + listOf("speech: Nie rozumiem. Powiedz to jeszcze raz.", "speech ended") +
                listOf("focus LISTENING", "sound", "recording", "sound ended", "recording ended", "focus SPEAKING") +
                listOf("speech: Nie rozumiem. Kończę.", "speech ended", "focus released"),
            log,
        )
        assertEquals(TurnState.Ended(Answer.NotUnderstood, RecognitionResult.Recognized("Nawiguj")), state)
    }

    @Test
    fun `phases are shown`() = test {
        send(TurnEvent.Listen(Screen.MAIN))
        assertEquals(Phase.STARTING, phase)
        // The recognizer is ready, but the start sound still plays.
        adapters.recognitions.last().onProgress(RecognitionProgress.LISTENING)
        assertEquals(Phase.STARTING, phase)
        endSound()
        assertEquals(Phase.LISTENING, phase)
        adapters.recognitions.last().onProgress(RecognitionProgress.PROCESSING)
        assertEquals(Phase.PROCESSING, phase)
        recognize(PHRASE)
        assertEquals(Phase.SPEAKING, phase)
        assertEquals(PHRASE, assertIs<TurnState.InSession>(state).heard)
        endSpeech()
        assertEquals(Phase.STARTING, phase)
        assertEquals(Answer.AskToRepeat, assertIs<TurnState.InSession>(state).answer)
    }

    @Test
    fun `phone questions and say again prepare once and honor both sound settings`() {
        for (play in listOf(true, false)) test {
            optionsStore.options = Options(soundAfterAnswer = play, messages = true)
            fun finishPrompt() {
                assertTrue(phoneMicrophone.isRecording)
                val openings = phoneMicrophone.recordings
                val sounds = adapters.sounds.size
                endSpeech()
                assertEquals(openings, phoneMicrophone.recordings)
                assertEquals(sounds + if (play) 1 else 0, adapters.sounds.size)
                if (play) endSound()
                assertEquals(Phase.LISTENING, phase)
            }
            askFor("Napisz do Karoli na WhatsApp: będę za 5 minut", nowak.copy(numbers = listOf(mobile("600 100 200"))))
            assertTrue(lastSpoken.endsWith("Przygotować?"), lastSpoken)
            finishPrompt()
            cancelAll()
            askFor("Zadzwoń do Karoli", nowak)
            assertEquals("Zadzwonić do: Karola Nowak?", lastSpoken)
            finishPrompt()
            recognize(RecognitionResult.Recognized("tak"))
            assertCalls("Karola Nowak", "111")
            askFor(BARE_NAME.text, kasia)
            finishPrompt()
            recognize(RecognitionResult.Recognized("Nie dzwonię do Kasi"))
            assertEquals(Answer.SayAgain.text, lastSpoken)
            finishPrompt()
            cancelAll()
        }
    }

    @Test
    fun `failed preparation during speech opens a fresh phone without an error`() = test {
        say(PHRASE)
        phoneMicrophone.end.complete(RecordingResult.Unavailable)
        runCurrent()
        phoneMicrophone.end = CompletableDeferred()
        endSpeech()
        assertEquals(3, phoneMicrophone.recordings)
        endSound()
        assertEquals(Phase.LISTENING, phase)
        assertEquals(listOf(Answer.AskToRepeat.text), spoken)
    }

    @Test
    fun `a new Session waits for cancelled phone preparation to release`() = test {
        say(PHRASE)
        val release = CompletableDeferred<Unit>()
        phoneMicrophone.release = release
        cancelAll()
        send(TurnEvent.Listen(Screen.MAIN))
        assertEquals(2, phoneMicrophone.recordings)
        release.complete(Unit)
        runCurrent()
        assertEquals(3, phoneMicrophone.recordings)
    }

    @Test
    fun `screen only finishes without emitting speech`() {
        val id = SessionId(1)
        val answer = Answer.Time(12, 0)
        val session = TurnState.InSession(id, Phase.SPEAKING, answer, options = Options(spokenAnswers = false))
        val next = transition(session, AdapterEvent.FocusAnswered(id, FocusResult.Granted), id, Memory(), false)
        assertTrue(next.effects.none { it is TurnEffect.Speak })
        assertEquals(answer, assertIs<TurnState.Ended>(next.state).answer)
    }

    @Test
    fun `silent phone keeps its choices until the next session`() = test {
        optionsStore.options = Options(spokenAnswers = false, startSound = false)
        send(TurnEvent.Listen(Screen.MAIN))
        assertEquals(Phase.LISTENING, phase)
        optionsStore.save(Options())
        recognize(PHRASE)
        assertEquals(Answer.AskToRepeat, assertIs<TurnState.InSession>(state).answer)
        assertEquals(Phase.LISTENING, phase)
        recognize(RecognitionResult.Recognized("Która godzina?"))
        assertEquals(Answer.Time(12, 0), assertIs<TurnState.Ended>(state).answer)
        assertTrue(adapters.sounds.isEmpty())
        assertTrue(spoken.isEmpty())
        send(TurnEvent.Listen(Screen.MAIN))
        endSound()
        recognize(PHRASE)
        assertEquals(1, spoken.size)
    }

    @Test
    fun `screen only still sounds for a follow up`() = test {
        optionsStore.options = Options(spokenAnswers = false)
        send(TurnEvent.Listen(Screen.MAIN))
        endSound()
        recognize(PHRASE)
        assertEquals(2, adapters.sounds.size)
        assertTrue(spoken.isEmpty())
    }

    @Test
    fun `start sound off also silences the prepared microphone`() = test {
        optionsStore.options = Options(startSound = false)
        send(TurnEvent.Listen(Screen.MAIN))
        recognize(PHRASE)
        endSpeech()
        assertEquals(Phase.LISTENING, phase)
        assertTrue(adapters.sounds.isEmpty())
    }

    @Test
    fun `unreadable options keep both sounds on`() = test {
        optionsStore.result = app.kusz.offka.core.options.OptionsResult.Unreadable
        send(TurnEvent.Listen(Screen.MAIN))
        endSound()
        recognize(PHRASE)
        assertEquals(1, spoken.size)
    }

    @Test
    fun `only the first listening sounds when disabled and the warm recording excludes the question`() = test {
        optionsStore.options = Options(soundAfterAnswer = false)
        send(TurnEvent.Listen(Screen.MAIN))
        assertEquals(1, adapters.sounds.size)
        endSound()
        phoneMicrophone.silent = true
        recognize(PHRASE)
        assertTrue(phoneMicrophone.isRecording)
        assertEquals(1, adapters.recognitions.size)
        advanceTimeBy(20)
        phoneMicrophone.give(*ByteArray(640))
        endSpeech()
        assertEquals(Phase.LISTENING, phase)
        assertEquals(1, adapters.sounds.size)
        assertEquals(2, phoneMicrophone.recordings)
        advanceTimeBy(20)
        phoneMicrophone.give(*ByteArray(640) { 4 })
        runCurrent()
        assertEquals(List(640) { 4.toByte() }, adapters.recognized)
        phoneMicrophone.silent = false
        send(TurnEvent.Cancel)
        adapters.current.released.complete(Unit)
        assertFalse(phoneMicrophone.isRecording)
        send(TurnEvent.Listen(Screen.MAIN))
        assertEquals(2, adapters.sounds.size)
    }

    @Test
    fun `default plays once speech ends even without another microphone read`() = test {
        send(TurnEvent.Listen(Screen.MAIN))
        endSound()
        recognize(PHRASE)
        assertEquals(2, phoneMicrophone.recordings)
        assertEquals(1, adapters.sounds.size)
        endSpeech()
        assertEquals(2, adapters.sounds.size)
        assertEquals(2, phoneMicrophone.recordings)
        endSound()
        assertEquals(Phase.LISTENING, phase)
    }

    @Test
    fun `cancel and focus loss release the prepared phone and failed speech starts fresh`() = test {
        repeat(3) { attempt ->
            send(TurnEvent.Listen(Screen.MAIN))
            endSound()
            recognize(PHRASE)
            assertTrue(phoneMicrophone.isRecording)
            when (attempt) {
                0 -> send(TurnEvent.Cancel)
                1 -> adapters.losses.last().invoke()
                else -> {
                    val opened = phoneMicrophone.recordings
                    endSpeech(SpeechResult.Failed)
                    assertEquals(opened + 1, phoneMicrophone.recordings)
                    send(TurnEvent.Cancel)
                }
            }
            runCurrent()
            assertFalse(phoneMicrophone.isRecording)
            assertTrue(adapters.recognized.isEmpty())
            adapters.current.released.complete(Unit)
        }
    }

    private val shout = ByteArray(640) { if (it % 4 < 2) 0x7F else 0x80.toByte() }

    @Test
    fun `the loudness of the phone's microphone is known only while listening, and never noted`() = test {
        send(TurnEvent.Listen(Screen.MAIN))
        phoneMicrophone.give(*shout)
        assertEquals(0f, machine.loudness.value)
        endSound()
        assertEquals(0f, machine.loudness.value)
        val before = state
        val notes = noted.size
        phoneMicrophone.give(*shout)
        assertEquals(1f, machine.loudness.value)
        phoneMicrophone.give(0, 0)
        assertEquals(0f, machine.loudness.value)
        phoneMicrophone.give(*shout)
        assertEquals(before, state)
        assertEquals(notes, noted.size)

        adapters.recognitions.last().onProgress(RecognitionProgress.PROCESSING)
        assertEquals(0f, machine.loudness.value)
        phoneMicrophone.give(*shout)
        assertEquals(0f, machine.loudness.value)
    }

    @Test
    fun `the loudness of the headset's microphone is known`() = test {
        pressHeadset()
        answerHeadset()
        endSound()
        assertEquals(Phase.LISTENING, phase)
        headset.microphone.give(*shout)
        assertEquals(1f, machine.loudness.value)
        send(TurnEvent.Cancel)
        assertEquals(0f, machine.loudness.value)
    }

    @Test
    fun `the loudness of the car's microphone is known`() = test {
        listenInCar()
        assertEquals(Phase.LISTENING, phase)
        carMicrophone.give(*shout)
        assertEquals(1f, machine.loudness.value)
        send(TurnEvent.Cancel)
        assertEquals(0f, machine.loudness.value)
    }

    @Test
    fun `phrases and silence count as failures in any combination`() = test {
        val failures = listOf(PHRASE, RecognitionResult.NothingHeard)
        for (first in failures) for (second in failures) {
            send(TurnEvent.Listen(Screen.MAIN))
            endSound()
            recognize(first)
            assertEquals(Answer.AskToRepeat, assertIs<TurnState.InSession>(state).answer)
            endSpeech()
            endSound()
            recognize(second)
            endSpeech()
            assertEquals(TurnState.Ended(Answer.NotUnderstood, second as? RecognitionResult.Recognized), state)
        }
        assertEquals(8, adapters.recognitions.size)
    }

    @Test
    fun `cancel stops every phase at once and late results change nothing`() = test {
        val phases = listOf<TestScope.() -> Unit>(
            { assertEquals(Phase.STARTING, phase) },
            { endSound() },
            { progress(RecognitionProgress.LISTENING) },
            { progress(RecognitionProgress.PROCESSING) },
            { recognize(PHRASE) },
            { endSpeech() },
            { endSound() },
            { progress(RecognitionProgress.LISTENING) },
            { progress(RecognitionProgress.PROCESSING) },
            { recognize(PHRASE) },
        )
        for (count in 1..phases.size) {
            send(TurnEvent.Listen(Screen.MAIN))
            phases.take(count).forEach { it() }
            log.clear()
            val holding = adapters.current
            // The start sound is a part of listening.
            val sound = if (adapters.sounds.last().answer.isCompleted) listOf() else listOf("sound cancelled")
            val end = listOf("focus released") + sound + "${holding.name} cancelled"

            send(TurnEvent.Cancel)
            assertEquals(TurnState.Ended(Answer.Cancelled), state)
            assertEquals(end, log)

            adapters.recognitions.lastOrNull()?.onProgress?.invoke(RecognitionProgress.LISTENING)
            adapters.losses.last()()
            holding.released.complete(Unit)
            runCurrent()
            assertEquals(TurnState.Ended(Answer.Cancelled), state)
            assertEquals(end, log)
        }
    }

    @Test
    fun `an adapter that answers in spite of a cancel is ignored by the next Session`() = test {
        adapters.ignoreCancel = true
        send(TurnEvent.Listen(Screen.MAIN))
        endSound()
        val late = adapters.recognitions.last()
        val lateLoss = adapters.losses.last()
        send(TurnEvent.Cancel)
        send(TurnEvent.Listen(Screen.MAIN))
        val fresh = state

        late.onProgress(RecognitionProgress.PROCESSING)
        lateLoss()
        late.answer.complete(PHRASE)
        runCurrent()
        assertEquals(fresh, state)
        assertEquals(0, adapters.speeches.size)
        assertEquals(2, adapters.recognitions.size)
    }

    @Test
    fun `a late end of the sound or of speech is ignored by the next Session`() = test {
        adapters.ignoreCancel = true
        // Only in a headset is the sound not a part of listening.
        pressHeadset()
        answerHeadset()
        cancelAndListenAgain { endSound() }
        assertEquals(1, adapters.recognitions.size)

        endSound()
        recognize(PHRASE)
        cancelAndListenAgain { endSpeech() }
        assertEquals(2, adapters.recognitions.size)
    }

    /** [answerLate] answers the cancelled work, for which the next Session is still waiting. */
    private fun TestScope.cancelAndListenAgain(answerLate: () -> Unit) {
        send(TurnEvent.Cancel)
        log.clear()
        send(TurnEvent.Listen(Screen.MAIN))
        val fresh = state
        answerLate()
        assertEquals(fresh, state)
        // The end of the late work, then only what the next Session does by itself.
        assertEquals(listOf("focus LISTENING", "recording", "sound"), log.filterNot { it.endsWith(" ended") })
    }

    @Test
    fun `a new Session waits until the earlier one has let go`() = test {
        send(TurnEvent.Listen(Screen.MAIN))
        endSound()
        val first = adapters.current
        // Away and back several times, all before the microphone is released and without a pause between.
        repeat(3) {
            machine.send(TurnEvent.Hidden(Screen.MAIN))
            machine.send(TurnEvent.Shown)
            machine.send(TurnEvent.Listen(Screen.MAIN))
        }
        runCurrent()
        assertEquals(1, adapters.sounds.size)

        first.released.complete(Unit)
        runCurrent()
        assertEquals(2, adapters.sounds.size)
        assertEquals(Phase.STARTING, phase)
    }

    @Test
    fun `leaving the screen cancels, and returning waits for the button`() = test {
        failFirstRound()
        send(TurnEvent.Hidden(Screen.MAIN))
        assertEquals(TurnState.Idle, state)
        assertEquals(listOf("focus released", "sound cancelled", "recording cancelled"), log.takeLast(3))
        adapters.current.released.complete(Unit)
        log.clear()
        send(TurnEvent.Shown)
        assertEquals(TurnState.Idle, state)
        assertEquals(emptyList(), log)
        send(TurnEvent.Listen(Screen.MAIN))
        assertNull(assertIs<TurnState.InSession>(state).answer)

        send(TurnEvent.Cancel)
        assertEquals(TurnState.Ended(Answer.Cancelled), state)
        send(TurnEvent.Hidden(Screen.MAIN))
        send(TurnEvent.Shown)
        assertEquals(TurnState.Idle, state)
    }

    @Test
    fun `opening the main screen again and again never asks for the sound, nor notes a player`() = test {
        repeat(10) {
            send(TurnEvent.Shown)
            assertEquals(TurnState.Idle, state)
            assertEquals("Naciśnij, aby mówić.", state.displayText)
            assertEquals(listOf(TurnAction.LISTEN), state.actions)
            send(TurnEvent.Hidden(Screen.MAIN))
        }
        assertEquals(emptyList(), log)
        assertEquals(0, playback.notedAfter.size)
        assertEquals(emptyList(), noted)
    }

    @Test
    fun `rotation changes nothing`() = test {
        failFirstRound()
        val during = state
        send(TurnEvent.Shown)
        assertEquals(during, state)
        send(TurnEvent.Cancel)
        send(TurnEvent.Shown)
        assertEquals(TurnState.Ended(Answer.Cancelled), state)
    }

    @Test
    fun `faults are spoken once and end the Session`() = test {
        listOf(
            RecognitionResult.RecognizerMissing,
            RecognitionResult.PolishMissing,
            RecognitionResult.MicrophoneUnavailable,
            RecognitionResult.Failed,
        ).forEach { fault ->
            log.clear()
            send(TurnEvent.Listen(Screen.MAIN))
            endSound()
            recognize(fault)
            endSpeech()
            assertEquals(TurnState.Ended(Answer.Fault(fault)), state)
            assertEquals(1, log.count { it == "recording" })
            assertEquals(1, log.count { it == "speech: ${Answer.Fault(fault).text}" })
            assertEquals("focus released", log.last())
        }
    }

    @Test
    fun `a denied permission is only shown, and a Session starts once it is granted`() = test {
        send(TurnEvent.PermissionDenied(Screen.MAIN))
        assertEquals(TurnState.PermissionMissing(Screen.MAIN), state)
        assertEquals(emptyList(), log)
        send(TurnEvent.Shown)
        assertEquals(TurnState.PermissionMissing(Screen.MAIN), state)
        send(TurnEvent.Listen(Screen.MAIN))
        assertIs<TurnState.InSession>(state)
    }

    @Test
    fun `a permission withdrawn during a Session ends it without speech`() = test {
        send(TurnEvent.Listen(Screen.MAIN))
        endSound()
        recognize(RecognitionResult.PermissionMissing)
        assertEquals(TurnState.PermissionMissing(Screen.MAIN, canAskAgain = true), state)
        assertEquals("focus released", log.last())
        assertEquals(0, adapters.speeches.size)
    }

    @Test
    fun `an answer that cannot be spoken is noted and the Session goes on`() = test {
        mapOf(
            SpeechResult.VoiceMissing to SpeechNote.VOICE_MISSING,
            SpeechResult.Failed to SpeechNote.SPEECH_FAILED,
        ).forEach { (result, note) ->
            send(TurnEvent.Hidden(Screen.MAIN))
            failFirstRound(result)
            endSound()
            assertEquals(note, assertIs<TurnState.InSession>(state).note)
            recognize(PHRASE)
            assertEquals(note, assertIs<TurnState.InSession>(state).note)
            endSpeech(result)
            assertEquals(TurnState.Ended(Answer.NotUnderstood, PHRASE, note), state)
        }
    }

    @Test
    fun `an earlier note goes away with the Session`() = test {
        failFirstRound(SpeechResult.Failed)
        endSound()
        recognize(PHRASE)
        endSpeech(SpeechResult.Spoken)
        assertEquals(TurnState.Ended(Answer.NotUnderstood, PHRASE), state)
    }

    @Test
    fun `listening starts even if the sound fails`() = test {
        send(TurnEvent.Listen(Screen.MAIN))
        endSound(SoundResult.Failed)
        assertEquals(1, adapters.recognitions.size)
    }

    @Test
    fun `another app taking the sound over cancels`() = test {
        send(TurnEvent.Listen(Screen.MAIN))
        endSound()
        adapters.losses.last()()
        runCurrent()
        assertEquals(TurnState.Ended(Answer.Cancelled), state)
        assertEquals(listOf("focus released", "recording cancelled"), log.takeLast(2))
    }

    @Test
    fun `nothing is recorded or spoken when the sound is in use`() = test {
        adapters.focus = FocusResult.Refused
        send(TurnEvent.Listen(Screen.MAIN))
        assertEquals(TurnState.Ended(Answer.SoundInUse), state)
        assertEquals(listOf("focus LISTENING", "focus released"), log)
    }

    @Test
    fun `a refusal later in a Session cancels it`() = test {
        send(TurnEvent.Listen(Screen.MAIN))
        endSound()
        adapters.focus = FocusResult.Refused
        recognize(PHRASE)
        assertEquals(TurnState.Ended(Answer.Cancelled), state)
        assertEquals(0, adapters.speeches.size)
        assertEquals("focus released", log.last())
    }

    @Test
    fun `the button does not restart a running Session, nor cancel an ended one`() = test {
        send(TurnEvent.Listen(Screen.MAIN))
        val running = state
        send(TurnEvent.Listen(Screen.MAIN))
        assertEquals(running, state)
        adapters.focus = FocusResult.Refused
        send(TurnEvent.Hidden(Screen.MAIN))
        adapters.current.released.complete(Unit)
        send(TurnEvent.Listen(Screen.MAIN))
        send(TurnEvent.Cancel)
        assertEquals(TurnState.Ended(Answer.SoundInUse), state)
    }

    private fun TestScope.say(phrase: RecognitionResult) {
        send(TurnEvent.Listen(Screen.MAIN))
        endSound()
        recognize(phrase)
    }

    private fun TestScope.readHome(result: HomeResult) {
        adapters.homeReads.last().answer.complete(result)
        runCurrent()
    }

    private fun TestScope.endNavigation(result: ActionResult = ActionResult.Started) {
        adapters.navigations.last().answer.complete(result)
        runCurrent()
    }

    @Test
    fun `the way home is opened at the saved coordinates and then named`() = test {
        say(HOME_PHRASE)
        assertEquals(Phase.ACTING, phase)
        readHome(HomeResult.Saved(HOME))
        assertEquals(listOf<NavigationTarget>(NavigationTarget.Point(HOME)), adapters.targets)
        assertEquals(0, adapters.speeches.size)
        endNavigation()
        endSpeech()
        assertEquals(
            listOf(
                "home", "home ended", "navigation", "navigation ended",
                "focus SPEAKING", "speech: Otwieram w Veli trasę do domu.", "speech ended", "focus released",
            ),
            log.drop(5),
        )
        assertEquals(TurnState.Ended(Answer.Navigating(Destination.Home), HOME_PHRASE), state)
    }

    @Test
    fun `a place is opened in the user's words without reading home`() = test {
        say(PLACE_PHRASE)
        assertEquals(listOf<NavigationTarget>(NavigationTarget.Search("Krakowa")), adapters.targets)
        endNavigation()
        assertEquals("speech: Otwieram w Veli trasę do Krakowa.", log.last())
        endSpeech()
        assertEquals(TurnState.Ended(Answer.Navigating(PLACE), PLACE_PHRASE), state)
        assertEquals(0, adapters.homeReads.size)
    }

    @Test
    fun `a Command after the request to repeat is carried out`() = test {
        failFirstRound()
        endSound()
        recognize(PLACE_PHRASE)
        assertNull(assertIs<TurnState.InSession>(state).answer)
        endNavigation()
        endSpeech()
        assertEquals(TurnState.Ended(Answer.Navigating(PLACE), PLACE_PHRASE), state)
    }

    @Test
    fun `without a readable home nothing is opened and the Session ends`() = test {
        mapOf(
            HomeResult.NotSaved to Answer.HomeNotSaved,
            HomeResult.Unreadable to Answer.HomeUnreadable,
        ).forEach { (result, answer) ->
            say(HOME_PHRASE)
            readHome(result)
            assertEquals("speech: ${answer.text}", log.last())
            endSpeech()
            assertEquals(TurnState.Ended(answer, HOME_PHRASE), state)
        }
        assertEquals(0, adapters.navigations.size)
    }

    @Test
    fun `failed navigation is explained, and leaving then cancels as usual`() = test {
        FailureReason.entries.forEach { reason ->
            say(PLACE_PHRASE)
            endNavigation(ActionResult.Failed(reason))
            assertEquals("speech: ${Answer.NavigationFailed(reason).text}", log.last())
            endSpeech()
            assertEquals(TurnState.Ended(Answer.NavigationFailed(reason), PLACE_PHRASE), state)
        }
        say(PLACE_PHRASE)
        endNavigation(ActionResult.Failed(FailureReason.REFUSED))
        send(TurnEvent.Hidden(Screen.MAIN))
        assertEquals(TurnState.Idle, state)
        assertEquals("speech cancelled", log.last())
    }

    @Test
    fun `cancelling or leaving before navigation is called opens nothing`() = test {
        listOf(TurnEvent.Cancel, TurnEvent.Hidden(Screen.MAIN)).forEach { event ->
            say(HOME_PHRASE)
            val read = adapters.current
            send(event)
            read.released.complete(Unit)
            runCurrent()
            assertEquals("home cancelled", log.last())
        }
        // Even if the storage answers regardless.
        adapters.ignoreCancel = true
        say(HOME_PHRASE)
        send(TurnEvent.Cancel)
        readHome(HomeResult.Saved(HOME))
        assertEquals(TurnState.Ended(Answer.Cancelled), state)
        assertEquals(0, adapters.navigations.size)
    }

    @Test
    fun `leaving because navigation opened lets the answer finish, and returning starts nothing`() = test {
        say(PLACE_PHRASE)
        endNavigation()
        send(TurnEvent.Hidden(Screen.MAIN))
        assertEquals(Phase.SPEAKING, phase)
        assertEquals("speech: Otwieram w Veli trasę do Krakowa.", log.last())
        endSpeech()
        assertEquals(TurnState.Idle, state)
        assertEquals("focus released", log.last())
        send(TurnEvent.Shown)
        assertEquals(TurnState.Idle, state)
        assertEquals("focus released", log.last())
    }

    @Test
    fun `returning while the answer is still being said ends it and starts nothing`() = test {
        say(PLACE_PHRASE)
        endNavigation()
        send(TurnEvent.Hidden(Screen.MAIN))
        log.clear()
        send(TurnEvent.Shown)
        assertEquals(listOf("focus released", "speech cancelled"), log)
        adapters.current.released.complete(Unit)
        runCurrent()
        assertEquals(TurnState.Idle, state)
        assertEquals(listOf("focus released", "speech cancelled"), log)
    }

    @Test
    fun `losing the sound over the opened app ends in Idle`() = test {
        say(PLACE_PHRASE)
        endNavigation()
        send(TurnEvent.Hidden(Screen.MAIN))
        adapters.losses.last()()
        runCurrent()
        assertEquals(TurnState.Idle, state)
        assertEquals(listOf("focus released", "speech cancelled"), log.takeLast(2))
    }

    @Test
    fun `losing the sound before OFFKA leaves the screen keeps the answer, while a cancel does not`() = test {
        say(PLACE_PHRASE)
        endNavigation()
        val speech = adapters.current
        adapters.losses.last()()
        runCurrent()
        assertEquals(TurnState.Ended(Answer.Navigating(PLACE), PLACE_PHRASE, SpeechNote.SPEECH_FAILED), state)
        assertEquals(listOf("focus released", "speech cancelled"), log.takeLast(2))
        speech.released.complete(Unit)

        say(PLACE_PHRASE)
        endNavigation()
        send(TurnEvent.Cancel)
        assertEquals(TurnState.Ended(Answer.Cancelled), state)
    }

    @Test
    fun `an opened route is not shown as cancelled when the sound is refused`() = test {
        say(PLACE_PHRASE)
        adapters.focus = FocusResult.Refused
        endNavigation()
        assertEquals(TurnState.Ended(Answer.Navigating(PLACE), PLACE_PHRASE, SpeechNote.SPEECH_FAILED), state)
        assertEquals("focus released", log.last())
    }

    /** Opens the panel and lets it hear [phrase]. */
    private fun TestScope.sayToPanel(phrase: RecognitionResult) {
        send(TurnEvent.Assist(Screen.PANEL))
        endSound()
        recognize(phrase)
    }

    /** One answer through the panel, after which the panel closes and nothing is left. */
    private fun TestScope.answerInPanel(text: String, expected: String) {
        sayToPanel(phrase(text))
        assertEquals(expected, lastSpoken, text)
        endSpeech()
        assertEquals(expected, assertIs<TurnState.Ended>(state).displayText, text)
        closePanel()
        assertEquals(TurnState.Idle, state, text)
    }

    /** What the panel does when it closes, for whatever reason. */
    private fun TestScope.closePanel() = send(TurnEvent.Hidden(Screen.PANEL))

    @Test
    fun `the gesture starts a Session from every state without one`() = test {
        val before = listOf<TestScope.() -> Unit>(
            {},
            { send(TurnEvent.PermissionDenied(Screen.PANEL)) },
            { send(TurnEvent.PermissionDenied(Screen.MAIN)) },
            { send(TurnEvent.Shown) },
            { send(TurnEvent.Listen(Screen.MAIN)); send(TurnEvent.Cancel) },
            { send(TurnEvent.Listen(Screen.PANEL)); send(TurnEvent.Cancel) },
        )
        before.forEach { prepare ->
            prepare()
            send(TurnEvent.Assist(Screen.PANEL))
            assertEquals(Screen.PANEL, assertIs<TurnState.InSession>(state).screen)
            assertTrue(state.keepsPanel)
            send(TurnEvent.Cancel)
            closePanel()
            adapters.current.released.complete(Unit)
            runCurrent()
        }
    }

    @Test
    fun `the gesture ends a running Session of either screen, and no panel stays`() = test {
        listOf(TurnEvent.Listen(Screen.MAIN) to Screen.MAIN, TurnEvent.Assist(Screen.PANEL) to Screen.PANEL).forEach { (start, screen) ->
            send(start)
            assertIs<TurnState.InSession>(state)
            send(TurnEvent.Assist(Screen.PANEL))
            assertEquals(TurnState.Ended(Answer.Cancelled, screen = screen), state)
            assertFalse(state.keepsPanel)
            assertEquals(listOf("focus released", "sound cancelled", "recording cancelled"), log.takeLast(3))
            adapters.current.released.complete(Unit)
            send(TurnEvent.Hidden(Screen.PANEL))
            send(TurnEvent.Hidden(Screen.MAIN))
            assertEquals(TurnState.Idle, state)
        }
    }

    @Test
    fun `the gesture silences an answer given over the opened app`() = test {
        listOf(Screen.MAIN, Screen.PANEL).forEach { screen ->
            send(TurnEvent.Listen(screen))
            endSound()
            recognize(PLACE_PHRASE)
            endNavigation()
            send(TurnEvent.Hidden(screen))
            assertFalse(state.keepsPanel)
            send(TurnEvent.Assist(Screen.PANEL))
            assertEquals(TurnState.Idle, state)
            assertEquals(listOf("focus released", "speech cancelled"), log.takeLast(2))
            adapters.current.released.complete(Unit)
            runCurrent()
        }
    }

    @Test
    fun `the panel closes once the answer has been spoken, and stays if it can only be read`() = test {
        mapOf(
            SpeechResult.Spoken to false,
            SpeechResult.VoiceMissing to true,
            SpeechResult.Failed to true,
        ).forEach { (result, stays) ->
            sayToPanel(RecognitionResult.Failed)
            assertTrue(state.keepsPanel)
            endSpeech(result)
            assertIs<TurnState.Ended>(state)
            assertEquals(stays, state.keepsPanel, result.toString())
        }
        adapters.focus = FocusResult.Refused
        send(TurnEvent.Assist(Screen.PANEL))
        assertEquals(TurnState.Ended(Answer.SoundInUse, screen = Screen.PANEL), state)
        assertTrue(state.keepsPanel)
        // Its button.
        adapters.focus = FocusResult.Granted
        send(TurnEvent.Listen(Screen.PANEL))
        assertTrue(state.keepsPanel)
        send(TurnEvent.Cancel)
        assertFalse(state.keepsPanel)
    }

    @Test
    fun `the panel does not stay for the main screen's states`() = test {
        assertFalse(state.keepsPanel)
        send(TurnEvent.PermissionDenied(Screen.MAIN))
        assertFalse(state.keepsPanel)
        send(TurnEvent.PermissionDenied(Screen.PANEL))
        assertTrue(state.keepsPanel)
        send(TurnEvent.Listen(Screen.MAIN))
        assertFalse(state.keepsPanel)
    }

    @Test
    fun `the main screen below the panel shows its result and starts nothing, also after a rotation`() = test {
        send(TurnEvent.Shown)
        sayToPanel(RecognitionResult.Failed)
        val during = state
        send(TurnEvent.Shown)
        assertEquals(during, state)
        endSpeech(SpeechResult.VoiceMissing)
        val ended = state
        send(TurnEvent.Shown)
        assertEquals(ended, state)
        closePanel()
        val left = TurnState.Ended(Answer.Fault(RecognitionResult.Failed), note = SpeechNote.VOICE_MISSING)
        assertEquals(left, state)
        assertEquals(listOf(TurnAction.LISTEN_AGAIN), state.actions)
        send(TurnEvent.Shown)
        assertEquals(left, state)
        send(TurnEvent.Hidden(Screen.MAIN))
        assertEquals(TurnState.Idle, state)
    }

    @Test
    fun `a main screen that appears below the open panel leaves it alone`() = test {
        // As when the phone is unlocked while the panel is open.
        sayToPanel(RecognitionResult.Failed)
        send(TurnEvent.Shown)
        assertEquals(Screen.PANEL, state.screen)
        endSpeech(SpeechResult.Failed)
        assertTrue(state.keepsPanel)
        closePanel()
        assertIs<TurnState.Ended>(state)
        assertEquals(Screen.MAIN, state.screen)
    }

    @Test
    fun `the main screen opened after the panel starts nothing`() = test {
        sayToPanel(RecognitionResult.Failed)
        endSpeech()
        closePanel()
        send(TurnEvent.Shown)
        assertEquals(TurnState.Idle, state)
    }

    @Test
    fun `leaving the panel ends its Session, and the main screen below is not left waiting`() = test {
        send(TurnEvent.Assist(Screen.PANEL))
        closePanel()
        assertEquals(TurnState.Idle, state)
        assertEquals(listOf("focus released", "sound cancelled", "recording cancelled"), log.takeLast(3))
        adapters.current.released.complete(Unit)

        send(TurnEvent.Shown)
        send(TurnEvent.Assist(Screen.PANEL))
        closePanel()
        assertEquals(TurnState.Ended(Answer.Cancelled), state)
        assertEquals(listOf("focus released", "sound cancelled", "recording cancelled"), log.takeLast(3))
    }

    @Test
    fun `a screen that reports leaving late does not end the other one's Session`() = test {
        listOf(Screen.MAIN to Screen.PANEL, Screen.PANEL to Screen.MAIN).forEach { (left, running) ->
            send(TurnEvent.Listen(running))
            val during = state
            send(TurnEvent.Hidden(left))
            assertEquals(during, state)
            send(TurnEvent.Cancel)
            val ended = state
            send(TurnEvent.Hidden(left))
            assertEquals(ended, state)
            adapters.current.released.complete(Unit)
            runCurrent()
        }
        send(TurnEvent.PermissionDenied(Screen.PANEL))
        send(TurnEvent.Hidden(Screen.MAIN))
        assertEquals(TurnState.PermissionMissing(Screen.PANEL), state)
    }

    @Test
    fun `the explanation of the missing microphone stays in the panel and then on the main screen`() = test {
        send(TurnEvent.PermissionDenied(Screen.MAIN))
        send(TurnEvent.PermissionDenied(Screen.PANEL))
        // Android's late answer to the main screen below.
        send(TurnEvent.PermissionDenied(Screen.MAIN))
        assertTrue(state.keepsPanel)
        closePanel()
        assertEquals(TurnState.PermissionMissing(Screen.MAIN), state)

        send(TurnEvent.Hidden(Screen.MAIN))
        send(TurnEvent.PermissionDenied(Screen.PANEL))
        closePanel()
        assertEquals(TurnState.Idle, state)
    }

    @Test
    fun `the answer finishes after Vela covered the panel, whichever screen reports leaving first`() = test {
        val main = TurnEvent.Hidden(Screen.MAIN)
        val panel = TurnEvent.Hidden(Screen.PANEL)
        listOf(listOf(panel), listOf(panel, main), listOf(main, panel)).forEach { leaving ->
            if (main in leaving) {
                send(TurnEvent.Shown)
            }
            sayToPanel(PLACE_PHRASE)
            endNavigation()
            leaving.forEach { send(it) }
            assertEquals(Phase.SPEAKING, phase)
            assertEquals("speech: Otwieram w Veli trasę do Krakowa.", log.last())
            endSpeech()
            assertEquals(TurnState.Idle, state)
        }
    }

    @Test
    fun `the main screen opened while the panel answers over Vela ends that and starts nothing`() = test {
        sayToPanel(PLACE_PHRASE)
        endNavigation()
        closePanel()
        send(TurnEvent.Shown)
        assertEquals(TurnState.Idle, state)
        assertEquals(listOf("focus released", "speech cancelled"), log.takeLast(2))
    }

    @Test
    fun `a locked phone is explained, and nothing is remembered`() = test {
        sayToPanel(PLACE_PHRASE)
        endNavigation(ActionResult.NeedsUnlock)
        assertEquals("speech: ${Answer.NeedsUnlock.text}", log.last())
        endSpeech()
        assertEquals(TurnState.Ended(Answer.NeedsUnlock, PLACE_PHRASE, screen = Screen.PANEL), state)
        assertFalse(state.keepsPanel)
        closePanel()
        assertEquals(TurnState.Idle, state)
        assertEquals(1, adapters.navigations.size)
        assertEquals("focus released", log.last())

        // Nothing was opened, so that leaving silences it.
        sayToPanel(PLACE_PHRASE)
        endNavigation(ActionResult.NeedsUnlock)
        closePanel()
        assertEquals("speech cancelled", log.last())
    }

    private fun TestScope.press() = send(TurnEvent.Assist(Screen.CAR))

    /** Presses the Voice Button and records from the car. */
    private fun TestScope.listenInCar() {
        adapters.records = true
        press()
        // Through all tries.
        if (carMicrophone.silent) advanceTimeBy(ALL_PAUSES)
        // None if listening was impossible.
        if (adapters.sounds.lastOrNull()?.answer?.isCompleted == false) endSound()
    }

    private fun TestScope.sayInCar(phrase: RecognitionResult) {
        listenInCar()
        recognize(phrase)
    }

    /** As after the previous Session has ended and AARE has closed its bar. */
    private fun TestScope.closeBar() {
        adapters.current.released.complete(Unit)
        send(TurnEvent.Hidden(Screen.CAR))
        assertEquals(TurnState.Idle, state)
        log.clear()
    }

    private val microphones get() = log.filter { it.endsWith("microphone") }
    private val spoken get() = log.filter { it.startsWith("speech: ") }.map { it.removePrefix("speech: ") }

    @Test
    fun `the Voice Button listens through the car alone`() = test {
        listenInCar()
        assertEquals(
            listOf("focus LISTENING", "recording", "car microphone", "sound heard", "car sound", "car sound ended"),
            log,
        )
        assertEquals(Screen.CAR, state.screen)
        assertFalse(state.keepsPanel)
        recognize(PHRASE)
        assertEquals(listOf(Answer.AskToRepeat.text), spoken)
        endSpeech()
        endSound()
        recognize(PHRASE)
        endSpeech()
        assertEquals(listOf("car microphone", "car microphone"), microphones)
        assertEquals(TurnState.Ended(Answer.NotUnderstood, PHRASE, screen = Screen.CAR), state)
    }

    @Test
    fun `the Voice Button and the stop control end a Session of any screen at once`() = test {
        for (screen in Screen.entries) for (stop in listOf(TurnEvent.Assist(Screen.CAR), TurnEvent.Cancel)) {
            val phases = listOf<TestScope.() -> Unit>({}, { endSound() }, { recognize(PHRASE) }, { endSpeech() })
            for (count in 1..phases.size) {
                send(TurnEvent.Listen(screen))
                phases.take(count).forEach { it() }
                log.clear()
                val holding = adapters.current
                send(stop)
                assertEquals(TurnState.Ended(Answer.Cancelled, screen = screen), state)
                // The start sound is a part of listening, which begins with the first and the last phase.
                val name = if (screen == Screen.CAR) "car sound" else "sound"
                val sound = if (count in listOf(1, 4)) listOf("$name cancelled") else listOf()
                assertEquals(listOf("focus released") + sound + "${holding.name} cancelled", log)
                val logged = log.size
                holding.released.complete(Unit)
                runCurrent()
                assertEquals(logged, log.size)
            }
        }
    }

    @Test
    fun `the assistant gesture ends a Session of the car and leaves no panel`() = test {
        press()
        send(TurnEvent.Assist(Screen.PANEL))
        assertEquals(TurnState.Ended(Answer.Cancelled, screen = Screen.CAR), state)
        assertFalse(state.keepsPanel)
    }

    @Test
    fun `opening OFFKA in the car listens, unless a Session is running`() = test {
        send(TurnEvent.Listen(Screen.MAIN))
        val running = state
        send(TurnEvent.Listen(Screen.CAR))
        assertEquals(running, state)
        send(TurnEvent.Cancel)
        send(TurnEvent.Listen(Screen.CAR))
        assertEquals(Screen.CAR, assertIs<TurnState.InSession>(state).screen)
    }

    @Test
    fun `leaving the car's screen or losing the car ends only the car's Session`() = test {
        listOf(TurnEvent.Hidden(Screen.CAR), TurnEvent.CarDisconnected).forEach { event ->
            press()
            send(event)
            assertEquals(TurnState.Idle, state)
            assertEquals(listOf("focus released", "car sound cancelled", "recording cancelled"), log.takeLast(3))
            adapters.current.released.complete(Unit)

            send(TurnEvent.Listen(Screen.PANEL))
            val during = state
            send(event)
            assertEquals(during, state)
            send(TurnEvent.Cancel)
            adapters.current.released.complete(Unit)
        }
    }

    @Test
    fun `the main screen shows a Session of the car, is left its result, and does not listen by itself`() = test {
        send(TurnEvent.Shown)
        press()
        val during = state
        send(TurnEvent.Shown)
        assertEquals(during, state)
        send(TurnEvent.Hidden(Screen.CAR))
        assertEquals(TurnState.Ended(Answer.Cancelled), state)
    }

    @Test
    fun `the car's last answer stays there, and the phone opened later shows its button and starts nothing`() = test {
        press()
        send(TurnEvent.Cancel)
        val carText = state.carText
        log.clear()
        repeat(2) {
            // Opened, and then turned.
            send(TurnEvent.Shown)
            assertEquals(TurnState.Idle, state.onMain)
            assertEquals(Answer.Cancelled, assertIs<TurnState.Ended>(state).answer)
            assertEquals(carText, state.carText)
        }
        assertEquals(emptyList(), log)
        // Nor does it come to the phone when the car's screen goes away.
        send(TurnEvent.Hidden(Screen.CAR))
        assertEquals(TurnState.Idle, state)
        adapters.current.released.complete(Unit)

        // The end of a Session that the open main screen has shown is shown there too.
        press()
        send(TurnEvent.Cancel)
        val ended = state
        assertEquals(ended, state.onMain)
        send(TurnEvent.Shown)
        assertEquals(ended, state)
    }

    @Test
    fun `a microphone missing in the car leaves the main screen its button, and a refusal there its explanation`() = test {
        send(TurnEvent.PermissionDenied(Screen.CAR))
        send(TurnEvent.Shown)
        assertEquals(TurnState.Idle, state.onMain)
        assertContains(state.carText, "dostępu do mikrofonu")
        send(TurnEvent.PermissionDenied(Screen.MAIN, canAskAgain = true))
        assertEquals(TurnState.PermissionMissing(Screen.MAIN, canAskAgain = true), state.onMain)

        send(TurnEvent.PermissionDenied(Screen.CAR))
        send(TurnEvent.Hidden(Screen.CAR))
        assertEquals(TurnState.Idle, state)
    }

    @Test
    fun `once the microphone is allowed, every text about it is gone from the main screen`() = test {
        Screen.entries.forEach { screen ->
            send(TurnEvent.PermissionDenied(screen))
            send(TurnEvent.MicrophoneAllowed)
            assertEquals(TurnState.Idle, state)
        }
        // As the car tells it, with the main screen open.
        send(TurnEvent.Shown)
        sayInCar(RecognitionResult.PermissionMissing)
        endSpeech()
        val answer = Answer.Fault(RecognitionResult.PermissionMissing)
        assertEquals(TurnState.Ended(answer, screen = Screen.CAR), state.onMain)
        send(TurnEvent.MicrophoneAllowed)
        assertEquals(TurnState.Idle, state.onMain)
        assertContains(state.carText, answer.text)
        send(TurnEvent.Hidden(Screen.CAR))

        sayInCar(RecognitionResult.PermissionMissing)
        endSpeech()
        send(TurnEvent.Hidden(Screen.CAR))
        assertEquals(TurnState.Ended(answer), state)
        send(TurnEvent.MicrophoneAllowed)
        assertEquals(TurnState.Idle, state)

        // Nothing else changes.
        send(TurnEvent.Listen(Screen.MAIN))
        val running = state
        send(TurnEvent.MicrophoneAllowed)
        assertEquals(running, state)
        send(TurnEvent.Cancel)
        send(TurnEvent.MicrophoneAllowed)
        assertEquals(TurnState.Ended(Answer.Cancelled), state)
    }

    /** Lets the car hear a place, and AARE answer [result]. */
    private fun TestScope.navigateInCar(result: ActionResult = ActionResult.Started) {
        sayInCar(PLACE_PHRASE)
        endNavigation(result)
    }

    /** As when the phone's main screen lies open in the car, with nothing going on. */
    private fun TestScope.openMain() {
        send(TurnEvent.Shown)
    }

    @Test
    fun `navigation in the car goes only through AARE, names the button, and then closes the bar`() = test {
        sayInCar(HOME_PHRASE)
        readHome(HomeResult.Saved(HOME))
        endNavigation()
        assertEquals(listOf("Otwieram trasę do domu. Dotknij przycisku Jedź na ekranie samochodu."), spoken)
        assertFalse(state.closesBar)
        endSpeech()
        assertEquals(
            TurnState.Ended(Answer.NavigatingInCar(Destination.Home), HOME_PHRASE, screen = Screen.CAR),
            state,
        )
        assertTrue(state.closesBar)
        closeBar()

        navigateInCar()
        assertEquals(listOf(Answer.NavigatingInCar(PLACE).text), spoken)
        endSpeech()
        assertTrue(state.closesBar)
        assertEquals(listOf(NavigationTarget.Point(HOME), NavigationTarget.Search("Krakowa")), carNavigation.targets)
        assertEquals(emptyList(), adapters.targets)
    }

    @Test
    fun `a Session on the phone never calls AARE, also while the car is connected`() = test {
        press()
        send(TurnEvent.Cancel)
        adapters.current.released.complete(Unit)
        listOf(Screen.MAIN, Screen.PANEL).forEach { screen ->
            send(TurnEvent.Listen(screen))
            endSound()
            recognize(PLACE_PHRASE)
            endNavigation()
            assertEquals("speech: ${Answer.Navigating(PLACE).text}", log.last())
            endSpeech()
            assertFalse(state.closesBar)
        }
        assertEquals(2, adapters.targets.size)
        assertEquals(emptyList(), carNavigation.targets)
    }

    @Test
    fun `in the car without a readable home AARE is not called`() = test {
        mapOf(
            HomeResult.NotSaved to Answer.HomeNotSaved,
            HomeResult.Unreadable to Answer.HomeUnreadable,
        ).forEach { (result, answer) ->
            sayInCar(HOME_PHRASE)
            readHome(result)
            assertEquals(listOf(answer.text), spoken)
            endSpeech()
            assertFalse(state.closesBar)
            closeBar()
        }
        assertEquals(emptyList(), carNavigation.targets)
    }

    @Test
    fun `leaving the car's screen before AARE is called opens nothing`() = test {
        sayInCar(HOME_PHRASE)
        send(TurnEvent.Hidden(Screen.CAR))
        assertEquals(TurnState.Idle, state)
        assertEquals("home cancelled", log.last())
        assertEquals(emptyList(), carNavigation.targets)
    }

    @Test
    fun `failures in the car are spoken without another try, and the bar stays`() = test {
        val reasons = listOf(FailureReason.NOT_CAR_ASSISTANT, FailureReason.CAR_REFUSED, FailureReason.CAR_SILENT)
        reasons.forEach { reason ->
            navigateInCar(ActionResult.Failed(reason))
            assertEquals(listOf(Answer.NavigationFailed(reason).text), spoken)
            endSpeech()
            assertEquals(TurnState.Ended(Answer.NavigationFailed(reason), PLACE_PHRASE, screen = Screen.CAR), state)
            assertFalse(state.closesBar)
            closeBar()
        }
        assertEquals(reasons.size, carNavigation.targets.size)
        assertEquals(emptyList(), adapters.targets)
    }

    @Test
    fun `the bar stays if the answer about the route could not be spoken`() = test {
        listOf(SpeechResult.VoiceMissing, SpeechResult.Failed).forEach { result ->
            navigateInCar()
            endSpeech(result)
            assertIs<Answer.NavigatingInCar>(assertIs<TurnState.Ended>(state).answer)
            assertFalse(state.closesBar)
            closeBar()
        }
        navigateInCar()
        adapters.losses.last()()
        runCurrent()
        assertIs<Answer.NavigatingInCar>(assertIs<TurnState.Ended>(state).answer)
        assertFalse(state.closesBar)
    }

    @Test
    fun `the answer finishes after AARE replaced OFFKA, before or after it replied`() = test {
        for (result in listOf(ActionResult.Started, ActionResult.Failed(FailureReason.CAR_SILENT))) {
            for (leftBeforeReply in listOf(true, false)) {
                sayInCar(PLACE_PHRASE)
                if (leftBeforeReply) send(TurnEvent.Hidden(Screen.CAR))
                endNavigation(result)
                if (!leftBeforeReply) send(TurnEvent.Hidden(Screen.CAR))
                assertEquals(Phase.SPEAKING, phase)
                assertEquals(1, spoken.size)
                endSpeech()
                assertEquals(TurnState.Idle, state)
                assertEquals("focus released", log.last())
                log.clear()
            }
        }
    }

    @Test
    fun `an answer finishing in the car is not cut off by the main screen, which is left the result`() = test {
        val opening = listOf<TestScope.() -> Unit>(
            // Already open below, or opened while the answer is being said.
            { openMain(); sayInCar(PLACE_PHRASE); send(TurnEvent.Hidden(Screen.CAR)) },
            { sayInCar(PLACE_PHRASE); send(TurnEvent.Hidden(Screen.CAR)); send(TurnEvent.Shown) },
        )
        opening.forEach { open ->
            open()
            endNavigation()
            // A rotation.
            send(TurnEvent.Shown)
            assertEquals(Phase.SPEAKING, phase)
            assertEquals(listOf(Answer.NavigatingInCar(PLACE).text), spoken)
            endSpeech()
            assertEquals(TurnState.Ended(Answer.NavigatingInCar(PLACE), PLACE_PHRASE), state)
            assertFalse(state.closesBar)
            send(TurnEvent.Hidden(Screen.MAIN))
            log.clear()
        }
        assertEquals(emptyList(), adapters.targets)
    }

    @Test
    fun `a press, the stop control and losing the car silence at once, also after OFFKA was replaced`() = test {
        val stops = listOf(TurnEvent.Assist(Screen.CAR), TurnEvent.Cancel, TurnEvent.CarDisconnected)
        for (stop in stops) for (replied in listOf(false, true)) for (main in listOf(false, true)) {
            for (left in listOf(false, true)) {
                if (main) openMain()
                sayInCar(PLACE_PHRASE)
                if (replied) endNavigation()
                if (left) send(TurnEvent.Hidden(Screen.CAR))
                val holding = adapters.current
                send(stop)
                assertEquals(listOf("focus released", "${holding.name} cancelled"), log.takeLast(2))
                val expected = when {
                    main && (left || stop == TurnEvent.CarDisconnected) -> TurnState.Ended(Answer.Cancelled)
                    left || stop == TurnEvent.CarDisconnected -> TurnState.Idle
                    else -> TurnState.Ended(Answer.Cancelled, screen = Screen.CAR)
                }
                assertEquals(expected, state, "$stop, replied $replied, main $main, left $left")
                holding.released.complete(Unit)
                send(TurnEvent.Hidden(Screen.CAR))
                send(TurnEvent.Hidden(Screen.MAIN))
            }
        }
    }

    @Test
    fun `losing the sound while home is read cancels and calls no navigation`() = test {
        listOf(Screen.CAR, Screen.MAIN).forEach { screen ->
            send(TurnEvent.Listen(screen))
            endSound()
            recognize(HOME_PHRASE)
            assertEquals(Phase.ACTING, phase)
            adapters.losses.last()()
            runCurrent()
            assertEquals(TurnState.Ended(Answer.Cancelled, screen = screen), state)
            assertEquals(listOf("focus released", "home cancelled"), log.takeLast(2))
            adapters.current.released.complete(Unit)
            runCurrent()
        }
        assertEquals(0, adapters.navigations.size)
    }

    @Test
    fun `losing the sound while AARE is asked does not hide its result`() = test {
        sayInCar(PLACE_PHRASE)
        adapters.losses.last()()
        runCurrent()
        assertEquals(Phase.ACTING, phase)
        adapters.focus = FocusResult.Refused
        endNavigation()
        assertEquals(
            TurnState.Ended(
                Answer.NavigatingInCar(PLACE), PLACE_PHRASE, SpeechNote.SPEECH_FAILED, screen = Screen.CAR,
            ),
            state,
        )
    }

    @Test
    fun `a microphone that is not allowed is explained aloud in the car, and a press silences that`() = test {
        carMicrophone.refuse(RecordingResult.PermissionMissing)
        listenInCar()
        val answer = Answer.Fault(RecognitionResult.PermissionMissing)
        assertEquals(listOf(answer.text), spoken)
        assertEquals(listOf("car microphone"), microphones)
        endSpeech()
        assertEquals(TurnState.Ended(answer, screen = Screen.CAR), state)

        listenInCar()
        press()
        assertEquals(TurnState.Ended(Answer.Cancelled, screen = Screen.CAR), state)
    }

    @Test
    fun `the phone takes over from a car without sound, and says so once with the answer`() = test {
        val taken = List(3) { "car microphone" } + "phone microphone"
        listOf(RecordingResult.Unavailable, RecordingResult.Stopped).forEach { refusal ->
            carMicrophone.refuse(refusal)
            listenInCar()
            assertEquals(taken, microphones)
            assertEquals(emptyList(), spoken, "nothing is said before listening")
            recognize(PHRASE)
            endSpeech()
            endSound()
            // From now on the car's has one try.
            assertEquals(taken + listOf("car microphone", "phone microphone"), microphones)
            recognize(PHRASE)
            assertEquals(listOf("$NOTICE ${Answer.AskToRepeat.text}", Answer.NotUnderstood.text), spoken)
            endSpeech()
            closeBar()

            navigateInCar()
            assertEquals(listOf("car microphone", "phone microphone"), microphones)
            assertEquals(listOf(Answer.NavigatingInCar(PLACE).text), spoken)
            endSpeech()
            closeBar()
            send(TurnEvent.CarDisconnected)
        }
    }

    @Test
    fun `the phone's sound sent in place of the car's is said once per drive`() = test {
        carMicrophone.phoneSupplied = true
        repeat(2) {
            navigateInCar()
            assertEquals(listOf("$NOTICE ${Answer.NavigatingInCar(PLACE).text}"), spoken)
            assertTrue(NOTICE in state.details)
            endSpeech()
            assertEquals(PhoneNotice.CAR, assertIs<TurnState.Ended>(state).phoneNotice)
            closeBar()

            navigateInCar()
            assertEquals(listOf(Answer.NavigatingInCar(PLACE).text), spoken)
            assertEquals(listOf("car microphone"), microphones)
            endSpeech()
            closeBar()
            send(TurnEvent.CarDisconnected)
        }
    }

    @Test
    fun `a notice that was not heard in full is given again`() = test {
        carMicrophone.phoneSupplied = true
        navigateInCar()
        press()
        closeBar()
        navigateInCar()
        assertEquals(listOf("$NOTICE ${Answer.NavigatingInCar(PLACE).text}"), spoken)
        endSpeech(SpeechResult.VoiceMissing)
        closeBar()
        navigateInCar()
        assertEquals(listOf("$NOTICE ${Answer.NavigatingInCar(PLACE).text}"), spoken)
    }

    @Test
    fun `without any microphone that is said, and not that the phone is used`() = test {
        carMicrophone.refuse()
        phoneMicrophone.refuse()
        listenInCar()
        assertEquals(List(3) { "car microphone" } + "phone microphone", microphones)
        assertEquals(listOf(NO_ANSWER), spoken)
        assertEquals(emptyList(), adapters.sounds, "no start sound")
    }

    @Test
    fun `a microphone closed from outside after sound cancels without trying the phone's`() = test {
        listenInCar()
        carMicrophone.end.complete(RecordingResult.Stopped)
        runCurrent()
        assertEquals(TurnState.Ended(Answer.Cancelled, screen = Screen.CAR), state)
        assertEquals(listOf("car microphone"), microphones)
        assertEquals(emptyList(), spoken)
        assertEquals("focus released", log.last())
    }

    @Test
    fun `a car microphone whose sound breaks off is tried again, with the start sound`() = test {
        listenInCar()
        assertEquals(Phase.LISTENING, phase)
        val broken = carMicrophone.end
        carMicrophone.end = CompletableDeferred()
        broken.complete(RecordingResult.Unavailable)
        runCurrent()
        assertEquals(Phase.STARTING, phase)
        assertEquals(1, carMicrophone.recordings)
        advanceTimeBy(501.milliseconds)
        assertEquals(2, carMicrophone.recordings)
        assertEquals(2, adapters.sounds.size)
        endSound()
        assertEquals(listOf("opening", "closed", "opening", "closed"), adapters.wayLog)
        recognize(PLACE_PHRASE)
        assertEquals(1, carNavigation.targets.size)
        assertEquals(emptyList(), spoken)
    }

    @Test
    fun `sound that always breaks off has three tries in all, and then the phone's`() = test {
        carMicrophone.script += listOf(
            Take(sound = false, RecordingResult.Stopped),
            Take(sound = true, RecordingResult.Unavailable),
            Take(sound = true, RecordingResult.Unavailable),
        )
        adapters.records = true
        press()
        advanceTimeBy(ALL_PAUSES)
        assertEquals(List(3) { "car microphone" } + "phone microphone", microphones)
        assertEquals(Phase.LISTENING, phase)
        endSound()
        recognize(PLACE_PHRASE)
        endNavigation()
        assertEquals(listOf("$NOTICE ${Answer.NavigatingInCar(PLACE).text}"), spoken)
    }

    @Test
    fun `the second listening works on its second try, after half a second`() = test {
        sayInCar(PHRASE)
        endSpeech()
        endSound()
        recognize(PLACE_PHRASE)
        endNavigation()
        endSpeech()
        closeBar()

        sayInCar(PHRASE)
        carMicrophone.script += Take(sound = false, RecordingResult.Unavailable)
        log.clear()
        val sounds = adapters.sounds.size
        endSpeech()
        advanceTimeBy(499.milliseconds)
        assertEquals(listOf("car microphone"), microphones)
        assertEquals(Phase.STARTING, phase)
        assertEquals(sounds, adapters.sounds.size)
        advanceTimeBy(2.milliseconds)
        assertEquals(listOf("car microphone", "car microphone"), microphones)
        assertEquals(sounds + 1, adapters.sounds.size)
        assertEquals(Phase.LISTENING, phase)
        endSound()
        recognize(PLACE_PHRASE)
        assertEquals(2, carNavigation.targets.size)
    }

    @Test
    fun `the third try comes a second after the second`() = test {
        carMicrophone.refuse()
        adapters.records = true
        press()
        advanceTimeBy(1499.milliseconds)
        assertEquals(2, carMicrophone.recordings)
        advanceTimeBy(2.milliseconds)
        assertEquals(3, carMicrophone.recordings)
    }

    @Test
    fun `any end during a pause between tries opens nothing any more`() = test {
        adapters.records = true
        carMicrophone.refuse()
        val ends = listOf<TestScope.() -> Unit>(
            { press() },
            { send(TurnEvent.Cancel) },
            { send(TurnEvent.Hidden(Screen.CAR)) },
            // AARE is gone.
            { send(TurnEvent.CarDisconnected) },
        )
        ends.forEach { end ->
            press()
            assertEquals(listOf("car microphone"), microphones)
            end()
            assertFalse(state is TurnState.InSession)
            adapters.current.released.complete(Unit)
            advanceTimeBy(5.seconds)
            assertEquals(listOf("car microphone"), microphones)
            assertEquals(emptyList(), spoken)
            log.clear()
        }
        assertEquals(emptyList(), adapters.sounds)
    }

    @Test
    fun `a phone that Android silences gives no start sound and no notice, only the message`() = test {
        carMicrophone.refuse()
        phoneMicrophone.script += Take(sound = true, RecordingResult.Unavailable, zeros = 32)
        listenInCar()
        assertEquals(listOf(NO_ANSWER), spoken)
        assertEquals(emptyList(), adapters.sounds)
        assertFalse(NOTICE in state.details)
        assertTrue(noted.any { it.startsWith("Phone microphone: unavailable, with only zeros") }, noted.toString())

        // Android does not say that it silences the microphone, which must not last for ever.
        phoneMicrophone.script += Take(sound = true, RecordingResult.SinkClosed, zeros = 200_000)
        endSpeech()
        closeBar()
        listenInCar()
        assertEquals(listOf(NO_ANSWER), spoken)
    }

    @Test
    fun `the message about the microphone shows no words recognized earlier`() = test {
        sayInCar(PHRASE)
        assertTrue(state.details.any { "Jaka jest pogoda" in it })
        carMicrophone.refuse()
        phoneMicrophone.refuse()
        endSpeech()
        advanceTimeBy(ALL_PAUSES)
        assertEquals(NO_ANSWER, spoken.last())
        assertEquals(NO_ANSWER, state.carText)
        endSpeech()
        assertEquals(NO_ANSWER, state.carText)
    }

    /** Presses the button and lets the car's microphone fail without sound as often as it is tried. */
    private fun TestScope.failInCar() {
        carMicrophone.refuse()
        listenInCar()
        send(TurnEvent.Cancel)
        closeBar()
    }

    /** How often the car's microphone is tried in the next Session if it stays silent. */
    private fun TestScope.triesOfCar(): Int {
        val before = carMicrophone.recordings
        failInCar()
        return carMicrophone.recordings - before
    }

    private fun carWorks() {
        carMicrophone.silent = false
        carMicrophone.end = CompletableDeferred()
    }

    @Test
    fun `after three failures the car's microphone has one try, until it works again`() = test {
        assertEquals(3, triesOfCar())
        assertEquals(1, triesOfCar())
        assertEquals(1, triesOfCar())
        carWorks()
        navigateInCar()
        assertEquals(listOf("car microphone"), microphones)
        endSpeech()
        closeBar()
        assertEquals(3, triesOfCar())
        assertEquals(1, triesOfCar())
    }

    @Test
    fun `a new connection to the car begins with three tries, and with late news of the old one none is lost`() = test {
        failInCar()
        send(TurnEvent.CarDisconnected)
        assertEquals(3, triesOfCar())

        // The same connection: what an ended Session reports late does not count.
        val ended = AdapterEvent.CarHeard(SessionId(1))
        send(ended)
        assertEquals(1, triesOfCar())
        send(TurnEvent.CarDisconnected)
        send(AdapterEvent.CarFailed(SessionId(1)))
        assertEquals(3, triesOfCar())
    }

    @Test
    fun `sound that the car's app takes from the phone does not show that the car's microphone works`() = test {
        failInCar()
        carWorks()
        carMicrophone.phoneSupplied = true
        navigateInCar()
        assertEquals(listOf("car microphone"), microphones)
        endSpeech()
        closeBar()
        carMicrophone.phoneSupplied = false
        assertEquals(1, triesOfCar())
    }

    @Test
    fun `the notice about the phone's sound is dropped if the next try gives the car's`() = test {
        carMicrophone.script += Take(sound = true, RecordingResult.Unavailable, phoneSupplied = true)
        adapters.records = true
        press()
        assertEquals(PhoneNotice.CAR, assertIs<TurnState.InSession>(state).phoneNotice)
        advanceTimeBy(ALL_PAUSES)
        endSound()
        recognize(PLACE_PHRASE)
        endNavigation()
        assertEquals(listOf(Answer.NavigatingInCar(PLACE).text), spoken)
    }

    @Test
    fun `one try that gives the car's sound and breaks off is worth the others`() = test {
        failInCar()
        carWorks()
        carMicrophone.script += Take(sound = true, RecordingResult.Unavailable)
        adapters.records = true
        press()
        advanceTimeBy(ALL_PAUSES)
        assertEquals(listOf("car microphone", "car microphone"), microphones)
        assertEquals(Phase.LISTENING, phase)
    }

    @Test
    fun `the phone's microphone is named if it was the one that failed, with its notice`() = test {
        carMicrophone.refuse()
        listenInCar()
        phoneMicrophone.end.complete(RecordingResult.Unavailable)
        runCurrent()
        assertEquals(listOf("$NOTICE Mikrofon jest niedostępny."), spoken)
        endSpeech()
        assertTrue(NOTICE in state.details)
        assertEquals("Mikrofon jest niedostępny.", state.displayText)
    }

    private fun cut(phrase: String) = RecognitionResult.Recognized(phrase, cutOff = true)

    private fun TestScope.askForCut(phrase: String, vararg contacts: Contact) {
        calling.contacts = contacts.toList()
        calling.sound = CompletableDeferred()
        log.clear()
        say(cut(phrase))
    }

    private fun TestScope.replyCut(phrase: String) {
        endSpeech()
        endSound()
        recognize(cut(phrase))
    }

    @Test
    fun `a call from a phrase that was cut off is asked about first`() = test {
        val question = "Zadzwonić do: Karola Nowak?"
        askForCut("Zadzwoń do Karoli", nowak)
        assertEquals(question, lastSpoken)
        reply("Tak")
        assertCalls("Karola Nowak", "111")
        assertEquals(emptyList(), calling.names, "who is meant was not asked")

        askForCut("Zadzwoń do Karoli", nowak)
        reply("Nie")
        assertEndsWithoutCall(Answer.NotCalling)

        askForCut("Zadzwoń do Karoli", nowak)
        reply("coś")
        assertEquals(question, lastSpoken)
        reply(null)
        assertEndsWithoutCall(Answer.NotCalling)

        // In the noise of a car each phrase may be cut off, also the answer.
        askForCut("Zadzwoń do Karoli", nowak)
        replyCut("Tak")
        assertCalls("Karola Nowak", "111")
    }

    @Test
    fun `a name that may be cut off is confirmed also when it is remembered, and is not itself remembered`() = test {
        calling.names = listOf(RememberedName("do", "Karoli", lis.reference))
        askForCut("Zadzwoń do Karoli", nowak, lis)
        assertEquals("Zadzwonić do: Karola Lis?", lastSpoken)
        reply("tak")
        assertCalls("Karola Lis", "222")

        calling.names = emptyList()
        askForCut("Zadzwoń do Karoli", nowak, lis)
        assertEquals("Do kogo: Karola Nowak czy Karola Lis?", lastSpoken)
        // Chosen in full.
        reply("Lis")
        confirmAndCall("Karola Lis", "222")
        assertEquals(emptyList(), calling.names)
    }

    @Test
    fun `an answer that was cut off is confirmed too, and one about the number does not tell whose it is`() = test {
        askFor("Zadzwoń do Karoli", nowak, lis)
        replyCut("Lis")
        assertEquals("Zadzwonić do: Karola Lis?", lastSpoken)
        reply("tak")
        assertCalls("Karola Lis", "222")

        val two = contact(1, "Karola Nowak", mobile("111"), PhoneNumber("999", NumberKind.Home))
        askForCut("Zadzwoń do Karoli", two)
        assertEquals("Na który numer: komórka czy dom?", lastSpoken)
        reply("dom")
        assertEquals("Zadzwonić do: Karola Nowak?", lastSpoken)
        reply("tak")
        assertCalls("Karola Nowak", "999")
    }

    @Test
    fun `an event from a phrase that was cut off is asked about first`() = test {
        val question = "Dodać: Dentysta, piątek 8 stycznia, od 10:00 do 11:00?"
        say(cut("Dodaj dentysta 8 stycznia o dziesiątej"))
        assertEquals(question, lastSpoken)
        assertEquals(emptyList(), calendars.added)
        assertFalse("entyst" in state.toString(), state.toString())
        reply("Tak, dodaj")
        val event = assertAdds("Dodane: Dentysta, piątek 8 stycznia, od 10:00 do 11:00.")
        assertEquals(hours("2027-01-08T10:00", "2027-01-08T11:00"), event.time)

        say(cut("Dodaj dentysta 8 stycznia o dziesiątej"))
        reply("nie")
        assertAddsNothing("Nie dodaję.")

        say(cut("Dodaj dentysta 8 stycznia o dziesiątej"))
        reply("coś")
        assertEquals(question, lastSpoken)
        reply(null)
        assertAddsNothing("Nie dodaję.")
    }

    @Test
    fun `an event completed by an answer is confirmed once if any part was cut off`() = test {
        say(cut("Dodaj wydarzenie na jutro"))
        reply("Kino")
        assertEquals("Dodać: Kino, poniedziałek 28 grudnia, cały dzień?", lastSpoken)
        replyCut("tak")
        assertAdds("Dodane: Kino, poniedziałek 28 grudnia, cały dzień. Bez przypomnienia, bo jest już za późno.")

        say(phrase("Dodaj wydarzenie na jutro"))
        replyCut("Kino")
        assertEquals("Dodać: Kino, poniedziałek 28 grudnia, cały dzień?", lastSpoken)
    }

    @Test
    fun `an event is added just as it was confirmed, unless its hour has passed meanwhile`() = test {
        say(cut("Dodaj obiad dziś o dwunastej"))
        assertEquals("Dodać: Obiad, niedziela 27 grudnia, od 12:00 do 13:00?", lastSpoken)
        now = now.plusMinutes(1)
        reply("tak")
        assertAddsNothing("Ta godzina już minęła.")
    }

    @Test
    fun `anything else is carried out although it was cut off`() = test {
        say(cut("Nawiguj do Krakowa"))
        assertEquals(1, adapters.navigations.size)
        endNavigation()
        endSpeech()
        say(cut("Zagraj album Kid A"))
        assertEquals(listOf("Kid A"), music.names)
    }

    @Test
    fun `a Session ended by returning has its end in the log, and events are written by their kind`() = test {
        say(HOME_PHRASE)
        readHome(HomeResult.Saved(HOME))
        endNavigation()
        send(TurnEvent.Hidden(Screen.MAIN))
        send(TurnEvent.Shown)
        assertTrue(noted.first().endsWith("started: asked to listen on the main screen"), noted.toString())
        assertEquals("Session ended: Idle", noted.last())
        assertFalse(noted.any { "=" in it || "(" in it }, noted.toString())
    }

    @Test
    fun `in the car a command has 12 seconds, and on the phone the recognizer decides`() = test {
        listenInCar()
        assertEquals(12.seconds, adapters.limits.last())
        send(TurnEvent.Cancel)
        adapters.current.released.complete(Unit)
        failFirstRound()
        assertEquals(null, adapters.limits.last())
        send(TurnEvent.Cancel)
        adapters.current.released.complete(Unit)
        // And neither has a start signal, which would let sound that breaks off be recognized.
        listenInHeadset()
        assertEquals(null, adapters.limits.last())
        assertEquals(listOf(true, false, false, false), adapters.signalled)
    }

    @Test
    fun `the log tells each try, the time to the focus and kinds of results, but no words`() = test {
        carMicrophone.script += Take(sound = false, RecordingResult.Unavailable, after = 2.seconds)
        adapters.records = true
        press()
        advanceTimeBy(3.seconds)
        endSound()
        recognize(RecognitionResult.Recognized("Nawiguj do Krakowa"))
        endNavigation()
        endSpeech()
        listOf(
            "Focus granted 0 ms after listening was asked for",
            "Car microphone, try 1 of 3: unavailable, without sound, after 2000 ms",
            "Car microphone, try 2 of 3: cancelled, with sound, after 500 ms",
            "Answer: NavigatingInCar",
            "Session ended: NavigatingInCar",
        ).forEach { assertTrue(it in noted, "$it in $noted") }
        assertFalse(noted.any { "rak" in it.lowercase() }, noted.toString())
    }

    @Test
    fun `the phone never tries the car's microphone`() = test {
        adapters.records = true
        listOf(Screen.MAIN, Screen.PANEL).forEach { screen ->
            send(TurnEvent.Listen(screen))
            endSound()
            send(TurnEvent.Cancel)
            adapters.current.released.complete(Unit)
            runCurrent()
        }
        assertEquals(listOf("phone microphone", "phone microphone"), microphones)
    }

    @Test
    fun `the car's screen is busy in every phase but listening through the host`() = test {
        assertFalse(state.busyInCar)
        adapters.recognizerReady = CompletableDeferred()
        listenInCar()
        assertTrue(state.busyInCar)
        adapters.recognizerReady.complete(Unit)
        runCurrent()
        assertFalse(state.busyInCar)
        endSound()
        progress(RecognitionProgress.PROCESSING)
        assertTrue(state.busyInCar)
        recognize(PLACE_PHRASE)
        assertTrue(state.busyInCar)
        endNavigation()
        assertTrue(state.busyInCar)
        endSpeech()
        assertFalse(state.busyInCar)
        closeBar()

        // Nothing but this keeps the bar open while OFFKA records from the phone itself.
        carMicrophone.refuse()
        listenInCar()
        progress(RecognitionProgress.LISTENING)
        assertTrue(state.busyInCar)
    }

    @Test
    fun `in the car the start sound waits for the microphone, the recognizer and the way to the speakers`() = test {
        adapters.records = true
        adapters.recognizerReady = CompletableDeferred()
        adapters.wayOpen = CompletableDeferred()
        press()
        assertEquals(listOf("opening"), adapters.wayLog, "at once, before the microphone gives sound")
        assertEquals("sound heard", log.last())
        adapters.recognizerReady.complete(Unit)
        runCurrent()
        assertEquals(emptyList(), adapters.sounds)
        assertEquals(Phase.STARTING, phase)

        adapters.wayOpen.complete(Unit)
        runCurrent()
        assertEquals("car sound", log.last())
        assertEquals(Phase.LISTENING, phase)
        assertEquals(listOf("opening"), adapters.wayLog, "kept open during the sound")
        endSound()
        assertEquals(listOf("opening", "closed"), adapters.wayLog)
        assertEquals(1, adapters.recognitions.size)
    }

    @Test
    fun `in the car the start sound comes again each time OFFKA listens`() = test {
        optionsStore.options = Options(soundAfterAnswer = false, startSound = false, spokenAnswers = false)
        listenInCar()
        recognize(PHRASE)
        assertEquals(1, adapters.sounds.size)
        endSpeech()
        assertEquals(2, adapters.sounds.size)
        assertEquals(Phase.LISTENING, phase)
        endSound()
        assertEquals(listOf("opening", "closed", "opening", "closed"), adapters.wayLog)
    }

    @Test
    fun `OFFKA listens in the car even if the sound or the way to the speakers fails`() = test {
        adapters.wayPossible = false
        press()
        assertEquals(listOf("opening"), adapters.wayLog)
        endSound(SoundResult.Failed)
        assertEquals(Phase.LISTENING, phase)
        recognize(PLACE_PHRASE)
        assertEquals(1, carNavigation.targets.size)
    }

    @Test
    fun `the start sound in the car comes once, after the phone has taken over`() = test {
        carMicrophone.refuse()
        adapters.records = true
        press()
        advanceTimeBy(ALL_PAUSES)
        assertEquals(listOf("car microphone", "phone microphone", "sound heard", "car sound"), log.takeLast(4))
        assertEquals(1, adapters.sounds.size)
    }

    @Test
    fun `without a chance to listen in the car there is no start sound, only the reason`() = test {
        adapters.recognizerReady = CompletableDeferred()
        listOf(
            RecognitionResult.PermissionMissing,
            RecognitionResult.RecognizerMissing,
            RecognitionResult.PolishMissing,
            RecognitionResult.MicrophoneUnavailable,
            RecognitionResult.Failed,
        ).forEach { fault ->
            press()
            recognize(fault)
            val answer = when (fault) {
                RecognitionResult.MicrophoneUnavailable -> Answer.CarMicrophoneSilent
                else -> Answer.Fault(fault)
            }
            assertEquals(answer.text, spoken.last())
            assertEquals(listOf("opening", "closed"), adapters.wayLog, "closed before the answer")
            endSpeech()
            adapters.wayLog.clear()
        }
        assertEquals(emptyList(), adapters.sounds)
    }

    @Test
    fun `any end before the start sound in the car stops everything, and no sound follows`() = test {
        adapters.records = true
        val ends = listOf<TestScope.() -> Unit>(
            { press() },
            { send(TurnEvent.Cancel) },
            { send(TurnEvent.Hidden(Screen.CAR)) },
            { send(TurnEvent.CarDisconnected) },
            { adapters.losses.last()(); runCurrent() },
        )
        ends.forEach { end ->
            adapters.wayOpen = CompletableDeferred()
            press()
            end()
            assertEquals(listOf("opening", "closed"), adapters.wayLog)
            adapters.wayOpen.complete(Unit)
            adapters.current.released.complete(Unit)
            runCurrent()
            assertEquals("recording cancelled", log.last())
            adapters.wayLog.clear()
        }
        assertEquals(emptyList(), adapters.sounds)
    }

    @Test
    fun `a start sound that is cut short ends the way to the car's speakers too`() = test {
        press()
        adapters.signal.cancel()
        runCurrent()
        assertEquals(listOf("opening", "closed"), adapters.wayLog)
        assertEquals(Phase.LISTENING, phase)
    }

    @Test
    fun `the car waits for a headset whose connection is still being closed`() = test {
        listenInHeadset()
        headset.closed = CompletableDeferred()
        send(TurnEvent.Cancel)
        adapters.current.released.complete(Unit)
        runCurrent()
        log.clear()
        press()
        assertEquals(emptyList(), adapters.wayLog)
        assertFalse("recording" in log, log.toString())
        assertEquals(emptyList(), microphones)

        headset.closed.complete(Unit)
        runCurrent()
        assertEquals(listOf("opening"), adapters.wayLog)
        assertEquals(listOf("car microphone"), microphones)
    }

    @Test
    fun `on the phone and with a headset the way to the car is never opened`() = test {
        failFirstRound()
        send(TurnEvent.Cancel)
        adapters.current.released.complete(Unit)
        listenInHeadset()
        assertEquals(emptyList(), adapters.wayLog)
        assertFalse(log.any { it.startsWith("car sound") })
    }

    private fun TestScope.pressHeadset() = send(TurnEvent.Assist(Screen.PANEL, fromHeadset = true))

    private fun TestScope.answerHeadset(result: HeadsetResult = HeadsetResult.Open) {
        headset.openings.last().complete(result)
        runCurrent()
    }

    private fun TestScope.listenInHeadset(result: HeadsetResult = HeadsetResult.Open) {
        adapters.records = true
        pressHeadset()
        answerHeadset(result)
        // None if the phone's microphone, used instead, gives no sound.
        if (adapters.sounds.lastOrNull()?.answer?.isCompleted == false) endSound()
    }

    @Test
    fun `a headset is opened before the start sound, recorded, and closed before each answer`() = test {
        optionsStore.options = Options(soundAfterAnswer = false, startSound = false, spokenAnswers = false)
        listenInHeadset()
        assertEquals(
            listOf(
                "focus LISTENING", "headset opening", "sound in headset", "sound ended",
                "recording", "headset microphone", "sound heard",
            ),
            log,
        )
        log.clear()
        progress(RecognitionProgress.LISTENING)
        assertTrue(headset.open)
        progress(RecognitionProgress.PROCESSING)
        assertEquals(listOf("headset closed"), log)
        recognize(PHRASE)
        assertEquals(listOf(Answer.AskToRepeat.text), spoken)
        log.clear()
        endSpeech()

        // Asked to repeat, it is opened again. This time the end of the recording is not reported first.
        answerHeadset()
        endSound()
        recognize(PHRASE)
        assertEquals(
            listOf(
                "speech ended", "focus LISTENING", "headset opening", "sound in headset", "sound ended", "recording",
                "headset microphone", "sound heard", "recording ended", "headset closed", "focus SPEAKING",
                "speech: ${Answer.NotUnderstood.text}",
            ),
            log,
        )
        endSpeech()
        assertEquals(TurnState.Ended(Answer.NotUnderstood, PHRASE, screen = Screen.PANEL), state)
        assertFalse(state.keepsPanel)
        assertEquals(1, log.count { it == "headset closed" })
    }

    /** Its connection stays for a while after [FakeHeadset.close]. */
    private fun closeSlowly() {
        headset.closed = CompletableDeferred()
    }

    private fun TestScope.finishClosing() {
        headset.closed.complete(Unit)
        runCurrent()
    }

    @Test
    fun `music and players wait until the headset's connection is gone`() = test {
        fun done() = log.filter { it.startsWith("playback") || it == "music" || it == "focus released" }
        mapOf(
            phraseFor(PlaybackAction.PAUSE) to listOf("playback PAUSE"),
            phraseFor(PlaybackAction.NEXT) to listOf("playback NEXT"),
            // The sound is given back first.
            phraseFor(PlaybackAction.RESUME) to listOf("focus released", "playback RESUME"),
            MUSIC_PHRASE to listOf("focus released", "music"),
        ).forEach { (phrase, expected) ->
            log.clear()
            listenInHeadset()
            closeSlowly()
            recognize(phrase)
            assertEquals(Phase.ACTING, phase)
            assertEquals(emptyList(), done())
            finishClosing()
            assertEquals(expected, done())
            if (phrase == MUSIC_PHRASE) endMusic() else endPlayback()
            closePanel()
        }
    }

    @Test
    fun `the end of a Session is shown at once, and music follows when the headset can play it`() = test {
        listenInHeadset()
        closeSlowly()
        pressHeadset()
        assertEquals(TurnState.Ended(Answer.Cancelled, screen = Screen.PANEL), state)
        assertFalse("focus released" in log)
        // Asked for again, as by leaving, it is still given back once.
        closePanel()
        finishClosing()
        assertEquals(1, log.count { it == "focus released" })
    }

    @Test
    fun `a new Session is not hit by the late release of the last, and keeps its noted player`() = test {
        listenInHeadset()
        closeSlowly()
        send(TurnEvent.Cancel)
        adapters.current.released.complete(Unit)
        val noted = playback.notedAfter.size
        log.clear()

        // Neither the start sound nor the phone's microphone comes before the headset is gone.
        send(TurnEvent.Assist(Screen.PANEL))
        assertEquals(listOf("focus LISTENING"), log)
        // Its player is still paused by the last Session, and would not be found playing.
        assertEquals(noted, playback.notedAfter.size)
        finishClosing()
        assertEquals(listOf("focus LISTENING", "recording", "phone microphone", "sound"), log)

        send(TurnEvent.Cancel)
        assertEquals(1, log.count { it == "focus released" })
        adapters.current.released.complete(Unit)
        send(TurnEvent.Assist(Screen.PANEL))
        assertEquals(noted + 1, playback.notedAfter.size)
    }

    @Test
    fun `a new Session that does not get the sound still gives back what the last one held`() = test {
        listenInHeadset()
        closeSlowly()
        send(TurnEvent.Cancel)
        adapters.focus = FocusResult.Refused
        send(TurnEvent.Assist(Screen.PANEL))
        assertEquals(Answer.SoundInUse, assertIs<TurnState.Ended>(state).answer)
        finishClosing()
        assertEquals(1, log.count { it == "focus released" })
    }

    @Test
    fun `an answer waits until the headset can play it`() = test {
        listenInHeadset()
        headset.closed = CompletableDeferred()
        recognize(PHRASE)
        assertEquals(emptyList(), spoken)
        headset.closed.complete(Unit)
        runCurrent()
        assertEquals(listOf(Answer.AskToRepeat.text), spoken)
    }

    @Test
    fun `no headset is left open, and it is closed before the sound is released, whatever ends the Session`() = test {
        val ends = listOf<TestScope.() -> Unit>(
            { pressHeadset() },
            { send(TurnEvent.Cancel) },
            { closePanel() },
            { send(TurnEvent.PermissionDenied(Screen.PANEL)) },
            { adapters.losses.last()(); runCurrent() },
        )
        val phases = listOf<TestScope.() -> Unit>({ answerHeadset() }, { endSound() })
        for (end in ends) for (count in 0..phases.size) {
            adapters.records = true
            pressHeadset()
            phases.take(count).forEach { it() }
            assertTrue(headset.open)
            log.clear()
            end()
            assertFalse(state is TurnState.InSession)
            assertFalse(headset.open)
            assertEquals(listOf("headset closed", "focus released"), log.take(2))
            if (count > 0) adapters.current.released.complete(Unit)
            closePanel()
        }
    }

    @Test
    fun `no headset is left open after any result of recognition`() = test {
        listOf(
            PHRASE,
            PLACE_PHRASE,
            RecognitionResult.NothingHeard,
            RecognitionResult.Stopped,
            RecognitionResult.PermissionMissing,
            RecognitionResult.MicrophoneUnavailable,
            RecognitionResult.RecognizerMissing,
            RecognitionResult.PolishMissing,
            RecognitionResult.Failed,
        ).forEach { result ->
            listenInHeadset()
            recognize(result)
            assertFalse(headset.open, "$result")
            closePanel()
            adapters.current.released.complete(Unit)
            runCurrent()
            assertEquals(TurnState.Idle, state)
        }
    }

    @Test
    fun `the button ends the Session while listening, by closing the connection, and while speaking`() = test {
        listenInHeadset()
        headset.microphone.end.complete(RecordingResult.Stopped)
        runCurrent()
        assertEquals(TurnState.Ended(Answer.Cancelled, screen = Screen.PANEL), state)
        assertFalse(state.keepsPanel)
        assertEquals(listOf("headset microphone"), microphones)
        assertEquals(emptyList(), spoken)

        headset.microphone.end = CompletableDeferred()
        listenInHeadset()
        recognize(PHRASE)
        assertEquals(Phase.SPEAKING, phase)
        pressHeadset()
        assertEquals(TurnState.Ended(Answer.Cancelled, screen = Screen.PANEL), state)
        assertFalse(state.keepsPanel)
    }

    @Test
    fun `without the permission for the headset the phone listens, which is said with the next answer`() = test {
        optionsStore.options = Options(soundAfterAnswer = false)
        // Unlike in the car, in every Session.
        repeat(2) {
            log.clear()
            listenInHeadset(HeadsetResult.NotAllowed)
            assertEquals("sound", log.single { it.startsWith("sound") && it !in SOUND_EVENTS })
            assertEquals("phone microphone", microphones.last())
            assertEquals(emptyList(), spoken)
            recognize(PHRASE)
            assertTrue(NOT_ALLOWED_NOTICE in state.details)
            assertFalse(phoneMicrophone.isRecording)
            val before = adapters.sounds.size
            endSpeech()
            assertEquals(before + 1, adapters.sounds.size)
            // The rest of the Session stays with the phone, and the notice is not repeated.
            endSound()
            assertEquals(1, log.count { it == "headset opening" })
            recognize(PHRASE)
            assertEquals(listOf("$NOT_ALLOWED_NOTICE ${Answer.AskToRepeat.text}", Answer.NotUnderstood.text), spoken)
            endSpeech()
            closePanel()
        }
    }

    @Test
    fun `without the permission a phone that gives no sound either is not said to be listening`() = test {
        phoneMicrophone.refuse()
        listenInHeadset(HeadsetResult.NotAllowed)
        assertEquals(listOf("Mikrofon jest niedostępny."), spoken)
    }

    @Test
    fun `that the phone listens is told once it gives sound, also if the recognizer fails, and not if it breaks`() =
        test {
            mapOf(
                RecognitionResult.Failed to "$NOT_ALLOWED_NOTICE Nie udało się rozpoznać mowy.",
                RecognitionResult.MicrophoneUnavailable to "Mikrofon jest niedostępny.",
            ).forEach { (result, said) ->
                log.clear()
                listenInHeadset(HeadsetResult.NotAllowed)
                recognize(result)
                assertEquals(listOf(said), spoken)
                closePanel()
                adapters.current.released.complete(Unit)
                runCurrent()
            }
            // Only the zeros of a microphone that Android silences.
            log.clear()
            phoneMicrophone.script += Take(sound = true, RecordingResult.Unavailable, zeros = 2, after = 1.seconds)
            listenInHeadset(HeadsetResult.NotAllowed)
            recognize(RecognitionResult.Failed)
            assertEquals(listOf("Nie udało się rozpoznać mowy."), spoken)
        }

    @Test
    fun `an ordinary Session on the phone has no notice`() = test {
        adapters.records = true
        send(TurnEvent.Assist(Screen.PANEL))
        endSound()
        recognize(PHRASE)
        assertEquals(listOf(Answer.AskToRepeat.text), spoken)
    }

    @Test
    fun `a quiet prepared phone starts the sound at speech end without another read`() = test {
        adapters.records = true
        phoneMicrophone.silent = true
        send(TurnEvent.Listen(Screen.MAIN))
        // As from a microphone that does not run yet.
        phoneMicrophone.give(0, 0)
        advanceTimeBy(1.seconds)
        assertEquals(listOf("focus LISTENING", "recording", "phone microphone"), log)
        phoneMicrophone.give(0, 1)
        runCurrent()
        assertEquals("sound", log.last())
        assertTrue("Phone microphone: first sound after 1000 ms" in noted, noted.toString())
        endSound()
        recognize(PHRASE)
        phoneMicrophone.give(0, 0)
        runCurrent()
        assertEquals(1, adapters.sounds.size)
        log.clear()

        endSpeech()
        assertEquals(2, phoneMicrophone.recordings)
        assertEquals(1, log.count { it == "sound" })
        assertEquals(2, adapters.sounds.size)
    }

    @Test
    fun `on the phone nothing until the end of the start sound is recognized, and all that follows is`() = test {
        mapOf(SoundResult.Played to "played", SoundResult.Failed to "not possible").forEach { (result, name) ->
            adapters.recognized.clear()
            send(TurnEvent.Listen(Screen.PANEL))
            assertTrue(phoneMicrophone.give(2, 2))
            runCurrent()
            assertTrue(phoneMicrophone.give(3, 3))
            endSound(result)
            advanceTimeBy(1.milliseconds)
            assertTrue(phoneMicrophone.give(4, 0))
            assertTrue(phoneMicrophone.give(0, 0))
            assertTrue(phoneMicrophone.give(5, 5))
            runCurrent()
            assertEquals(listOf<Byte>(4, 0, 0, 0, 5, 5), adapters.recognized, name)
            send(TurnEvent.Cancel)
            adapters.current.released.complete(Unit)
            runCurrent()
        }
    }

    @Test
    fun `a phone's microphone that does not run gives no start sound, and that is said`() = test {
        listOf(
            Take(sound = false, RecordingResult.Unavailable),
            Take(sound = true, RecordingResult.Unavailable, zeros = 32_000),
            // Given up after two seconds of only zeros, although Android does not say that it silences OFFKA.
            Take(sound = true, RecordingResult.Stopped, zeros = 64_000),
        ).forEach { take ->
            log.clear()
            phoneMicrophone.script += take
            send(TurnEvent.Listen(Screen.MAIN))
            assertEquals(listOf("Mikrofon jest niedostępny."), spoken)
            endSpeech()
            assertEquals(emptyList(), adapters.sounds)
        }
    }

    @Test
    fun `on the phone and in a headset OFFKA shows that it listens from the end of the start sound`() = test {
        listOf(false, true).forEach { inHeadset ->
            if (inHeadset) pressHeadset() else send(TurnEvent.Listen(Screen.PANEL))
            if (inHeadset) answerHeadset()
            assertEquals("Przygotowuję słuchanie…", state.displayText)
            // The recognizer is not ready yet.
            endSound()
            assertEquals("Słucham", state.displayText)
            progress(RecognitionProgress.PROCESSING)
            send(TurnEvent.Cancel)
            adapters.current.released.complete(Unit)
            runCurrent()
            closePanel()
        }
    }

    @Test
    fun `a start sound whose end is told late does not show listening again`() = test {
        send(TurnEvent.Listen(Screen.MAIN))
        // Its end and the end of listening come at the same moment.
        adapters.sounds.last().answer.complete(SoundResult.Played)
        progress(RecognitionProgress.PROCESSING)
        runCurrent()
        assertEquals(Phase.PROCESSING, phase)
    }

    @Test
    fun `on the phone a cancel or a microphone that breaks silences the start sound at once`() = test {
        adapters.records = true
        send(TurnEvent.Listen(Screen.MAIN))
        log.clear()
        send(TurnEvent.Cancel)
        assertEquals(listOf("focus released", "sound cancelled", "recording cancelled"), log)
        assertFalse(phoneMicrophone.isRecording)
        adapters.current.released.complete(Unit)

        send(TurnEvent.Listen(Screen.MAIN))
        log.clear()
        phoneMicrophone.end.complete(RecordingResult.Unavailable)
        runCurrent()
        assertEquals("sound cancelled", log.first())
        assertEquals(listOf("Mikrofon jest niedostępny."), spoken)
    }

    private fun TestScope.assertHeadsetSilent() {
        assertEquals("Mikrofon słuchawek nie działa. Spróbuj jeszcze raz.", spoken.last())
        assertFalse(headset.open)
        endSpeech()
        assertEquals(Answer.HeadsetMicrophoneSilent, assertIs<TurnState.Ended>(state).answer)
        assertFalse(state.keepsPanel)
        assertEquals("focus released", log.last())
        assertFalse("phone microphone" in log, log.toString())
    }

    @Test
    fun `a headset whose microphone does not start ends the Session without the phone or a start sound`() = test {
        adapters.records = true
        pressHeadset()
        assertFalse("sound in headset" in log)
        assertEquals("Przygotowuję słuchanie…", state.displayText)
        answerHeadset(HeadsetResult.Unavailable)
        assertHeadsetSilent()
        assertEquals(emptyList(), adapters.sounds)
        assertEquals(emptyList(), adapters.recognitions)
    }

    @Test
    fun `after a question the headset is opened in the same way, and may fail in the same way`() = test {
        listenInHeadset()
        recognize(PHRASE)
        endSpeech()
        assertEquals(2, headset.openings.size)
        answerHeadset(HeadsetResult.Unavailable)
        assertHeadsetSilent()
        assertEquals(1, adapters.sounds.size)
    }

    @Test
    fun `a headset whose recording breaks after the start sound does not give way to the phone`() = test {
        headset.microphone.refuse()
        listenInHeadset()
        assertHeadsetSilent()
    }

    @Test
    fun `a press that ends the waiting for the headset ends the Session without a word`() = test {
        pressHeadset()
        answerHeadset(HeadsetResult.Stopped)
        assertEquals(TurnState.Ended(Answer.Cancelled, screen = Screen.PANEL), state)
        assertEquals(emptyList(), spoken)
        assertEquals(emptyList(), adapters.sounds)
        assertFalse(headset.open)
        assertEquals("focus released", log.last())
    }

    @Test
    fun `without the permission for the microphone the headset leads to the explanation`() = test {
        pressHeadset()
        answerHeadset(HeadsetResult.MicrophoneNotAllowed)
        assertEquals(TurnState.PermissionMissing(Screen.PANEL, canAskAgain = true), state)
        assertEquals("focus released", log.last())
    }

    @Test
    fun `the notices of the headset and of the car do not replace each other`() = test {
        listenInHeadset(HeadsetResult.NotAllowed)
        recognize(PLACE_PHRASE)
        endNavigation()
        assertEquals(listOf("$NOT_ALLOWED_NOTICE ${Answer.Navigating(PLACE).text}"), spoken)
        endSpeech()
        closePanel()
        log.clear()
        carMicrophone.refuse()
        navigateInCar()
        assertEquals(listOf("$NOTICE ${Answer.NavigatingInCar(PLACE).text}"), spoken)
    }

    @Test
    fun `only a Session started by the headset uses it`() = test {
        adapters.records = true
        listOf(
            TurnEvent.Assist(Screen.PANEL),
            TurnEvent.Listen(Screen.PANEL),
            TurnEvent.Assist(Screen.CAR),
            TurnEvent.Listen(Screen.MAIN),
        ).forEach { event ->
            send(event)
            endSound()
            send(TurnEvent.Cancel)
            adapters.current.released.complete(Unit)
            runCurrent()
        }
        assertEquals(listOf("phone microphone", "phone microphone", "car microphone", "phone microphone"), microphones)
        assertTrue(log.none { "headset" in it })
    }

    @Test
    fun `a headset is not opened when the sound is in use`() = test {
        adapters.focus = FocusResult.Refused
        pressHeadset()
        assertEquals(Answer.SoundInUse, assertIs<TurnState.Ended>(state).answer)
        assertTrue(log.none { "headset" in it })
    }

    private fun phraseFor(action: PlaybackAction) = RecognitionResult.Recognized(
        when (action) {
            PlaybackAction.PAUSE -> "Pauza"
            PlaybackAction.RESUME -> "Wznów"
            PlaybackAction.NEXT -> "Następny utwór"
            PlaybackAction.PREVIOUS -> "Poprzedni"
        },
    )

    private fun TestScope.endPlayback(result: ActionResult = ActionResult.Started) {
        playback.calls.last().answer.complete(result)
        runCurrent()
    }

    @Test
    fun `the player is noted once per Session, before the sound is taken`() = test {
        failFirstRound()
        endSound()
        recognize(phraseFor(PlaybackAction.PAUSE))
        assertEquals(listOf(emptyList<String>()), playback.notedAfter)
        assertEquals("focus LISTENING", log.first())
        assertEquals(listOf(PlaybackAction.PAUSE), playback.actions)
        endPlayback()
        assertEquals(TurnState.Ended(Answer.PlaybackDone(PlaybackAction.PAUSE), phraseFor(PlaybackAction.PAUSE)), state)

        val before = log.toList()
        send(TurnEvent.Listen(Screen.MAIN))
        assertEquals(listOf(emptyList(), before), playback.notedAfter)
    }

    @Test
    fun `a playback command that worked is only shown, and the sound is released after it`() = test {
        PlaybackAction.entries.filter { it != PlaybackAction.RESUME }.forEach { action ->
            log.clear()
            say(phraseFor(action))
            assertEquals(Phase.ACTING, phase)
            endPlayback()
            // Otherwise a player that OFFKA kept paused would go on after the release.
            val stopping = listOf("focus STOPPING_OTHERS").filter { action == PlaybackAction.PAUSE }
            assertEquals(listOf("playback $action", "playback ended") + stopping + "focus released", log.drop(5))
            assertEquals(TurnState.Ended(Answer.PlaybackDone(action), phraseFor(action)), state)
        }
        assertEquals(0, adapters.speeches.size)
    }

    @Test
    fun `resuming releases the sound first and takes it again only to report a failure`() = test {
        say(phraseFor(PlaybackAction.RESUME))
        assertEquals(listOf("focus released", "playback RESUME"), log.drop(5))
        assertEquals(Phase.ACTING, phase)
        endPlayback()
        assertFalse("focus SPEAKING" in log)
        assertEquals(
            TurnState.Ended(Answer.PlaybackDone(PlaybackAction.RESUME), phraseFor(PlaybackAction.RESUME)),
            state,
        )

        log.clear()
        say(phraseFor(PlaybackAction.RESUME))
        endPlayback(ActionResult.Failed(FailureReason.NOT_RESUMED))
        endSpeech()
        assertEquals(
            listOf(
                "focus released", "playback RESUME", "playback ended",
                "focus SPEAKING", "speech: Nie udało się wznowić odtwarzania.", "speech ended", "focus released",
            ),
            log.drop(5),
        )
    }

    @Test
    fun `late news of the sound lost does not cancel resuming`() = test {
        say(phraseFor(PlaybackAction.RESUME))
        adapters.losses.last()()
        runCurrent()
        assertEquals(Phase.ACTING, phase)
        endPlayback()
        assertEquals(Answer.PlaybackDone(PlaybackAction.RESUME), assertIs<TurnState.Ended>(state).answer)
    }

    @Test
    fun `a failure to resume is shown if the sound is refused or taken`() = test {
        val ended = TurnState.Ended(
            Answer.PlaybackFailed(FailureReason.NOT_RESUMED),
            phraseFor(PlaybackAction.RESUME),
            SpeechNote.SPEECH_FAILED,
        )
        say(phraseFor(PlaybackAction.RESUME))
        adapters.focus = FocusResult.Refused
        endPlayback(ActionResult.Failed(FailureReason.NOT_RESUMED))
        assertEquals(ended, state)

        adapters.focus = FocusResult.Granted
        say(phraseFor(PlaybackAction.RESUME))
        endPlayback(ActionResult.Failed(FailureReason.NOT_RESUMED))
        adapters.losses.last()()
        runCurrent()
        assertEquals(ended, state)
    }

    @Test
    fun `every playback failure is spoken and ends the Session`() = test {
        listOf(
            FailureReason.NO_NOTIFICATION_ACCESS, FailureReason.NOTHING_PLAYING, FailureReason.NOT_SUPPORTED,
        ).forEach { reason ->
            log.clear()
            say(phraseFor(PlaybackAction.NEXT))
            endPlayback(ActionResult.Failed(reason))
            val answer = Answer.PlaybackFailed(reason)
            assertEquals(listOf(answer.text), spoken)
            endSpeech()
            assertEquals(TurnState.Ended(answer, phraseFor(PlaybackAction.NEXT)), state)
            assertEquals("focus released", log.last())
        }
    }

    @Test
    fun `what is playing is read from the noted player and spoken, then the music goes on`() = test {
        playback.reading = PlaybackReading.Playing("Dziwny jest ten świat", "Czesław Niemen")
        say(phrase("Co gra?"))
        assertEquals(1, playback.reads)
        assertEquals(Phase.SPEAKING, phase)
        assertEquals(listOf("nowPlaying", "focus SPEAKING", "speech: Dziwny jest ten świat, Czesław Niemen."), log.drop(5))
        assertFalse("Dziwny" in state.toString() || "Niemen" in state.toString(), state.toString())
        assertEquals("Dziwny jest ten świat, Czesław Niemen.", assertIs<TurnState.InSession>(state).displayText)
        endSpeech()
        assertEquals("focus released", log.last())
        assertEquals(emptyList(), playback.actions)
        assertEquals(emptyList(), music.calls)
        assertEquals(
            TurnState.Ended(
                Answer.PlayingDone,
                phrase("Co gra?"),
            ),
            state,
        )
        assertEquals("Muzyka gra dalej.", state.displayText)
        assertFalse("Dziwny" in state.toString() || "Niemen" in state.toString(), state.toString())
        assertTrue("Session ended: Playing" in noted, noted.toString())
    }

    @Test
    fun `the artist alone is answered, and a missing title or artist is handled`() = test {
        playback.reading = PlaybackReading.Playing("Dziwny jest ten świat", "Czesław Niemen")
        listOf("Kto to śpiewa?", "Kto to gra?", "Kto to jest za wykonawcą?").forEach {
            answerPlaying(it, "Czesław Niemen.")
        }

        playback.reading = PlaybackReading.Playing("Dziwny jest ten świat", null)
        answerPlaying("Kto to śpiewa?", "Wykonawcy nie znam.")
        answerPlaying("Co gra?", "Dziwny jest ten świat. Wykonawcy nie znam.")

        playback.reading = PlaybackReading.Playing(null, "Czesław Niemen")
        answerPlaying("Co gra?", "Czesław Niemen.")

        playback.reading = PlaybackReading.Playing(null, null)
        answerPlaying("Co gra?", "Odtwarzacz nie podaje tytułu.")
        assertEquals("focus released", log.last())
        assertEquals(emptyList(), playback.actions)
    }

    @Test
    fun `nothing playing or a closed player says so`() = test {
        playback.reading = PlaybackReading.Failed(FailureReason.NOTHING_PLAYING)
        answer("Co gra?", "Nic teraz nie gra.")
        answer("Kto to śpiewa?", "Nic teraz nie gra.")
        assertEquals(2, playback.reads)
        assertEquals(emptyList(), playback.actions)
    }

    @Test
    fun `without access to notifications nothing is read and playback's answer is said`() = test {
        playback.reading = PlaybackReading.Failed(FailureReason.NO_NOTIFICATION_ACCESS)
        answer("Co gra?", Answer.PlaybackFailed(FailureReason.NO_NOTIFICATION_ACCESS).text)
        assertEquals(1, playback.reads)
        assertEquals(emptyList(), playback.actions)
    }

    @Test
    fun `what is playing works through the panel on a locked phone and in the car`() = test {
        apps.locked = true
        playback.reading = PlaybackReading.Playing("Dziwny jest ten świat", "Czesław Niemen")
        sayToPanel(phrase("Co gra?"))
        assertEquals("Dziwny jest ten świat, Czesław Niemen.", lastSpoken)
        assertFalse("apps" in log)
        assertEquals(emptyList(), music.calls)
        endSpeech()
        assertEquals(
            TurnState.Ended(Answer.PlayingDone, phrase("Co gra?"), screen = Screen.PANEL),
            state,
        )
        assertFalse("Dziwny" in state.toString() || "Niemen" in state.toString(), state.toString())
        closePanel()
        assertEquals(TurnState.Idle, state)

        sayInCar(phrase("Kto to śpiewa?"))
        assertEquals("Czesław Niemen.", lastSpoken)
        endSpeech()
        assertEquals(
            TurnState.Ended(
                Answer.PlayingDone,
                phrase("Kto to śpiewa?"),
                screen = Screen.CAR,
            ),
            state,
        )
        assertEquals("Muzyka gra dalej.\nUsłyszano: Kto to śpiewa?", state.carText)
        assertFalse("Dziwny" in state.carText || "Czesław" in state.carText || "Niemen" in state.carText)
        assertEquals("focus released", log.last())
    }

    @Test
    fun `a failed voice does not keep a title or artist on screen after the Session`() = test {
        playback.reading = PlaybackReading.Playing("Dziwny jest ten świat", "Czesław Niemen")
        say(phrase("Co gra?"))
        endSpeech(SpeechResult.VoiceMissing)
        assertEquals(
            TurnState.Ended(Answer.PlayingDone, phrase("Co gra?"), SpeechNote.VOICE_MISSING),
            state,
        )
        val shown = state.displayText + state.details.joinToString() + state.carText + state.toString() +
            noted.joinToString()
        assertEquals("Muzyka gra dalej.", state.displayText)
        assertContains(state.details.joinToString(), "Brakuje polskiego głosu, dlatego odpowiedzi nie można usłyszeć.")
        assertFalse("tylko na ekranie" in shown, shown)
        assertFalse("Dziwny" in shown || "Czesław" in shown || "Niemen" in shown || "Spotify" in shown, shown)
        assertEquals("focus released", log.last())
    }

    @Test
    fun `questions about what is playing keep the phrases of playback and requested music`() = test {
        say(phrase("Graj dalej"))
        assertEquals(listOf(PlaybackAction.RESUME), playback.actions)
        assertEquals(0, playback.reads)
        endPlayback()
        assertEquals(Answer.PlaybackDone(PlaybackAction.RESUME), assertIs<TurnState.Ended>(state).answer)

        say(phrase("Zagraj Co mi panie dasz"))
        assertEquals(listOf("Co mi panie dasz"), music.names)
        assertEquals(0, playback.reads)
        endMusic()
        assertEquals(Answer.MusicPlaying, assertIs<TurnState.Ended>(state).answer)
    }

    @Test
    fun `the log and printed state hold no title, artist or player name`() = test {
        playback.reading = PlaybackReading.Playing("Dziwny jest ten świat", "Czesław Niemen")
        answerPlaying("Co gra?", "Dziwny jest ten świat, Czesław Niemen.")
        val printed = state.toString() + state.displayText + state.carText
        assertFalse("Dziwny" in printed || "Czesław" in printed || "Niemen" in printed, printed)
        val recorded = noted.joinToString("\n")
        assertTrue("Command: AskPlaying" in recorded, recorded)
        assertTrue("Answer: Playing" in recorded, recorded)
        assertTrue("Session ended: Playing" in recorded, recorded)
        assertFalse("Dziwny" in recorded || "Niemen" in recorded || "Spotify" in recorded, recorded)
        val otherLog = log.filterNot { it.startsWith("speech: ") }.joinToString()
        assertFalse("Dziwny" in otherLog || "Niemen" in otherLog, otherLog)
    }

    @Test
    fun `cancelling while resuming ends at once and a late result changes nothing`() = test {
        say(phraseFor(PlaybackAction.RESUME))
        send(TurnEvent.Cancel)
        assertEquals(TurnState.Ended(Answer.Cancelled), state)
        endPlayback()
        assertEquals(TurnState.Ended(Answer.Cancelled), state)
        assertEquals(0, adapters.speeches.size)
    }

    @Test
    fun `the panel and the car's bar stay to show a silent answer`() = test {
        send(TurnEvent.Listen(Screen.PANEL))
        endSound()
        recognize(phraseFor(PlaybackAction.PAUSE))
        assertTrue(state.keepsPanel)
        assertFalse(state.needsOnlyGlance)
        endPlayback()
        assertTrue(state.keepsPanel)
        assertTrue(state.needsOnlyGlance)
        closePanel()

        sayInCar(phraseFor(PlaybackAction.PAUSE))
        assertTrue(state.busyInCar)
        endPlayback()
        assertFalse(state.closesBar)
        assertEquals("Pauza.", state.displayText)
        assertEquals(Screen.CAR, state.screen)
        assertFalse(state.needsOnlyGlance)
    }

    @Test
    fun `the notice of the phone's sound is shown with a silent answer and said with the next spoken one`() = test {
        carMicrophone.phoneSupplied = true
        sayInCar(phraseFor(PlaybackAction.PAUSE))
        endPlayback()
        assertTrue(NOTICE in state.details)
        closeBar()
        navigateInCar()
        assertEquals(listOf("$NOTICE ${Answer.NavigatingInCar(PLACE).text}"), spoken)
    }

    private fun TestScope.endMusic(result: ActionResult = ActionResult.Started) {
        music.calls.last().answer.complete(result)
        runCurrent()
    }

    @Test
    fun `requested music is searched for only after what played has lost the sound for good`() = test {
        say(MUSIC_PHRASE)
        assertEquals(listOf("focus STOPPING_OTHERS", "focus released", "music"), log.drop(5))
        assertEquals(listOf("Kid A"), music.names)
        assertEquals(Phase.ACTING, phase)
        endMusic()
        assertEquals(TurnState.Ended(Answer.MusicPlaying, MUSIC_PHRASE), state)
        assertEquals(0, adapters.speeches.size)
        // Neither the start sound again, nor anything that would stop the music.
        assertEquals(1, adapters.sounds.size)
        assertEquals(listOf("music ended", "focus released"), log.drop(8))
    }

    @Test
    fun `every failure to play requested music is spoken and ends the Session`() = test {
        listOf(FailureReason.APP_MISSING, FailureReason.NO_NOTIFICATION_ACCESS, FailureReason.NOT_STARTED)
            .forEach { reason ->
                log.clear()
                say(MUSIC_PHRASE)
                endMusic(ActionResult.Failed(reason))
                endSpeech()
                val answer = Answer.MusicFailed(reason)
                assertEquals(TurnState.Ended(answer, MUSIC_PHRASE), state)
                assertEquals(
                    listOf("music ended", "focus SPEAKING", "speech: ${answer.text}", "speech ended", "focus released"),
                    log.drop(8),
                )
            }
    }

    @Test
    fun `requested music works after the request to repeat`() = test {
        failFirstRound()
        endSound()
        recognize(MUSIC_PHRASE)
        endMusic()
        assertEquals(TurnState.Ended(Answer.MusicPlaying, MUSIC_PHRASE), state)
    }

    @Test
    fun `the sound going to ArchiveTune does not cancel, also when it starts late`() = test {
        say(MUSIC_PHRASE)
        adapters.losses.last()()
        runCurrent()
        assertEquals(Phase.ACTING, phase)
        val failed = Answer.MusicFailed(FailureReason.NOT_STARTED)
        endMusic(ActionResult.Failed(FailureReason.NOT_STARTED))
        adapters.losses.last()()
        runCurrent()
        assertEquals(TurnState.Ended(failed, MUSIC_PHRASE, SpeechNote.SPEECH_FAILED), state)
    }

    @Test
    fun `nothing is searched for if the sound cannot be taken from the others`() = test {
        send(TurnEvent.Listen(Screen.MAIN))
        endSound()
        adapters.focus = FocusResult.Refused
        recognize(MUSIC_PHRASE)
        assertEquals(TurnState.Ended(Answer.Cancelled), state)
        assertEquals(emptyList(), music.names)
        assertEquals("focus released", log.last())
    }

    @Test
    fun `cancelling a search ends at once and a late result changes nothing`() = test {
        say(MUSIC_PHRASE)
        send(TurnEvent.Cancel)
        assertEquals(TurnState.Ended(Answer.Cancelled), state)
        endMusic()
        assertEquals(TurnState.Ended(Answer.Cancelled), state)
        assertEquals(0, adapters.speeches.size)
    }

    @Test
    fun `a request without a name resumes and searches for nothing`() = test {
        say(RecognitionResult.Recognized("Zagraj muzykę"))
        endPlayback()
        assertEquals(listOf(PlaybackAction.RESUME), playback.actions)
        assertEquals(emptyList(), music.names)
        assertEquals("Wznawiam.", state.displayText)
    }

    @Test
    fun `the notice of the phone's sound is shown with requested music`() = test {
        carMicrophone.phoneSupplied = true
        sayInCar(MUSIC_PHRASE)
        endMusic()
        assertEquals("Gram.", state.displayText)
        assertTrue(NOTICE in state.details)
    }

    @Test
    fun `requested music is shown for a glance on the panel, and stays on the car's bar`() = test {
        sayToPanel(MUSIC_PHRASE)
        assertTrue(state.keepsPanel)
        endMusic()
        assertTrue(state.keepsPanel)
        assertTrue(state.needsOnlyGlance)
        closePanel()

        sayInCar(MUSIC_PHRASE)
        assertTrue(state.busyInCar)
        endMusic()
        assertFalse(state.closesBar)
        assertEquals("Gram.", state.displayText)
    }

    @Test
    fun `a new verb plays requested music just the same`() = test {
        say(RecognitionResult.Recognized("odtwarzaj album GTA 6"))
        assertEquals(listOf("focus STOPPING_OTHERS", "focus released", "music"), log.drop(5))
        assertEquals(listOf("GTA 6"), music.names)
    }

    @Test
    fun `a bare name is asked about and played after a yes, as other requested music`() = test {
        say(BARE_NAME)
        assertEquals("Zagrać: Kuba Badach Jazzy Christmas?", lastSpoken)
        assertEquals(listOf("Usłyszano: Album Kuba Badach Jazzy Christmas"), state.details)
        assertEquals(emptyList(), music.names)
        log.clear()
        reply("Tak")
        assertEquals(listOf("focus STOPPING_OTHERS", "focus released", "music"), log.takeLast(3))
        assertEquals(listOf("Kuba Badach Jazzy Christmas"), music.names)
        endMusic()
        assertEquals(TurnState.Ended(Answer.MusicPlaying, RecognitionResult.Recognized("Tak")), state)
    }

    @Test
    fun `after a no OFFKA listens once more, and does not ask about music again`() = test {
        // The question is closed: a late "tak" plays nothing.
        listOf(BARE_NAME.text, "tak", "nie", null).forEach { again ->
            say(BARE_NAME)
            reply("nie")
            assertEquals("Powiedz jeszcze raz.", lastSpoken)
            reply(again)
            assertEndsNotUnderstood()
        }
        assertEquals(emptyList(), music.names)
        say(BARE_NAME)
        reply("nie")
        reply("Zagraj Niemena")
        assertEquals(listOf("Niemena"), music.names)
    }

    @Test
    fun `a command as the answer is carried out`() = test {
        listOf("zagraj Niemena", "Tak, zagraj Niemena", "Nie, zagraj Niemena").forEach { answer ->
            say(BARE_NAME)
            reply(answer)
            assertEquals("Niemena", music.names.last())
            endMusic()
        }
        say(BARE_NAME)
        reply("pauza")
        assertEquals(listOf(PlaybackAction.PAUSE), playback.actions)
        endPlayback()
        assertEquals("Pauza.", state.displayText)

        // Its own question replaces the one about music.
        askFor(BARE_NAME.text, nowak, lis)
        reply("Zadzwoń do Karoli")
        reply("Lis")
        confirmAndCall("Karola Lis", "222")
    }

    @Test
    fun `any other answer about music, or silence, ends the Session and plays nothing`() = test {
        listOf("Robbie Williams", "Tak, ale nie to", null).forEach { answer ->
            say(BARE_NAME)
            reply(answer)
            assertEndsNotUnderstood()
        }
        assertEquals(emptyList(), music.names)
    }

    @Test
    fun `anuluj as the answer ends the Session`() = test {
        say(BARE_NAME)
        reply("Anuluj")
        assertEquals("Nie gram.", lastSpoken)
        endSpeech()
        assertEquals(Answer.NotPlaying, assertIs<TurnState.Ended>(state).answer)
        assertEquals("focus released", log.last())
        assertEquals(emptyList(), music.names)
    }

    @Test
    fun `the longest dialogue listens four times and then ends`() = test {
        say(RecognitionResult.NothingHeard)
        reply(BARE_NAME.text)
        reply("nie")
        reply("Robbie Williams")
        assertEndsNotUnderstood()
        assertEquals(
            listOf(
                "Nie rozumiem. Powiedz to jeszcze raz.", "Zagrać: Kuba Badach Jazzy Christmas?", "Powiedz jeszcze raz.",
                "Nie rozumiem. Kończę.",
            ),
            spoken,
        )
        assertEquals(4, adapters.recognitions.size)
        assertEquals("focus released", log.last())
        assertEquals(emptyList(), music.names)
    }

    @Test
    fun `in the car a no and then silence end the Session`() = test {
        sayInCar(BARE_NAME)
        replyInCar(RecognitionResult.Recognized("nie"))
        assertEquals("Powiedz jeszcze raz.", lastSpoken)
        replyInCar(RecognitionResult.NothingHeard)
        assertEndsNotUnderstood()
        closeBar()

        sayInCar(BARE_NAME)
        replyInCar(RecognitionResult.NothingHeard)
        assertEndsNotUnderstood()
        assertEquals(emptyList(), music.names)
    }

    /** Lets the question be said, and then the start sound that comes while OFFKA already listens. */
    private fun TestScope.replyInCar(result: RecognitionResult) {
        endSpeech()
        endSound()
        recognize(result)
    }

    @Test
    fun `on a locked phone the answer can ask for the plan, but open no app`() = test {
        apps.locked = true
        say(BARE_NAME)
        reply("Co mam jutro?")
        assertEquals(listOf("Zagrać: Kuba Badach Jazzy Christmas?"), spoken.dropLast(1))
        assertIs<Answer.Plan>(assertIs<TurnState.InSession>(state).answer)
        endSpeech()

        say(BARE_NAME)
        reply("Otwórz Spotify")
        assertEquals(Answer.NeedsUnlock.text, lastSpoken)
        endSpeech()
        assertEquals(Answer.NeedsUnlock, assertIs<TurnState.Ended>(state).answer)
        assertFalse("apps" in log)
    }

    private fun TestScope.assertEndsNotUnderstood() {
        assertEquals(Answer.NotUnderstood.text, lastSpoken)
        endSpeech()
        assertEquals(Answer.NotUnderstood, assertIs<TurnState.Ended>(state).answer)
    }

    @Test
    fun `other phrases, and names that cannot be played, are asked to be repeated`() = test {
        listOf("zadzwoń", "jaka jest stolica Australii", "a b c d e f g h i").forEach {
            say(RecognitionResult.Recognized(it))
            assertEquals(Answer.AskToRepeat.text, lastSpoken, it)
            // Only the first phrase of a Session is asked about.
            reply(BARE_NAME.text)
            assertEndsNotUnderstood()
        }
        music.available = false
        say(BARE_NAME)
        assertEquals(Answer.AskToRepeat.text, lastSpoken)
        send(TurnEvent.Cancel)
    }

    @Test
    fun `a phrase that does not mention music is asked to be repeated, never whether to play it`() = test {
        listOf(
            "Wymiąć latarkę", "Wyłącznie przeszkadzać", "Ile man baterii", "Zamknij Spotify", "Robbie Williams",
        ).forEach {
            say(RecognitionResult.Recognized(it))
            assertEquals(Answer.AskToRepeat.text, lastSpoken, it)
            reply("coś")
            assertEndsNotUnderstood()
        }
        assertEquals(emptyList(), music.names)
    }

    @Test
    fun `a bare name after silence is still the first phrase`() = test {
        say(RecognitionResult.NothingHeard)
        assertEquals(Answer.AskToRepeat.text, lastSpoken)
        reply(BARE_NAME.text)
        assertEquals("Zagrać: Kuba Badach Jazzy Christmas?", lastSpoken)
    }

    @Test
    fun `a bare name works in the car with the phone locked`() = test {
        apps.locked = true
        sayInCar(BARE_NAME)
        assertEquals("Zagrać: Kuba Badach Jazzy Christmas?", lastSpoken)
        endSpeech()
        recognize(RecognitionResult.Recognized("Tak"))
        assertEquals(listOf("Kuba Badach Jazzy Christmas"), music.names)
    }

    private fun contact(id: Long, name: String, vararg numbers: PhoneNumber) =
        Contact(ContactReference(id, "key$id"), name, numbers.toList())

    private fun mobile(number: String, isDefault: Boolean = false) =
        PhoneNumber(number, NumberKind.Mobile, isDefault)

    private val nowak = contact(1, "Karola Nowak", mobile("111"))
    private val lis = contact(2, "Karola Lis", mobile("222"))

    private fun TestScope.askFor(phrase: String, vararg contacts: Contact) {
        calling.contacts = contacts.toList()
        calling.sound = CompletableDeferred()
        log.clear()
        say(RecognitionResult.Recognized(phrase))
    }

    /** Lets the question be said, and answers it. Null is silence. */
    private fun TestScope.reply(phrase: String?) {
        endSpeech()
        endSound()
        recognize(phrase?.let(RecognitionResult::Recognized) ?: RecognitionResult.NothingHeard)
    }

    private val placed get() = log.filter { it.startsWith("call ") }.map { it.removePrefix("call ") }
    private val lastSpoken get() = spoken.last()

    private fun TestScope.assertCalls(name: String, number: String) {
        assertEquals("Dzwonię: $name.", lastSpoken)
        assertEquals(emptyList(), placed, "nobody is called before the name has been said")
        endSpeech()
        assertEquals(listOf(number), placed)
        calling.sound.complete(Unit)
        runCurrent()
        assertEquals(Answer.Calling(name), assertIs<TurnState.Ended>(state).answer)
    }

    /** The question names whom OFFKA is about to call, and only the yes calls them. */
    private fun TestScope.confirmAndCall(name: String, number: String) {
        val question = checkNotNull(lastSpoken)
        assertTrue(
            question == "Zadzwonić do: $name?" || "od: $name," in question && question.endsWith("Oddzwonić?"),
            question,
        )
        endSpeech()
        assertEquals(emptyList(), placed, "nobody is called without a yes")
        endSound()
        recognize(RecognitionResult.Recognized("tak"))
        assertCalls(name, number)
    }

    private fun TestScope.assertEndsWithoutCall(answer: Answer) {
        assertEquals(answer.text, lastSpoken)
        endSpeech()
        assertEquals(answer, assertIs<TurnState.Ended>(state).answer)
        assertEquals(emptyList(), placed)
        assertEquals("focus released", log.last())
    }

    @Test
    fun `one contact with one number is called after the name has been said`() = test {
        askFor("Zadzwoń do Karoli", nowak, contact(3, "Tomek", mobile("333")))
        assertEquals("Zadzwonić do: Karola Nowak?", lastSpoken)
        reply("tak")
        assertEquals("speech: Dzwonię: Karola Nowak.", log.last())
        endSpeech()
        assertEquals(Phase.ACTING, phase)
        // The sound is held until the call has it, so that no music comes in between.
        assertEquals(
            listOf("speech: Dzwonię: Karola Nowak.", "speech ended", "call 111"),
            log.takeLast(3),
        )
        calling.sound.complete(Unit)
        runCurrent()
        assertEquals("focus released", log.last())
        assertEquals(
            TurnState.Ended(Answer.Calling("Karola Nowak"), RecognitionResult.Recognized("tak")),
            state,
        )
        assertEquals(emptyList(), calling.names, "only the call was confirmed, so nothing is remembered")
    }

    @Test
    fun `nobody is ever called without a yes`() = test {
        listOf("nie", "anuluj").forEach { no ->
            askFor("Zadzwoń do Karoli", nowak)
            reply(no)
            assertEndsWithoutCall(Answer.NotCalling)
        }
        listOf("coś", null, "Karola Nowak").forEach { unclear ->
            askFor("Połącz mnie z Karolą", nowak)
            reply(unclear)
            assertEquals("Zadzwonić do: Karola Nowak?", lastSpoken)
            reply(unclear)
            assertEndsWithoutCall(Answer.NotCalling)

            startCallBack("Oddzwoń do Karoli", listOf(missed("111", callAt(14, 20))))
            reply(unclear)
            assertEquals("Nieodebrane od: Karola Nowak, dziś o 14:20. Oddzwonić?", lastSpoken)
            reply(unclear)
            assertEndsWithoutCall(Answer.NotCalling)
        }
    }

    @Test
    fun `the call taking the sound, or a cancel after it, does not look like a cancel`() = test {
        listOf<TestScope.() -> Unit>(
            { adapters.losses.last()() },
            { send(TurnEvent.Cancel) },
            { send(TurnEvent.Assist(Screen.MAIN)) },
        ).forEach { end ->
            askFor("Zadzwoń do Karoli", nowak)
            reply("tak")
            endSpeech()
            end()
            runCurrent()
            assertEquals(Answer.Calling("Karola Nowak"), assertIs<TurnState.Ended>(state).answer)
            assertEquals("focus released", log.last())
        }
    }

    @Test
    fun `nobody is called if the name was not said to the end`() = test {
        listOf(TurnEvent.Cancel, TurnEvent.Hidden(Screen.MAIN)).forEach { event ->
            askFor("Zadzwoń do Karoli", nowak)
            reply("tak")
            val speech = adapters.current
            send(event)
            speech.released.complete(Unit)
            runCurrent()
            assertEquals(emptyList(), placed)
        }
        askFor("Zadzwoń do Karoli", nowak)
        reply("tak")
        adapters.losses.last()()
        adapters.current.released.complete(Unit)
        runCurrent()
        assertEquals(Answer.Cancelled, assertIs<TurnState.Ended>(state).answer)

        mapOf(
            SpeechResult.VoiceMissing to SpeechNote.VOICE_MISSING,
            SpeechResult.Failed to SpeechNote.SPEECH_FAILED,
        ).forEach { (result, note) ->
            askFor("Zadzwoń do Karoli", nowak)
            reply("tak")
            endSpeech(result)
            val ended = assertIs<TurnState.Ended>(state)
            assertEquals(Answer.NotCalling, ended.answer)
            assertEquals(note, ended.note)
            assertEquals(emptyList(), placed)
        }
    }

    private val callbackNow get() = ZonedDateTime.of(2026, 12, 27, 15, 0, 0, 0, ZoneId.of("Europe/Warsaw"))

    private fun callAt(hour: Int, minute: Int = 0, day: Int = 27): Instant =
        ZonedDateTime.of(2026, 12, day, hour, minute, 0, 0, ZoneId.of("Europe/Warsaw")).toInstant()

    private fun missed(number: String?, at: Instant) = CallLogEntry(number, CallLogKind.MISSED, at)

    private fun rejected(number: String?, at: Instant) = CallLogEntry(number, CallLogKind.REJECTED, at)

    private fun incoming(number: String?, at: Instant, durationSeconds: Long = 30) =
        CallLogEntry(number, CallLogKind.INCOMING, at, durationSeconds)

    private fun outgoing(number: String?, at: Instant, durationSeconds: Long = 30) =
        CallLogEntry(number, CallLogKind.OUTGOING, at, durationSeconds)

    private fun TestScope.startCallBack(
        phrase: String,
        entries: List<CallLogEntry> = emptyList(),
        contacts: List<Contact> = listOf(nowak),
        enabled: Boolean = true,
        logAllowed: Boolean = true,
        callsAllowed: Boolean = true,
        contactsProblem: ContactsResult? = null,
        logResult: CallLogResult? = null,
        remembered: List<RememberedName> = emptyList(),
    ) {
        prepareCallBack(entries, contacts, enabled, logAllowed, callsAllowed, contactsProblem, logResult, remembered)
        say(RecognitionResult.Recognized(phrase))
    }

    /** Everything the call log, the switch and the contacts answer, before a phrase is said. */
    private fun TestScope.prepareCallBack(
        entries: List<CallLogEntry> = emptyList(),
        contacts: List<Contact> = listOf(nowak),
        enabled: Boolean = true,
        logAllowed: Boolean = true,
        callsAllowed: Boolean = true,
        contactsProblem: ContactsResult? = null,
        logResult: CallLogResult? = null,
        remembered: List<RememberedName> = emptyList(),
    ) {
        now = callbackNow
        optionsStore.options = optionsStore.options.copy(callback = enabled)
        callLog.permission = logAllowed
        callLog.reading = CompletableDeferred(Unit)
        if (logResult == null) callLog.read(entries) else callLog.problem = logResult
        calling.contacts = contacts
        calling.problem = contactsProblem
        calling.names = remembered
        calling.allowed = callsAllowed
        calling.placing = ActionResult.Started
        calling.reading = CompletableDeferred(Unit)
        calling.sound = CompletableDeferred()
        log.clear()
        optionsStore.onRead = { log += "options read" }
    }

    private fun TestScope.dismissCallBack() {
        reply("Nie")
        assertEndsWithoutCall(Answer.NotCalling)
    }

    @Test
    fun `disabling during name lookup invalidates the pending log read even after re-enabling`() = test {
        for (reenable in listOf(false, true)) {
            val namesReady = CompletableDeferred<Unit>()
            beforeNamesRead = { namesReady.await() }
            startCallBack("Oddzwoń do Karoli", listOf(missed("222", callAt(14, 20))), listOf(nowak, lis))
            assertTrue(callLog.since.isEmpty())
            optionsStore.save(optionsStore.options.copy(callback = false))
            if (reenable) optionsStore.save(optionsStore.options.copy(callback = true))
            namesReady.complete(Unit)
            runCurrent()
            assertTrue(callLog.since.isEmpty())
            assertEquals("Do kogo: Karola Nowak czy Karola Lis?", lastSpoken)
            dismissCallBack()
        }
    }

    @Test
    fun `unnamed callback skips remembered names and times out five seconds from callback preparation`() = test {
        beforeNamesRead = { error("No name to look up") }
        prepareCallBack()
        callLog.reading = CompletableDeferred()
        calling.reading = CompletableDeferred()
        say(RecognitionResult.Recognized("Oddzwoń"))
        advanceTimeBy(5.seconds)
        assertEquals(1, callLog.since.size)
        assertTrue("contacts" in log)
        assertTrue(spoken.isEmpty())
        runCurrent()
        assertEndsWithoutCall(Answer.CallBackUnreadable)
    }

    @Test
    fun `named callback shares five seconds across names contacts and log`() = test {
        beforeNamesRead = { delay(2.seconds) }
        prepareCallBack()
        callLog.reading = CompletableDeferred()
        calling.reading = CompletableDeferred()
        say(RecognitionResult.Recognized("Oddzwoń do Karoli"))
        advanceTimeBy(5.seconds)
        assertEquals(1, callLog.since.size)
        assertTrue("contacts" in log)
        assertTrue(spoken.isEmpty())
        runCurrent()
        assertEndsWithoutCall(Answer.CallBackUnreadable)
    }

    @Test
    fun `a named callback whose log is too slow is an ordinary call`() = test {
        prepareCallBack()
        callLog.reading = CompletableDeferred()
        say(RecognitionResult.Recognized("Oddzwoń do Karoli"))
        advanceTimeBy(5.seconds)
        assertTrue(spoken.isEmpty())
        runCurrent()
        confirmAndCall("Karola Nowak", "111")
    }

    @Test
    fun `an unnamed callback says the number when the contacts are too slow`() = test {
        prepareCallBack(listOf(missed("600100200", callAt(14, 20))))
        calling.reading = CompletableDeferred()
        say(RecognitionResult.Recognized("Oddzwoń"))
        advanceTimeBy(5.seconds)
        assertTrue(spoken.isEmpty())
        runCurrent()
        assertEquals("Nieodebrane od: numer 600 100 200, dziś o 14:20. Oddzwonić?", lastSpoken)
        dismissCallBack()
    }

    @Test
    fun `calling back turned off during a read is told as turned off, and nothing read is used`() = test {
        for (slowLog in listOf(true, false)) {
            prepareCallBack(listOf(missed("600100200", callAt(14, 20))))
            val slow = CompletableDeferred<Unit>()
            if (slowLog) callLog.reading = slow else calling.reading = slow
            say(RecognitionResult.Recognized("Oddzwoń"))
            optionsStore.save(optionsStore.options.copy(callback = false))
            slow.complete(Unit)
            runCurrent()
            assertEndsWithoutCall(Answer.CallBackOff)
        }
    }

    @Test
    fun `a cut off verb cannot authorize a callback on either attempt`() = test {
        startCallBack("Oddzwoń", listOf(missed("111", callAt(14, 20))))
        val question = lastSpoken
        for (verb in listOf("Zadzwoń", "Oddzwoń")) {
            assertEquals(question, lastSpoken)
            endSpeech()
            endSound()
            recognize(RecognitionResult.Recognized(verb, cutOff = true))
        }
        assertEndsWithoutCall(Answer.NotCalling)
    }

    @Test
    fun `labels and addresses with digits never match a caller`() = test {
        val entries = listOf("Unknown123", "sip:123@example.org", "tel:123", "12+3").map {
            missed(it, callAt(14, 20))
        }
        startCallBack("Oddzwoń", entries, listOf(contact(10, "Karola", mobile("123"))))
        assertEndsWithoutCall(Answer.CallBackHidden(callAt(14, 20), callbackNow))
    }

    @Test
    fun `a locked phone refuses before explaining missing microphone permission`() = test {
        optionsStore.options = Options(lockBehavior = LockBehavior.NONE)
        lockState.locked = true
        send(TurnEvent.PermissionDenied(Screen.PANEL))
        assertEquals(Answer.NeedsUnlock.text, lastSpoken)
        endSpeech()
        optionsStore.options = Options()
        send(TurnEvent.PermissionDenied(Screen.PANEL))
        assertIs<TurnState.PermissionMissing>(state)
    }

    @Test
    fun `locking while a question is spoken prevents another listen`() = test {
        optionsStore.options = Options(lockBehavior = LockBehavior.NONE)
        startCallBack("Oddzwoń", listOf(missed("600100200", callAt(14, 20))))
        assertIs<Answer.Ask>(assertIs<TurnState.InSession>(state).answer)
        lockState.locked = true
        endSpeech()
        assertEndsWithoutCall(Answer.NeedsUnlock)
    }

    @Test
    fun `turning callback off while its question is open prevents confirmation`() = test {
        startCallBack("Oddzwoń", listOf(missed("600100200", callAt(14, 20))))
        optionsStore.save(optionsStore.options.copy(callback = false))
        reply("Tak")
        assertEndsWithoutCall(Answer.FunctionOff(Feature.CALLBACK))
    }

    @Test
    fun `a missed call is told and called back at the number that called after a clear yes`() = test {
        val karola = contact(10, "Karola", mobile("600 100 200"))
        startCallBack("Oddzwoń", listOf(missed("+48 600 100 200", callAt(14, 20))), listOf(karola))
        assertEquals("Nieodebrane od: Karola, dziś o 14:20. Oddzwonić?", lastSpoken)
        assertEquals(listOf(callbackNow.minusDays(7).toInstant()), callLog.since)
        assertEquals(1, optionsStore.reads)
        assertTrue(log.indexOf("options read") in 0 until log.indexOf("callLog read"), "options come first: $log")
        assertEquals(emptyList(), placed)
        reply("Tak")
        assertCalls("Karola", "+48 600 100 200")
        assertEquals(
            TurnState.Ended(Answer.Calling("Karola"), RecognitionResult.Recognized("Tak")),
            state,
        )
        assertEquals(emptyList(), calling.names)
    }

    @Test
    fun `oddzwoń and zadzwoń are clear yes too, and a refusal never calls`() = test {
        val karola = contact(10, "Karola", mobile("600 100 200"))
        listOf("oddzwoń", "Zadzwoń, proszę", "Tak, oddzwoń").forEach { yes ->
            startCallBack("Oddzwoń", listOf(missed("600100200", callAt(14, 20))), listOf(karola))
            assertEquals("Nieodebrane od: Karola, dziś o 14:20. Oddzwonić?", lastSpoken)
            reply(yes)
            assertCalls("Karola", "600100200")
        }
        startCallBack("Oddzwoń", listOf(missed("600100200", callAt(14, 20))), listOf(karola))
        reply("Nie")
        assertEndsWithoutCall(Answer.NotCalling)
        assertEquals(emptyList(), placed)
    }

    @Test
    fun `one unclear answer is asked again, and one more ends without calling`() = test {
        val karola = contact(10, "Karola", mobile("600 100 200"))
        val question = "Nieodebrane od: Karola, dziś o 14:20. Oddzwonić?"
        startCallBack("Oddzwoń", listOf(missed("600100200", callAt(14, 20))), listOf(karola))
        assertEquals(question, lastSpoken)
        reply("coś")
        assertEquals(question, lastSpoken)
        assertTrue((assertIs<TurnState.InSession>(state).question?.askedAgain) == true)
        assertEquals(emptyList(), placed)
        reply("Tak")
        assertCalls("Karola", "600100200")

        startCallBack("Oddzwoń", listOf(missed("600100200", callAt(14, 20))), listOf(karola))
        reply("coś")
        assertEquals(question, lastSpoken)
        reply("hmm")
        assertEndsWithoutCall(Answer.NotCalling)
        assertEquals(emptyList(), placed)

        startCallBack("Oddzwoń", listOf(missed("600100200", callAt(14, 20))), listOf(karola))
        reply(null)
        assertEquals(question, lastSpoken)
        reply(null)
        assertEndsWithoutCall(Answer.NotCalling)
        assertEquals(emptyList(), placed)
    }

    @Test
    fun `a rejected or repeated call is told as such`() = test {
        val karola = contact(10, "Karola", mobile("600 100 200"))
        startCallBack("Oddzwoń", listOf(rejected("600100200", callAt(14, 20))), listOf(karola))
        assertEquals("Odrzucone od: Karola, dziś o 14:20. Oddzwonić?", lastSpoken)
        dismissCallBack()

        startCallBack(
            "Kto dzwonił",
            listOf(
                missed("600100200", callAt(13, 0)),
                missed("600100200", callAt(13, 30)),
                rejected("600100200", callAt(14, 20)),
            ),
            listOf(karola),
        )
        assertEquals("Odrzucone 3 razy, ostatnio dziś o 14:20, od: Karola. Oddzwonić?", lastSpoken)
        dismissCallBack()

        startCallBack(
            "Kto do mnie dzwonił",
            listOf(
                missed("600100200", callAt(13, 0)),
                missed("600100200", callAt(13, 30)),
                missed("600100200", callAt(14, 20)),
            ),
            listOf(karola),
        )
        assertEquals("Nieodebrane 3 razy, ostatnio dziś o 14:20, od: Karola. Oddzwonić?", lastSpoken)
        dismissCallBack()
    }

    @Test
    fun `an unknown number is said whole, and a shared number names all its contacts`() = test {
        startCallBack("Oddzwoń", listOf(missed("+48600100200", callAt(14, 20))), contacts = emptyList())
        assertEquals("Nieodebrane od: numer +48 600 100 200, dziś o 14:20. Oddzwonić?", lastSpoken)
        dismissCallBack()

        startCallBack("Oddzwoń", listOf(missed("600100200", callAt(14, 20))), contacts = emptyList())
        assertEquals("Nieodebrane od: numer 600 100 200, dziś o 14:20. Oddzwonić?", lastSpoken)
        dismissCallBack()

        val mama = contact(10, "Mama", mobile("600 100 200"))
        val tata = contact(11, "Tata", mobile("+48 600 100 200"))
        startCallBack("Oddzwoń", listOf(missed("600100200", callAt(14, 20))), listOf(mama, tata))
        assertEquals("Nieodebrane od: Mama lub Tata, dziś o 14:20. Oddzwonić?", lastSpoken)
        dismissCallBack()

        startCallBack(
            "Oddzwoń",
            listOf(missed("600100200", callAt(14, 20))),
            contacts = emptyList(),
            contactsProblem = ContactsResult.PermissionMissing,
        )
        assertEquals("Nieodebrane od: numer 600 100 200, dziś o 14:20. Oddzwonić?", lastSpoken)
        dismissCallBack()
    }

    @Test
    fun `a hidden newest call gives way to another, and hidden calls alone cannot be called back`() = test {
        val karola = contact(10, "Karola", mobile("600 100 200"))
        startCallBack(
            "Oddzwoń",
            listOf(missed("600100200", callAt(13, 0)), missed(null, callAt(14, 20))),
            listOf(karola),
        )
        assertEquals("Nieodebrane od: Karola, dziś o 13:00. Oddzwonić?", lastSpoken)
        dismissCallBack()

        val hidden = listOf(missed(null, callAt(13, 0)), rejected(null, callAt(14, 20)))
        startCallBack("Oddzwoń", hidden, listOf(karola))
        assertEndsWithoutCall(Answer.CallBackHidden(callAt(14, 20), callbackNow))
        assertEquals(emptyList(), placed)

        startCallBack("Oddzwoń", listOf(missed("Unknown", callAt(14, 20))), listOf(karola))
        assertEndsWithoutCall(Answer.CallBackHidden(callAt(14, 20), callbackNow))
        assertEquals(emptyList(), placed)

        startCallBack("Oddzwoń", listOf(incoming("600100200", callAt(14, 20))), listOf(karola))
        assertEndsWithoutCall(Answer.NoCallBacks)
        assertEquals(emptyList(), placed)
    }

    @Test
    fun `turned off, calling back reads no log, and a name is an ordinary call`() = test {
        val karola = contact(10, "Karola", mobile("600 100 200"))
        val entries = listOf(missed("600100200", callAt(14, 20)))
        startCallBack("Oddzwoń", entries, listOf(karola), enabled = false)
        assertEndsWithoutCall(Answer.CallBackOff)
        assertEquals(emptyList(), callLog.since)
        assertFalse("callLog read" in log)
        assertEquals(1, optionsStore.reads)

        startCallBack("Oddzwoń do Karoli", entries, listOf(karola), enabled = false)
        assertEquals(emptyList(), callLog.since)
        assertFalse("callLog read" in log)
        confirmAndCall("Karola", "600 100 200")

        startCallBack("Oddzwoń do Karoli", entries, listOf(karola), logAllowed = false)
        assertEquals(emptyList(), callLog.since)
        confirmAndCall("Karola", "600 100 200")

        startCallBack("Oddzwoń do Karoli", entries, listOf(karola), logResult = CallLogResult.Unreadable)
        confirmAndCall("Karola", "600 100 200")
    }

    @Test
    fun `no permission for the log, or an unreadable log, is said honestly`() = test {
        startCallBack("Oddzwoń", listOf(missed("600100200", callAt(14, 20))), logAllowed = false)
        assertEndsWithoutCall(Answer.CallBackNoLog)
        assertEquals(emptyList(), callLog.since)

        startCallBack("Oddzwoń", logResult = CallLogResult.Unreadable)
        assertEndsWithoutCall(Answer.CallBackUnreadable)

        startCallBack("Oddzwoń", logResult = CallLogResult.PermissionMissing)
        assertEndsWithoutCall(Answer.CallBackNoLog)
    }

    @Test
    fun `without permission to call, who called is told and no question is asked`() = test {
        val karola = contact(10, "Karola", mobile("600 100 200"))
        val news = CallBackNews(CallLogKind.MISSED, 1, callAt(14, 20), callbackNow, "Karola")
        startCallBack("Oddzwoń", listOf(missed("600100200", callAt(14, 20))), listOf(karola), callsAllowed = false)
        assertEquals("Nieodebrane od: Karola, dziś o 14:20. " + Answer.CallBackNoPhone().text, lastSpoken)
        val open = assertIs<TurnState.InSession>(state)
        assertEquals(null, open.question)
        assertEquals(Answer.CallBackNoPhone(news), open.answer)
        endSpeech()
        assertEquals(Answer.CallBackNoPhone(news), assertIs<TurnState.Ended>(state).answer)
        assertEquals(emptyList(), placed)

        startCallBack("Oddzwoń do Karoli", listOf(missed("600100200", callAt(14, 20))), listOf(karola), callsAllowed = false)
        assertEquals("Nieodebrane od: Karola, dziś o 14:20. " + Answer.CallBackNoPhone().text, lastSpoken)
        assertEquals(null, assertIs<TurnState.InSession>(state).question)
        endSpeech()
        assertEquals(Answer.CallBackNoPhone(news), assertIs<TurnState.Ended>(state).answer)
        assertEquals(emptyList(), placed)
    }

    @Test
    fun `with a name the number that called is offered, and one who did not call is an ordinary call`() = test {
        val karola = contact(
            11,
            "Karola Nowak",
            mobile("600 100 200", isDefault = true),
            PhoneNumber("600 100 222", NumberKind.Work),
        )
        startCallBack("Oddzwoń do Karoli", listOf(missed("600100222", callAt(14, 20))), listOf(karola))
        assertEquals("Nieodebrane od: Karola Nowak, dziś o 14:20. Oddzwonić?", lastSpoken)
        confirmAndCall("Karola Nowak", "600100222")
        assertEquals(emptyList(), calling.names)

        startCallBack("Oddzwoń do Karoli", listOf(missed("600100999", callAt(14, 20))), listOf(karola))
        confirmAndCall("Karola Nowak", "600 100 200")
        assertEquals(emptyList(), calling.names, "calling back teaches no names")

        val other = contact(12, "Karola Lis", mobile("600 100 333"))
        val nowakTwo = contact(
            13,
            "Karola Nowak",
            mobile("600 100 200", isDefault = true),
            PhoneNumber("600 100 222", NumberKind.Work),
        )
        startCallBack(
            "Oddzwoń do Karoli",
            listOf(missed("600100333", callAt(14, 20))),
            listOf(nowakTwo, other),
        )
        confirmAndCall("Karola Lis", "600100333")
        assertEquals(emptyList(), calling.names)
    }

    @Test
    fun `a name whose end may be missing is confirmed as an ordinary call before calling back`() = test {
        val karola = contact(11, "Karola Nowak", mobile("111", isDefault = true), mobile("600 100 200"))
        now = callbackNow
        optionsStore.options = optionsStore.options.copy(callback = true)
        callLog.read(listOf(missed("600100200", callAt(14, 20))))
        calling.contacts = listOf(karola)
        calling.allowed = true
        calling.reading = CompletableDeferred(Unit)
        say(RecognitionResult.Recognized("Oddzwoń do Karoli", cutOff = true))
        assertEquals("Zadzwonić do: Karola Nowak?", lastSpoken)
        assertTrue(spoken.none { "Oddzwonić?" in it }, spoken.toString())
        reply("Tak")
        assertCalls("Karola Nowak", "600100200")
    }

    @Test
    fun `a remembered name calls back the remembered contact, or calls ordinarily when they did not call`() = test {
        val karola = contact(
            11,
            "Karola Nowak",
            mobile("600 100 200", isDefault = true),
            PhoneNumber("600 100 222", NumberKind.Work),
        )
        val remembered = RememberedName("do", "Karolci", karola.reference)
        startCallBack(
            "Oddzwoń do Karolci",
            listOf(missed("600100222", callAt(14, 20))),
            listOf(karola),
            remembered = listOf(remembered),
        )
        confirmAndCall("Karola Nowak", "600100222")
        assertEquals(listOf(remembered), calling.names)

        startCallBack(
            "Oddzwoń do Karolci",
            listOf(missed("600100999", callAt(14, 20))),
            listOf(karola),
            remembered = listOf(remembered),
        )
        confirmAndCall("Karola Nowak", "600 100 200")
        assertEquals(listOf(remembered), calling.names)
    }

    @Test
    fun `a call spoken with since no longer counts, while one that lasted nothing does`() = test {
        val karola = contact(10, "Karola", mobile("600 100 200"))
        startCallBack(
            "Oddzwoń",
            listOf(
                missed("600100200", callAt(14, 0)),
                incoming("+48 600 100 200", callAt(14, 10), durationSeconds = 30),
            ),
            listOf(karola),
        )
        assertEndsWithoutCall(Answer.NoCallBacks)

        startCallBack(
            "Oddzwoń",
            listOf(
                missed("600100200", callAt(14, 0)),
                outgoing("+48 600 100 200", callAt(14, 10), durationSeconds = 30),
            ),
            listOf(karola),
        )
        assertEndsWithoutCall(Answer.NoCallBacks)

        startCallBack(
            "Oddzwoń",
            listOf(
                missed("600100200", callAt(14, 20)),
                incoming("600 100 200", callAt(14, 30), durationSeconds = 0),
            ),
            listOf(karola),
        )
        assertEquals("Nieodebrane od: Karola, dziś o 14:20. Oddzwonić?", lastSpoken)
        dismissCallBack()
    }

    @Test
    fun `nobody is called back before the name is said, and a placed call goes on after a cancel`() = test {
        val karola = contact(10, "Karola", mobile("600 100 200"))
        val entries = listOf(missed("600100200", callAt(14, 20)))

        startCallBack("Oddzwoń", entries, listOf(karola))
        reply("Tak")
        assertEquals("Dzwonię: Karola.", lastSpoken)
        assertEquals(emptyList(), placed)
        val speech = adapters.current
        send(TurnEvent.Cancel)
        speech.released.complete(Unit)
        runCurrent()
        assertEquals(emptyList(), placed)
        assertEquals(Answer.Cancelled, assertIs<TurnState.Ended>(state).answer)

        startCallBack("Oddzwoń", entries, listOf(karola))
        reply("Tak")
        endSpeech(SpeechResult.Failed)
        val failed = assertIs<TurnState.Ended>(state)
        assertEquals(Answer.NotCalling, failed.answer)
        assertEquals(SpeechNote.SPEECH_FAILED, failed.note)
        assertEquals(emptyList(), placed)

        startCallBack("Oddzwoń", entries, listOf(karola))
        reply("Tak")
        endSpeech()
        assertEquals(listOf("600100200"), placed)
        send(TurnEvent.Cancel)
        assertEquals(Answer.Calling("Karola"), assertIs<TurnState.Ended>(state).answer)
        calling.sound.complete(Unit)
        runCurrent()
        assertEquals(Answer.Calling("Karola"), assertIs<TurnState.Ended>(state).answer)
    }

    @Test
    fun `calling back works on a locked phone`() = test {
        val karola = contact(10, "Karola", mobile("600 100 200"))
        val entries = listOf(missed("600100200", callAt(14, 20)))
        apps.locked = true

        startCallBack("Oddzwoń", entries, listOf(karola))
        assertEquals("Nieodebrane od: Karola, dziś o 14:20. Oddzwonić?", lastSpoken)
        reply("Tak")
        assertCalls("Karola", "600100200")

        startCallBack("Oddzwoń do Karoli", entries, listOf(karola))
        confirmAndCall("Karola", "600100200")
    }

    @Test
    fun `calling back works in the car`() = test {
        val karola = contact(10, "Karola", mobile("600 100 200"))
        val entries = listOf(missed("600100200", callAt(14, 20)))

        prepareCallBack(entries, listOf(karola))
        sayInCar(RecognitionResult.Recognized("Oddzwoń"))
        assertEquals("Nieodebrane od: Karola, dziś o 14:20. Oddzwonić?", lastSpoken)
        reply("Tak")
        assertCalls("Karola", "600100200")
        assertEquals(Screen.CAR, assertIs<TurnState.Ended>(state).screen)
        closeBar()

        prepareCallBack(entries, listOf(karola))
        sayInCar(RecognitionResult.Recognized("Oddzwoń do Karoli"))
        confirmAndCall("Karola", "600100200")
        assertEquals(Screen.CAR, assertIs<TurnState.Ended>(state).screen)
    }

    @Test
    fun `a callback call that fails after yes is spoken once and not tried again`() = test {
        val karola = contact(10, "Karola", mobile("600 100 200"))
        val entries = listOf(missed("600100200", callAt(14, 20)))
        val results: List<ActionResult> = listOf(
            ActionResult.Failed(FailureReason.REFUSED),
            ActionResult.NeedsUnlock,
        )
        results.forEach { result ->
            val expected = when (result) {
                ActionResult.NeedsUnlock -> Answer.NeedsUnlock
                is ActionResult.Failed -> Answer.CallFailed(result.reason)
                ActionResult.Started -> error("started")
            }
            startCallBack("Oddzwoń", entries, listOf(karola))
            calling.placing = result
            assertEquals("Nieodebrane od: Karola, dziś o 14:20. Oddzwonić?", lastSpoken)
            reply("Tak")
            assertEquals("Dzwonię: Karola.", lastSpoken)
            assertEquals(emptyList(), placed)
            endSpeech()
            assertEquals(expected.text, lastSpoken)
            assertEquals(listOf("600100200"), placed)
            assertEquals(1, log.count { it == "call 600100200" })
            endSpeech()
            assertEquals(TurnState.Ended(expected, RecognitionResult.Recognized("Tak")), state)
            assertEquals(listOf("600100200"), placed)
            assertEquals(1, log.count { it == "call 600100200" })
        }
    }

    @Test
    fun `a named callback whose contacts cannot be read fails as an ordinary call`() = test {
        val karola = contact(10, "Karola", mobile("600 100 200"))
        startCallBack(
            "Oddzwoń do Karoli",
            listOf(missed("600100200", callAt(14, 20))),
            listOf(karola),
            contactsProblem = ContactsResult.Unreadable,
        )
        assertEndsWithoutCall(Answer.CallFailed(FailureReason.CONTACTS_UNREADABLE))
        assertEquals(emptyList(), placed)
    }

    @Test
    fun `the call log and contacts are read side by side and the answer waits for the log`() = test {
        val karola = contact(10, "Karola", mobile("600 100 200"))
        prepareCallBack(listOf(missed("600100200", callAt(14, 20))), listOf(karola))
        callLog.reading = CompletableDeferred()
        calling.reading = CompletableDeferred()
        say(RecognitionResult.Recognized("Oddzwoń"))
        assertTrue("callLog read" in log, log.toString())
        assertTrue("contacts" in log, log.toString())
        assertEquals(0, callLog.readsCompleted)
        assertEquals(0, calling.readsCompleted)
        assertEquals(emptyList(), spoken)
        calling.reading.complete(Unit)
        runCurrent()
        assertEquals(1, calling.readsCompleted)
        assertEquals(0, callLog.readsCompleted)
        assertEquals(emptyList(), spoken)
        callLog.reading.complete(Unit)
        runCurrent()
        assertEquals(1, callLog.readsCompleted)
        assertEquals("Nieodebrane od: Karola, dziś o 14:20. Oddzwonić?", lastSpoken)
    }

    @Test
    fun `when both fitting contacts called, the chosen name is called and remembered as usual`() = test {
        val workCaller = contact(2, "Karola Lis", mobile("333", isDefault = true), PhoneNumber("222", NumberKind.Work))
        val entries = listOf(missed("111", callAt(13, 0)), missed("222", callAt(14, 0)))
        startCallBack("Oddzwoń do Karoli", entries, listOf(nowak, workCaller))
        assertEquals("Do kogo: Karola Nowak czy Karola Lis?", lastSpoken)
        assertTrue(spoken.none { "Oddzwonić?" in it }, spoken.toString())
        assertEquals(emptyList(), placed)
        reply("Lis")
        confirmAndCall("Karola Lis", "222")
        assertEquals(listOf(2L), calling.names?.map { it.contact.id })
    }

    @Test
    fun `when fitting namesakes did not call, calling back becomes an ordinary call`() = test {
        startCallBack(
            "Oddzwoń do Karoli",
            listOf(missed("600100999", callAt(14, 20))),
            listOf(nowak, lis),
        )
        assertEquals("Do kogo: Karola Nowak czy Karola Lis?", lastSpoken)
        assertTrue(spoken.none { "Oddzwonić?" in it }, spoken.toString())
        reply("Nowak")
        confirmAndCall("Karola Nowak", "111")
    }

    @Test
    fun `a similar name falls back to an ordinary call confirmation`() = test {
        startCallBack(
            "Oddzwoń do Karoliny",
            listOf(missed("111", callAt(14, 20))),
            listOf(nowak),
        )
        assertEquals("Czy chodzi o kontakt Karola Nowak?", lastSpoken)
        assertTrue(spoken.none { "Oddzwonić?" in it }, spoken.toString())
        reply("Tak, proszę")
        assertCalls("Karola Nowak", "111")
    }

    @Test
    fun `the call taking the sound after calling back keeps the calling answer`() = test {
        val karola = contact(10, "Karola", mobile("600 100 200"))
        val entries = listOf(missed("600100200", callAt(14, 20)))
        startCallBack("Oddzwoń", entries, listOf(karola))
        reply("Tak")
        assertEquals("Dzwonię: Karola.", lastSpoken)
        endSpeech()
        assertEquals(listOf("600100200"), placed)
        adapters.losses.last()()
        runCurrent()
        assertEquals(Answer.Calling("Karola"), assertIs<TurnState.Ended>(state).answer)
        assertEquals("focus released", log.last())
        assertEquals(listOf("600100200"), placed)
    }

    @Test
    fun `two contacts are named, and the one chosen is called and remembered`() = test {
        askFor("Zadzwoń do Karoli", nowak, lis)
        assertEquals("Do kogo: Karola Nowak czy Karola Lis?", lastSpoken)
        reply("Lis")
        assertEquals("Zadzwonić do: Karola Lis?", lastSpoken)
        reply("tak")
        assertEquals("Dzwonię: Karola Lis.", lastSpoken)
        assertEquals(emptyList(), calling.names)
        endSpeech()
        assertEquals(listOf("call 222", "remembered"), log.takeLast(2))
        calling.sound.complete(Unit)
        runCurrent()

        listOf("Zadzwoń do Karoli", "Połącz mnie z Karolą").forEach {
            askFor(it, nowak, lis)
            confirmAndCall("Karola Lis", "222")
        }
        // More than the name was said, so the contacts are searched.
        askFor("Zadzwoń do Karoli Nowak", nowak, lis)
        confirmAndCall("Karola Nowak", "111")
    }

    @Test
    fun `a removed name or a deleted contact is asked about anew`() = test {
        val name = RememberedName("do", "Karoli", lis.reference)
        calling.names = listOf(name)
        askFor("Zadzwoń do Karoli", nowak, contact(3, "Karola Kot", mobile("333")))
        assertEquals("Do kogo: Karola Nowak czy Karola Kot?", lastSpoken)
        reply("Kot")
        confirmAndCall("Karola Kot", "333")
        assertEquals(listOf(3L), calling.names?.map { it.contact.id })

        listOf(emptyList<RememberedName>(), null).forEach { names ->
            calling.names = names
            askFor("Zadzwoń do Karoli", nowak, lis)
            assertEquals("Do kogo: Karola Nowak czy Karola Lis?", lastSpoken)
            send(TurnEvent.Cancel)
            adapters.current.released.complete(Unit)
            runCurrent()
        }
    }

    @Test
    fun `a call that was not placed teaches nothing`() = test {
        askFor("Zadzwoń do Karoli", nowak, lis)
        reply("pierwszy")
        send(TurnEvent.Cancel)
        adapters.current.released.complete(Unit)
        runCurrent()
        calling.placing = ActionResult.Failed(FailureReason.REFUSED)
        askFor("Zadzwoń do Karoli", nowak, lis)
        reply("pierwszy")
        reply("tak")
        endSpeech()
        assertEquals("Nie udało się zadzwonić.", lastSpoken)
        endSpeech()
        assertEquals(Answer.CallFailed(FailureReason.REFUSED), assertIs<TurnState.Ended>(state).answer)
        assertEquals(emptyList(), calling.names)
    }

    @Test
    fun `the whole name wins in an answer, and Karol and Karola are told apart by asking`() = test {
        val mum = contact(3, "Mama", mobile("333"))
        val tomeksMum = contact(4, "Mama Tomka", mobile("444"))
        askFor("Zadzwoń do mamy", tomeksMum, mum)
        assertEquals("Do kogo: Mama Tomka czy Mama?", lastSpoken)
        reply("Mama")
        confirmAndCall("Mama", "333")

        val karol = contact(5, "Karol", mobile("555"))
        val karola = contact(6, "Karola", mobile("666"))
        askFor("Zadzwoń do Karola", karol, karola)
        assertEquals("Do kogo: Karol czy Karola?", lastSpoken)
        reply("Karol")
        confirmAndCall("Karol", "555")
        // Remembering Karol must not take the calls to Karola.
        askFor("Zadzwoń do Karoli", karol, karola)
        confirmAndCall("Karola", "666")
    }

    @Test
    fun `an unclear answer is asked about once more, and a refusal ends at once`() = test {
        listOf("Jaka jest pogoda", null, "Karola", "trzeci", "Prowadź do domu").forEach { unclear ->
            askFor("Zadzwoń do Karoli", nowak, lis)
            repeat(2) {
                assertEquals("Do kogo: Karola Nowak czy Karola Lis?", lastSpoken)
                reply(unclear)
            }
            assertEndsWithoutCall(Answer.NotCalling)
        }
        askFor("Zadzwoń do Karoli", nowak, lis)
        reply(null)
        reply("drugi")
        confirmAndCall("Karola Lis", "222")
        calling.names = emptyList()
        listOf("Nie", "Żaden", "Anuluj").forEach { refusal ->
            askFor("Zadzwoń do Karoli", nowak, lis)
            reply(refusal)
            assertEndsWithoutCall(Answer.NotCalling)
        }
    }

    @Test
    fun `numbers are told apart by their kind, and then by the last digits`() = test {
        val work = PhoneNumber("600 100 999", NumberKind.Work)
        val several = contact(1, "Karola Nowak", mobile("600 100 200"), work)
        mapOf("Na komórkę" to "600 100 200", "praca" to "600 100 999", "Do pracy" to "600 100 999", "drugi" to "600 100 999", "na służbowy" to "600 100 999")
            .forEach { (answer, number) ->
                askFor("Zadzwoń do Karoli", several)
                assertEquals("Na który numer: komórka czy praca?", lastSpoken)
                reply(answer)
                confirmAndCall("Karola Nowak", number)
            }
        assertEquals(emptyList(), calling.names, "who is meant was not asked")

        val alike = contact(1, "Karola Nowak", mobile("600 100 200"), mobile("600 100 300"), work)
        askFor("Zadzwoń do Karoli", alike)
        assertEquals("Na który numer: komórka 200, komórka 300 czy praca?", lastSpoken)
        // Only narrows the choice, which is a new question.
        reply("komórka")
        assertEquals("Na który numer: komórka 200 czy komórka 300?", lastSpoken)
        reply("komórka 300")
        confirmAndCall("Karola Nowak", "600 100 300")
    }

    @Test
    fun `the default number and one stored twice need no question`() = test {
        val withDefault = contact(1, "Karola Nowak", mobile("600100200"), mobile("600100300", isDefault = true))
        askFor("Zadzwoń do Karoli", withDefault)
        confirmAndCall("Karola Nowak", "600100300")

        val twice = contact(1, "Karola Nowak", mobile("+48 600 100 200"), PhoneNumber("600-100-200", NumberKind.Work))
        askFor("Zadzwoń do Karoli", twice)
        confirmAndCall("Karola Nowak", "+48 600 100 200")
    }

    @Test
    fun `of more than three numbers three are named, and any can be chosen`() = test {
        val many = contact(
            1, "Karola Nowak", mobile("1"), PhoneNumber("2", NumberKind.Home), PhoneNumber("3", NumberKind.Work),
            PhoneNumber("4", NumberKind.Custom("Działka")),
        )
        askFor("Zadzwoń do Karoli", many)
        assertEquals("Na który numer: komórka, dom czy praca? Wszystkich numerów jest 4.", lastSpoken)
        reply("na działkę")
        confirmAndCall("Karola Nowak", "4")
    }

    @Test
    fun `who and which number are asked in turn, each with its own retry`() = test {
        val two = contact(1, "Karola Nowak", mobile("111"), PhoneNumber("999", NumberKind.Home))
        askFor("Zadzwoń do Karoli", two, lis)
        reply(null)
        reply("Nowak")
        repeat(2) {
            assertEquals("Na który numer: komórka czy dom?", lastSpoken)
            if (it == 0) reply("coś")
        }
        reply("dom")
        confirmAndCall("Karola Nowak", "999")
        assertEquals(listOf(1L), calling.names?.map { it.contact.id })
    }

    @Test
    fun `a similar name waits for yes or no`() = test {
        askFor("Zadzwoń do Karoliny", nowak)
        assertEquals("Czy chodzi o kontakt Karola Nowak?", lastSpoken)
        reply("Nie")
        assertEndsWithoutCall(Answer.NotCalling)

        askFor("Zadzwoń do Karoliny", nowak)
        reply("Karola")
        assertEquals("Czy chodzi o kontakt Karola Nowak?", lastSpoken)
        reply("Tak, proszę")
        assertCalls("Karola Nowak", "111")
        askFor("Zadzwoń do Karoliny", nowak)
        confirmAndCall("Karola Nowak", "111")
    }

    @Test
    fun `more than three contacts are only counted, and the full name narrows them`() = test {
        val names = listOf("Nowak", "Lis", "Kot", "Wilk", "Kot")
        val five = names.mapIndexed { id, name -> contact(id.toLong(), "Karola $name", mobile("$id")) }.toTypedArray()
        askFor("Zadzwoń do Karoli", *five)
        assertEquals("Pasuje 5 kontaktów. Powiedz imię i nazwisko.", lastSpoken)
        reply("Karola Kot")
        assertEquals("Do kogo: Karola Kot 2 czy Karola Kot 4?", lastSpoken)
        reply("drugi")
        confirmAndCall("Karola Kot", "4")

        calling.names = emptyList()
        askFor("Zadzwoń do Karoli", *five.take(4).toTypedArray())
        assertEquals("Pasują 4 kontakty. Powiedz imię i nazwisko.", lastSpoken)
        reply("Karola")
        assertEquals("Pasują 4 kontakty. Powiedz imię i nazwisko.", lastSpoken)
        reply("Tomek")
        assertEndsWithoutCall(Answer.NotCalling)
    }

    @Test
    fun `an unknown name is asked about once and then known`() = test {
        askFor("Zadzwoń do Karo", nowak, lis)
        assertEquals("Nie wiem, kto to jest. Powiedz imię i nazwisko.", lastSpoken)
        reply("Karola Nowak")
        confirmAndCall("Karola Nowak", "111")
        askFor("Zadzwoń do Karo", nowak, lis)
        confirmAndCall("Karola Nowak", "111")
    }

    @Test
    fun `an unknown full name ends without a call`() = test {
        askFor("Zadzwoń do Karo", nowak)
        reply("Adam Wilk")
        assertEquals("Nie wiem, kto to jest. Powiedz imię i nazwisko.", lastSpoken)
        reply("Adam Wilk")
        assertEndsWithoutCall(Answer.NoSuchContact)
        askFor("Zadzwoń do Karo", nowak)
        reply(null)
        reply(null)
        assertEndsWithoutCall(Answer.NotCalling)
    }

    @Test
    fun `a contact without a number matters only if no other fits`() = test {
        val silent = contact(7, "Karola Bez")
        askFor("Zadzwoń do Karoli", silent)
        assertEndsWithoutCall(Answer.ContactWithoutNumber)
        askFor("Zadzwoń do Karoli", silent, nowak)
        confirmAndCall("Karola Nowak", "111")
    }

    @Test
    fun `a contact without a number is not replaced by one of which its name is only a part`() = test {
        val mum = contact(7, "Mama")
        askFor("Zadzwoń do mamy", mum, contact(8, "Mama Tomka", mobile("888")))
        assertEndsWithoutCall(Answer.ContactWithoutNumber)
        askFor("Zadzwoń do mamy", mum, contact(8, "Mama", mobile("888")))
        confirmAndCall("Mama", "888")
    }

    @Test
    fun `a person stored twice is called without a question`() = test {
        listOf("600 100 200", "+48 600 100 200").forEach { number ->
            askFor(
                "Zadzwoń do Karoli",
                contact(1, "Karola Nowak", mobile("600 100 200")), contact(2, "Karola Nowak", mobile(number)),
            )
            confirmAndCall("Karola Nowak", "600 100 200")
        }
    }

    @Test
    fun `namesakes are told apart by the last digits of the number to call`() = test {
        val first = contact(1, "Karola Kot", mobile("600 100 111"))
        val second = contact(2, "Karola Kot", mobile("600 100 222"), mobile("600 100 333", isDefault = true))
        listOf("333", "Karola Kot 333", "Do Karoli Kot 333", "druga").forEach { answer ->
            calling.names = emptyList()
            askFor("Zadzwoń do Karoli", first, second)
            assertEquals("Do kogo: Karola Kot 111 czy Karola Kot 333?", lastSpoken)
            reply(answer)
            confirmAndCall("Karola Kot", "600 100 333")
        }
        calling.names = emptyList()
        askFor("Zadzwoń do Karoli", first, second, lis)
        assertEquals("Do kogo: Karola Kot 111, Karola Kot 333 czy Karola Lis?", lastSpoken)
        reply("Karola Kot")
        assertEquals("Do kogo: Karola Kot 111 czy Karola Kot 333?", lastSpoken)
    }

    @Test
    fun `more than three similar contacts count as none`() = test {
        val four = listOf("Nowak", "Lis", "Kot", "Wilk")
            .mapIndexed { id, name -> contact(id.toLong(), "Karola $name", mobile("$id")) }
        askFor("Zadzwoń do Karoliny", *four.toTypedArray())
        assertEquals("Nie wiem, kto to jest. Powiedz imię i nazwisko.", lastSpoken)
    }

    @Test
    fun `a default number stored again without the mark is still the default`() = test {
        val default = mobile("600 100 200", isDefault = true)
        val copy = mobile("+48 600 100 200")
        val other = mobile("600 100 300")
        listOf(listOf(default, copy, other), listOf(copy, default, other)).forEach { numbers ->
            askFor("Zadzwoń do Karoli", contact(1, "Karola Nowak", *numbers.toTypedArray()))
            confirmAndCall("Karola Nowak", "600 100 200")
        }
    }

    @Test
    fun `the adjectives for a mobile and a home number choose them`() = test {
        val both = contact(1, "Karola Nowak", mobile("111"), PhoneNumber("999", NumberKind.Home))
        mapOf("komórkowy" to "111", "domowy" to "999").forEach { (answer, number) ->
            askFor("Zadzwoń do Karoli", both)
            reply(answer)
            confirmAndCall("Karola Nowak", number)
        }
    }

    @Test
    fun `losing the car after the call was placed does not look like a cancel`() = test {
        calling.contacts = listOf(nowak)
        sayInCar(RecognitionResult.Recognized("Zadzwoń do Karoli"))
        reply("tak")
        endSpeech()
        assertEquals(listOf("111"), placed)
        send(TurnEvent.Shown)
        send(TurnEvent.CarDisconnected)
        assertEquals(Answer.Calling("Karola Nowak"), assertIs<TurnState.Ended>(state).answer)
    }

    @Test
    fun `missing access or unreadable contacts are said`() = test {
        calling.namesReads = 0
        calling.contactsAllowed = false
        askFor("Zadzwoń do Karoli", nowak)
        assertEquals("Dzwonienie jest wyłączone, bo OFFKA nie ma uprawnienia do kontaktów.", lastSpoken)
        assertFalse("contacts" in log)
        assertEquals(0, calling.namesReads)
        assertEndsWithoutCall(Answer.CallFailed(FailureReason.NO_CONTACTS))
        calling.contactsAllowed = true
        calling.allowed = false
        askFor("Zadzwoń do Karoli", nowak)
        assertEquals("Dzwonienie jest wyłączone, bo OFFKA nie ma uprawnienia do telefonu.", lastSpoken)
        assertFalse("contacts" in log)
        assertEquals(0, calling.namesReads)
        assertEndsWithoutCall(Answer.CallFailed(FailureReason.NO_PHONE))
        calling.allowed = true
        mapOf(
            ContactsResult.PermissionMissing to FailureReason.NO_CONTACTS,
            ContactsResult.Unreadable to FailureReason.CONTACTS_UNREADABLE,
        ).forEach { (problem, reason) ->
            calling.problem = problem
            askFor("Zadzwoń do Karoli", nowak)
            assertEndsWithoutCall(Answer.CallFailed(reason))
        }
    }

    @Test
    fun `a call works after the request to repeat, and its question keeps its own retry`() = test {
        calling.contacts = listOf(nowak, lis)
        failFirstRound()
        endSound()
        recognize(RecognitionResult.Recognized("Zadzwoń do Karoli"))
        reply("coś")
        reply("Lis")
        confirmAndCall("Karola Lis", "222")
    }

    @Test
    fun `Android's call screen covering OFFKA ends nothing before the name is remembered`() = test {
        calling.contacts = listOf(nowak, lis)
        sayToPanel(RecognitionResult.Recognized("Zadzwoń do Karoli"))
        reply("Lis")
        reply("tak")
        endSpeech()
        closePanel()
        assertEquals(1, calling.names?.size)
        assertEquals(Phase.ACTING, phase)
        assertFalse(state.keepsPanel)
        calling.sound.complete(Unit)
        runCurrent()
        assertEquals(TurnState.Idle, state)
        assertEquals("focus released", log.last())
    }

    @Test
    fun `calling works in the car, and the button after it does not cancel`() = test {
        calling.contacts = listOf(nowak, lis)
        sayInCar(RecognitionResult.Recognized("Zadzwoń do Karoli"))
        reply("Nowak")
        reply("tak")
        endSpeech()
        assertEquals(listOf("111"), placed)
        press()
        assertEquals("Dzwonię: Karola Nowak.", state.displayText)
        assertEquals(Screen.CAR, state.screen)
    }

    @Test
    fun `printing a call reveals nothing`() = test {
        askFor("Zadzwoń do Karoli", nowak, lis)
        assertFalse("Karol" in state.toString(), state.toString())
        reply("Lis")
        listOf("Karol", "222", "key2").forEach { assertFalse(it in state.toString(), state.toString()) }
    }

    private val kasia = contact(5, "Kasia Zielińska", mobile("555"))
    private val otherKasia = contact(6, "Kasia Lis", mobile("666"))

    @Test
    fun `a beginning almost like that of a call is asked about, and calls only after a yes`() = test {
        listOf("Zadzwonię do Kasi", "Za dzwon do Kasi", "Zadzwonił do Kasi").forEach { phrase ->
            askFor(phrase, kasia, nowak)
            assertEquals("Zadzwonić do: Kasia Zielińska?", lastSpoken)
            assertEquals(listOf("Usłyszano: $phrase"), state.details)
            reply("Tak")
            assertCalls("Kasia Zielińska", "555")

            askFor(phrase, kasia, nowak)
            reply("Nie")
            assertEndsWithoutCall(Answer.NotCalling)

            askFor(phrase, kasia, nowak)
            reply("coś")
            assertEquals("Zadzwonić do: Kasia Zielińska?", lastSpoken)
            reply(null)
            assertEndsWithoutCall(Answer.NotCalling)
        }
        assertEquals(emptyList(), music.names)
        // An exact one still needs no question.
        askFor("Zadzwoń do Kasi", kasia, nowak)
        confirmAndCall("Kasia Zielińska", "555")
    }

    @Test
    fun `an almost right call to one of several contacts or numbers is confirmed after the choice`() = test {
        askFor("Zadzwonię do Kasi", kasia, otherKasia)
        assertEquals("Do kogo: Kasia Zielińska czy Kasia Lis?", lastSpoken)
        reply("Lis")
        assertEquals("Zadzwonić do: Kasia Lis?", lastSpoken)
        assertEquals(emptyList(), placed)
        reply("tak")
        assertCalls("Kasia Lis", "666")
        // Now it is remembered, and still confirmed.
        askFor("Zadzwonię do Kasi", kasia, otherKasia)
        assertEquals("Zadzwonić do: Kasia Lis?", lastSpoken)
        reply("nie")
        assertEndsWithoutCall(Answer.NotCalling)

        calling.names = emptyList()
        askFor("Zadzwonię do Kasi", contact(5, "Kasia", mobile("1"), PhoneNumber("2", NumberKind.Home)))
        assertEquals("Na który numer: komórka czy dom?", lastSpoken)
        reply("dom")
        assertEquals("Zadzwonić do: Kasia?", lastSpoken)
        reply("tak")
        assertCalls("Kasia", "2")
    }

    @Test
    fun `without a contact that fits an almost right call is what it was before`() = test {
        fun check(phrase: String, vararg contacts: Contact) {
            askFor(phrase, *contacts)
            assertEquals(Answer.AskToRepeat.text, lastSpoken)
            cancelAll()
            assertEquals(emptyList(), music.names)
        }
        check("Zadzwonię do lasu", kasia)
        // Only similar, which would be a second guess.
        check("Zadzwonię do Karoliny", nowak)
        check("Dzwonek do drzwi", contact(8, "Drzwi", mobile("888")))
        assertFalse("contacts" in log)
        calling.problem = ContactsResult.Unreadable
        check("Zadzwonię do Kasi", kasia)
        calling.problem = null
        calling.allowed = false
        check("Zadzwonię do Kasi", kasia)
        calling.allowed = true

        music.available = false
        askFor("Zadzwonię do lasu", kasia)
        assertEquals(Answer.AskToRepeat.text, lastSpoken)
        // Also understood when repeated.
        reply("Zadzwonię do Kasi")
        assertEquals("Zadzwonić do: Kasia Zielińska?", lastSpoken)
        reply("nie")
        assertEndsWithoutCall(Answer.NotCalling)
        askFor("Zadzwonię do lasu", kasia)
        reply("Zadzwonię do lasu")
        assertEndsNotUnderstood()
    }

    @Test
    fun `on a locked phone an almost right call names no contact`() = test {
        apps.locked = true
        askFor("Zadzwonię do Kasi", kasia)
        assertEquals(Answer.AskToRepeat.text, lastSpoken)
        assertFalse("contacts" in log)
        send(TurnEvent.Cancel)
        adapters.current.released.complete(Unit)
        runCurrent()

        // Locked during the question: it is neither repeated nor followed by another.
        listOf("coś", null, "Lis").forEach { answer ->
            apps.locked = false
            askFor("Zadzwonię do Kasi", kasia, otherKasia)
            assertEquals("Do kogo: Kasia Zielińska czy Kasia Lis?", lastSpoken)
            apps.locked = true
            reply(answer)
            assertEndsWithoutCall(Answer.NeedsUnlock)
        }
        // A yes needs no question any more.
        apps.locked = false
        askFor("Zadzwonię do Kasi", kasia)
        apps.locked = true
        reply("tak")
        assertCalls("Kasia Zielińska", "555")
    }

    @Test
    fun `a call is guessed among 1100 contacts, which are read once, and an app among 120`() = test {
        val many = Array(1_100) { contact(100L + it, "Imię${'a' + it % 26} Nazwisko${'a' + it % 23} Firma$it", mobile("$it")) }
        install(*Array(119) { "Długa${'a' + it % 26} Nazwa${'a' + it % 23} Aplikacji$it" }, "Audiobookshelf")
        mapOf(
            "Zadzwonię do Kasi" to "Zadzwonić do: Kasia Zielińska?",
            "Zadzwonię do lasu za górami" to Answer.AskToRepeat.text,
            "Otwórz odiobuk szelf" to "Czy chodzi o aplikację Audiobookshelf?",
        ).forEach { (phrase, question) ->
            askFor(phrase, *many, kasia)
            assertEquals(question, lastSpoken)
            assertEquals(1, log.count { it == "contacts" || it == "apps" }, phrase)
            cancelAll()
        }
    }

    private fun TestScope.cancelAll() {
        send(TurnEvent.Cancel)
        adapters.current.released.complete(Unit)
        runCurrent()
    }

    @Test
    fun `a contact without a number is no reason to take a phrase for a call`() = test {
        val silent = contact(7, "Kasia Bez")
        listOf(arrayOf(silent), arrayOf(contact(7, "Kasia"), contact(8, "Kasia Tomka", mobile("888")))).forEach {
            askFor("Zadzwonię do Kasi", *it)
            assertEquals(Answer.AskToRepeat.text, lastSpoken)
            cancelAll()
        }
        calling.names = listOf(RememberedName("do", "Kasi", silent.reference))
        askFor("Zadzwonię do Kasi", silent)
        assertEquals(Answer.AskToRepeat.text, lastSpoken)
        cancelAll()
        calling.names = emptyList()
        askFor("Zadzwonię do Kasi", silent, kasia)
        assertEquals("Zadzwonić do: Kasia Zielińska?", lastSpoken)
    }

    @Test
    fun `an almost right call as the answer about music is asked about, also after nie`() = test {
        listOf("Zadzwonię do Kasi", "Nie, zadzwonię do Kasi", "Nie, za dzwon do Kasi").forEach { answer ->
            askFor(BARE_NAME.text, kasia)
            reply(answer)
            assertEquals("Zadzwonić do: Kasia Zielińska?", lastSpoken, answer)
            reply("tak")
            assertCalls("Kasia Zielińska", "555")
        }
        askFor(BARE_NAME.text, kasia)
        reply("Zadzwonię do Kasi")
        reply("nie")
        assertEndsWithoutCall(Answer.NotCalling)

        // Without a contact that fits, and on a locked phone, it is what it was before.
        listOf("lasu" to false, "Kasi" to true).forEach { (name, locked) ->
            apps.locked = locked
            askFor(BARE_NAME.text, kasia)
            reply("Zadzwonię do $name")
            assertEndsNotUnderstood()
            askFor(BARE_NAME.text, kasia)
            reply("Nie, zadzwonię do $name")
            assertEquals(Answer.SayAgain.text, lastSpoken)
            apps.locked = false
            // The question about music is closed.
            reply("Zadzwonię do Kasi")
            assertEquals("Zadzwonić do: Kasia Zielińska?", lastSpoken)
            cancelAll()
        }
        askFor(BARE_NAME.text, kasia)
        reply("Nie dzwonię do Kasi")
        assertEquals(Answer.SayAgain.text, lastSpoken)
        assertFalse("contacts" in log)
        assertEquals(emptyList(), music.names)
    }

    @Test
    fun `who is meant can be told with an almost right command, which is no yes`() = test {
        listOf("Zadzwonię do Lis", "za dzwon do Lis").forEach { answer ->
            calling.names = emptyList()
            askFor("Zadzwonię do Kasi", kasia, otherKasia)
            reply(answer)
            assertEquals("Zadzwonić do: Kasia Lis?", lastSpoken)
            // Again no yes.
            reply(answer)
            assertEquals("Zadzwonić do: Kasia Lis?", lastSpoken)
            reply("tak")
            assertCalls("Kasia Lis", "666")
        }
        calling.names = emptyList()
        askFor("Zadzwoń do Kasi", kasia, otherKasia)
        reply("Nie zadzwonię do Lis")
        assertEndsWithoutCall(Answer.NotCalling)
        // After an exact command it chooses just like the name alone, here too.
        askFor("Zadzwoń do Kasi", kasia, otherKasia)
        reply("Zadzwonię do Lis")
        confirmAndCall("Kasia Lis", "666")
        calling.names = emptyList()
        askFor("Zadzwoń do Karo", kasia, nowak)
        reply("Zadzwonię do Karoli Nowak")
        confirmAndCall("Karola Nowak", "111")
        // Of many.
        val five = List(5) { contact(20L + it, "Kasia ${"ABCDE"[it]}dam", mobile("$it")) }.toTypedArray()
        askFor("Zadzwonię do Kasi", *five)
        reply("Zadzwonię do Kasi Bdam")
        assertEquals("Zadzwonić do: Kasia Bdam?", lastSpoken)
    }

    @Test
    fun `a phone locked while the contacts are read names none, but in the car the lock does not count`() = test {
        calling.reading = CompletableDeferred()
        askFor("Zadzwonię do Kasi", kasia)
        assertTrue("contacts" in log)
        apps.locked = true
        calling.reading.complete(Unit)
        runCurrent()
        assertEquals(Answer.AskToRepeat.text, lastSpoken)
        cancelAll()

        sayInCar(phrase("Zadzwonię do Kasi"))
        assertEquals("Zadzwonić do: Kasia Zielińska?", lastSpoken)
        replyInCar(phrase("coś"))
        assertEquals("Zadzwonić do: Kasia Zielińska?", lastSpoken)
        replyInCar(phrase("tak"))
        endSpeech()
        assertEquals(listOf("555"), placed)
    }

    @Test
    fun `an exact call on a locked phone asks and calls as on an unlocked one`() = test {
        apps.locked = true
        askFor("Zadzwoń do Karoli", nowak)
        confirmAndCall("Karola Nowak", "111")
        askFor("Zadzwoń do Karoli", nowak, lis)
        assertEquals("Do kogo: Karola Nowak czy Karola Lis?", lastSpoken)
        reply(null)
        assertEquals("Do kogo: Karola Nowak czy Karola Lis?", lastSpoken)
        reply("Lis")
        confirmAndCall("Karola Lis", "222")

        calling.names = emptyList()
        apps.locked = false
        askFor("Zadzwoń do Karoli", nowak, lis)
        apps.locked = true
        reply(null)
        assertEquals("Do kogo: Karola Nowak czy Karola Lis?", lastSpoken)
        reply(null)
        assertEndsWithoutCall(Answer.NotCalling)
    }

    @Test
    fun `with calling off an almost right call reads no contact and is asked to be repeated`() = test {
        optionsStore.options = Options(calls = false)
        askFor("Zadzwonię do Kasi", kasia)
        assertEquals(Answer.AskToRepeat.text, lastSpoken)
        assertFalse("contacts" in log)
    }

    @Test
    fun `in the car on a locked phone without the bypass an almost right call reads no contact`() = test {
        optionsStore.options = Options(lockBehavior = LockBehavior.NO_PERSONAL, carBypassLock = false)
        lockState.locked = true
        calling.contacts = listOf(kasia)
        log.clear()
        sayInCar(phrase("Zadzwonię do Kasi"))
        assertEquals(Answer.NeedsUnlock.text, lastSpoken)
        assertFalse("contacts" in log)
    }

    @Test
    fun `with music off nothing asks whether a phrase is music`() = test {
        optionsStore.options = Options(musicAndPlayback = false)
        listOf(BARE_NAME.text, "Zadzwonię do lasu").forEach { heard ->
            askFor(heard, kasia)
            assertEquals(Answer.AskToRepeat.text, lastSpoken, heard)
            cancelAll()
        }
        assertEquals(emptyList(), music.names)
    }

    @Test
    fun `a refusal by the lock stays on the screen when the sound is in use`() = test {
        optionsStore.options = Options(lockBehavior = LockBehavior.NONE)
        lockState.locked = true
        adapters.focus = FocusResult.Refused
        send(TurnEvent.Assist(Screen.PANEL))
        val ended = assertIs<TurnState.Ended>(state)
        assertEquals(Answer.NeedsUnlock, ended.answer)
        assertTrue(ended.startRefusal)
    }

    @Test
    fun `an almost right call that was cut off teaches no name`() = test {
        askForCut("Zadzwonię do Kasi", kasia, otherKasia)
        reply("Lis")
        assertEquals("Zadzwonić do: Kasia Lis?", lastSpoken)
        reply("tak")
        assertCalls("Kasia Lis", "666")
        assertEquals(emptyList(), calling.names)
        // Unlike one that was heard to its end.
        askFor("Zadzwonię do Kasi", kasia, otherKasia)
        reply("Lis")
        reply("tak")
        assertCalls("Kasia Lis", "666")
        assertEquals(1, calling.names?.size)
    }

    @Test
    fun `an app that sounds like the spoken name is asked about before one that only looks like it`() = test {
        install("Facebook", "Fejsbok")
        say(phrase("Otwórz fejsbuk"))
        assertEquals("Czy chodzi o aplikację Facebook?", lastSpoken)
        reply("tak")
        assertOpens("Facebook")
        install("Slack", "Mislaki")
        say(phrase("Otwórz mi slak"))
        assertEquals("Czy chodzi o aplikację Mislaki?", lastSpoken)
    }

    @Test
    fun `printing an almost right call reveals nothing, and neither does the log`() = test {
        askFor("Zadzwonię do Kasi", kasia, otherKasia)
        listOf("Kasi", "555", "Zadzwo").forEach { assertFalse(it in state.toString(), state.toString()) }
        assertFalse(noted.any { "Kasi" in it || "Zadzwo" in it }, "$noted")
    }

    @Test
    fun `an app whose name was written down by its sound waits for yes or no`() = test {
        install("Audiobookshelf", "Zegar")
        listOf("Otwórz odiobuk szelf", "Otwórz audio book self").forEach {
            say(phrase(it))
            assertEquals("Czy chodzi o aplikację Audiobookshelf?", lastSpoken)
            assertEquals(emptyList(), apps.onPhone.opened)
            reply("Tak")
            assertOpens("Audiobookshelf")
            ownNames = emptyList()
            say(phrase(it))
            reply("Nie")
            assertOpensNothing(Answer.NotOpening, "Nie otwieram.")
        }
    }

    private fun install(vararg names: String) {
        apps.apps = names.map { App("id of $it", it) }
    }

    private fun phrase(text: String) = RecognitionResult.Recognized(text)

    /** One phrase for every kind of Command, so that the tests below cannot skip one after it is added. */
    private fun commandPhrases(): List<Pair<String, Command>> = listOf(
        "Nawiguj do Krakowa",
        "Pauza",
        "Zagraj album Kid A",
        "Zadzwoń do Karoli",
        "Oddzwoń",
        "Wyślij SMS do Karoli: będę za 5 minut",
        "Przeczytaj wiadomość",
        "Odpisz Karoli: już jadę",
        "Napisz do Karoli na WhatsAppie",
        "Otwórz Spotify",
        "Minutnik na 10 minut",
        "Budzik na 17",
        "Wyłącz budzik",
        "Dodaj kino pojutrze",
        "Przypomnij mi jutro o ósmej o lekach",
        "Co mam jutro?",
        "Która godzina?",
        "Jaki dziś dzień?",
        "Jaki dzień tygodnia będzie jutro?",
        "Ile mam baterii?",
        "Co potrafisz?",
        "Co gra?",
        "Ile to 12 razy 7?",
        "Ile kilogramów to 10 funtów?",
        "Ciszej",
        "Mów ciszej",
        "Włącz latarkę",
        "Włącz nie przeszkadzać",
    ).map { text -> text to assertIs<Command>(interpret(text), text) }

    private fun TestScope.endOpening(result: OpeningResult, opener: FakeApps.Opener = apps.onPhone) {
        opener.answer.complete(result)
        runCurrent()
    }

    /** The phone is asked to open the app called [name], and nothing else, and it opens. */
    private fun TestScope.assertOpens(name: String) {
        assertEquals(listOf("id of $name"), apps.onPhone.opened.map { it.id })
        endOpening(OpeningResult.Opened(name))
        assertEquals("Otwieram: $name.", lastSpoken)
        endSpeech()
        assertEquals(Answer.OpeningApp(name), assertIs<TurnState.Ended>(state).answer)
        apps.onPhone.opened.clear()
    }

    private fun TestScope.assertOpensNothing(answer: Answer, spokenText: String) {
        assertEquals(spokenText, lastSpoken)
        endSpeech()
        assertEquals(answer, assertIs<TurnState.Ended>(state).answer)
        assertEquals("focus released", log.last())
        assertEquals(emptyList(), apps.onPhone.opened)
        assertEquals(emptyList(), apps.inCar.opened)
    }

    @Test
    fun `an app is opened first and then named`() = test {
        install("Spotify", "Audiobookshelf")
        say(phrase("Otwórz Audiobookshelf"))
        assertEquals(Phase.ACTING, phase)
        assertOpens("Audiobookshelf")
        assertEquals(
            listOf(
                "apps", "open on phone", "focus SPEAKING", "speech: Otwieram: Audiobookshelf.", "speech ended",
                "focus released",
            ),
            log.drop(5),
        )
    }

    @Test
    fun `the answer finishes after the app covered OFFKA, and returning starts anew`() = test {
        install("Spotify")
        sayToPanel(phrase("Otwórz Spotify"))
        endOpening(OpeningResult.Opened("Spotify"))
        closePanel()
        assertEquals(Phase.SPEAKING, phase)
        assertFalse(state.keepsPanel)
        endSpeech()
        assertEquals(TurnState.Idle, state)
        assertEquals("focus released", log.last())
    }

    @Test
    fun `phrases for navigation, music and calls never look for an app`() = test {
        // One of that name each, so that a mistake would open it.
        install("Muzyka", "Utwór", "Następny", "Dom", "Karola", "Rozdział", "Dalej")
        listOf(
            "Prowadź do domu", "Włącz muzykę", "Uruchom utwór Muzyka", "Zagraj Muzyka", "Włącz następny utwór",
            "Włącz następny", "Włącz dalej", "Włącz rozdział", "Następny", "Zadzwoń do Karoli", "Połącz mnie z Karolą",
        ).forEach {
            say(phrase(it))
            send(TurnEvent.Cancel)
            adapters.current.released.complete(Unit)
            (music.calls + playback.calls).forEach { call -> call.answer.complete(ActionResult.Started) }
            runCurrent()
        }
        assertFalse("apps" in log)
    }

    @Test
    fun `on a locked phone nothing is opened or asked, whatever is installed`() = test {
        apps.locked = true
        install("Mapy offline", "Mapy turystyczne")
        listOf("Otwórz Mapy", "Otwórz Mapy offline", "Otwórz Netflix").forEach {
            sayToPanel(phrase(it))
            assertOpensNothing(Answer.NeedsUnlock, "Telefon jest zablokowany. Odblokuj go i powtórz polecenie.")
            closePanel()
        }
        assertFalse("apps" in log, "not even read")
    }

    @Test
    fun `a phone locked while the apps are read is not asked about them`() = test {
        install("Mapy offline", "Mapy turystyczne")
        apps.reading = CompletableDeferred()
        say(phrase("Otwórz Mapy"))
        apps.locked = true
        apps.reading.complete(Unit)
        runCurrent()
        assertOpensNothing(Answer.NeedsUnlock, Answer.NeedsUnlock.text)
    }

    @Test
    fun `a question about apps is neither repeated nor narrowed on a phone locked since`() = test {
        install("Mapy offline", "Mapy turystyczne", "Mapy offline", "Zegar")
        // Unclear, silence, one that narrows, and one that chooses.
        listOf("Jaka jest pogoda", null, "offline", "turystyczne").forEach { answer ->
            apps.locked = false
            say(phrase("Otwórz Mapy"))
            assertEquals("Którą aplikację: Mapy offline czy Mapy turystyczne?", lastSpoken)
            apps.locked = true
            reply(answer)
            assertOpensNothing(Answer.NeedsUnlock, Answer.NeedsUnlock.text)
        }
        // The lock can also come between the choice and the launch.
        apps.locked = false
        say(phrase("Otwórz Zegar"))
        endOpening(OpeningResult.NeedsUnlock)
        assertEquals(Answer.NeedsUnlock.text, lastSpoken)
    }

    @Test
    fun `a phone locked during a question about a contact changes nothing`() = test {
        askFor("Zadzwoń do Karoli", nowak, lis)
        apps.locked = true
        reply("coś")
        assertEquals("Do kogo: Karola Nowak czy Karola Lis?", lastSpoken)
        reply("Lis")
        confirmAndCall("Karola Lis", "222")
    }

    @Test
    fun `a missing app, unreadable apps and a refused launch are said`() = test {
        install("Spotify")
        say(phrase("Włącz Netfliksa"))
        assertOpensNothing(Answer.NoSuchApp, "Nie mam takiej aplikacji.")
        // OFFKA itself is not in the list.
        say(phrase("Otwórz OFFKA"))
        assertOpensNothing(Answer.NoSuchApp, "Nie mam takiej aplikacji.")
        apps.apps = null
        say(phrase("Otwórz Spotify"))
        assertOpensNothing(Answer.OpeningFailed(FailureReason.APPS_UNREADABLE), "Nie udało się otworzyć aplikacji.")
        install("Spotify")
        say(phrase("Otwórz Spotify"))
        endOpening(OpeningResult.Failed(FailureReason.REFUSED))
        assertEquals("Nie udało się otworzyć aplikacji.", lastSpoken)
        endSpeech()
        assertEquals(Answer.OpeningFailed(FailureReason.REFUSED), assertIs<TurnState.Ended>(state).answer)
    }

    @Test
    fun `the verb alone is asked about once`() = test {
        say(phrase("Otwórz"))
        assertEquals(Answer.AskToRepeat.text, lastSpoken)
        install("Spotify")
        reply("Otwórz Spotify")
        assertOpens("Spotify")
    }

    @Test
    fun `the whole name opens at once, and several matches are asked about`() = test {
        install("Mapy offline", "Mapy", "Mapy turystyczne")
        say(phrase("Otwórz Mapy"))
        assertOpens("Mapy")

        install("Mapy offline", "Mapy turystyczne", "Zegar")
        listOf("Turystyczne", "Otwórz Mapy turystyczne", "Tę drugą, proszę").forEach {
            say(phrase("Otwórz Mapy"))
            assertEquals("Którą aplikację: Mapy offline czy Mapy turystyczne?", lastSpoken)
            assertEquals(emptyList(), apps.onPhone.opened)
            reply(it)
            assertOpens("Mapy turystyczne")
        }
    }

    @Test
    fun `an unclear choice of an app is asked about once more, and a refusal ends at once`() = test {
        install("Mapy offline", "Mapy turystyczne", "Zegar")
        listOf("Jaka jest pogoda", null, "Mapy", "trzecia", "Zegar").forEach { unclear ->
            say(phrase("Otwórz Mapy"))
            repeat(2) {
                assertEquals("Którą aplikację: Mapy offline czy Mapy turystyczne?", lastSpoken)
                reply(unclear)
            }
            assertOpensNothing(Answer.NotOpening, "Nie otwieram.")
        }
        listOf("Nie", "Żadną", "Anuluj").forEach { refusal ->
            say(phrase("Otwórz Mapy"))
            reply(refusal)
            assertOpensNothing(Answer.NotOpening, "Nie otwieram.")
        }
        say(phrase("Otwórz Mapy"))
        reply(null)
        reply("pierwszą")
        assertOpens("Mapy offline")
    }

    @Test
    fun `more than three apps are only counted, and the full name narrows them`() = test {
        install("Mapy offline", "Mapy turystyczne", "Mapy nieba", "Mapy pogody")
        say(phrase("Otwórz Mapy"))
        assertEquals("Pasują 4 aplikacje. Powiedz pełną nazwę.", lastSpoken)
        reply("Mapy")
        assertEquals("Pasują 4 aplikacje. Powiedz pełną nazwę.", lastSpoken)
        reply("Mapy nieba")
        assertOpens("Mapy nieba")
    }

    @Test
    fun `an app with a similar name waits for yes or no`() = test {
        install("Audiobookshelf", "Zegar")
        listOf(
            "Tak", "Tak, otwórz", "Tak, otwórz tę aplikację", "Audiobookshelf", "Tak, Audiobookshelf",
            "Chodzi o Audiobookshelf",
        ).forEach {
            say(phrase("Otwórz Audiobuk szelf"))
            assertEquals("Czy chodzi o aplikację Audiobookshelf?", lastSpoken)
            assertEquals(emptyList(), apps.onPhone.opened)
            reply(it)
            assertOpens("Audiobookshelf")
            assertEquals(1, ownNames?.size, "each of them is a yes")
            ownNames = emptyList()
        }
        say(phrase("Otwórz Audiobuk szelf"))
        reply("Nie")
        assertOpensNothing(Answer.NotOpening, "Nie otwieram.")
        say(phrase("Otwórz Audiobuk szelf"))
        // Only similar again, and another app.
        reply("Audiobuk szelf")
        reply("Tak, Zegar")
        assertOpensNothing(Answer.NotOpening, "Nie otwieram.")
    }

    @Test
    fun `mi belongs to the name if there is an app of such a name`() = test {
        install("Google Home", "Mi Home", "Spotify")
        say(phrase("Otwórz Mi Home"))
        assertOpens("Mi Home")
        say(phrase("Otwórz mi Spotify"))
        assertOpens("Spotify")
        say(phrase("Otwórz Home"))
        assertEquals("Którą aplikację: Google Home czy Mi Home?", lastSpoken)
        reply("Mi Home")
        assertOpens("Mi Home")
        say(phrase("Otwórz Home"))
        reply("Otwórz mi Google")
        assertOpens("Google Home")
    }

    @Test
    fun `apps of one name are told apart by their positions`() = test {
        mapOf(2 to "Są 2 aplikacje Zegar. Pierwsza czy druga?", 4 to "Są 4 aplikacje Zegar. Pierwsza, druga czy trzecia?")
            .forEach { (count, question) ->
                apps.apps = List(count) { App("id $it", "Zegar") }
                say(phrase("Otwórz Zegar"))
                assertEquals(question, lastSpoken)
                // Tells nothing, so it is asked once more.
                reply("Zegar")
                assertEquals(question, lastSpoken)
                reply("Ta druga")
                assertEquals(listOf("id 1"), apps.onPhone.opened.map { it.id })
                apps.onPhone.opened.clear()
                endOpening(OpeningResult.Opened("Zegar"))
                endSpeech()
            }
    }

    @Test
    fun `apps of one name count as one next to others`() = test {
        apps.apps = listOf(App("a", "Mapy offline"), App("b", "Mapy offline"), App("c", "Mapy offline"), App("d", "Mapy nieba"))
        say(phrase("Otwórz Mapy"))
        assertEquals("Którą aplikację: Mapy offline czy Mapy nieba?", lastSpoken)
        reply("druga")
        assertEquals(listOf("d"), apps.onPhone.opened.map { it.id })
        apps.onPhone.opened.clear()
        endOpening(OpeningResult.Opened("Mapy nieba"))
        endSpeech()
        say(phrase("Otwórz Mapy"))
        reply("offline")
        assertEquals("Są 3 aplikacje Mapy offline. Pierwsza, druga czy trzecia?", lastSpoken)
        reply("trzecią")
        assertEquals(listOf("c"), apps.onPhone.opened.map { it.id })
    }

    @Test
    fun `two similar apps of one name are asked about by name and then by position`() = test {
        apps.apps = listOf(App("a", "Audiobookshelf"), App("b", "Audiobookshelf"))
        say(phrase("Otwórz Audiobuk szelf"))
        assertEquals("Czy chodzi o aplikację Audiobookshelf?", lastSpoken)
        reply("Tak")
        assertEquals("Są 2 aplikacje Audiobookshelf. Pierwsza czy druga?", lastSpoken)
        reply("pierwsza")
        assertEquals(listOf("a"), apps.onPhone.opened.map { it.id })
    }

    @Test
    fun `an answer that narrows the apps asks a new question with its own retry`() = test {
        install("Mapy offline Polska", "Mapy offline Czechy", "Mapy nieba")
        say(phrase("Otwórz Mapy"))
        // The first question has used its retry.
        reply("coś")
        reply("offline")
        repeat(2) {
            assertEquals("Którą aplikację: Mapy offline Polska czy Mapy offline Czechy?", lastSpoken)
            if (it == 0) reply("coś")
        }
        reply("druga")
        assertOpens("Mapy offline Czechy")
    }

    @Test
    fun `cancelling before the app is opened opens nothing`() = test {
        install("Mapy offline", "Mapy turystyczne")
        say(phrase("Otwórz Mapy"))
        send(TurnEvent.Cancel)
        adapters.current.released.complete(Unit)
        runCurrent()
        assertEquals(TurnState.Ended(Answer.Cancelled), state)
        assertEquals(emptyList(), apps.onPhone.opened)
    }

    @Test
    fun `in the car an app is opened only there, also with the phone locked`() = test {
        apps.locked = true
        // AARE knows only the name, so there is nothing to choose between.
        apps.apps = listOf(App("a", "Mapy"), App("b", "MAPY"), App("c", "Vela"))
        sayInCar(phrase("Otwórz Mapy"))
        assertEquals(listOf("Mapy"), apps.inCar.opened.map { it.name })
        // AARE can replace OFFKA before it answers.
        send(TurnEvent.Hidden(Screen.CAR))
        endOpening(OpeningResult.Opened("Mapy"), apps.inCar)
        assertEquals("Otwieram: Mapy.", lastSpoken)
        endSpeech()
        assertEquals(TurnState.Idle, state)
        assertEquals(emptyList(), apps.onPhone.opened)
    }

    @Test
    fun `the car's bar is not closed after an app was opened`() = test {
        install("Spotify")
        sayInCar(phrase("Otwórz Spotify"))
        endOpening(OpeningResult.Opened("spotify"), apps.inCar)
        endSpeech()
        assertEquals(
            TurnState.Ended(Answer.OpeningApp("Spotify"), phrase("Otwórz Spotify"), screen = Screen.CAR),
            state,
        )
        assertFalse(state.closesBar)
        assertFalse(state.busyInCar)
    }

    @Test
    fun `whatever goes wrong in the car is said, and nothing opens on the phone`() = test {
        install("Mapy offline", "Vela")
        mapOf(
            OpeningResult.Opened("Mapy") to "Otworzyła się inna aplikacja: Mapy.",
            OpeningResult.OpenedUnknown to "Nie wiem, która aplikacja się otworzyła.",
            OpeningResult.Failed(FailureReason.NOT_IN_CAR) to "Aplikacja Vela nie otwiera się na ekranie samochodu.",
            OpeningResult.Failed(FailureReason.NOT_CAR_ASSISTANT) to
                "Nie udało się otworzyć aplikacji, bo OFFKA nie jest wybranym asystentem w AARE.",
            OpeningResult.Failed(FailureReason.CAR_REFUSED) to
                "Nie udało się otworzyć aplikacji, bo AARE odrzuciło polecenie.",
            OpeningResult.Failed(FailureReason.CAR_SILENT) to "Nie udało się otworzyć aplikacji, bo AARE nie odpowiada.",
        ).forEach { (result, text) ->
            sayInCar(phrase("Otwórz Velę"))
            endOpening(result, apps.inCar)
            assertEquals(listOf(text), spoken)
            endSpeech()
            assertEquals(text, state.displayText)
            closeBar()
        }
        assertEquals(emptyList(), apps.onPhone.opened)
    }

    @Test
    fun `an app is chosen in the car as on the phone`() = test {
        install("Mapy offline", "Mapy turystyczne")
        sayInCar(phrase("Otwórz Mapy"))
        assertEquals("Którą aplikację: Mapy offline czy Mapy turystyczne?", lastSpoken)
        // The question alone must not count as an opened app.
        assertFalse(assertIs<TurnState.InSession>(state).appOpened)
        reply("offline")
        assertEquals(listOf("Mapy offline"), apps.inCar.opened.map { it.name })
        assertEquals("Wykonuję…", state.displayText)
        assertEquals(listOf("Usłyszano: offline"), state.details, "the answered question is gone")
        // The sound going to the opened app before AARE answers does not cancel.
        adapters.losses.last()()
        runCurrent()
        assertEquals(Phase.ACTING, phase)
        endOpening(OpeningResult.Opened("Mapy offline"), apps.inCar)
        assertEquals("Otwieram: Mapy offline.", lastSpoken)
    }

    private var ownNames
        get() = apps.names.stored
        set(names) { apps.names.stored = names }

    @Test
    fun `an app is opened by the user's own name in every form, before the names of installed apps`() = test {
        install("Audiobookshelf", "Audiobooki", "Zegar")
        ownNames = listOf(
            AppName("audiobooki", "id of Audiobookshelf"), AppName("książka", "id of Audiobookshelf"),
            AppName("Mi Dom", "id of Zegar"),
        )
        listOf(
            "Otwórz audiobooki", "Włącz mi Audiobooki", "Otwórz aplikację audio booki", "Otwórz książkę", "Otwórz ksiazka",
        ).forEach {
            say(phrase(it))
            assertOpens("Audiobookshelf")
        }
        say(phrase("Otwórz Mi Dom"))
        assertOpens("Zegar")
        assertEquals(3, ownNames?.size)
        // Only the whole name is the user's.
        say(phrase("Otwórz audiobooki offline"))
        assertOpensNothing(Answer.NoSuchApp, Answer.NoSuchApp.text)
        sayInCar(phrase("Otwórz audiobooki"))
        assertEquals(listOf("Audiobookshelf"), apps.inCar.opened.map { it.name })
        assertEquals(emptyList(), apps.onPhone.opened)
    }

    @Test
    fun `an own name opens nothing on a locked phone`() = test {
        install("Audiobookshelf")
        ownNames = listOf(AppName("audiobooki", "id of Audiobookshelf"))
        apps.locked = true
        say(phrase("Otwórz audiobooki"))
        assertOpensNothing(Answer.NeedsUnlock, Answer.NeedsUnlock.text)
        apps.locked = false
        apps.reading = CompletableDeferred()
        say(phrase("Otwórz audiobooki"))
        apps.locked = true
        apps.reading.complete(Unit)
        runCurrent()
        assertOpensNothing(Answer.NeedsUnlock, Answer.NeedsUnlock.text)
    }

    @Test
    fun `a similar name is remembered after a yes, and not asked about again`() = test {
        install("Audiobookshelf", "Zegar")
        say(phrase("Otwórz odiobuk szelf"))
        reply("Tak")
        assertEquals(emptyList(), ownNames, "not opened yet")
        assertOpens("Audiobookshelf")
        assertEquals(listOf(AppName("odiobuk szelf", "id of Audiobookshelf")), ownNames)
        say(phrase("Otwórz odiobuk szelf"))
        assertOpens("Audiobookshelf")
        // As after removing it on the screen.
        ownNames = emptyList()
        say(phrase("Otwórz odiobuk szelf"))
        assertEquals("Czy chodzi o aplikację Audiobookshelf?", lastSpoken)
    }

    @Test
    fun `a similar name is remembered in the car too, unless it is unclear which app has it`() = test {
        install("Audiobookshelf")
        sayInCar(phrase("Otwórz odiobuk szelf"))
        reply("Tak")
        endOpening(OpeningResult.Opened("Audiobookshelf"), apps.inCar)
        assertEquals(listOf(AppName("odiobuk szelf", "id of Audiobookshelf")), ownNames)
        endSpeech()
        closeBar()
        ownNames = emptyList()
        apps.apps = listOf(App("a", "Audiobookshelf"), App("b", "Audiobookshelf"))
        sayInCar(phrase("Otwórz odiobuk szelf"))
        reply("Tak")
        endOpening(OpeningResult.Opened("Audiobookshelf"), apps.inCar)
        assertEquals(emptyList(), ownNames)
    }

    @Test
    fun `of two similar apps of one name the chosen one is remembered`() = test {
        apps.apps = listOf(App("a", "Audiobookshelf"), App("b", "Audiobookshelf"))
        say(phrase("Otwórz odiobuk szelf"))
        reply("Tak")
        reply("druga")
        endOpening(OpeningResult.Opened("Audiobookshelf"))
        assertEquals(listOf(AppName("odiobuk szelf", "b")), ownNames)
    }

    @Test
    fun `nothing is remembered without a yes, an opened app or a similar name said in full`() = test {
        install("Audiobookshelf", "Mapy offline", "Mapy nieba")
        say(phrase("Otwórz odiobuk szelf"))
        reply("Nie")
        assertOpensNothing(Answer.NotOpening, Answer.NotOpening.text)
        say(phrase("Otwórz odiobuk szelf"))
        reply("Tak")
        endOpening(OpeningResult.Failed(FailureReason.REFUSED))
        endSpeech()
        apps.onPhone.opened.clear()
        say(cut("Otwórz odiobuk szelf"))
        reply("Tak")
        assertOpens("Audiobookshelf")
        // A part of a name, which can mean either.
        say(phrase("Otwórz Mapy"))
        reply("nieba")
        assertOpens("Mapy nieba")
        assertEquals(emptyList(), ownNames)
    }

    @Test
    fun `mi is remembered only if it belongs to the name`() = test {
        install("Audiobookshelf")
        say(phrase("Otwórz mi odiobuk szelf"))
        reply("Tak")
        assertOpens("Audiobookshelf")
        assertEquals(listOf("odiobuk szelf"), ownNames?.map { it.name })
        ownNames = emptyList()
        install("Slack", "Mislaki")
        say(phrase("Otwórz mi slak"))
        reply("Tak")
        assertOpens("Mislaki")
        assertEquals(listOf("mi slak"), ownNames?.map { it.name })
    }

    @Test
    fun `the name of a removed app opens no other one, and works again once it is installed`() = test {
        install("Audiobooki")
        ownNames = listOf(AppName("audiobooki", "id of Audiobookshelf"))
        say(phrase("Otwórz audiobooki"))
        assertOpensNothing(Answer.NoSuchApp, "Nie mam takiej aplikacji.")
        install("Audiobooki", "Audiobookshelf")
        say(phrase("Otwórz audiobooki"))
        assertOpens("Audiobookshelf")
    }

    @Test
    fun `a name that fits those of two apps is asked about`() = test {
        install("Spotify", "Zegar")
        ownNames = listOf(AppName("Franek", "id of Spotify"), AppName("Frank", "id of Zegar"))
        say(phrase("Otwórz Franka"))
        assertEquals("Którą aplikację: Spotify czy Zegar?", lastSpoken)
        reply("Zegar")
        assertOpens("Zegar")
    }

    @Test
    fun `one name can mean an app and a contact`() = test {
        install("Spotify")
        ownNames = listOf(AppName("Kasia", "id of Spotify"))
        calling.names = listOf(RememberedName(null, "Kasia", nowak.reference))
        say(phrase("Otwórz Kasię"))
        assertOpens("Spotify")
        askFor("Zadzwoń do Kasi", nowak)
        confirmAndCall("Karola Nowak", "111")
    }

    @Test
    fun `if own names cannot be read, an app is opened only after a yes, and nothing is learned or denied`() = test {
        install("Spotify", "Audiobookshelf")
        ownNames = null
        say(phrase("Otwórz Spotify"))
        assertEquals("Czy chodzi o aplikację Spotify?", lastSpoken)
        assertEquals(emptyList(), apps.onPhone.opened)
        reply("Tak")
        assertOpens("Spotify")
        say(phrase("Otwórz odiobuk szelf"))
        reply("Tak")
        assertOpens("Audiobookshelf")
        assertNull(ownNames)
        // It could be one of them.
        say(phrase("Otwórz książki"))
        assertOpensNothing(Answer.OpeningFailed(FailureReason.APPS_UNREADABLE), "Nie udało się otworzyć aplikacji.")
    }

    @Test
    fun `own names and apps are read side by side`() = test {
        install("Spotify")
        apps.names.delay = 5.seconds
        apps.reading = CompletableDeferred()
        say(phrase("Otwórz Spotify"))
        assertEquals("apps", log.last(), "the apps do not wait for the names")
        apps.reading.complete(Unit)
        runCurrent()
        assertEquals(emptyList(), apps.onPhone.opened)
        advanceTimeBy(5.seconds)
        runCurrent()
        assertOpens("Spotify")
    }

    @Test
    fun `a name is learned if it is unknown which app AARE opened, but not if it was another`() = test {
        install("Audiobookshelf")
        mapOf(OpeningResult.Opened("Audible") to 0, OpeningResult.OpenedUnknown to 1).forEach { (result, learned) ->
            sayInCar(phrase("Otwórz odiobuk szelf"))
            reply("Tak")
            endOpening(result, apps.inCar)
            assertEquals(learned, ownNames?.size, "$result")
            endSpeech()
            closeBar()
        }
    }

    @Test
    fun `learning never replaces a name of the user's`() = test {
        install("Audiobookshelf", "Zegar")
        say(phrase("Otwórz odiobuk szelf"))
        // Given on the screen in the meantime.
        val given = AppName("odiobuk szelf", "id of Zegar")
        ownNames = listOf(given)
        reply("Tak")
        assertOpens("Audiobookshelf")
        assertEquals(listOf(given), ownNames)
    }

    @Test
    fun `choosing between two similar names teaches nothing`() = test {
        install("Audiobookshelf", "Audiobookshelv")
        say(phrase("Otwórz Audiobookshelx"))
        assertEquals("Którą aplikację: Audiobookshelf czy Audiobookshelv?", lastSpoken)
        reply("pierwsza")
        assertOpens("Audiobookshelf")
        assertEquals(emptyList(), ownNames)
    }

    @Test
    fun `a name and the same with mi can mean different apps`() = test {
        install("Spotify", "Zegar")
        ownNames = listOf(AppName("Dom", "id of Spotify"), AppName("Mi Dom", "id of Zegar"))
        say(phrase("Otwórz Dom"))
        assertOpens("Spotify")
        say(phrase("Otwórz Mi Dom"))
        assertOpens("Zegar")
    }

    @Test
    fun `if one of two names that fit has lost its app, the other is asked about`() = test {
        install("Zegar")
        ownNames = listOf(AppName("Franek", "id of Spotify"), AppName("Frank", "id of Zegar"))
        say(phrase("Otwórz Franka"))
        assertEquals("Czy chodzi o aplikację Zegar?", lastSpoken)
        assertEquals(emptyList(), apps.onPhone.opened)
        reply("Tak")
        assertOpens("Zegar")
        assertEquals(2, ownNames?.size)
    }

    @Test
    fun `printing an own name reveals nothing`() = test {
        install("Audiobookshelf")
        say(phrase("Otwórz odiobuk szelf"))
        assertFalse("odiobuk" in state.toString(), state.toString())
        assertFalse("audio" in AppName("audiobooki", "audio").toString())
    }

    @Test
    fun `printing an app reveals nothing`() = test {
        install("Mapy offline", "Mapy turystyczne")
        say(phrase("Otwórz Mapy"))
        assertFalse("Mapy" in state.toString(), state.toString())
        reply("offline")
        endOpening(OpeningResult.Opened("Mapy offline"))
        assertFalse("Mapy" in state.toString(), state.toString())
    }

    private fun calendar(id: Long, isShown: Boolean = true, isMain: Boolean = false, acceptsEvents: Boolean = true) =
        PhoneCalendar(id, "Calendar $id", "account", "type", acceptsEvents, isMain, isShown)

    private fun TestScope.endAdding(result: AddingResult = AddingResult.ADDED) {
        calendars.answer.complete(result)
        runCurrent()
    }

    /** Exactly one event is handed to Android, and nothing is said before Android has confirmed it. */
    private fun TestScope.assertAdds(text: String): NewEvent {
        val event = calendars.added.single()
        assertEquals(Phase.ACTING, phase)
        val before = spoken.size
        endAdding()
        assertEquals(before + 1, spoken.size)
        assertEquals(text, lastSpoken)
        endSpeech()
        assertEquals(text, assertIs<TurnState.Ended>(state).displayText)
        assertEquals("focus released", log.last())
        calendars.added.clear()
        return event
    }

    private fun TestScope.assertAddsNothing(text: String) {
        assertEquals(text, lastSpoken)
        endSpeech()
        assertEquals(text, assertIs<TurnState.Ended>(state).displayText)
        assertEquals(emptyList(), calendars.added)
    }

    private fun hours(start: String, end: String) =
        NewEventTime.Hours(LocalDateTime.parse(start).atZone(now.zone), LocalDateTime.parse(end).atZone(now.zone))

    @Test
    fun `an event is added, confirmed and then repeated in full`() = test {
        say(phrase("Dodaj spotkanie z Karolą 8 stycznia o dziesiątej"))
        val event = assertAdds("Dodane: Spotkanie z Karolą, piątek 8 stycznia, od 10:00 do 11:00.")
        assertEquals(NewEvent(1, "Spotkanie z Karolą", hours("2027-01-08T10:00", "2027-01-08T11:00"), 60), event)
        assertEquals(listOf("calendars", "add"), log.filter { it == "calendars" || it == "add" })
    }

    @Test
    fun `birthdays repeat every year without an hour, and happen once with one`() = test {
        now = now.withHour(9)
        say(phrase("Dodaj mi do kalendarza urodziny na dziś na dwunastą"))
        assertEquals(
            NewEvent(1, "Urodziny", hours("2026-12-27T12:00", "2026-12-27T13:00"), 60),
            assertAdds("Dodane: Urodziny, niedziela 27 grudnia, od 12:00 do 13:00."),
        )
        say(phrase("Dodaj urodziny Karoli 3 stycznia"))
        assertEquals(
            NewEvent(1, "Urodziny Karoli", NewEventTime.WholeDay(LocalDate.of(2027, 1, 3), everyYear = true), 900),
            assertAdds("Dodane: Urodziny Karoli, niedziela 3 stycznia, cały dzień, co roku."),
        )
        say(phrase("Dodaj urlop pojutrze"))
        assertEquals(
            NewEvent(1, "Urlop", NewEventTime.WholeDay(LocalDate.of(2026, 12, 29), everyYear = false), 900),
            assertAdds("Dodane: Urlop, wtorek 29 grudnia, cały dzień."),
        )
        say(phrase("Dodaj imieniny 29 lutego"))
        assertAdds("Dodane: Imieniny, wtorek 29 lutego 2028, cały dzień, co roku.")
    }

    @Test
    fun `what is missing is asked for, once more after an unclear answer`() = test {
        say(phrase("Dodaj dentystę o dziesiątej"))
        assertEquals("Na jaki dzień?", lastSpoken)
        reply("Nie wiem")
        assertAddsNothing("Nie dodaję.")

        say(phrase("Dodaj dentystę o dziesiątej"))
        reply("kiedyś")
        assertEquals("Na jaki dzień?", lastSpoken)
        reply(null)
        assertAddsNothing("Nie dodaję.")

        say(phrase("Dodaj dentystę o dziesiątej"))
        reply(null)
        reply("jutro, proszę")
        assertAdds("Dodane: Dentystę, poniedziałek 28 grudnia, od 10:00 do 11:00.")

        say(phrase("Dodaj wydarzenie na jutro"))
        assertEquals("Jak nazwać wydarzenie?", lastSpoken)
        reply("...")
        assertEquals("Jak nazwać wydarzenie?", lastSpoken)
        reply("urodziny Karoli")
        assertAdds("Dodane: Urodziny Karoli, poniedziałek 28 grudnia, cały dzień, co roku. " +
            "Tym razem bez przypomnienia, bo jest już za późno.")

        say(phrase("Dodaj wydarzenie"))
        reply("Kino")
        assertEquals("Na jaki dzień?", lastSpoken, "each question has its own retry")
        reply("w piątek o osiemnastej")
        assertAdds("Dodane: Kino, piątek 1 stycznia, od 18:00 do 19:00.")
    }

    @Test
    fun `an impossible or a second day or hour is asked for`() = test {
        listOf("30 lutego", "jutro i pojutrze", "3 stycznia 2025", "od 3 do 5 stycznia").forEach { day ->
            say(phrase("Dodaj urlop $day"))
            assertEquals("Na jaki dzień?", lastSpoken, day)
            reply(day)
            reply(day)
            assertAddsNothing("Nie dodaję.")
        }
        listOf("o ósmej o dziesiątej", "o czternastej rano", "o północy").forEach { hour ->
            say(phrase("Dodaj urlop jutro $hour"))
            assertEquals("O której?", lastSpoken, hour)
            reply("anuluj")
            assertAddsNothing("Nie dodaję.")
        }
        say(phrase("Dodaj dentystę jutro o ósmej o dziesiątej"))
        reply("pojutrze o dziesiątej")
        assertEquals("O której?", lastSpoken, "another day than before is unclear")
        reply("dziesiąta")
        assertAdds("Dodane: Dentystę, poniedziałek 28 grudnia, od 10:00 do 11:00.")
        say(phrase("Dodaj dentystę jutro o ósmej o dziesiątej"))
        reply("cały dzień")
        assertAdds("Dodane: Dentystę, poniedziałek 28 grudnia, cały dzień. Bez przypomnienia, bo jest już za późno.")
    }

    @Test
    fun `an hour that has passed today adds nothing, and the present minute has not passed`() = test {
        say(phrase("Dodaj dentystę dziś o ósmej rano"))
        assertAddsNothing("Ta godzina już minęła.")
        say(phrase("Dodaj obiad dziś o dwunastej"))
        assertAdds("Dodane: Obiad, niedziela 27 grudnia, od 12:00 do 13:00. Bez przypomnienia, bo jest już za późno.")
    }

    @Test
    fun `the alert is as said, and left out if its time has passed`() = test {
        fun TestScope.check(phrase: String, minutes: Int?, text: String) {
            say(phrase(phrase))
            assertEquals(minutes, assertAdds("Dodane: $text").alertMinutes, phrase)
        }
        val tomorrow = "Dentystę, poniedziałek 28 grudnia, od 10:00 do 11:00."
        check(
            "Dodaj dentystę jutro o dziesiątej i przypomnij dwie godziny wcześniej", 120,
            "$tomorrow Przypomnienie: o 8:00.",
        )
        check(
            "Dodaj dentystę w piątek o dziesiątej, przypomnij dzień wcześniej", 1440,
            "Dentystę, piątek 1 stycznia, od 10:00 do 11:00. Przypomnienie: czwartek 31 grudnia, o 10:00.",
        )
        check("Dodaj dentystę jutro o dziesiątej bez przypomnienia", null, tomorrow)
        check("Dodaj dentystę jutro o dziesiątej i przypomnij", 60, "$tomorrow Przypomnienie: o 9:00.")
        check(
            "Dodaj dentystę jutro o dziesiątej i przypomnij dzień wcześniej", null,
            "$tomorrow Bez przypomnienia, bo jest już za późno.",
        )
        check(
            "Dodaj urlop w piątek i przypomnij dwa dni wcześniej", 900 + 1440,
            "Urlop, piątek 1 stycznia, cały dzień. Przypomnienie: środa 30 grudnia, o 9:00.",
        )
        check(
            "Dodaj telefon dziś o 12:30", null,
            "Telefon, niedziela 27 grudnia, od 12:30 do 13:30. Bez przypomnienia, bo jest już za późno.",
        )
        // Next year's birthday still needs its alert.
        check(
            "Dodaj urodziny Karoli dziś", 900,
            "Urodziny Karoli, niedziela 27 grudnia, cały dzień, co roku. " +
                "Tym razem bez przypomnienia, bo jest już za późno.",
        )
    }

    @Test
    fun `the clocks changing keeps the hours as said and skips none`() = test {
        say(phrase("Dodaj lot 28 marca o drugiej trzydzieści w nocy"))
        assertEquals("O której?", lastSpoken, "there is no such hour")
        reply("trzecia w nocy")
        assertAdds("Dodane: Lot, niedziela 28 marca, od 3:00 do 4:00.")
        say(phrase("Dodaj lot 28 marca o dziesiątej i przypomnij dzień wcześniej"))
        val event = assertAdds(
            "Dodane: Lot, niedziela 28 marca, od 10:00 do 11:00. Przypomnienie: sobota 27 marca, o 10:00.",
        )
        assertEquals(23 * 60, event.alertMinutes)
    }

    @Test
    fun `an end before the start is on the next day, also at New Year`() = test {
        say(phrase("Dodaj sylwestra 31 grudnia od dwudziestej drugiej do drugiej"))
        assertEquals(
            hours("2026-12-31T22:00", "2027-01-01T02:00"),
            assertAdds("Dodane: Sylwestra, czwartek 31 grudnia, od 22:00 do 2:00 następnego dnia.").time,
        )
    }

    @Test
    fun `without a usable calendar nothing is asked or added`() = test {
        fun TestScope.check(text: String) {
            say(phrase("Dodaj wydarzenie"))
            assertAddsNothing(text)
        }
        calendars.result = CalendarsResult.PermissionMissing
        check("Kalendarz jest wyłączony, bo OFFKA nie ma uprawnienia do kalendarza.")
        calendars.result = CalendarsResult.Unreadable
        check("Nie udało się dodać wydarzenia.")
        calendars.result = CalendarsResult.Read(listOf(calendar(1, acceptsEvents = false)))
        check("Nie ma kalendarza, do którego można dodać wydarzenie.")
        calendars.result = CalendarsResult.Read(listOf(calendar(1), calendar(2)))
        check("Wybierz kalendarz w aplikacji OFFKA, na ekranie Kalendarz.")
        calendars.chosen = ChoiceResult.Unreadable
        check("Nie udało się odczytać wybranego kalendarza.")
        calendars.chosen = ChoiceResult.Chosen(calendar(3).reference)
        check("Nie ma już wybranego kalendarza. Wybierz inny w aplikacji OFFKA.")
        calendars.chosen = ChoiceResult.Chosen(calendar(2).reference)
        say(phrase("Dodaj kino jutro"))
        assertEquals(2, calendars.added.single().calendar)
    }

    @Test
    fun `a refused event is told honestly`() = test {
        say(phrase("Dodaj kino jutro"))
        endAdding(AddingResult.REFUSED)
        assertEquals("Nie udało się dodać wydarzenia.", lastSpoken)
        endSpeech()
        assertIs<Answer.CalendarFailed>(assertIs<TurnState.Ended>(state).answer)
    }

    @Test
    fun `a cancel before the event is handed over adds nothing, and an added one does not look cancelled`() = test {
        calendars.reading = CompletableDeferred()
        say(phrase("Dodaj kino jutro"))
        send(TurnEvent.Cancel)
        calendars.reading.complete(Unit)
        runCurrent()
        assertEquals(TurnState.Ended(Answer.Cancelled), state)
        assertEquals(emptyList(), calendars.added)

        listOf<TestScope.() -> Unit>(
            { send(TurnEvent.Cancel) },
            { adapters.losses.last()(); runCurrent() },
        ).forEach { interrupt ->
            say(phrase("Dodaj kino pojutrze"))
            endAdding()
            interrupt()
            assertEquals("Dodane: Kino, wtorek 29 grudnia, cały dzień.", assertIs<TurnState.Ended>(state).displayText)
            adapters.current.released.complete(Unit)
            runCurrent()
        }
    }

    @Test
    fun `the calendar works on a locked phone and in the car`() = test {
        apps.locked = true
        say(phrase("Dodaj wydarzenie na jutro"))
        reply("Kino")
        assertAdds("Dodane: Kino, poniedziałek 28 grudnia, cały dzień. Bez przypomnienia, bo jest już za późno.")
        say(phrase("Co mam jutro?"))
        assertEquals("Jutro nie masz nic w kalendarzu.", lastSpoken)
        endSpeech()
        sayInCar(phrase("Dodaj kino pojutrze"))
        assertAdds("Dodane: Kino, wtorek 29 grudnia, cały dzień.")
        sayInCar(phrase("Co mam jutro?"))
        assertEquals("Jutro nie masz nic w kalendarzu.", lastSpoken)
    }

    @Test
    fun `an hour today is the one still ahead`() = test {
        now = now.withHour(20)
        say(phrase("Dodaj lekarstwa dziś o dziesiątej"))
        assertAdds("Dodane: Lekarstwa, niedziela 27 grudnia, od 22:00 do 23:00.")
        // The day comes only with the answer.
        say(phrase("Dodaj lekarstwa o dziesiątej"))
        reply("dziś")
        assertAdds("Dodane: Lekarstwa, niedziela 27 grudnia, od 22:00 do 23:00.")
        say(phrase("Dodaj lekarstwa o dziewiętnastej"))
        reply("dziś")
        assertAddsNothing("Ta godzina już minęła.")
        say(phrase("Dodaj lekarstwa jutro o dziesiątej"))
        assertAdds("Dodane: Lekarstwa, poniedziałek 28 grudnia, od 10:00 do 11:00.")
        now = now.withHour(23)
        listOf("dziś o dziesiątej", "dziś o dziesiątej rano").forEach {
            say(phrase("Dodaj lekarstwa $it"))
            assertAddsNothing("Ta godzina już minęła.")
        }
    }

    @Test
    fun `an hour that is only about right is asked for`() = test {
        listOf("około dziesiątej", "po dziesiątej", "przed dziesiątą", "między dziesiątą a dwunastą").forEach {
            say(phrase("Dodaj dentystę jutro $it"))
            assertEquals("O której?", lastSpoken, it)
            reply("dziesiąta")
            assertAdds("Dodane: Dentystę, poniedziałek 28 grudnia, od 10:00 do 11:00.")
        }
        say(phrase("Dodaj dentystę jutro o północy"))
        reply("północ")
        assertEquals("O której?", lastSpoken)
        reply("południe")
        assertAdds("Dodane: Dentystę, poniedziałek 28 grudnia, od 12:00 do 13:00.")
    }

    @Test
    fun `an hour from now is on the day it falls on`() = test {
        say(phrase("Dodaj telefon do mamy za dwie godziny"))
        assertAdds("Dodane: Telefon do mamy, niedziela 27 grudnia, od 14:00 do 15:00.")
        now = now.withHour(23)
        say(phrase("Dodaj telefon do mamy za dwie godziny bez przypomnienia"))
        assertAdds("Dodane: Telefon do mamy, poniedziałek 28 grudnia, od 1:00 do 2:00.")
        now = now.withHour(6)
        say(phrase("Dodaj leki za pół godziny bez przypomnienia"))
        assertAdds("Dodane: Leki, niedziela 27 grudnia, od 6:30 do 7:30.")
        say(phrase("Dodaj leki jutro za pół godziny"))
        assertEquals("Na jaki dzień?", lastSpoken, "that is not tomorrow")
    }

    @Test
    fun `a range of days is asked about, never only its last day`() = test {
        listOf("od piątku do 5 stycznia", "od jutra do 5 stycznia", "3-5 stycznia", "do 5 stycznia", "na 15.01").forEach {
            say(phrase("Dodaj urlop $it"))
            assertEquals("Na jaki dzień?", lastSpoken, it)
            reply("nie")
            assertAddsNothing("Nie dodaję.")
        }
    }

    @Test
    fun `repeated events are refused, but a birthday may be said to come every year`() = test {
        val refusal = "Nie umiem dodawać powtarzanych wydarzeń."
        listOf(
            "Dodaj basen co piątek o ósmej", "Dodaj basen w każdy piątek", "Dodaj basen co tydzień w piątek",
            "Dodaj wydarzenie codziennie o ósmej", "Dodaj przegląd 3 stycznia co roku",
            "Dodaj urodziny Karoli 3 stycznia o ósmej co roku",
        ).forEach {
            say(phrase(it))
            assertAddsNothing(refusal)
        }
        say(phrase("Dodaj basen o ósmej"))
        reply("co piątek")
        assertAddsNothing(refusal)
        say(phrase("Dodaj wydarzenie 3 stycznia co roku"))
        assertEquals("Jak nazwać wydarzenie?", lastSpoken)
        reply("Basen")
        assertAddsNothing(refusal)
        say(phrase("Dodaj urodziny Karoli co roku"))
        reply("3 stycznia")
        assertAdds("Dodane: Urodziny Karoli, niedziela 3 stycznia, cały dzień, co roku.")
        say(phrase("Dodaj urodziny Karoli co roku"))
        reply("3 stycznia o dwunastej")
        assertAddsNothing(refusal)
    }

    @Test
    fun `the answer about the name can hold the time too`() = test {
        say(phrase("Dodaj wydarzenie"))
        reply("Dentysta pojutrze o dziesiątej")
        assertAdds("Dodane: Dentysta, wtorek 29 grudnia, od 10:00 do 11:00.")
        say(phrase("Dodaj wydarzenie pojutrze"))
        reply("Dentysta o dziesiątej i przypomnij dwie godziny wcześniej")
        assertAdds("Dodane: Dentysta, wtorek 29 grudnia, od 10:00 do 11:00. Przypomnienie: o 8:00.")
        say(phrase("Dodaj wydarzenie jutro o ósmej"))
        reply("Dentysta o dziesiątej")
        assertEquals("O której?", lastSpoken)
        reply("dziesiąta")
        assertAdds("Dodane: Dentysta, poniedziałek 28 grudnia, od 10:00 do 11:00.")
        say(phrase("Dodaj wydarzenie jutro"))
        reply("Dentysta pojutrze")
        assertEquals("Na jaki dzień?", lastSpoken)
        reply("pojutrze")
        assertAdds("Dodane: Dentysta, wtorek 29 grudnia, cały dzień.")
        // Only a time is no name.
        say(phrase("Dodaj wydarzenie"))
        reply("jutro")
        assertEquals("Jak nazwać wydarzenie?", lastSpoken)
    }

    @Test
    fun `an answer about the day must fit the hour said before`() = test {
        say(phrase("Dodaj dentystę o dziesiątej"))
        reply("jutro o ósmej")
        assertEquals("Na jaki dzień?", lastSpoken)
        assertEquals(emptyList(), calendars.added)
        reply("jutro o dziesiątej")
        assertAdds("Dodane: Dentystę, poniedziałek 28 grudnia, od 10:00 do 11:00.")
        say(phrase("Dodaj dentystę o dziesiątej"))
        reply("pojutrze na cały dzień")
        assertEquals("Na jaki dzień?", lastSpoken)
        reply("jutro na cały dzień")
        assertAddsNothing("Nie dodaję.")
        say(phrase("Dodaj urlop na cały dzień do kalendarza"))
        reply("jutro o ósmej")
        assertEquals("O której?", lastSpoken)
    }

    @Test
    fun `a whole day can be said, but not with an hour`() = test {
        say(phrase("Dodaj urlop pojutrze na cały dzień"))
        assertAdds("Dodane: Urlop, wtorek 29 grudnia, cały dzień.")
        say(phrase("Dodaj urlop na cały dzień jutro o ósmej"))
        assertEquals("O której?", lastSpoken)
        reply("o ósmej")
        assertAdds("Dodane: Urlop, poniedziałek 28 grudnia, od 8:00 do 9:00.")
    }

    @Test
    fun `an hour that the clocks skip is asked for only once more`() = test {
        say(phrase("Dodaj lot 28 marca o drugiej trzydzieści w nocy"))
        reply("druga trzydzieści w nocy")
        assertEquals("O której?", lastSpoken)
        reply("druga trzydzieści w nocy")
        assertAddsNothing("Nie dodaję.")
    }

    @Test
    fun `a day said before midnight is asked for again after it, but a date is not`() = test {
        val evening = now.withHour(23).withMinute(59)
        now = evening
        say(phrase("Dodaj wydarzenie na dziś"))
        now = evening.plusMinutes(2)
        reply("Kino")
        assertEquals("Na jaki dzień?", lastSpoken)
        reply("jutro")
        assertAdds("Dodane: Kino, wtorek 29 grudnia, cały dzień.")
        now = evening
        say(phrase("Dodaj wydarzenie na jutro"))
        now = evening.plusMinutes(2)
        reply("Kino")
        assertEquals("Na jaki dzień?", lastSpoken, "tomorrow is another day now")
        reply("nie")
        endSpeech()
        now = evening
        say(phrase("Dodaj wydarzenie 30 grudnia"))
        now = evening.plusMinutes(2)
        reply("Kino")
        assertAdds("Dodane: Kino, środa 30 grudnia, cały dzień.")
        now = evening
        say(phrase("Dodaj wydarzenie 27 grudnia"))
        now = evening.plusMinutes(2)
        reply("Kino")
        assertEquals("Na jaki dzień?", lastSpoken, "that day is over")
    }

    @Test
    fun `hours that make up days before a whole day ring at nine too`() = test {
        mapOf("24 godziny" to 900, "dwadzieścia cztery godziny" to 900, "48 godzin" to 900 + 1440, "godzinę" to 60)
            .forEach { (duration, minutes) ->
                say(phrase("Dodaj urlop w piątek i przypomnij $duration wcześniej"))
                assertEquals(minutes, calendars.added.single().alertMinutes, duration)
                endAdding()
                endSpeech()
                calendars.added.clear()
            }
    }

    @Test
    fun `an event that Android has been given may be there after an interruption`() = test {
        val text = "Przerwano. Wydarzenie mogło już zostać dodane."
        listOf<TestScope.() -> Unit>(
            { send(TurnEvent.Cancel) },
            { adapters.losses.last()(); runCurrent() },
        ).forEach { interrupt ->
            sayToPanel(phrase("Dodaj kino pojutrze"))
            interrupt()
            assertEquals(text, assertIs<TurnState.Ended>(state).displayText)
            assertTrue(state.keepsPanel)
            endAdding()
            assertEquals(text, state.displayText)
            closePanel()
        }
        // Once Android has refused it, nothing can be there.
        say(phrase("Dodaj kino pojutrze"))
        endAdding(AddingResult.REFUSED)
        send(TurnEvent.Cancel)
        assertEquals(TurnState.Ended(Answer.Cancelled), state)
        adapters.current.released.complete(Unit)
        say(phrase("Dodaj kino pojutrze"))
        endAdding(AddingResult.UNKNOWN)
        assertEquals("Nie wiem, czy wydarzenie zostało dodane. Sprawdź kalendarz.", lastSpoken)
    }

    @Test
    fun `leaving the panel or the car for the main screen does not make what was done look cancelled`() = test {
        listOf(Screen.PANEL, Screen.CAR).forEach { screen ->
            fun TestScope.start(text: String) {
                send(TurnEvent.Shown)
                if (screen == Screen.CAR) sayInCar(phrase(text)) else sayToPanel(phrase(text))
            }

            fun TestScope.finish() {
                adapters.current.released.complete(Unit)
                send(TurnEvent.Hidden(Screen.MAIN))
            }
            start("Dodaj kino pojutrze")
            endAdding()
            send(TurnEvent.Hidden(screen))
            assertEquals("Dodane: Kino, wtorek 29 grudnia, cały dzień.", state.displayText)
            assertEquals(Screen.MAIN, assertIs<TurnState.Ended>(state).screen)
            finish()

            start("Dodaj kino pojutrze")
            send(TurnEvent.Hidden(screen))
            assertEquals(Answer.CancelledWhileAdding, assertIs<TurnState.Ended>(state).answer)
            finish()

            calling.contacts = listOf(nowak)
            calling.sound = CompletableDeferred()
            start("Zadzwoń do Karoli")
            reply("tak")
            endSpeech()
            send(TurnEvent.Hidden(screen))
            send(TurnEvent.Cancel)
            assertEquals("Dzwonię: Karola Nowak.", assertIs<TurnState.Ended>(state).displayText)
            finish()
        }
    }

    private fun event(name: String, start: String, end: String) = CalendarEvent(
        name,
        CalendarEventTime.Hours(
            LocalDateTime.parse(start).atZone(now.zone).toInstant(),
            LocalDateTime.parse(end).atZone(now.zone).toInstant(),
        ),
    )

    private fun wholeDays(name: String, start: String, end: String) =
        CalendarEvent(name, CalendarEventTime.WholeDays(LocalDate.parse(start), LocalDate.parse(end)))

    private fun TestScope.assertPlan(phrase: String, text: String, vararg events: CalendarEvent) {
        calendars.events = EventsResult.Read(events.toList())
        say(phrase(phrase))
        assertEquals(text, lastSpoken)
        endSpeech()
        assertEquals(text, assertIs<TurnState.Ended>(state).displayText)
    }

    @Test
    fun `the plan of a day names what is left of it`() = test {
        now = now.withHour(9)
        val birthday = wholeDays("Urodziny Karoli", "2026-12-27", "2026-12-28")
        val dentist = event("Dentysta", "2026-12-27T10:00", "2026-12-27T11:00")
        assertPlan("Co mam dziś w kalendarzu?", "Dziś: o 10:00 Dentysta, cały dzień Urodziny Karoli.", birthday, dentist)
        assertEquals(LocalDate.of(2026, 12, 27) to now.zone, calendars.asked)
        now = now.withHour(12)
        assertPlan("Co mam dziś?", "Dziś: cały dzień Urodziny Karoli.", birthday, dentist)
        assertPlan("Co mam dziś?", "Dziś nie masz już nic w kalendarzu.", dentist)
        assertPlan("Co mam w kalendarzu?", "Dziś nie masz nic w kalendarzu.")
        assertPlan("Jaki mam plan na piątek?", "W piątek 1 stycznia nie masz nic w kalendarzu.", birthday, dentist)
        assertPlan(
            "Co mam jutro?", "Jutro nie masz nic w kalendarzu.",
            // Whole days end with their last day, whatever the time zone.
            birthday,
            event("Ukryte", "2026-12-28T10:00", "2026-12-28T11:00").copy(isShown = false),
            event("Odrzucone", "2026-12-28T10:00", "2026-12-28T11:00").copy(isOff = true),
            event("Do północy", "2026-12-27T20:00", "2026-12-28T00:00"),
            event("Po północy", "2026-12-29T00:00", "2026-12-29T01:00"),
        )
        assertPlan(
            "Co mam we wtorek?",
            "Pojutrze: do 2:00 Impreza, o 8:05 wydarzenie bez nazwy, o 9:00 B i jeszcze 2 wydarzenia.",
            wholeDays("Urlop", "2026-12-20", "2027-01-05"),
            event("Podróż", "2026-12-28T10:00", "2026-12-30T10:00"),
            event("B", "2026-12-29T09:00", "2026-12-29T10:00"),
            event("", "2026-12-29T08:05", "2026-12-29T10:00"),
            event("Impreza", "2026-12-28T20:00", "2026-12-29T02:00"),
        )
    }

    @Test
    fun `events beyond the third are counted in the right form`() = test {
        mapOf(4 to "1 wydarzenie", 5 to "2 wydarzenia", 8 to "5 wydarzeń", 15 to "12 wydarzeń").forEach { (count, more) ->
            val events = List(count) { wholeDays("A", "2026-12-28", "2026-12-29") }
            assertPlan(
                "Co mam jutro?", "Jutro: cały dzień A, cały dzień A, cały dzień A i jeszcze $more.",
                *events.toTypedArray(),
            )
        }
    }

    @Test
    fun `an unclear day or unreadable calendar tells no plan`() = test {
        say(phrase("Co mam 30 lutego?"))
        assertEquals("Nie rozumiem. Powiedz to jeszcze raz.", lastSpoken)
        reply("Co mam jutro?")
        assertEquals("Jutro nie masz nic w kalendarzu.", lastSpoken)
        endSpeech()
        mapOf(
            EventsResult.PermissionMissing to
                "Kalendarz jest wyłączony, bo OFFKA nie ma uprawnienia do kalendarza.",
            EventsResult.Unreadable to "Nie udało się odczytać kalendarza.",
        ).forEach { (result, text) ->
            calendars.events = result
            say(phrase("Co mam jutro?"))
            assertEquals(text, lastSpoken)
            endSpeech()
        }
    }

    @Test
    fun `printing an event or a plan reveals nothing`() = test {
        say(phrase("Dodaj tajne kino o ósmej"))
        assertFalse("ajne" in state.toString(), state.toString())
        reply("jutro")
        assertFalse("ajne" in state.toString(), state.toString())
        assertFalse("ajne" in calendars.added.toString())
        endAdding()
        assertFalse("ajne" in state.toString(), state.toString())
        endSpeech()
        calendars.events = EventsResult.Read(listOf(event("Tajne", "2026-12-28T10:00", "2026-12-28T11:00")))
        say(phrase("Co mam jutro?"))
        assertEquals("Jutro: o 10:00 Tajne.", lastSpoken)
        assertFalse("ajne" in state.toString(), state.toString())
    }

    /** The clock is called once, and only then is it said. */
    private fun TestScope.assertSets(setting: ClockSetting, text: String) {
        assertEquals(listOf(setting), clockApp.set)
        assertEquals(text, lastSpoken)
        endSpeech()
        assertEquals(text, assertIs<TurnState.Ended>(state).displayText)
        assertEquals("focus released", log.last())
        clockApp.set.clear()
    }

    private fun TestScope.assertSetsNothing(text: String) {
        assertEquals(text, lastSpoken)
        endSpeech()
        assertEquals(text, assertIs<TurnState.Ended>(state).displayText)
        assertEquals(emptyList(), clockApp.set)
    }

    private fun timer(seconds: Long) = ClockSetting.Timer(java.time.Duration.ofSeconds(seconds))

    private fun alarm(time: String, vararg days: DayOfWeek) = ClockSetting.Alarm(LocalTime.parse(time), days.toSet())

    private fun at(time: String) {
        now = LocalDateTime.parse(time).atZone(now.zone)
    }

    @Test
    fun `a timer is set and its length repeated`() = test {
        mapOf(
            "dziesięć minut" to (600L to "10 minut"),
            "półtorej godziny" to (5400L to "godzinę i 30 minut"),
            "pół godziny" to (1800L to "30 minut"),
            "2 godziny 5 minut i sekundę" to (7501L to "2 godziny, 5 minut i sekundę"),
            "22 minuty" to (1320L to "22 minuty"),
            "12 sekund" to (12L to "12 sekund"),
            "minutę" to (60L to "minutę"),
            "sekundę" to (1L to "sekundę"),
            "dobę" to (86400L to "24 godziny"),
        ).forEach { (spoken, expected) ->
            say(phrase("Ustaw minutnik na $spoken"))
            assertSets(timer(expected.first), "Ustawiam minutnik na ${expected.second}.")
        }
    }

    @Test
    fun `a timer of no length or of more than a day is not set, also as an answer`() = test {
        val tooLong = "Minutnik może trwać najwyżej dobę."
        val tooShort = "Minutnik musi trwać co najmniej sekundę."
        mapOf(
            "trzy dni" to tooLong, "24 godziny i jedną sekundę" to tooLong, "999999 godzin" to tooLong,
            "zero minut" to tooShort, "0 sekund" to tooShort,
        ).forEach { (length, text) ->
            say(phrase("Minutnik na $length"))
            assertSetsNothing(text)
            say(phrase("Ustaw minutnik"))
            reply(length)
            assertSetsNothing(text)
        }
    }

    @Test
    fun `a missing length or hour is asked for, once more after an unclear answer`() = test {
        mapOf(
            "Ustaw minutnik" to "Na jak długo?", "Obudź mnie" to "Na którą godzinę?",
            "Obudź mnie o siódmej" to "Rano czy po południu?",
        ).forEach { (command, question) ->
            listOf("kiedyś", null).forEach { unclear ->
                say(phrase(command))
                assertEquals(question, lastSpoken)
                reply(unclear)
                assertEquals(question, lastSpoken)
                reply(unclear)
                assertSetsNothing("Nic nie ustawiam.")
            }
            listOf("Nie", "żaden", "Anuluj, proszę", "nie wiem").forEach {
                say(phrase(command))
                reply(it)
                assertSetsNothing("Nic nie ustawiam.")
            }
        }
        say(phrase("Ustaw minutnik"))
        reply(null)
        reply("kwadrans")
        assertSets(timer(900), "Ustawiam minutnik na 15 minut.")

        say(phrase("Obudź mnie"))
        reply("kiedyś")
        reply("o siódmej")
        assertEquals("Rano czy po południu?", lastSpoken, "each question has its own retry")
        reply(null)
        reply("Rano")
        assertSets(alarm("07:00"), "Ustawiam budzik na jutro, 7:00.")
    }

    @Test
    fun `the half of the day is told by a word or by an hour that fits`() = test {
        mapOf(
            "Rano" to "jutro, 5:30", "po południu" to "dziś, 17:30", "wieczorem, proszę" to "dziś, 17:30",
            "w nocy" to "jutro, 5:30", "siedemnasta" to "dziś, 17:30", "o siedemnastej trzydzieści" to "dziś, 17:30",
            "piąta trzydzieści rano" to "jutro, 5:30", "to jutro rano" to "jutro, 5:30",
        ).forEach { (answer, text) ->
            say(phrase("Obudź mnie o piątej trzydzieści"))
            reply(answer)
            assertSets(alarm(if ("17" in text) "17:30" else "05:30"), "Ustawiam budzik na $text.")
        }
        // Another hour, the same one once more, a part of the day without it, and another day.
        listOf("osiemnasta", "siedemnasta piętnaście", "piąta trzydzieści", "w południe", "w poniedziałki rano i wtorki").forEach {
            say(phrase("Obudź mnie o piątej trzydzieści"))
            reply(it)
            assertEquals("Rano czy po południu?", lastSpoken, it)
            reply(it)
            assertSetsNothing("Nic nie ustawiam.")
        }
        say(phrase("Obudź mnie o siódmej"))
        reply("w nocy")
        assertEquals("Rano czy po południu?", lastSpoken)
        send(TurnEvent.Cancel)
    }

    @Test
    fun `a clear hour is set at once, for the next time it comes`() = test {
        at("2026-12-28T08:00:00")
        mapOf(
            "Budzik na siedemnastą" to ("17:00" to "dziś, 17:00"),
            "Budzik na piątą rano" to ("05:00" to "jutro, 5:00"),
            "Obudź mnie o szóstej rano" to ("06:00" to "jutro, 6:00"),
            "Obudź mnie o ósmej rano" to ("08:00" to "jutro, 8:00"),
            "Obudź mnie dziś o północy" to ("00:00" to "jutro, 0:00"),
            "Obudź mnie za osiem godzin" to ("16:00" to "dziś, 16:00"),
            "Obudź mnie za dwadzieścia godzin" to ("04:00" to "jutro, 4:00"),
            "Obudź mnie dziś o 12:05" to ("12:05" to "dziś, 12:05"),
        ).forEach { (command, expected) ->
            say(phrase(command))
            assertSets(alarm(expected.first), "Ustawiam budzik na ${expected.second}.")
        }
    }

    @Test
    fun `a day is accepted only if the hour comes next on it`() = test {
        at("2026-12-28T22:00:00")
        listOf("Obudź mnie jutro o szóstej rano", "Budzik na wtorek na szóstą rano", "Budzik na 29 grudnia na 6 rano")
            .forEach {
                say(phrase(it))
                assertSets(alarm("06:00"), "Ustawiam budzik na jutro, 6:00.")
            }
        val tooFar = "Budzik mogę ustawić tylko na najbliższą dobę."
        listOf(
            "Budzik na piątek na szóstą rano", "Budzik na piątek", "Budzik na piątek na szóstą", "Obudź mnie pojutrze",
            "Obudź mnie jutro o 23:00", "Obudź mnie jutro o północy",
            "Obudź mnie za trzydzieści godzin",
        ).forEach {
            say(phrase(it))
            assertSetsNothing(tooFar)
        }
        say(phrase("Obudź mnie dziś o szóstej rano"))
        assertSetsNothing("Ta godzina już minęła.")
        say(phrase("Obudź mnie"))
        reply("w piątek o szóstej rano")
        assertSetsNothing(tooFar)
    }

    @Test
    fun `an alarm repeats on the days that were said`() = test {
        val working = DayOfWeek.entries.take(5).toTypedArray()
        mapOf(
            "w dni robocze" to working, "codziennie" to DayOfWeek.entries.toTypedArray(),
            "w weekendy" to arrayOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY), "w soboty" to arrayOf(DayOfWeek.SATURDAY),
            "w poniedziałki i środy" to arrayOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY),
            "we wtorki, czwartki i niedziele" to arrayOf(DayOfWeek.TUESDAY, DayOfWeek.THURSDAY, DayOfWeek.SUNDAY),
        ).forEach { (days, expected) ->
            say(phrase("Obudź mnie $days o szóstej trzydzieści rano"))
            assertSets(alarm("06:30", *expected), "Ustawiam budzik $days, 6:30.")
        }
        say(phrase("Budzik w dni robocze"))
        assertEquals("Na którą godzinę?", lastSpoken)
        reply("szósta trzydzieści")
        assertEquals("Rano czy po południu?", lastSpoken)
        reply("rano")
        assertSets(alarm("06:30", *working), "Ustawiam budzik w dni robocze, 6:30.")
        say(phrase("Obudź mnie"))
        reply("codziennie o szóstej rano")
        assertSets(alarm("06:00", *DayOfWeek.entries.toTypedArray()), "Ustawiam budzik codziennie, 6:00.")
    }

    @Test
    fun `what was said before an answer still counts`() = test {
        say(phrase("Obudź mnie jutro rano"))
        assertEquals("Na którą godzinę?", lastSpoken)
        reply("o siódmej")
        assertSets(alarm("07:00"), "Ustawiam budzik na jutro, 7:00.")
        say(phrase("Obudź mnie około siódmej"))
        assertEquals("Na którą godzinę?", lastSpoken)
        reply("rano")
        assertEquals("Na którą godzinę?", lastSpoken)
        reply("siódma")
        assertSets(alarm("07:00"), "Ustawiam budzik na jutro, 7:00.")
        // An answer about another day contradicts.
        say(phrase("Obudź mnie jutro"))
        reply("dziś o osiemnastej")
        assertEquals("Na którą godzinę?", lastSpoken)
        reply(null)
        assertSetsNothing("Nic nie ustawiam.")
    }

    @Test
    fun `midnight passing during a question changes the day that is said`() = test {
        at("2026-12-27T23:59:30")
        say(phrase("Obudź mnie jutro o siódmej"))
        at("2026-12-28T00:00:10")
        reply("rano")
        assertSets(alarm("07:00"), "Ustawiam budzik na dziś, 7:00.")
        at("2026-12-27T23:58:30")
        say(cut("Obudź mnie o 23:59"))
        assertEquals("Ustawić budzik na dziś, 23:59?", lastSpoken)
        at("2026-12-28T00:00:10")
        reply("tak")
        assertSetsNothing("Ta godzina już minęła.")
    }

    @Test
    fun `an hour that the clocks skip is asked for, and the others are set as said`() = test {
        at("2027-03-27T22:00:00")
        say(phrase("Obudź mnie o drugiej trzydzieści w nocy"))
        assertEquals("Na którą godzinę?", lastSpoken)
        reply("druga trzydzieści w nocy")
        assertEquals("Na którą godzinę?", lastSpoken)
        reply("druga trzydzieści w nocy")
        assertSetsNothing("Nic nie ustawiam.")
        say(phrase("Obudź mnie o szóstej rano"))
        assertSets(alarm("06:00"), "Ustawiam budzik na jutro, 6:00.")
        // Seven by the clock, of which one is skipped.
        say(phrase("Obudź mnie za sześć godzin"))
        assertSets(alarm("05:00"), "Ustawiam budzik na jutro, 5:00.")
        say(phrase("Obudź mnie codziennie o drugiej trzydzieści w nocy"))
        assertSets(alarm("02:30", *DayOfWeek.entries.toTypedArray()), "Ustawiam budzik codziennie, 2:30.")
    }

    @Test
    fun `without the permission or a clock nothing is asked or sent`() = test {
        mapOf(
            ClockProblem.NOT_ALLOWED to "Minutniki i budziki są wyłączone, bo OFFKA nie ma zgody na wyświetlanie " +
                "nad innymi aplikacjami.",
            ClockProblem.NO_CLOCK to "Nie ma aplikacji zegara.",
        ).forEach { (problem, text) ->
            ClockKind.entries.forEach { clockApp.problems[it] = problem }
            listOf("Ustaw minutnik", "Minutnik na 10 minut", "Obudź mnie o siódmej", "Budzik na 17").forEach {
                say(phrase(it))
                assertSetsNothing(text)
                sayInCar(phrase(it))
                assertSetsNothing(text)
            }
        }
    }

    @Test
    fun `a problem of one kind of clock leaves the other working`() = test {
        clockApp.problems[ClockKind.ALARM] = ClockProblem.NO_CLOCK
        say(phrase("Minutnik na 10 minut"))
        assertSets(timer(600), "Ustawiam minutnik na 10 minut.")
        say(phrase("Budzik na 17"))
        assertSetsNothing("Nie ma aplikacji zegara.")
        clockApp.problems.clear()
        clockApp.problems[ClockKind.TIMER] = ClockProblem.NO_CLOCK
        say(phrase("Budzik na 17"))
        assertSets(alarm("17:00"), "Ustawiam budzik na dziś, 17:00.")
        say(phrase("Minutnik na 10 minut"))
        assertSetsNothing("Nie ma aplikacji zegara.")
    }

    @Test
    fun `a repeated alarm at midnight rings at the end of the days that were said`() = test {
        val end = "o dwunastej w nocy"
        mapOf(
            "w soboty o północy" to (listOf(DayOfWeek.SUNDAY) to "w nocy z soboty na niedzielę, 0:00"),
            "w niedziele i piątki $end" to
                (listOf(DayOfWeek.MONDAY, DayOfWeek.SATURDAY) to
                    "w nocy z piątku na sobotę i z niedzieli na poniedziałek, 0:00"),
            "w środy o wpół do pierwszej w nocy" to (listOf(DayOfWeek.THURSDAY) to "w nocy ze środy na czwartek, 0:30"),
            "w dni robocze o północy" to
                (DayOfWeek.entries.slice(1..5) to "w nocy po każdym dniu roboczym, 0:00"),
            "codziennie o północy" to (DayOfWeek.entries.toList() to "codziennie, 0:00"),
            // Said as an hour of the day itself.
            "w soboty o pierwszej w nocy" to (listOf(DayOfWeek.SATURDAY) to "w soboty, 1:00"),
        ).forEach { (spoken, expected) ->
            say(phrase("Obudź mnie $spoken"))
            val (days, text) = expected
            val time = text.substringAfterLast(' ').padStart(5, '0')
            assertSets(alarm(time, *days.toTypedArray()), "Ustawiam budzik $text.")
        }
        say(cut("Budzik w soboty"))
        reply("o północy")
        assertEquals("Ustawić budzik w nocy z soboty na niedzielę, 0:00?", lastSpoken)
        reply("tak")
        assertSets(alarm("00:00", DayOfWeek.SUNDAY), "Ustawiam budzik w nocy z soboty na niedzielę, 0:00.")
    }

    @Test
    fun `the half of the day is not asked about if the day leaves only one`() = test {
        say(phrase("Obudź mnie dziś o siódmej"))
        assertSets(alarm("19:00"), "Ustawiam budzik na dziś, 19:00.")
        say(phrase("Obudź mnie jutro o siódmej"))
        assertSets(alarm("07:00"), "Ustawiam budzik na jutro, 7:00.")
        at("2026-12-27T20:00:00")
        say(phrase("Obudź mnie jutro o siódmej"))
        assertEquals("Rano czy po południu?", lastSpoken)
        reply("po południu")
        assertSets(alarm("19:00"), "Ustawiam budzik na jutro, 19:00.")
        // One half is skipped by the clocks, but may be what was meant.
        at("2027-03-27T22:00:00")
        say(phrase("Obudź mnie jutro o drugiej trzydzieści"))
        assertEquals("Rano czy po południu?", lastSpoken)
        reply("w nocy")
        assertEquals("Na którą godzinę?", lastSpoken)
        reply(null)
        reply(null)
        assertSetsNothing("Nic nie ustawiam.")
    }

    @Test
    fun `the night of today is the coming one, once it is evening`() = test {
        at("2026-12-27T22:00:00")
        listOf("dziś o pierwszej w nocy", "dzisiaj w nocy o pierwszej").forEach {
            say(phrase("Obudź mnie $it"))
            assertSets(alarm("01:00"), "Ustawiam budzik na jutro, 1:00.")
        }
        say(phrase("Obudź mnie dziś w nocy"))
        reply("o drugiej")
        assertSets(alarm("02:00"), "Ustawiam budzik na jutro, 2:00.")
        say(phrase("Obudź mnie"))
        reply("dziś o trzeciej w nocy")
        assertSets(alarm("03:00"), "Ustawiam budzik na jutro, 3:00.")
        say(phrase("Obudź mnie dziś o jedenastej w nocy"))
        assertSets(alarm("23:00"), "Ustawiam budzik na dziś, 23:00.")
        listOf("dziś o pierwszej rano", "27 grudnia o pierwszej w nocy").forEach {
            say(phrase("Obudź mnie $it"))
            assertSetsNothing("Ta godzina już minęła.")
        }
        at("2026-12-27T10:00:00")
        say(phrase("Obudź mnie dziś o pierwszej w nocy"))
        assertSetsNothing("Ta godzina już minęła.")
        at("2026-12-27T00:30:00")
        say(phrase("Obudź mnie dziś o pierwszej w nocy"))
        assertSets(alarm("01:00"), "Ustawiam budzik na dziś, 1:00.")
    }

    @Test
    fun `an alarm in some hours never rings an hour late when the clocks go back`() = test {
        at("2026-10-25T00:30:00")
        say(phrase("Obudź mnie za dwie godziny"))
        assertEquals("Na którą godzinę?", lastSpoken)
        reply("o piątej rano")
        assertSets(alarm("05:00"), "Ustawiam budzik na dziś, 5:00.")
        // The second time that it is 2:30, and after it.
        say(phrase("Obudź mnie za trzy godziny"))
        assertSets(alarm("02:30"), "Ustawiam budzik na dziś, 2:30.")
        say(phrase("Obudź mnie za cztery godziny"))
        assertSets(alarm("03:30"), "Ustawiam budzik na dziś, 3:30.")
    }

    @Test
    fun `a time from now that the clock cannot tell or that contradicts something else is asked about`() = test {
        listOf(
            "za 10 sekund", "za zero minut", "codziennie za osiem godzin", "za osiem godzin o szóstej rano",
            "jutro za godzinę", "za godzinę za dwie godziny",
        ).forEach {
            say(phrase("Obudź mnie $it"))
            assertEquals("Na którą godzinę?", lastSpoken, it)
            reply(null)
            reply(null)
            assertSetsNothing("Nic nie ustawiam.")
        }
        say(phrase("Obudź mnie za godzinę i 1 minutę"))
        assertSets(alarm("13:01"), "Ustawiam budzik na dziś, 13:01.")
    }

    @Test
    fun `an unclear or past day is asked about, and only a whole answer sets an alarm`() = test {
        listOf("w weekend o ósmej rano", "26 grudnia 2026 o ósmej rano", "jutro w piątek o ósmej rano").forEach {
            say(phrase("Obudź mnie $it"))
            assertEquals("Na którą godzinę?", lastSpoken, it)
            // Not the hour that was said about another day.
            reply("tak")
            assertEquals("Na którą godzinę?", lastSpoken, it)
            reply("w weekend o ósmej rano")
            assertSetsNothing("Nic nie ustawiam.")
            say(phrase("Obudź mnie $it"))
            reply("jutro o dziewiątej rano")
            assertSets(alarm("09:00"), "Ustawiam budzik na jutro, 9:00.")
        }
        say(phrase("Obudź mnie"))
        reply("w weekend o ósmej rano")
        assertEquals("Na którą godzinę?", lastSpoken)
        reply("dziewiąta rano")
        assertSets(alarm("09:00"), "Ustawiam budzik na jutro, 9:00.")
    }

    @Test
    fun `an answer that was cut off is confirmed before anything is set`() = test {
        say(phrase("Ustaw minutnik"))
        replyCut("godzinę")
        assertEquals("Ustawić minutnik na godzinę?", lastSpoken)
        assertEquals(emptyList(), clockApp.set)
        reply("tak, ustaw minutnik")
        assertSets(timer(3600), "Ustawiam minutnik na godzinę.")
        say(phrase("Obudź mnie"))
        replyCut("o siódmej rano")
        assertEquals("Ustawić budzik na jutro, 7:00?", lastSpoken)
        assertEquals(emptyList(), clockApp.set)
        reply("tak")
        assertSets(alarm("07:00"), "Ustawiam budzik na jutro, 7:00.")
        say(phrase("Obudź mnie"))
        reply("7.10")
        reply("rano")
        assertSets(alarm("07:10"), "Ustawiam budzik na jutro, 7:10.")
    }

    @Test
    fun `yes can repeat words of the command, but not of another`() = test {
        listOf("tak, obudź mnie", "Tak, ustaw budzik", "tak, budź mnie", "tak, ustaw", "Tak, proszę").forEach {
            say(cut("Obudź mnie o siódmej rano"))
            reply(it)
            assertSets(alarm("07:00"), "Ustawiam budzik na jutro, 7:00.")
        }
        listOf("tak, ustaw minutnik", "obudź mnie", "tak, obudź mnie o ósmej", "tak, ale nie budź mnie").forEach {
            say(cut("Obudź mnie o siódmej rano"))
            reply(it)
            assertEquals("Ustawić budzik na jutro, 7:00?", lastSpoken, it)
            reply(it)
            assertSetsNothing("Nic nie ustawiam.")
        }
    }

    @Test
    fun `a confirmation is about the same alarm after midnight, but names its day anew`() = test {
        listOf("coś", null).forEach { unclear ->
            at("2026-12-27T23:59:30")
            say(cut("Obudź mnie o siódmej rano"))
            assertEquals("Ustawić budzik na jutro, 7:00?", lastSpoken)
            at("2026-12-28T00:00:10")
            reply(unclear)
            assertEquals("Ustawić budzik na dziś, 7:00?", lastSpoken)
            reply("tak")
            assertSets(alarm("07:00"), "Ustawiam budzik na dziś, 7:00.")

            at("2026-12-27T23:58:30")
            say(cut("Obudź mnie o 23:59"))
            at("2026-12-28T00:00:10")
            reply(unclear)
            assertSetsNothing("Ta godzina już minęła.")
        }
        at("2026-12-27T23:59:30")
        say(cut("Obudź mnie o siódmej rano"))
        at("2026-12-28T00:00:10")
        reply("tak")
        assertSets(alarm("07:00"), "Ustawiam budzik na dziś, 7:00.")
    }

    @Test
    fun `turning off a timer or an alarm is said to be impossible, also without the permission`() = test {
        ClockKind.entries.forEach { clockApp.problems[it] = ClockProblem.NOT_ALLOWED }
        listOf("Wyłącz budzik", "Usuń minutnik", "Anuluj budzik na siódmą").forEach {
            say(phrase(it))
            assertSetsNothing("Budzików i minutników nie odwołuję. Zrobisz to w aplikacji zegara.")
        }
    }

    @Test
    fun `an alarm that is refused in answer to a question about music is not set`() = test {
        say(BARE_NAME)
        reply("Nie budź mnie o siódmej rano")
        assertEquals("Powiedz jeszcze raz.", lastSpoken)
        assertEquals(emptyList(), clockApp.set)
    }

    @Test
    fun `a refusal of Android is told honestly`() = test {
        clockApp.refusal = ClockProblem.REFUSED
        say(phrase("Minutnik na 10 minut"))
        assertEquals("Nie udało się ustawić minutnika.", lastSpoken)
        endSpeech()
        say(phrase("Budzik na 17"))
        assertEquals("Nie udało się ustawić budzika.", lastSpoken)
    }

    @Test
    fun `timers and alarms work on a locked phone and in the car`() = test {
        apps.locked = true
        say(phrase("Minutnik na 10 minut"))
        assertSets(timer(600), "Ustawiam minutnik na 10 minut.")
        sayInCar(phrase("Obudź mnie o siódmej"))
        endSpeech()
        recognize(phrase("Rano"))
        assertSets(alarm("07:00"), "Ustawiam budzik na jutro, 7:00.")
    }

    @Test
    fun `a timer or an alarm from a phrase that was cut off is asked about first`() = test {
        say(cut("Minutnik na godzinę"))
        assertEquals("Ustawić minutnik na godzinę?", lastSpoken)
        replyCut("Tak, ustaw")
        assertSets(timer(3600), "Ustawiam minutnik na godzinę.")
        say(cut("Obudź mnie o siódmej"))
        reply("rano")
        assertEquals("Ustawić budzik na jutro, 7:00?", lastSpoken)
        reply("coś")
        assertEquals("Ustawić budzik na jutro, 7:00?", lastSpoken)
        reply("nie")
        assertSetsNothing("Nic nie ustawiam.")
    }

    @Test
    fun `what was set does not look cancelled, and a cancel before it sets nothing`() = test {
        say(phrase("Minutnik na 10 minut"))
        send(TurnEvent.Cancel)
        assertEquals("Ustawiam minutnik na 10 minut.", assertIs<TurnState.Ended>(state).displayText)
        assertEquals(listOf<ClockSetting>(timer(600)), clockApp.set)
        adapters.current.released.complete(Unit)
        clockApp.set.clear()
        say(phrase("Budzik na 17"))
        adapters.losses.last()()
        assertEquals("Ustawiam budzik na dziś, 17:00.", assertIs<TurnState.Ended>(state).displayText)
        adapters.current.released.complete(Unit)
        clockApp.set.clear()
        say(phrase("Obudź mnie o siódmej"))
        send(TurnEvent.Cancel)
        assertEquals(TurnState.Ended(Answer.Cancelled), state)
        assertEquals(emptyList(), clockApp.set)
    }

    @Test
    fun `printing and logging a timer or an alarm reveals nothing`() = test {
        noted.clear()
        say(cut("Obudź mnie o siódmej"))
        assertFalse("7" in state.toString(), state.toString())
        reply("rano")
        assertFalse("7" in state.toString(), state.toString())
        reply("tak")
        assertFalse("7" in state.toString() + clockApp.set, state.toString())
        endSpeech()
        assertFalse("7" in state.toString(), state.toString())
        val text = noted.joinToString()
        assertTrue("Answer: Ask WhichHalfOfDay" in text && "Answer: SettingClock" in text, text)
        assertFalse(":00" in text || "budzik" in text, text)
    }

    /** The present is Sunday, 27 December 2026, 12:00:20. */
    private fun TestScope.assertReminds(
        phrase: String,
        text: String,
        start: String,
        repetition: EventRepetition? = null,
    ) {
        say(phrase(phrase))
        assertReminds(text, start, repetition)
    }

    private fun TestScope.assertReminds(text: String, start: String, repetition: EventRepetition? = null) {
        assertTrue(calendars.added.isNotEmpty(), "said ${spoken.lastOrNull()} instead of $text")
        val event = assertAdds("Przypomnę $text.")
        val from = LocalDateTime.parse(start).atZone(now.zone)
        val content = text.substringAfter(": ")
        val time = NewEventTime.Hours(from, from.plusMinutes(15), repetition)
        assertEquals(NewEvent(1, content, time, alertMinutes = 0, isBusy = false), event, text)
    }

    private val notReminding = "Nie ustawiam przypomnienia."

    @Test
    fun `a reminder without a day is set for the next time its hour comes`() = test {
        assertReminds(
            "Przypomnij mi o siedemnastej, żeby kupić mleko",
            "dziś, 27 grudnia, o 17:00: Kupić mleko", "2026-12-27T17:00",
        )
        assertReminds("Przypomnij mi o lekach o ósmej", "jutro, 28 grudnia, o 8:00: O lekach", "2026-12-28T08:00")
        assertReminds("Przypomnij mi o dwunastej o obiedzie", "jutro, 28 grudnia, o 12:00: O obiedzie", "2026-12-28T12:00")
        assertReminds("Przypomnij mi o północy o życzeniach", "jutro, 28 grudnia, o 0:00: O życzeniach", "2026-12-28T00:00")
        now = now.withHour(18)
        assertReminds(
            "Przypomnij mi o siedemnastej, żeby kupić mleko",
            "jutro, 28 grudnia, o 17:00: Kupić mleko", "2026-12-28T17:00",
        )
    }

    @Test
    fun `a reminder with a day, and one some time from now`() = test {
        assertReminds(
            "Przypomnij mi pojutrze o trzeciej o zebraniu", "pojutrze, 29 grudnia, o 15:00: O zebraniu", "2026-12-29T15:00",
        )
        assertReminds("Przypomnij mi w piątek o ósmej o lekach", "w piątek, 1 stycznia, o 8:00: O lekach", "2027-01-01T08:00")
        assertReminds(
            "Przypomnij mi 3 stycznia 2028 o ósmej o lekach",
            "w poniedziałek, 3 stycznia 2028, o 8:00: O lekach", "2028-01-03T08:00",
        )
        assertReminds("Przypomnij mi za pół godziny o praniu", "dziś, 27 grudnia, o 12:31: O praniu", "2026-12-27T12:31")
        assertReminds("Przypomnij mi dziś o ósmej o lekach", "dziś, 27 grudnia, o 20:00: O lekach", "2026-12-27T20:00")
        now = now.withHour(23).withMinute(45)
        assertReminds("Przypomnij mi za pół godziny o praniu", "jutro, 28 grudnia, o 0:16: O praniu", "2026-12-28T00:16")
    }

    @Test
    fun `a reminder without an hour asks for it, and a part of the day counts for the answer`() = test {
        say(phrase("Przypomnij mi jutro, żeby zadzwonić do mechanika"))
        assertEquals("O której?", lastSpoken)
        reply("siedemnasta")
        assertReminds("jutro, 28 grudnia, o 17:00: Zadzwonić do mechanika", "2026-12-28T17:00")
        assertEquals(emptyList(), placed)

        say(phrase("Przypomnij mi wieczorem o lekach"))
        assertEquals("O której?", lastSpoken)
        reply("o siódmej")
        assertReminds("dziś, 27 grudnia, o 19:00: O lekach", "2026-12-27T19:00")

        say(phrase("Przypomnij mi jutro o lekach"))
        reply("wieczorem")
        assertEquals("O której?", lastSpoken)
        reply("siódma")
        assertReminds("jutro, 28 grudnia, o 19:00: O lekach", "2026-12-28T19:00")

        say(phrase("Przypomnij mi jutro o lekach"))
        reply("kiedyś")
        assertEquals("O której?", lastSpoken)
        reply(null)
        assertAddsNothing(notReminding)
        listOf("nie", "żadna", "anuluj").forEach {
            say(phrase("Przypomnij mi jutro o lekach"))
            reply(it)
            assertAddsNothing(notReminding)
        }
    }

    @Test
    fun `a reminder without anything asks what, then when`() = test {
        say(phrase("Przypomnij mi"))
        assertEquals("O czym przypomnieć?", lastSpoken)
        reply("żeby zadzwonić do mamy")
        assertEquals("Kiedy przypomnieć?", lastSpoken)
        reply("nie wiem")
        assertAddsNothing(notReminding)
        assertEquals(emptyList(), placed)

        say(phrase("Przypomnij mi"))
        reply(null)
        assertEquals("O czym przypomnieć?", lastSpoken)
        reply("mleko")
        assertEquals("Kiedy przypomnieć?", lastSpoken)
        reply("hmm")
        assertEquals("Kiedy przypomnieć?", lastSpoken, "each question has its own retry")
        reply("jutro")
        assertEquals("O której?", lastSpoken)
        reply("o ósmej")
        assertReminds("jutro, 28 grudnia, o 8:00: Mleko", "2026-12-28T08:00")

        say(phrase("Przypomnij mi"))
        reply("o lekach za godzinę")
        assertReminds("dziś, 27 grudnia, o 13:01: O lekach", "2026-12-27T13:01")

        say(phrase("Przypomnij mi"))
        reply("...")
        reply("jutro")
        assertAddsNothing(notReminding)

        // The time is known, so another one belongs to what to remind of.
        say(phrase("Przypomnij mi jutro o ósmej"))
        reply("Zadzwonić o dziesiątej do Karoli")
        assertReminds("jutro, 28 grudnia, o 8:00: Zadzwonić o dziesiątej do Karoli", "2026-12-28T08:00")
    }

    @Test
    fun `an unclear or a contradicting time is asked for`() = test {
        listOf(
            "o ósmej o dziesiątej", "około ósmej", "o północy", "od ósmej do dziesiątej", "o czternastej rano",
        ).forEach {
            say(phrase("Przypomnij mi jutro $it o lekach"))
            assertEquals("O której?", lastSpoken, it)
            reply("dziesiąta")
            assertReminds("jutro, 28 grudnia, o 10:00: O lekach", "2026-12-28T10:00")
        }
        listOf("30 lutego", "jutro i pojutrze", "w weekend", "dziesiątego", "za miesiąc").forEach {
            say(phrase("Przypomnij mi $it o ósmej o lekach"))
            assertEquals("Którego dnia?", lastSpoken, it)
            reply("jutro")
            assertReminds("jutro, 28 grudnia, o 8:00: O lekach", "2026-12-28T08:00")
        }
        say(phrase("Przypomnij mi jutro o lekach"))
        reply("pojutrze o ósmej")
        assertEquals("O której?", lastSpoken)
        reply("pojutrze o ósmej")
        assertAddsNothing(notReminding)
        say(phrase("Przypomnij mi za 10 sekund o lekach"))
        assertEquals("O której?", lastSpoken)
        reply("za godzinę")
        assertReminds("dziś, 27 grudnia, o 13:01: O lekach", "2026-12-27T13:01")
    }

    @Test
    fun `a reminder whose time has passed is not set`() = test {
        listOf("dziś o ósmej rano", "dziś o dwunastej", "27 grudnia o jedenastej rano").forEach {
            say(phrase("Przypomnij mi $it o lekach"))
            assertAddsNothing("Ta godzina już minęła.")
        }
        // While the question was open.
        say(phrase("Przypomnij mi za minutę"))
        now = now.plusMinutes(2)
        reply("o praniu")
        assertAddsNothing("Ta godzina już minęła.")
    }

    @Test
    fun `reminders come again every day, week, month and year`() = test {
        assertReminds(
            "Przypominaj mi codziennie o ósmej o lekach",
            "codziennie o 8:00: O lekach", "2026-12-28T08:00", EventRepetition.DAILY,
        )
        assertReminds(
            "Przypominaj mi codziennie o siedemnastej o lekach",
            "codziennie o 17:00: O lekach", "2026-12-27T17:00", EventRepetition.DAILY,
        )
        assertReminds(
            "Przypominaj mi co tydzień o ósmej o lekach",
            "w każdy poniedziałek o 8:00: O lekach", "2026-12-28T08:00", EventRepetition.WEEKLY,
        )
        // Today is a Sunday, and only one of its hours is still ahead.
        assertReminds(
            "Przypominaj mi w każdą niedzielę o siedemnastej o basenie",
            "w każdą niedzielę o 17:00: O basenie", "2026-12-27T17:00", EventRepetition.WEEKLY,
        )
        assertReminds(
            "Przypominaj mi w każdą niedzielę o ósmej o basenie",
            "w każdą niedzielę o 8:00: O basenie", "2027-01-03T08:00", EventRepetition.WEEKLY,
        )
        assertReminds(
            "Przypominaj mi co miesiąc dziesiątego o ósmej o czynszu",
            "co miesiąc, 10 dnia miesiąca, o 8:00: O czynszu", "2027-01-10T08:00", EventRepetition.MONTHLY,
        )
        assertReminds(
            "Przypominaj mi co roku 27 grudnia o ósmej rano o życzeniach",
            "co roku, 27 grudnia, o 8:00: O życzeniach", "2027-12-27T08:00", EventRepetition.YEARLY,
        )
        // What would come earlier is left out only if that is said.
        assertReminds(
            "Przypominaj mi za dwa tygodnie we wtorek co tydzień o ósmej o basenie",
            "w każdy wtorek o 8:00, od 5 stycznia: O basenie", "2027-01-05T08:00", EventRepetition.WEEKLY,
        )
        assertReminds(
            "Przypominaj mi codziennie 30 grudnia o ósmej o lekach",
            "codziennie o 8:00, od 30 grudnia: O lekach", "2026-12-30T08:00", EventRepetition.DAILY,
        )
    }

    @Test
    fun `a month or a year needs a day, which may be missing in some`() = test {
        now = ZonedDateTime.of(2027, 1, 31, 12, 0, 20, 0, now.zone)
        say(phrase("Przypominaj mi co miesiąc o ósmej o czynszu"))
        assertEquals("Którego dnia?", lastSpoken)
        reply("trzydziestego pierwszego")
        assertReminds(
            "co miesiąc, 31 dnia miesiąca, o 8:00: O czynszu", "2027-03-31T08:00", EventRepetition.MONTHLY,
        )
        listOf("dziesiąty", "10", "10 dnia miesiąca", "na dziesiątego, proszę").forEach {
            say(phrase("Przypominaj mi co miesiąc o czynszu"))
            assertEquals("Którego dnia?", lastSpoken)
            reply(it)
            assertEquals("O której?", lastSpoken, it)
            reply("ósma")
            assertReminds(
                "co miesiąc, 10 dnia miesiąca, o 8:00: O czynszu", "2027-02-10T08:00", EventRepetition.MONTHLY,
            )
        }
        say(phrase("Przypominaj mi co miesiąc w piątek o ósmej o czynszu"))
        assertEquals("Którego dnia?", lastSpoken, "that is another date each month")
        reply("czterdziestego")
        assertEquals("Którego dnia?", lastSpoken)
        reply("piątek")
        assertAddsNothing(notReminding)
        say(phrase("Przypominaj mi co roku o ósmej o życzeniach"))
        assertEquals("Którego dnia?", lastSpoken)
        reply("29 lutego")
        assertReminds("co roku, 29 lutego, o 8:00: O życzeniach", "2028-02-29T08:00", EventRepetition.YEARLY)
    }

    @Test
    fun `a repetition OFFKA lacks adds nothing, not even once`() = test {
        val refusal = "Umiem powtarzać codziennie, co tydzień, co miesiąc i co roku."
        listOf(
            "Przypominaj mi co drugi dzień o ósmej o lekach", "Przypominaj mi w poniedziałki i środy o ósmej o basenie",
            "Przypominaj mi o ósmej, żeby podlać kwiaty co drugi dzień", "Przypominaj mi co dwa tygodnie",
        ).forEach {
            say(phrase(it))
            assertAddsNothing(refusal)
        }
        say(phrase("Przypominaj mi o lekach"))
        assertEquals("Kiedy przypomnieć?", lastSpoken)
        reply("co drugi dzień o ósmej")
        assertAddsNothing(refusal)
        say(phrase("Przypominaj mi o lekach"))
        reply("codziennie o ósmej")
        assertReminds("codziennie o 8:00: O lekach", "2026-12-28T08:00", EventRepetition.DAILY)
    }

    @Test
    fun `the clocks changing skips no reminder without a word and keeps the time from now`() = test {
        // At 2:00 on 28 March it becomes 3:00.
        now = ZonedDateTime.of(2027, 3, 27, 23, 0, 20, 0, now.zone)
        listOf("o drugiej trzydzieści w nocy", "jutro o drugiej trzydzieści w nocy").forEach {
            say(phrase("Przypomnij mi $it o locie"))
            assertEquals("O której?", lastSpoken, it)
            reply("trzecia w nocy")
            assertReminds("jutro, 28 marca, o 3:00: O locie", "2027-03-28T03:00")
        }
        assertReminds("Przypomnij mi za cztery godziny o locie", "jutro, 28 marca, o 4:01: O locie", "2027-03-28T04:01")
        assertReminds(
            "Przypominaj mi codziennie o drugiej trzydzieści w nocy o locie",
            "codziennie o 2:30: O locie", "2027-03-29T02:30", EventRepetition.DAILY,
        )
        // At 3:00 on 31 October it becomes 2:00, so 2:10 comes twice. This is the second one.
        now = ZonedDateTime.of(2027, 10, 31, 1, 10, 0, 0, now.zone)
        say(phrase("Przypomnij mi za dwie godziny o locie"))
        val time = assertIs<NewEventTime.Hours>(calendars.added.single().time)
        assertEquals(now.plusHours(2).toInstant(), time.start.toInstant())
        assertEquals("Przypomnę dziś, 31 października, o 2:10: O locie.", lastSpokenAfterAdding())
    }

    private fun TestScope.lastSpokenAfterAdding(): String {
        endAdding()
        return lastSpoken
    }

    @Test
    fun `a day of a reminder said before midnight is asked for again after it`() = test {
        now = now.withHour(23).withMinute(59)
        say(phrase("Przypomnij mi jutro o lekach"))
        now = now.plusMinutes(2)
        reply("o ósmej")
        assertEquals("Którego dnia?", lastSpoken)
        reply("dziś")
        assertReminds("dziś, 28 grudnia, o 8:00: O lekach", "2026-12-28T08:00")
        now = now.withDayOfMonth(27).withHour(23).withMinute(59)
        say(cut("Przypomnij mi jutro o ósmej o lekach"))
        assertEquals("Przypomnieć jutro, 28 grudnia, o 8:00: O lekach?", lastSpoken)
        now = now.plusMinutes(2)
        reply(null)
        assertEquals("Przypomnieć dziś, 28 grudnia, o 8:00: O lekach?", lastSpoken)
        reply("tak, przypomnij mi")
        assertReminds("dziś, 28 grudnia, o 8:00: O lekach", "2026-12-28T08:00")
    }

    @Test
    fun `a reminder from a phrase that was cut off is asked about first`() = test {
        val question = "Przypomnieć jutro, 28 grudnia, o 8:00: O lekach?"
        listOf<TestScope.() -> Unit>(
            { say(cut("Przypomnij mi jutro o ósmej o lekach")) },
            { say(phrase("Przypomnij mi jutro o lekach")); replyCut("o ósmej") },
        ).forEach { ask ->
            ask()
            assertEquals(question, lastSpoken)
            assertEquals(emptyList(), calendars.added)
            reply("coś")
            assertEquals(question, lastSpoken)
            reply("Tak")
            assertReminds("jutro, 28 grudnia, o 8:00: O lekach", "2026-12-28T08:00")
        }
        say(cut("Przypomnij mi jutro o ósmej o lekach"))
        reply("nie")
        assertAddsNothing(notReminding)
        say(cut("Przypomnij mi za minutę o lekach"))
        now = now.plusMinutes(2)
        reply("tak")
        assertAddsNothing("Ta godzina już minęła.")
    }

    @Test
    fun `without a usable calendar no reminder is set, and nothing is asked`() = test {
        mapOf(
            CalendarsResult.PermissionMissing to
                "Kalendarz jest wyłączony, bo OFFKA nie ma uprawnienia do kalendarza.",
            CalendarsResult.Unreadable to "Nie udało się ustawić przypomnienia.",
            CalendarsResult.Read(listOf(calendar(1, acceptsEvents = false))) to
                "Nie ma kalendarza, do którego można dodać wydarzenie.",
            CalendarsResult.Read(listOf(calendar(1), calendar(2))) to
                "Wybierz kalendarz w aplikacji OFFKA, na ekranie Kalendarz.",
        ).forEach { (result, text) ->
            calendars.result = result
            say(phrase("Przypomnij mi"))
            assertAddsNothing(text)
        }
    }

    @Test
    fun `OFFKA says only what Android has confirmed about a reminder`() = test {
        mapOf(
            AddingResult.REFUSED to "Nie udało się ustawić przypomnienia.",
            AddingResult.UNKNOWN to "Nie wiem, czy przypomnienie zostało ustawione. Sprawdź kalendarz.",
        ).forEach { (result, text) ->
            say(phrase("Przypomnij mi jutro o ósmej o lekach"))
            assertFalse(spoken.any { "Przypomnę" in it })
            endAdding(result)
            assertEquals(text, lastSpoken)
            endSpeech()
        }
    }

    @Test
    fun `a set reminder does not look cancelled, and one given to Android may be there`() = test {
        sayToPanel(phrase("Przypomnij mi jutro o ósmej o lekach"))
        send(TurnEvent.Cancel)
        assertEquals("Przerwano. Przypomnienie mogło już zostać ustawione.", state.displayText)
        assertTrue(state.keepsPanel)
        endAdding()
        closePanel()
        say(phrase("Przypomnij mi jutro o ósmej o lekach"))
        endAdding()
        send(TurnEvent.Cancel)
        assertEquals("Przypomnę jutro, 28 grudnia, o 8:00: O lekach.", state.displayText)
        adapters.current.released.complete(Unit)
        calendars.added.clear()
        say(phrase("Przypomnij mi jutro o lekach"))
        send(TurnEvent.Cancel)
        assertEquals(TurnState.Ended(Answer.Cancelled), state)
        assertEquals(emptyList(), calendars.added)
    }

    @Test
    fun `reminders work on a locked phone and in the car, and are a part of the plan`() = test {
        apps.locked = true
        assertReminds("Przypomnij mi jutro o ósmej o lekach", "jutro, 28 grudnia, o 8:00: O lekach", "2026-12-28T08:00")
        sayInCar(phrase("Przypomnij mi jutro o ósmej o lekach"))
        assertReminds("jutro, 28 grudnia, o 8:00: O lekach", "2026-12-28T08:00")
        val start = LocalDateTime.parse("2026-12-28T08:00").atZone(now.zone).toInstant()
        calendars.events = EventsResult.Read(
            listOf(CalendarEvent("O lekach", CalendarEventTime.Hours(start, start.plusSeconds(900)))),
        )
        say(phrase("Co mam jutro?"))
        assertEquals("Jutro: o 8:00 O lekach.", lastSpoken)
    }

    @Test
    fun `a daily reminder whose content ends in a weekday keeps it, but a weekday as its time is refused`() = test {
        assertReminds(
            "Przypominaj mi codziennie o ósmej, żeby uczyć się na egzamin w piątek",
            "codziennie o 8:00: Uczyć się na egzamin w piątek", "2026-12-28T08:00", EventRepetition.DAILY,
        )
        say(phrase("Przypominaj mi codziennie o lekach"))
        reply("w piątek o ósmej")
        assertAddsNothing(cannotRepeat)
    }

    private val cannotRepeat = "Umiem powtarzać codziennie, co tydzień, co miesiąc i co roku."

    @Test
    fun `an end or an exception said in an answer is refused too`() = test {
        say(phrase("Przypominaj mi codziennie o ósmej"))
        reply("żeby wziąć leki, oprócz niedzieli")
        assertAddsNothing(cannotRepeat)
        say(phrase("Przypominaj mi codziennie o lekach"))
        reply("o ósmej do piątku")
        assertAddsNothing(cannotRepeat)
        say(phrase("Przypominaj mi co tydzień o lekach"))
        reply("o ósmej oprócz niedzieli")
        assertAddsNothing(cannotRepeat)
    }

    @Test
    fun `an answer may repeat or refine what is known`() = test {
        say(phrase("Przypominaj mi co miesiąc dziesiątego o czynszu"))
        assertEquals("O której?", lastSpoken)
        reply("dziesiątego o ósmej")
        assertReminds("co miesiąc, 10 dnia miesiąca, o 8:00: O czynszu", "2027-01-10T08:00", EventRepetition.MONTHLY)
        say(phrase("Przypominaj mi co miesiąc dziesiątego o czynszu"))
        reply("10 rano")
        assertReminds("co miesiąc, 10 dnia miesiąca, o 10:00: O czynszu", "2027-01-10T10:00", EventRepetition.MONTHLY)

        say(phrase("Przypominaj mi co roku o ósmej o życzeniach"))
        reply("10 stycznia o ósmej rano")
        assertReminds("co roku, 10 stycznia, o 8:00: O życzeniach", "2027-01-10T08:00", EventRepetition.YEARLY)
        say(phrase("Przypominaj mi co roku o ósmej o życzeniach"))
        reply("10 stycznia o ósmej wieczorem")
        assertReminds("co roku, 10 stycznia, o 20:00: O życzeniach", "2027-01-10T20:00", EventRepetition.YEARLY)

        say(phrase("Przypomnij mi w piątek o basenie"))
        reply("w każdy piątek o ósmej")
        assertReminds("w każdy piątek o 8:00: O basenie", "2027-01-01T08:00", EventRepetition.WEEKLY)
        say(phrase("Przypominaj mi w każdy piątek o basenie"))
        reply("w piątek 8 stycznia o ósmej")
        assertReminds("w każdy piątek o 8:00, od 8 stycznia: O basenie", "2027-01-08T08:00", EventRepetition.WEEKLY)
    }

    @Test
    fun `an answer that contradicts what is known is asked for again`() = test {
        fun TestScope.check(phrase: String, question: String, answer: String) {
            say(phrase(phrase))
            assertEquals(question, lastSpoken)
            repeat(2) {
                reply(answer)
                if (it == 0) assertEquals(question, lastSpoken, "$phrase, $answer")
            }
            assertAddsNothing(notReminding)
        }
        check("Przypominaj mi co roku o ósmej o życzeniach", "Którego dnia?", "10 stycznia o dziesiątej")
        check("Przypominaj mi co roku o ósmej rano o życzeniach", "Którego dnia?", "10 stycznia o dwudziestej")
        check("Przypominaj mi codziennie o lekach", "O której?", "co tydzień o ósmej")
        check("Przypominaj mi co miesiąc dziesiątego o czynszu", "O której?", "jedenastego o ósmej")
        check("Przypomnij mi w piątek o basenie", "O której?", "w każdy wtorek o ósmej")
    }

    @Test
    fun `a bare number about the day is never the hour`() = test {
        listOf("10", "na 10", "dziesiąta").forEach {
            say(phrase("Przypominaj mi co roku o życzeniach"))
            assertEquals("Którego dnia?", lastSpoken)
            reply(it)
            assertEquals("Którego dnia?", lastSpoken, it)
            reply("10 stycznia")
            assertEquals("O której?", lastSpoken, it)
            reply("ósma")
            assertReminds("co roku, 10 stycznia, o 8:00: O życzeniach", "2027-01-10T08:00", EventRepetition.YEARLY)
        }
        say(phrase("Przypominaj mi co miesiąc o czynszu"))
        reply("na 10")
        assertEquals("O której?", lastSpoken)
        reply("ósma")
        assertReminds("co miesiąc, 10 dnia miesiąca, o 8:00: O czynszu", "2027-01-10T08:00", EventRepetition.MONTHLY)
    }

    @Test
    fun `a day that no month has is asked for`() = test {
        listOf("45 dnia", "dnia 45", "trzydziestego drugiego", "0 dnia").forEach {
            say(phrase("Przypominaj mi co miesiąc $it o ósmej o czynszu"))
            assertEquals("Którego dnia?", lastSpoken, it)
            reply("dziesiątego")
            assertReminds("co miesiąc, 10 dnia miesiąca, o 8:00: O czynszu", "2027-01-10T08:00", EventRepetition.MONTHLY)
        }
    }

    @Test
    fun `a time from now does not go with another day or hour`() = test {
        listOf("jutro za godzinę", "za godzinę o ósmej", "za godzinę i za dwie godziny").forEach {
            say(phrase("Przypomnij mi $it o lekach"))
            assertEquals("O której?", lastSpoken, it)
            reply("nie")
            assertAddsNothing(notReminding)
        }
    }

    @Test
    fun `a first time that passes while OFFKA asks gives way to the next one`() = test {
        val before = now.withHour(16).withMinute(59)
        mapOf(
            "o siedemnastej" to "jutro, 28 grudnia, o 17:00",
            "codziennie o siedemnastej" to "codziennie o 17:00",
        ).forEach { (time, next) ->
            val repetition = if ("codziennie" in time) EventRepetition.DAILY else null
            now = before
            say(cut("Przypomnij mi $time o lekach"))
            now = before.plusMinutes(2)
            reply("tak")
            assertReminds("$next: O lekach", "2026-12-28T17:00", repetition)

            now = before
            say(cut("Przypomnij mi $time o lekach"))
            now = before.plusMinutes(2)
            reply("coś")
            assertEquals("Przypomnieć $next: O lekach?", lastSpoken)
            reply("tak")
            assertReminds("$next: O lekach", "2026-12-28T17:00", repetition)
        }
        listOf("tak", "coś", null).forEach {
            now = before
            say(cut("Przypomnij mi dziś o siedemnastej o lekach"))
            now = before.plusMinutes(2)
            reply(it)
            assertAddsNothing("Ta godzina już minęła.")
        }
        // "Dziś o siódmej" is not taken for another hour than the one that was confirmed.
        now = before.withHour(6)
        say(cut("Przypomnij mi dziś o siódmej o lekach"))
        now = now.plusMinutes(2)
        reply("tak")
        assertAddsNothing("Ta godzina już minęła.")
    }

    @Test
    fun `a reminder is never so near that Android could have it too late`() = test {
        now = now.withSecond(55)
        assertReminds("Przypomnij mi za minutę o praniu", "dziś, 27 grudnia, o 12:02: O praniu", "2026-12-27T12:02")
        now = now.withSecond(0)
        assertReminds("Przypomnij mi za minutę o praniu", "dziś, 27 grudnia, o 12:01: O praniu", "2026-12-27T12:01")
        now = now.withMinute(59).withSecond(50)
        assertReminds("Przypomnij mi o trzynastej o praniu", "dziś, 27 grudnia, o 13:00: O praniu", "2026-12-27T13:00")
        now = now.withSecond(51)
        assertReminds("Przypomnij mi o trzynastej o praniu", "jutro, 28 grudnia, o 13:00: O praniu", "2026-12-28T13:00")
        assertReminds(
            "Przypominaj mi codziennie o trzynastej o praniu",
            "codziennie o 13:00: O praniu", "2026-12-28T13:00", EventRepetition.DAILY,
        )
        say(phrase("Przypomnij mi dziś o trzynastej o praniu"))
        assertAddsNothing("Ta godzina już minęła.")
    }

    @Test
    fun `a repetition counted from now tells when it starts`() = test {
        now = now.withSecond(0)
        assertReminds(
            "Przypominaj mi codziennie za 30 godzin o lekach",
            "codziennie o 18:00, od 28 grudnia: O lekach", "2026-12-28T18:00", EventRepetition.DAILY,
        )
        assertReminds(
            "Przypominaj mi codziennie za dwie godziny o lekach",
            "codziennie o 14:00: O lekach", "2026-12-27T14:00", EventRepetition.DAILY,
        )
    }

    @Test
    fun `in the second pass of the hour that comes twice a time still ahead is found`() = test {
        // 2:10 for the second time.
        now = ZonedDateTime.of(2027, 10, 31, 2, 10, 0, 0, now.zone).withLaterOffsetAtOverlap()
        listOf("o drugiej trzydzieści w nocy", "dziś o drugiej trzydzieści w nocy", "codziennie o drugiej trzydzieści w nocy")
            .forEach {
                say(phrase("Przypomnij mi $it o locie"))
                val time = assertIs<NewEventTime.Hours>(calendars.added.single().time, it)
                assertEquals(now.plusMinutes(20).toInstant(), time.start.toInstant(), it)
                endAdding()
                endSpeech()
                calendars.added.clear()
            }
    }

    @Test
    fun `a reminder without a calendar is told as not set`() {
        val request = ReminderRequest(
            "O lekach", ReminderTime(SpokenReminderTime(fromNow = listOf(java.time.Duration.ofHours(1))), now),
        )
        val next = addOrAsk(TurnState.InSession(SessionId(1)), request, now)
        assertEquals(
            Answer.CalendarFailed(CalendarProblem.REMINDER_NOT_ADDED), assertIs<TurnState.InSession>(next.state).answer,
        )
        assertTrue(next.effects.isNotEmpty())
    }

    @Test
    fun `a reminder whose first phrase was cut off is confirmed also after a clean answer`() = test {
        say(cut("Przypomnij mi jutro o lekach"))
        reply("o ósmej")
        assertEquals("Przypomnieć jutro, 28 grudnia, o 8:00: O lekach?", lastSpoken)
        assertEquals(emptyList(), calendars.added)
        reply("tak, ustaw")
        assertReminds("jutro, 28 grudnia, o 8:00: O lekach", "2026-12-28T08:00")
    }

    @Test
    fun `a part of the day at the end tells which hour is meant`() = test {
        assertReminds(
            "Przypomnij mi jutro o siódmej, żeby wziąć leki wieczorem",
            "jutro, 28 grudnia, o 19:00: Wziąć leki", "2026-12-28T19:00",
        )
        assertReminds(
            "Przypomnij mi jutro o siódmej, że mam koncert wieczorem",
            "jutro, 28 grudnia, o 7:00: Mam koncert wieczorem", "2026-12-28T07:00",
        )
    }

    @Test
    fun `printing and logging a reminder reveals nothing`() = test {
        say(cut("Przypomnij mi jutro o lekach"))
        assertFalse("lek" in state.toString(), state.toString())
        reply("o ósmej")
        assertFalse("lek" in state.toString(), state.toString())
        reply("tak")
        assertFalse("lek" in state.toString() + calendars.added, state.toString())
        endAdding()
        endSpeech()
        assertFalse("lek" in state.toString(), state.toString())
        val text = noted.joinToString()
        assertTrue("Answer: Ask WhichHour" in text && "Answer: ReminderSet" in text, text)
        assertFalse("lek" in text || "8:00" in text, text)
    }

    private fun TestScope.answer(text: String, expected: String) {
        say(phrase(text))
        assertEquals(expected, lastSpoken, text)
        endSpeech()
        assertEquals(expected, assertIs<TurnState.Ended>(state).displayText, text)
        assertEquals("focus released", log.last(), text)
    }

    private fun TestScope.answerPlaying(text: String, expected: String) {
        say(phrase(text))
        assertEquals(expected, lastSpoken, text)
        endSpeech()
        val ended = assertIs<TurnState.Ended>(state)
        assertEquals(Answer.PlayingDone, ended.answer, text)
        assertEquals("Muzyka gra dalej.", ended.displayText, text)
        val shown = ended.toString() + ended.displayText + ended.carText
        assertFalse("Dziwny" in shown || "Czesław" in shown || "Niemen" in shown, shown)
        assertEquals("focus released", log.last(), text)
    }

    @Test
    fun `help names the kinds that are on and shows one example for each`() = test {
        val full = "Mogę prowadzić do domu, puszczać muzykę, dzwonić i oddzwaniać, " +
            "ustawiać minutniki, budziki i przypomnienia oraz odpowiadać na pytania o godzinę, datę i baterię. " +
            "Więcej przykładów jest na ekranie."
        optionsStore.options = Options(callback = true)
        listOf("Co potrafisz?", "Co umiesz", "Pomóż mi", "Pomoc", "Proszę, co potrafisz?", "W czym możesz pomóc?")
            .forEach { answer(it, full) }
        val ended = assertIs<TurnState.Ended>(state)
        assertTrue(ended.details.containsAll(Capability.entries.filter { it in capabilities(Options(callback = true)) }
            .map { it.example }), "${ended.details}")
        assertTrue("Aplikacje: „Otwórz Spotify”" in ended.details, "${ended.details}")
        assertTrue(ended.carText.startsWith(full) && "Aplikacje: „Otwórz Spotify”" in ended.carText, ended.carText)
        assertTrue("Command: Help" in noted && "Session ended: Capabilities" in noted, "$noted")

        optionsStore.options = Options(calls = false, messages = false)
        answer(
            "Co potrafisz?",
            "Mogę prowadzić do domu, puszczać muzykę, ustawiać minutniki, budziki i przypomnienia, " +
                "otwierać aplikacje oraz odpowiadać na pytania o godzinę, datę i baterię. Więcej przykładów jest na ekranie.",
        )
        val shown = assertIs<TurnState.Ended>(state).carText
        assertFalse("Połączenia" in shown || "Wiadomości" in shown || "dzwoni" in shown, shown)

        optionsStore.options = Options(
            calls = false, callback = false, calendarAndReminders = false, musicAndPlayback = false,
            apps = false, messages = false,
        )
        answer(
            "Co potrafisz?",
            "Mogę prowadzić do domu, ustawiać minutniki i budziki oraz odpowiadać na pytania o godzinę, datę " +
                "i baterię. Więcej przykładów jest na ekranie.",
        )
        assertEquals(3, assertIs<TurnState.Ended>(state).details.count { "„" in it })

        optionsStore.options = Options(messages = true)
        say(phrase("Co potrafisz?"))
        endSpeech()
        assertTrue("Wiadomości: „Napisz SMS do Karoli”" in assertIs<TurnState.Ended>(state).details, "$state")

        optionsStore.options = Options(calls = false, callback = true)
        say(phrase("Co potrafisz?"))
        assertTrue(lastSpoken.startsWith("Mogę prowadzić do domu, puszczać muzykę, oddzwaniać, "), lastSpoken)
        assertFalse("dzwonić" in lastSpoken, lastSpoken)
        endSpeech()
        assertTrue("Oddzwanianie: „Oddzwoń”" in assertIs<TurnState.Ended>(state).details, "$state")
    }

    @Test
    fun `time, date and weekday answers come from the phone's clock`() = test {
        answer("Która godzina?", "Jest 12:00.")
        now = ZonedDateTime.of(2026, 12, 27, 14, 20, 0, 0, ZoneId.of("Europe/Warsaw"))
        answer("Która godzina?", "Jest 14:20.")
        answer("Jaki dziś dzień?", "Niedziela, 27 grudnia 2026.")
        answer("Jaki dzień tygodnia będzie 3 stycznia?", "Niedziela.")
        answer("Jaki dzień tygodnia będzie jutro?", "Poniedziałek.")
    }

    @Test
    fun `battery is read from the phone and says when it is charging`() = test {
        answer("Ile mam baterii?", "78 procent.")
        assertEquals(1, battery.reads)
        battery.reading = BatteryReading(78, charging = true)
        answer("Ile mam baterii?", "78 procent. Ładuje się.")
        battery.reading = null
        answer("Ile mam baterii?", "Nie udało się odczytać baterii.")
        assertEquals(3, battery.reads)
    }

    @Test
    fun `sums and percentages answer with at most two decimals and a comma`() = test {
        listOf(
            "Ile to 12 razy 7?" to "84.",
            "Ile to 15 procent z 80?" to "12.",
            "Ile to 25 plus 17?" to "42.",
            "Ile to dwadzieścia pięć dodać siedemnaście?" to "42.",
            "Ile to 10 podzielić przez 3?" to "Około 3,33.",
            "Ile to 2,5 razy 4?" to "10.",
            "Ile to 1 metr w kilometrach?" to "Mniej niż 0,01.",
            "Ile to 5 i pół razy 2?" to "11.",
            "Ile to 2,5 dodać 1,25?" to "3,75.",
            "Ile to pięć minus dwa?" to "3.",
            "Ile to 5 podzielić przez zero?" to "Nie da się dzielić przez zero.",
            "Ile to pięć podzielić przez zero?" to "Nie da się dzielić przez zero.",
        ).forEach { (text, expected) -> answer(text, expected) }
    }

    @Test
    fun `units convert only within one kind`() = test {
        listOf(
            "Ile to 5 mil w kilometrach?" to "Około 8,05.",
            "Ile kilogramów to 10 funtów?" to "Około 4,54.",
            "Ile to 2 litry w mililitrach?" to "2000.",
            "Ile to 20 stopni Celsjusza w Fahrenheitach?" to "68.",
            "Ile to 5 kilogramów w metrach?" to "Nie da się tego przeliczyć.",
        ).forEach { (text, expected) -> answer(text, expected) }
    }

    @Test
    fun `volume changes the music and confirms the level read back`() = test {
        answer("Ciszej", "Muzyka na 8 procent.")
        answer("Głośniej", "Muzyka na 20 procent.")
        answer("Dużo głośniej", "Muzyka na 52 procent.")
        answer("Głośność na 40 procent", "Muzyka na 40 procent.")
        answer("Wycisz muzykę", "Muzyka na 0 procent.")
        answer("Ciszej", "Muzyka jest już najciszej.")
        assertEquals(
            listOf(
                SoundKind.MUSIC to 2,
                SoundKind.MUSIC to 5,
                SoundKind.MUSIC to 13,
                SoundKind.MUSIC to 10,
                SoundKind.MUSIC to 0,
            ),
            volume.sets,
        )
        assertEquals(0, volume.streams.getValue(SoundKind.MUSIC).level)
        assertEquals(emptyList(), playback.actions, "music keeps playing")
        assertEquals(emptyList(), music.calls)
    }

    @Test
    fun `volume at the ends, with an Android cap and a fixed output is reported from the phone`() = test {
        volume.streams[SoundKind.MUSIC] = StreamVolume(level = 0, min = 0, max = 25)
        answer("Ciszej", "Muzyka jest już najciszej.")
        assertEquals(emptyList(), volume.sets)
        volume.streams[SoundKind.MUSIC] = StreamVolume(level = 25, min = 0, max = 25)
        answer("Głośniej", "Muzyka jest już najgłośniej.")
        assertEquals(emptyList(), volume.sets)

        volume.streams[SoundKind.MUSIC] = StreamVolume(level = 5, min = 0, max = 25)
        volume.cap = 20
        answer("Głośność na 100 procent", "Muzyka na 80 procent.")
        assertEquals(20, volume.streams.getValue(SoundKind.MUSIC).level)
        assertEquals(listOf(SoundKind.MUSIC to 25), volume.sets)

        answer("Głośność na 100 procent", "Muzyka na 80 procent.")

        volume.cap = null
        volume.streams[SoundKind.MUSIC] = StreamVolume(level = 5, min = 0, max = 25)
        volume.fixed = true
        answer("Głośniej", "Nie udało się zmienić głośności.")
        assertEquals(5, volume.streams.getValue(SoundKind.MUSIC).level)
        volume.fixed = false
        volume.unreadable = true
        answer("Głośność na 50 procent", "Nie udało się zmienić głośności.")
        volume.unreadable = false
        volume.refuseSet = true
        answer("Wycisz muzykę", "Nie udało się zmienić głośności.")
        assertEquals(5, volume.streams.getValue(SoundKind.MUSIC).level)
    }

    @Test
    fun `OFFKA's voice changes in the same way and never to nothing`() = test {
        answer("Mów ciszej", "Mówię na 20 procent.")
        assertEquals(SoundKind.ASSISTANT to 3, volume.sets.last())
        volume.streams[SoundKind.ASSISTANT] = StreamVolume(level = 5, min = 0, max = 15)
        answer("Mów głośniej", "Mówię na 47 procent.")
        assertEquals(SoundKind.ASSISTANT to 7, volume.sets.last())

        volume.streams[SoundKind.ASSISTANT] = StreamVolume(level = 1, min = 0, max = 15)
        val before = volume.sets.size
        answer("Mów ciszej", "Mówię już najciszej.")
        assertEquals(before, volume.sets.size)
        assertEquals(1, volume.streams.getValue(SoundKind.ASSISTANT).level)
        volume.streams[SoundKind.ASSISTANT] = StreamVolume(level = 15, min = 0, max = 15)
        answer("Mów głośniej", "Mówię już najgłośniej.")
        assertEquals(before, volume.sets.size)

        volume.streams[SoundKind.ASSISTANT] = StreamVolume(level = 2, min = 0, max = 15)
        answer("Mów dużo ciszej", "Mówię na 7 procent.")
        assertEquals(1, volume.streams.getValue(SoundKind.ASSISTANT).level, "never to nothing")
        assertEquals(emptyList(), playback.actions)
    }

    @Test
    fun `flashlight turns the torch on and off, also when it is already on`() = test {
        answer("Włącz latarkę", "Latarka włączona.")
        assertEquals(listOf(true), flashlight.calls)
        assertEquals(true, flashlight.state)
        answer("Włącz latarkę", "Latarka włączona.")
        assertEquals(listOf(true, true), flashlight.calls)
        answer("Wyłącz latarkę", "Latarka wyłączona.")
        assertEquals(listOf(true, true, false), flashlight.calls)
        assertEquals(false, flashlight.state)

        flashlight.fail = true
        answer("Włącz latarkę", "Nie udało się włączyć latarki.")
        answer("Wyłącz latarkę", "Nie udało się wyłączyć latarki.")
    }

    @Test
    fun `Do Not Disturb confirms the real state and turns off only what OFFKA turned on`() = test {
        doNotDisturb.access = false
        answer(
            "Włącz nie przeszkadzać",
            "Nie przeszkadzać jest wyłączone w OFFKA, bo nie ma on dostępu do powiadomień.",
        )
        assertEquals(emptyList(), doNotDisturb.writes)

        doNotDisturb.access = true
        answer("Włącz nie przeszkadzać", "Nie przeszkadzać włączone.")
        assertEquals(listOf(true), doNotDisturb.writes)
        assertTrue(doNotDisturb.on && doNotDisturb.owned)
        answer("Włącz nie przeszkadzać", "Nie przeszkadzać włączone.")
        assertEquals(listOf(true), doNotDisturb.writes)
        answer("Wyłącz nie przeszkadzać", "Nie przeszkadzać wyłączone.")
        assertEquals(listOf(true, false), doNotDisturb.writes)
        assertFalse(doNotDisturb.on || doNotDisturb.owned)
        answer("Wyłącz nie przeszkadzać", "Nie przeszkadzać jest wyłączone.")
        assertEquals(listOf(true, false), doNotDisturb.writes)

        doNotDisturb.on = true
        doNotDisturb.owned = false
        answer("Wyłącz nie przeszkadzać", "Ten tryb włączono na telefonie, więc nie mogę go wyłączyć.")
        assertTrue(doNotDisturb.on)
        assertFalse(doNotDisturb.owned)
        assertEquals(listOf(true, false), doNotDisturb.writes)

        doNotDisturb.on = false
        doNotDisturb.fail = true
        answer("Włącz nie przeszkadzać", "Nie udało się włączyć nie przeszkadzać.")
        assertFalse(doNotDisturb.on)
        doNotDisturb.on = true
        doNotDisturb.owned = true
        answer("Wyłącz nie przeszkadzać", "Nie udało się wyłączyć nie przeszkadzać.")
        assertTrue(doNotDisturb.on && doNotDisturb.owned)
    }

    @Test
    fun `phone controls do not take the commands of music or apps`() = test {
        install("Latarnik")
        say(phrase("Włącz muzykę"))
        assertEquals(listOf(PlaybackAction.RESUME), playback.actions)
        assertEquals(emptyList(), flashlight.calls)
        assertFalse("apps" in log)
        endPlayback()
        assertEquals(Answer.PlaybackDone(PlaybackAction.RESUME), assertIs<TurnState.Ended>(state).answer)

        say(phrase("Włącz Latarnik"))
        assertOpens("Latarnik")
        assertEquals(emptyList(), flashlight.calls)
        assertEquals(listOf(PlaybackAction.RESUME), playback.actions)
    }

    @Test
    fun `a flashlight command opens no app of a similar name`() = test {
        install("Latarka", "Latarnik")
        answer("Włącz latarkę", "Latarka włączona.")
        assertFalse("apps" in log)
        assertEquals(emptyList(), apps.onPhone.opened)
        assertEquals(listOf(true), flashlight.calls)
    }

    @Test
    fun `quick answers and phone controls work through the panel on a locked phone`() = test {
        apps.locked = true
        install("Latarka", "Latarnik", "Spotify")
        listOf(
            "Która godzina?" to "Jest 12:00.",
            "Jaki dziś dzień?" to "Niedziela, 27 grudnia 2026.",
            "Jaki dzień tygodnia będzie 3 stycznia?" to "Niedziela.",
            "Ile mam baterii?" to "78 procent.",
            "Ile to 15 procent z 80?" to "12.",
            "Ile kilogramów to 10 funtów?" to "Około 4,54.",
            "Ciszej" to "Muzyka na 8 procent.",
            "Mów ciszej" to "Mówię na 20 procent.",
            "Włącz latarkę" to "Latarka włączona.",
            "Włącz nie przeszkadzać" to "Nie przeszkadzać włączone.",
        ).forEach { (text, expected) -> answerInPanel(text, expected) }
        assertEquals(2, volume.streams.getValue(SoundKind.MUSIC).level)
        assertEquals(3, volume.streams.getValue(SoundKind.ASSISTANT).level)
        assertEquals(true, flashlight.state)
        assertTrue(doNotDisturb.on && doNotDisturb.owned)
        assertFalse("apps" in log)

        battery.reading = null
        answerInPanel("Ile mam baterii?", "Nie udało się odczytać baterii.")
        volume.fixed = true
        answerInPanel("Głośność na 50 procent", "Nie udało się zmienić głośności.")
        volume.fixed = false
        flashlight.fail = true
        answerInPanel("Włącz latarkę", "Nie udało się włączyć latarki.")
        doNotDisturb.on = true
        doNotDisturb.owned = false
        answerInPanel("Wyłącz nie przeszkadzać", "Ten tryb włączono na telefonie, więc nie mogę go wyłączyć.")
        doNotDisturb.access = false
        answerInPanel(
            "Włącz nie przeszkadzać",
            "Nie przeszkadzać jest wyłączone w OFFKA, bo nie ma on dostępu do powiadomień.",
        )
        assertFalse("apps" in log)

        sayToPanel(phrase("Otwórz Spotify"))
        assertEquals(Answer.NeedsUnlock.text, lastSpoken)
        endSpeech()
        assertEquals(Answer.NeedsUnlock, assertIs<TurnState.Ended>(state).answer)
        assertFalse("apps" in log)
        assertEquals(emptyList(), apps.onPhone.opened)
        closePanel()
    }

    @Test
    fun `quick answers and controls log only kinds and never the numbers`() = test {
        listOf(
            "Która godzina?" to "Jest 12:00.",
            "Ile mam baterii?" to "78 procent.",
            "Ile to 15 procent z 80?" to "12.",
            "Ile to 10 podzielić przez 3?" to "Około 3,33.",
            "Ile kilogramów to 10 funtów?" to "Około 4,54.",
            "Głośność na 50 procent" to "Muzyka na 52 procent.",
            "Włącz latarkę" to "Latarka włączona.",
            "Włącz nie przeszkadzać" to "Nie przeszkadzać włączone.",
            "5 podzielić przez zero" to "Nie da się dzielić przez zero.",
            "Ile to 5 kilogramów w metrach?" to "Nie da się tego przeliczyć.",
        ).forEach { (text, expected) ->
            answer(text, expected)
            val shown = state.toString()
            assertFalse(shown.any(Char::isDigit), "$shown after $text")
            val recorded = noted.joinToString("\n")
                .replace(Regex("""Session \d+ started:"""), "Session started:")
                .replace(Regex("""Focus \w+ \d+ ms after listening was asked for"""), "Focus result")
                .replace(Regex("""after \d+ ms"""), "after ms")
                .replace(Regex("""first \d+ ms left out"""), "first ms left out")
            assertFalse(recorded.any(Char::isDigit), "$recorded after $text")
            val summary = noted.filterNot {
                it.startsWith("Command: ") || it.startsWith("Answer: ") || it.startsWith("Session ended: ")
            }.joinToString("\n").lowercase()
            val words = Regex("""[\p{L}]{3,}""").findAll("$text $expected")
                .map { it.value.lowercase() }.toSet()
            words.forEach { word ->
                assertFalse(word in summary, "'$word' in $summary after $text")
            }
            val full = noted.joinToString("\n").lowercase()
            listOf(text, expected).forEach { phrase ->
                val bare = phrase.lowercase().trim('.', '!', '?', ',', ' ')
                assertFalse(bare in full, "'$bare' in $full after $text")
            }
            val otherLog = log.filterNot { it.startsWith("speech: ") }
            assertFalse(otherLog.any { it.any(Char::isDigit) }, "$otherLog after $text")
        }
        val lines = noted.filter {
            it.startsWith("Command: ") || it.startsWith("Answer: ") || it.startsWith("Session ended: ")
        }
        assertEquals(
            listOf(
                "Command: AskTime", "Answer: Time", "Session ended: Time",
                "Command: AskBattery", "Answer: Battery", "Session ended: Battery",
                "Command: Calculate", "Answer: Calculated", "Session ended: Calculated",
                "Command: Calculate", "Answer: Calculated", "Session ended: Calculated",
                "Command: Convert", "Answer: Calculated", "Session ended: Calculated",
                "Command: ChangeVolume", "Answer: VolumeAt", "Session ended: VolumeAt",
                "Command: SetFlashlight", "Answer: Flashlight", "Session ended: Flashlight",
                "Command: SetDoNotDisturb", "Answer: DoNotDisturb", "Session ended: DoNotDisturb",
                "Command: Calculate", "Answer: CannotDivideByZero", "Session ended: CannotDivideByZero",
                "Command: Convert", "Answer: CannotConvert", "Session ended: CannotConvert",
            ),
            lines,
        )
        assertFalse(lines.any { line -> line.any(Char::isDigit) }, "$lines")
    }

    private data class DataEffects(
        val contacts: Int,
        val names: Int,
        val callLog: Int,
        val calendarsAsked: Boolean,
        val calendarsAdded: Int,
        val appsOpened: Int,
        val musicNames: Int,
        val playbackActions: Int,
        val playbackReads: Int,
        val volumeReads: Int,
        val volumeSets: Int,
        val clockSet: Int,
        val batteryReads: Int,
        val flashlight: Int,
        val doNotDisturb: Int,
    )

    private fun dataEffects() = DataEffects(
        contacts = calling.reads,
        names = calling.namesReads,
        callLog = callLog.since.size,
        calendarsAsked = calendars.asked != null,
        calendarsAdded = calendars.added.size,
        appsOpened = apps.onPhone.opened.size + apps.inCar.opened.size,
        musicNames = music.names.size,
        playbackActions = playback.actions.size,
        playbackReads = playback.reads,
        volumeReads = volume.reads.size,
        volumeSets = volume.sets.size,
        clockSet = clockApp.set.size,
        batteryReads = battery.reads,
        flashlight = flashlight.calls.size,
        doNotDisturb = doNotDisturb.writes.size,
    )

    private fun assertNoDataRead(before: DataEffects, text: String) {
        assertEquals(before, dataEffects(), "data changed before refusal of $text")
        val forbidden = listOf(
            "contacts", "callLog read", "calendars", "events", "apps", "music", "playback",
            "nowPlaying", "open on", "call ",
        )
        val found = log.filter { entry -> forbidden.any { entry.startsWith(it) } }
        assertEquals(emptyList(), found, "adapter work before refusal of $text")
    }

    @Test
    fun `every Command follows every lock level before any personal data is read`() = test {
        val commands = commandPhrases()
        val nested = Command::class.java.declaredClasses
            .filter { Command::class.java.isAssignableFrom(it) && !it.isSynthetic }
            .toSet()
        assertEquals(nested, commands.map { it.second::class.java }.toSet())

        for (locked in listOf(false, true)) {
            for (behavior in LockBehavior.entries) {
                // Nic nie działa is refused before anything is listened to, which the next test covers.
                if (locked && behavior == LockBehavior.NONE) continue
                lockState.locked = locked
                commands.forEach { (text, command) ->
                    optionsStore.options = Options(lockBehavior = behavior)
                    calling.contacts = listOf(nowak)
                    calling.names = emptyList()
                    calling.allowed = true
                    calling.contactsAllowed = true
                    calling.reading = CompletableDeferred(Unit)
                    callLog.permission = true
                    callLog.reading = CompletableDeferred(Unit)
                    callLog.since.clear()
                    install("Spotify")
                    log.clear()
                    noted.clear()
                    val before = dataEffects()
                    val refused = locked && behavior == LockBehavior.NO_PERSONAL && command.access().personal
                    say(phrase(text))
                    if (locked && command is Command.SendWhatsApp) {
                        val failure = Answer.SendingEnded(SendResult.DraftFailure.LOCKED)
                        assertEquals(failure.text, lastSpoken)
                        assertNoDataRead(before, text)
                        endSpeech()
                        assertEquals(TurnState.Ended(failure, null), state)
                    } else if (refused) {
                        assertEquals(Answer.NeedsUnlock.text, lastSpoken, "$behavior $text")
                        assertNoDataRead(before, text)
                        val recorded = noted.joinToString("\n")
                        assertTrue("Command: ${command.kind}" in recorded, "$text: $recorded")
                        assertTrue("Answer: NeedsUnlock" in recorded, "$text: $recorded")
                        assertFalse(text.lowercase() in recorded.lowercase(), "$text: $recorded")
                        endSpeech()
                        assertTrue("Session ended: NeedsUnlock" in noted, "$text: $noted")
                        assertEquals(TurnState.Ended(Answer.NeedsUnlock, phrase(text).takeUnless { command is NewMessage }), state, "$behavior $text")
                    } else {
                        assertFalse(Answer.NeedsUnlock.text in spoken, "$behavior locked=$locked $text")
                        assertNotEquals(Answer.NeedsUnlock, (state as? TurnState.InSession)?.answer, text)
                        assertNotEquals(Answer.NeedsUnlock, (state as? TurnState.Ended)?.answer, text)
                        cancelAll()
                    }
                }
            }
        }
    }

    @Test
    fun `Nic nie dziala refuses the gesture, headset and buttons before listening or recording`() = test {
        optionsStore.options = Options(lockBehavior = LockBehavior.NONE)
        lockState.locked = true
        listOf(
            TurnEvent.Assist(Screen.PANEL) to Screen.PANEL,
            TurnEvent.Assist(Screen.PANEL, fromHeadset = true) to Screen.PANEL,
            TurnEvent.Listen(Screen.MAIN) to Screen.MAIN,
            TurnEvent.Listen(Screen.CAR) to Screen.CAR,
        ).forEach { (start, screen) ->
            log.clear()
            noted.clear()
            val sounds = adapters.sounds.size
            val recognitions = adapters.recognitions.size
            val recordings = phoneMicrophone.recordings + headset.microphone.recordings
            send(start)
            assertEquals("speech: ${Answer.NeedsUnlock.text}", log.last(), "$start")
            assertEquals(sounds, adapters.sounds.size, "$start")
            assertEquals(recognitions, adapters.recognitions.size, "$start")
            assertEquals(recordings, phoneMicrophone.recordings + headset.microphone.recordings, "$start")
            assertTrue(log.none { it == "recording" || it == "sound" || it.contains("microphone") }, "$start: $log")
            assertEquals(Answer.NeedsUnlock, assertIs<TurnState.InSession>(state).answer)
            assertTrue("Answer: NeedsUnlock" in noted, "$start: $noted")
            assertTrue(noted.none { it.startsWith("Command: ") }, "$start: $noted")
            endSpeech()
            val ended = assertIs<TurnState.Ended>(state)
            assertEquals(Answer.NeedsUnlock, ended.answer)
            assertTrue(ended.startRefusal)
            assertEquals(screen, ended.screen)
            assertEquals(screen == Screen.PANEL, state.keepsPanel)
            assertFalse(state.needsOnlyGlance)
            if (screen == Screen.PANEL) closePanel()
        }
    }

    @Test
    fun `only the car Voice Button bypasses the lock, never the car list or a headset`() = test {
        lockState.locked = true
        calling.contacts = listOf(nowak)
        calling.placing = ActionResult.Started
        calling.sound = CompletableDeferred()

        optionsStore.options = Options(lockBehavior = LockBehavior.NONE, carBypassLock = true, callback = true)
        sayInCar(phrase("Zadzwoń do Karoli"))
        confirmAndCall("Karola Nowak", "111")
        closeBar()

        // The car's list and a headset bring no bypass, even with the switch on and Nic nie działa.
        listOf(
            TurnEvent.Listen(Screen.CAR),
            TurnEvent.Assist(Screen.PANEL, fromHeadset = true),
        ).forEach { start ->
            log.clear()
            val recognitions = adapters.recognitions.size
            val recordings = phoneMicrophone.recordings + headset.microphone.recordings
            send(start)
            assertEquals("speech: ${Answer.NeedsUnlock.text}", log.last(), "$start")
            assertEquals(recognitions, adapters.recognitions.size, "$start")
            assertEquals(recordings, phoneMicrophone.recordings + headset.microphone.recordings, "$start")
            endSpeech()
            assertTrue(assertIs<TurnState.Ended>(state).startRefusal)
            if (state.screen == Screen.PANEL) closePanel()
            if (state.screen == Screen.CAR) send(TurnEvent.Hidden(Screen.CAR))
        }

        // With the switch off, the Voice Button still listens, as Bez danych osobistych says it should.
        optionsStore.options = Options(lockBehavior = LockBehavior.NO_PERSONAL, carBypassLock = false, callback = true)
        calling.names = emptyList()
        calling.sound = CompletableDeferred()
        log.clear()
        sayInCar(phrase("Zadzwoń do Karoli"))
        assertEquals(Answer.NeedsUnlock.text, lastSpoken)
        assertEquals(Screen.CAR, assertIs<TurnState.InSession>(state).screen)
        endSpeech()
        val refused = assertIs<TurnState.Ended>(state)
        assertEquals(Answer.NeedsUnlock, refused.answer)
        assertEquals(Screen.CAR, refused.screen)
        assertFalse(refused.startRefusal)
        assertEquals(phrase("Zadzwoń do Karoli"), refused.heard)
        assertEquals(emptyList(), placed)
        closeBar()

        // Non-personal commands still work through the car's Voice Button with the switch off.
        log.clear()
        sayInCar(phrase("Która godzina?"))
        assertEquals("Jest 12:00.", lastSpoken)
        endSpeech()
        closeBar()

        // With Nic nie działa and the switch off, the Voice Button itself follows the lock.
        optionsStore.options = Options(lockBehavior = LockBehavior.NONE, carBypassLock = false)
        log.clear()
        press()
        assertEquals("speech: ${Answer.NeedsUnlock.text}", log.last())
        assertTrue(log.none { it == "recording" || it == "sound" || it.contains("microphone") })
        endSpeech()
        assertTrue(assertIs<TurnState.Ended>(state).startRefusal)
        closeBar()
    }

    @Test
    fun `every Command of a switch turned off is understood and reads or does nothing`() = test {
        val commands = commandPhrases()
        for (off in Feature.entries) {
            for ((text, command) in commands) {
                optionsStore.options = Options(
                    calls = off != Feature.CALLS,
                    callback = off != Feature.CALLBACK,
                    calendarAndReminders = off != Feature.CALENDAR_AND_REMINDERS,
                    musicAndPlayback = off != Feature.MUSIC_AND_PLAYBACK,
                    apps = off != Feature.APPS,
                )
                calling.contacts = listOf(nowak)
                calling.names = emptyList()
                calling.allowed = true
                calling.contactsAllowed = true
                calling.reading = CompletableDeferred(Unit)
                calling.sound = CompletableDeferred()
                callLog.permission = true
                callLog.reading = CompletableDeferred(Unit)
                callLog.since.clear()
                install("Spotify")
                log.clear()
                noted.clear()
                val before = dataEffects()
                val notes = playback.notedAfter.size
                val expected = when {
                    off == Feature.CALLS && (command is Command.Call || command is Command.CallBack) ->
                        Answer.FunctionOff(Feature.CALLS)
                    off == Feature.CALLBACK && command is Command.CallBack -> Answer.CallBackOff
                    command.access().feature == off -> Answer.FunctionOff(off)
                    else -> null
                }
                say(phrase(text))
                if (expected != null) {
                    assertEquals(expected.text, lastSpoken, "$off $text")
                    assertEquals(listOf(expected.text), spoken, "$off $text")
                    assertNoDataRead(before, "$off $text")
                    if (off == Feature.MUSIC_AND_PLAYBACK) {
                        assertEquals(notes, playback.notedAfter.size, "$off $text")
                    }
                    val recorded = noted.joinToString("\n")
                    assertTrue("Command: ${command.kind}" in recorded, "$off $text: $recorded")
                    assertTrue("Answer: ${expected.kind}" in recorded, "$off $text: $recorded")
                    assertFalse(text.lowercase() in recorded.lowercase(), "$off $text: $recorded")
                    endSpeech()
                    assertTrue("Session ended: ${expected.kind}" in noted, "$off $text: $noted")
                    assertEquals(TurnState.Ended(expected, phrase(text).takeUnless { command is NewMessage }), state, "$off $text")
                } else {
                    assertFalse(Answer.FunctionOff(off).text in spoken, "$off $text")
                    assertNotEquals(Answer.FunctionOff(off), (state as? TurnState.InSession)?.answer, "$off $text")
                    assertNotEquals(Answer.CallBackOff, (state as? TurnState.InSession)?.answer, "$off $text")
                    cancelAll()
                }
            }
        }

        // Changing OFFKA's own voice is not part of the music switch.
        optionsStore.options = Options(musicAndPlayback = false)
        volume.streams[SoundKind.ASSISTANT] = StreamVolume(level = 5, min = 0, max = 15)
        volume.sets.clear()
        log.clear()
        answer("Mów ciszej", "Mówię na 20 procent.")
        assertEquals(listOf(SoundKind.ASSISTANT to 3), volume.sets)
    }

    @Test
    fun `a phone locked while a personal question is open refuses the answer and keeps the words heard`() = test {
        optionsStore.options = Options(lockBehavior = LockBehavior.NO_PERSONAL, callback = true)
        askFor("Zadzwoń do Karoli", nowak, lis)
        assertEquals("Do kogo: Karola Nowak czy Karola Lis?", lastSpoken)
        lockState.locked = true
        log.clear()
        noted.clear()
        val beforeCall = dataEffects()
        reply("Lis")
        assertEquals(Answer.NeedsUnlock.text, lastSpoken)
        assertNoDataRead(beforeCall, "answer to the call question")
        assertTrue(noted.none { it.startsWith("Command: ") }, noted.toString())
        assertTrue("Answer: NeedsUnlock" in noted, noted.toString())
        endSpeech()
        val callEnded = assertIs<TurnState.Ended>(state)
        assertEquals(Answer.NeedsUnlock, callEnded.answer)
        assertEquals(phrase("Lis"), callEnded.heard)
        assertTrue("Usłyszano: Lis" in state.details)
        assertEquals(emptyList(), placed)

        lockState.locked = false
        startCallBack("Oddzwoń", listOf(missed("600100200", callAt(14, 20))), listOf(nowak))
        assertIs<Answer.Ask>(assertIs<TurnState.InSession>(state).answer)
        lockState.locked = true
        log.clear()
        noted.clear()
        val beforeCallback = dataEffects()
        reply("Tak")
        assertEquals(Answer.NeedsUnlock.text, lastSpoken)
        assertNoDataRead(beforeCallback, "answer to the callback question")
        assertEndsWithoutCall(Answer.NeedsUnlock)

        lockState.locked = false
        calendars.added.clear()
        say(phrase("Dodaj wydarzenie na jutro"))
        assertIs<Answer.Ask>(assertIs<TurnState.InSession>(state).answer)
        lockState.locked = true
        log.clear()
        noted.clear()
        val beforeEvent = dataEffects()
        reply("Kino")
        assertEquals(Answer.NeedsUnlock.text, lastSpoken)
        assertNoDataRead(beforeEvent, "answer to the event question")
        assertEndsWithoutCall(Answer.NeedsUnlock)
        assertEquals(emptyList(), calendars.added)

        lockState.locked = false
        say(phrase("Przypomnij mi"))
        assertIs<Answer.Ask>(assertIs<TurnState.InSession>(state).answer)
        lockState.locked = true
        log.clear()
        noted.clear()
        val beforeReminder = dataEffects()
        reply("o lekach")
        assertEquals(Answer.NeedsUnlock.text, lastSpoken)
        assertNoDataRead(beforeReminder, "answer to the reminder question")
        assertEndsWithoutCall(Answer.NeedsUnlock)
        assertEquals(emptyList(), calendars.added)

        // Non-personal questions keep working after the phone is locked.
        optionsStore.options = Options(lockBehavior = LockBehavior.NO_PERSONAL)
        lockState.locked = false
        log.clear()
        say(phrase("Ustaw minutnik"))
        assertEquals("Na jak długo?", lastSpoken)
        lockState.locked = true
        reply("10 minut")
        assertSets(timer(600), "Ustawiam minutnik na 10 minut.")

        lockState.locked = false
        log.clear()
        say(BARE_NAME)
        assertIs<Answer.Ask>(assertIs<TurnState.InSession>(state).answer)
        lockState.locked = true
        reply("tak")
        endMusic()
        assertEquals(Answer.MusicPlaying, assertIs<TurnState.Ended>(state).answer)
    }

    @Test
    fun `unreadable options act as no personal data while locked and keep their first values elsewhere`() = test {
        optionsStore.result = OptionsResult.Unreadable
        lockState.locked = true
        calling.contacts = listOf(nowak)
        calling.names = emptyList()
        calling.sound = CompletableDeferred()
        log.clear()
        noted.clear()
        val before = dataEffects()
        say(phrase("Zadzwoń do Karoli"))
        assertEquals("speech: ${OptionsText.UNREADABLE_REFUSAL}", log.last())
        assertNoDataRead(before, "unreadable options")
        assertTrue("Answer: OptionsUnreadable" in noted, noted.toString())
        endSpeech()
        assertEquals(
            TurnState.Ended(Answer.OptionsUnreadable, phrase("Zadzwoń do Karoli")),
            state,
        )

        // Non-personal answers keep working while the phone stays locked.
        answer("Która godzina?", "Jest 12:00.")

        // The first value of the car bypass applies to the Voice Button.
        log.clear()
        sayInCar(phrase("Zadzwoń do Karoli"))
        confirmAndCall("Karola Nowak", "111")
        closeBar()

        // Unlocked, the first values let personal commands work too.
        lockState.locked = false
        calling.sound = CompletableDeferred()
        askFor("Zadzwoń do Karoli", nowak)
        confirmAndCall("Karola Nowak", "111")
    }

    @Test
    fun `panel glance closes display only answers only when switched on`() = test {
        listOf(true, false).forEach { glance ->
            optionsStore.options = Options(closePanelAfterGlance = glance)
            sayToPanel(phrase("Pauza"))
            endPlayback()
            assertEquals(Answer.PlaybackDone(PlaybackAction.PAUSE), assertIs<TurnState.Ended>(state).answer)
            assertTrue(state.keepsPanel)
            assertEquals(glance, state.needsOnlyGlance)
            closePanel()

            sayToPanel(MUSIC_PHRASE)
            endMusic()
            assertEquals(Answer.MusicPlaying, assertIs<TurnState.Ended>(state).answer)
            assertTrue(state.keepsPanel)
            assertEquals(glance, state.needsOnlyGlance)
            closePanel()
        }

        // A spoken answer is closed by the panel after it is said, as before.
        optionsStore.options = Options(closePanelAfterGlance = false)
        sayToPanel(phrase("Co gra?"))
        endSpeech()
        val ended = assertIs<TurnState.Ended>(state)
        assertEquals(Answer.PlayingDone, ended.answer)
        assertFalse(ended.keepsPanel)
        assertFalse(ended.needsOnlyGlance)
    }

    @Test
    fun `a refusal log shows only the command and answer kinds, never the phrase or a name`() = test {
        optionsStore.options = Options(lockBehavior = LockBehavior.NO_PERSONAL)
        lockState.locked = true
        calling.contacts = listOf(nowak)
        log.clear()
        noted.clear()
        say(phrase("Zadzwoń do Karoli"))
        endSpeech()
        assertEquals(
            listOf("Command: Call", "Answer: NeedsUnlock", "Session ended: NeedsUnlock"),
            noted.filter {
                it.startsWith("Command: ") || it.startsWith("Answer: ") || it.startsWith("Session ended: ")
            },
        )
        val recorded = noted.joinToString("\n")
        assertFalse("Zadzwoń" in recorded || "Karoli" in recorded || "111" in recorded, recorded)
        assertFalse("Zadzwoń" in state.toString() || "Karoli" in state.toString(), state.toString())
    }

    @Test
    fun `Bez danych osobistych runs non-personal commands on the locked phone`() = test {
        optionsStore.options = Options(lockBehavior = LockBehavior.NO_PERSONAL)
        lockState.locked = true
        install("Spotify")

        say(phrase("Pauza"))
        endPlayback()
        assertEquals(Answer.PlaybackDone(PlaybackAction.PAUSE), assertIs<TurnState.Ended>(state).answer)

        answer("Która godzina?", "Jest 12:00.")
        answer("Włącz latarkę", "Latarka włączona.")
        answer("Mów ciszej", "Mówię na 20 procent.")

        say(MUSIC_PHRASE)
        endMusic()
        assertEquals(Answer.MusicPlaying, assertIs<TurnState.Ended>(state).answer)

        say(phrase("Otwórz Spotify"))
        assertOpens("Spotify")

        say(phrase("Minutnik na 10 minut"))
        assertSets(timer(600), "Ustawiam minutnik na 10 minut.")

        say(PLACE_PHRASE)
        endNavigation()
        endSpeech()
        assertEquals(Answer.Navigating(PLACE), assertIs<TurnState.Ended>(state).answer)
    }

    @Test
    fun `calling back needs calling, and a telephone without permission names it`() = test {
        val entries = listOf(missed("600100200", callAt(14, 20)))
        optionsStore.options = Options(callback = true, calls = false)
        calling.contacts = listOf(nowak)
        calling.names = emptyList()
        calling.namesReads = 0
        callLog.read(entries)
        callLog.since.clear()
        log.clear()
        say(phrase("Oddzwoń"))
        assertEquals(OptionsText.OFF_CALLS, lastSpoken)
        assertEquals(emptyList(), callLog.since)
        assertEquals(0, calling.namesReads)
        assertEndsWithoutCall(Answer.FunctionOff(Feature.CALLS))

        callLog.since.clear()
        calling.namesReads = 0
        log.clear()
        say(phrase("Oddzwoń do Karoli"))
        assertEquals(OptionsText.OFF_CALLS, lastSpoken)
        assertEquals(emptyList(), callLog.since)
        assertEquals(0, calling.namesReads)
        assertEndsWithoutCall(Answer.FunctionOff(Feature.CALLS))

        // With calling on, a named request is an ordinary call when the number permission is missing.
        optionsStore.options = Options(callback = true)
        calling.allowed = false
        calling.contactsAllowed = true
        log.clear()
        say(phrase("Oddzwoń do Karoli"))
        assertEquals("Dzwonienie jest wyłączone, bo OFFKA nie ma uprawnienia do telefonu.", lastSpoken)
        assertEndsWithoutCall(Answer.CallFailed(FailureReason.NO_PHONE))
    }

    @Test
    fun `a locked phone refuses a silent answer and unreadable options in an open question`() = test {
        optionsStore.options = Options(lockBehavior = LockBehavior.NO_PERSONAL)
        askFor("Zadzwoń do Karoli", nowak, lis)
        lockState.locked = true
        reply(null)
        assertEndsWithoutCall(Answer.NeedsUnlock)

        optionsStore.result = OptionsResult.Unreadable
        lockState.locked = false
        askFor("Zadzwoń do Karoli", nowak, lis)
        assertIs<Answer.Ask>(assertIs<TurnState.InSession>(state).answer)
        lockState.locked = true
        reply("Lis")
        assertEquals(OptionsText.UNREADABLE_REFUSAL, lastSpoken)
        assertEndsWithoutCall(Answer.OptionsUnreadable)
        assertEquals(emptyList(), placed)
    }

    private val phase get() = assertIs<TurnState.InSession>(state).phase

    /** One call to an adapter. */
    private class Call<T>(
        val name: String,
        val onProgress: (RecognitionProgress) -> Unit = {},
        val onPartial: (String) -> Unit = {},
    ) {
        val answer = CompletableDeferred<T>()

        /** Completes the release that follows a cancellation. */
        val released = CompletableDeferred<Unit>()
    }

    private class FakeAdapters : AudioFocus, StartSound, SpeechRecognition, Speech, HomeStore, Navigation {
        val log = mutableListOf<String>()
        val sounds = mutableListOf<Call<SoundResult>>()
        val recognitions = mutableListOf<Call<RecognitionResult>>()
        val limits = mutableListOf<Duration?>()
        val signalled = mutableListOf<Boolean>()
        val speeches = mutableListOf<Call<SpeechResult>>()

        /** What recognition was given. */
        val recognized = mutableListOf<Byte>()
        val homeReads = mutableListOf<Call<HomeResult>>()
        val navigations = mutableListOf<Call<ActionResult>>()
        val targets = mutableListOf<NavigationTarget>()
        val losses = mutableListOf<() -> Unit>()
        var focus: FocusResult = FocusResult.Granted

        /**
         * Recognition records from the given source also in the car, and the log tells it. Elsewhere it always does,
         * because the start sound comes from there. It answers by itself if the recording ends.
         */
        var records = false

        /** Waits for and gives the latest start signal. */
        lateinit var signal: Job

        /** What happened to the way to the car's speakers. */
        val wayLog = mutableListOf<String>()
        var wayPossible = true

        /** Completed unless a test delays them. */
        var wayOpen = CompletableDeferred(Unit)
        var recognizerReady = CompletableDeferred(Unit)

        /** New calls answer after a cancel as if nothing had happened. */
        var ignoreCancel = false
        lateinit var current: Call<*>

        override fun request(use: FocusUse, onLost: () -> Unit): FocusResult {
            log += "focus $use"
            losses += onLost
            return focus
        }

        override fun release() {
            log += "focus released"
        }

        override suspend fun play(inHeadset: Boolean) =
            if (inHeadset) {
                answer("sound in headset", Call<SoundResult>("sound").also { sounds += it })
            } else {
                playWhileRecording("sound")
            }

        override suspend fun keepCarOpen(onOpen: () -> Unit) {
            wayLog += "opening"
            if (!wayPossible) return
            try {
                wayOpen.await()
                onOpen()
                awaitCancellation()
            } finally {
                wayLog += "closed"
            }
        }

        override suspend fun playInCar() = playWhileRecording("car sound")

        /** Unlike the others it lets go at once when cancelled, and is not [current]: the recording goes on around it. */
        private suspend fun playWhileRecording(name: String): SoundResult {
            val call = Call<SoundResult>(name).also { sounds += it }
            log += name
            try {
                return call.answer.await().also { log += "$name ended" }
            } finally {
                if (!call.answer.isCompleted) log += "$name cancelled"
            }
        }

        override suspend fun recognize(
            audio: AudioSource,
            startSignal: StartSignal?,
            limit: Duration?,
            endOfSpeech: EndOfSpeech,
            onPartial: (String) -> Unit,
            onProgress: (RecognitionProgress) -> Unit,
        ): RecognitionResult = coroutineScope {
            limits += limit
            signalled += startSignal != null
            val call = Call<RecognitionResult>("recording", onProgress, onPartial).also { recognitions += it }
            val heard = CompletableDeferred<Unit>()
            signal = launch {
                if (startSignal == null) return@launch
                if (records) heard.await()
                recognizerReady.await()
                startSignal.awaitReady()
                onProgress(RecognitionProgress.LISTENING)
                startSignal.give()
            }
            val recording = launch {
                if (!records && startSignal != null) return@launch
                val sink = AudioSink { buffer, length ->
                    if (records) log += "sound heard"
                    recognized += buffer.take(length)
                    heard.complete(Unit)
                    true
                }
                val ended = when (audio.record(sink)) {
                    RecordingResult.SinkClosed -> return@launch
                    RecordingResult.Stopped -> RecognitionResult.Stopped
                    RecordingResult.PermissionMissing -> RecognitionResult.PermissionMissing
                    RecordingResult.Unavailable -> RecognitionResult.MicrophoneUnavailable
                }
                call.answer.complete(ended)
            }
            try {
                answer("recording", call)
            } finally {
                signal.cancel()
                recording.cancel()
            }
        }

        override suspend fun speak(text: String) =
            answer("speech: $text", Call<SpeechResult>("speech").also { speeches += it })

        override suspend fun read() =
            answer("home", Call<HomeResult>("home").also { homeReads += it })

        override suspend fun save(home: Coordinates): SaveResult = error("The machine never saves home")

        override suspend fun navigate(target: NavigationTarget): ActionResult {
            targets += target
            return answerNavigation()
        }

        suspend fun answerNavigation(): ActionResult =
            answer("navigation", Call<ActionResult>("navigation").also { navigations += it })

        private suspend fun <T> answer(started: String, call: Call<T>): T {
            log += started
            current = call
            if (ignoreCancel) {
                // Unlike withContext(NonCancellable), returns the answer even to a cancelled caller.
                suspendCoroutine { caller -> call.answer.invokeOnCompletion { caller.resume(Unit) } }
                return call.answer.getCompleted().also { log += "${call.name} ended" }
            }
            try {
                return call.answer.await().also { log += "${call.name} ended" }
            } finally {
                if (!call.answer.isCompleted) {
                    log += "${call.name} cancelled"
                    withContext(NonCancellable) { call.released.await() }
                }
            }
        }
    }

    /** AARE. Answered like the phone's navigation, and only tells which of them was asked. */
    private inner class FakeCarNavigation : Navigation {
        val targets = mutableListOf<NavigationTarget>()

        override suspend fun navigate(target: NavigationTarget): ActionResult {
            targets += target
            return adapters.answerNavigation()
        }
    }

    private inner class FakeMusic : Music {
        override var available = true
        val names = mutableListOf<String>()
        val calls = mutableListOf<Call<ActionResult>>()

        override suspend fun play(name: String): ActionResult {
            names += name
            log += "music"
            return Call<ActionResult>("music").also { calls += it; adapters.current = it }
                .answer.await().also { log += "music ended" }
        }
    }

    private inner class FakePlayback : Playback {
        /** What had happened before each time the player was noted. */
        val notedAfter = mutableListOf<List<String>>()
        val actions = mutableListOf<PlaybackAction>()
        val calls = mutableListOf<Call<ActionResult>>()
        var reading: PlaybackReading = PlaybackReading.Playing("Dziwny jest ten świat", "Czesław Niemen")
        var reads = 0

        override fun notePlaying() {
            notedAfter += log.toList()
        }

        override suspend fun control(action: PlaybackAction): ActionResult {
            actions += action
            log += "playback $action"
            return Call<ActionResult>("playback").also { calls += it; adapters.current = it }
                .answer.await().also { log += "playback ended" }
        }

        override suspend fun nowPlaying(): PlaybackReading {
            reads++
            log += "nowPlaying"
            return reading
        }
    }

    private inner class FakeHeadset : Headset {
        override val microphone = FakeMicrophone("headset")
        val openings = mutableListOf<CompletableDeferred<HeadsetResult>>()

        /** Asked for, answered or not, and not closed since. */
        var open = false
        var closed = CompletableDeferred(Unit)

        override suspend fun open(): HeadsetResult {
            log += "headset opening"
            open = true
            val result = CompletableDeferred<HeadsetResult>().also { openings += it }.await()
            if (result != HeadsetResult.Open) {
                open = false
                microphone.refuse()
            }
            return result
        }

        override fun close() {
            log += "headset closed"
            open = false
        }

        override suspend fun awaitClosed() {
            assertFalse(open, "used with the headset open")
            closed.await()
        }
    }

    /** What a microphone does when it is opened once: gives a chunk of sound, or [zeros] if any, and ends. */
    private class Take(
        val sound: Boolean,
        val result: RecordingResult,
        val zeros: Int = 0,
        val after: Duration = Duration.ZERO,
        val phoneSupplied: Boolean = false,
    )

    /**
     * Does what [script] says as long as that lasts. Then gives one chunk of sound unless [silent], and waits for [end].
     */
    private inner class FakeMicrophone(private val name: String) : AudioSource {
        var silent = false

        /** The sound is the phone's in truth. */
        var phoneSupplied = false
        var end = CompletableDeferred<RecordingResult>()
        val script = ArrayDeque<Take>()
        var recordings = 0
        var release: CompletableDeferred<Unit>? = null
        private var sink: AudioSink? = null
        val isRecording get() = sink != null

        /** While it records. */
        suspend fun give(vararg sound: Byte) = checkNotNull(sink).write(sound, sound.size)

        /** Ends at once without any sound. */
        fun refuse(result: RecordingResult = RecordingResult.Unavailable) {
            silent = true
            end = CompletableDeferred(result)
        }

        override suspend fun record(sink: AudioSink): RecordingResult {
            if (adapters.records) log += "$name microphone"
            recordings++
            this.sink = sink
            script.removeFirstOrNull()?.let { take ->
                val chunk = if (take.zeros > 0) ByteArray(take.zeros) else byteArrayOf(1, 1)
                if (take.phoneSupplied) sink.onPhoneSound()
                val wanted = !take.sound || sink.write(chunk, chunk.size)
                delay(take.after)
                return if (wanted) take.result else RecordingResult.SinkClosed
            }
            if (!silent) {
                if (phoneSupplied) sink.onPhoneSound()
                sink.write(byteArrayOf(1, 1), 2)
            }
            try {
                return end.await()
            } finally {
                release?.let { withContext(NonCancellable) { it.await() } }
                this.sink = null
            }
        }
    }

    private inner class FakeBattery : Battery {
        var reading: BatteryReading? = BatteryReading(78, charging = false)
        var reads = 0

        override suspend fun read(): BatteryReading? {
            reads++
            return reading
        }
    }

    private inner class FakeVolume : Volume {
        val streams = mutableMapOf(
            SoundKind.MUSIC to StreamVolume(level = 5, min = 0, max = 25),
            SoundKind.ASSISTANT to StreamVolume(level = 5, min = 0, max = 15),
        )
        val reads = mutableListOf<SoundKind>()
        val sets = mutableListOf<Pair<SoundKind, Int>>()
        var unreadable = false
        var refuseSet = false

        /** The highest level Android lets the stream reach, below its reported maximum. */
        var cap: Int? = null

        /** A fixed output that ignores every change while still reporting its level. */
        var fixed = false

        override suspend fun read(kind: SoundKind): StreamVolume? {
            reads += kind
            return if (unreadable) null else streams[kind]?.copy(fixed = fixed)
        }

        override suspend fun set(kind: SoundKind, level: Int): StreamVolume? {
            sets += kind to level
            if (refuseSet) return null
            val current = streams.getValue(kind)
            if (!fixed) {
                val target = level.coerceIn(current.min, current.max)
                    .let { reached -> cap?.let { minOf(reached, it) } ?: reached }
                streams[kind] = current.copy(level = target)
            }
            return streams[kind]?.copy(fixed = fixed)
        }
    }

    private inner class FakeFlashlight : Flashlight {
        var state: Boolean? = false
        var fail = false
        val calls = mutableListOf<Boolean>()

        override suspend fun set(on: Boolean): Boolean? {
            calls += on
            if (fail) return null
            state = on
            return state
        }
    }

    private inner class FakeDoNotDisturb : DoNotDisturb {
        var on = false
        var owned = false
        var access = true
        var fail = false
        val writes = mutableListOf<Boolean>()

        override suspend fun read(): DoNotDisturbReading =
            if (access) DoNotDisturbReading.State(on) else DoNotDisturbReading.NoAccess

        override suspend fun set(on: Boolean): DoNotDisturbOutcome {
            if (!access) return DoNotDisturbOutcome.NO_ACCESS
            if (on) {
                if (this.on) return DoNotDisturbOutcome.ENABLED
                if (fail) return DoNotDisturbOutcome.FAILED
                writes += true
                this.on = true
                owned = true
                return DoNotDisturbOutcome.ENABLED
            }
            if (!this.on) {
                owned = false
                return DoNotDisturbOutcome.ALREADY_OFF
            }
            if (!owned) return DoNotDisturbOutcome.USER_CONTROLLED
            if (fail) return DoNotDisturbOutcome.FAILED
            writes += false
            this.on = false
            owned = false
            return DoNotDisturbOutcome.DISABLED
        }
    }

    private companion object {
        const val NO_ANSWER = "Mikrofon samochodu nie odpowiada. Naciśnij przycisk jeszcze raz."

        /** Between the tries of the car's microphone, with a reserve. */
        val ALL_PAUSES = 1600.milliseconds
        const val NOTICE = "Mikrofon samochodu nie działa, dlatego słucham przez telefon."
        const val NOT_ALLOWED_NOTICE = "Mikrofon słuchawek jest wyłączony, bo OFFKA nie ma uprawnienia do urządzeń " +
            "w pobliżu. Słucham przez telefon."
        val SOUND_EVENTS = listOf("sound ended", "sound heard")
        val PHRASE = RecognitionResult.Recognized("Jaka jest pogoda")
        val HOME_PHRASE = RecognitionResult.Recognized("Prowadź do domu")
        val PLACE_PHRASE = RecognitionResult.Recognized("Nawiguj do Krakowa")
        val PLACE = Destination.Place("do", "Krakowa")
        val MUSIC_PHRASE = RecognitionResult.Recognized("Zagraj album Kid A")
        val BARE_NAME = RecognitionResult.Recognized("Album Kuba Badach Jazzy Christmas")
        val HOME = checkNotNull(Coordinates.of(50.0614, 19.9366))
    }
}
