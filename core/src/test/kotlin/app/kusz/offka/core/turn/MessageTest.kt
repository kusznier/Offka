package app.kusz.offka.core.turn

import app.kusz.offka.core.answer.readAloud
import app.kusz.offka.core.options.LockBehavior
import app.kusz.offka.core.options.Options
import app.kusz.offka.core.port.ActionResult
import app.kusz.offka.core.port.AudioFocus
import app.kusz.offka.core.port.AudioSink
import app.kusz.offka.core.port.AudioSource
import app.kusz.offka.core.port.Battery
import app.kusz.offka.core.port.Contact
import app.kusz.offka.core.port.ContactReference
import app.kusz.offka.core.port.ContactsResult
import app.kusz.offka.core.port.Conversation
import app.kusz.offka.core.port.Coordinates
import app.kusz.offka.core.port.DoNotDisturb
import app.kusz.offka.core.port.DoNotDisturbOutcome
import app.kusz.offka.core.port.DoNotDisturbReading
import app.kusz.offka.core.port.EndOfSpeech
import app.kusz.offka.core.port.Flashlight
import app.kusz.offka.core.port.FocusResult
import app.kusz.offka.core.port.FocusUse
import app.kusz.offka.core.port.Headset
import app.kusz.offka.core.port.HeadsetResult
import app.kusz.offka.core.port.HomeResult
import app.kusz.offka.core.port.HomeStore
import app.kusz.offka.core.port.Incoming
import app.kusz.offka.core.port.Notifications
import app.kusz.offka.core.port.Music
import app.kusz.offka.core.port.Navigation
import app.kusz.offka.core.port.NavigationTarget
import app.kusz.offka.core.port.NumberKind
import app.kusz.offka.core.port.PhoneNumber
import app.kusz.offka.core.port.Playback
import app.kusz.offka.core.port.PlaybackAction
import app.kusz.offka.core.port.PlaybackReading
import app.kusz.offka.core.port.RecognitionProgress
import app.kusz.offka.core.port.RecognitionResult
import app.kusz.offka.core.port.RecordingResult
import app.kusz.offka.core.port.RememberedName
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
import kotlin.test.Test
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertIsNot
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/**
 * Sending a new SMS (Story 3.1). Drives a whole Session through [TurnMachine] with fakes that answer only when told:
 * [start] says the Command, [endSpeech] ends what OFFKA says, [reply] answers its question, [sent] is every message
 * that reached the port.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MessageTest {
    // New for every [test], so that one test can run several Sessions from the start.
    private var log = mutableListOf<String>()
    private var voice = FakeVoice()
    private var calling = FakeCalling(log)
    private var messages = FakeMessages()
    private var optionsStore = FakeOptionsStore(Options(messages = true))
    private var apps = FakeApps(log)
    private var calendars = FakeCalendars(log)
    private var lockState = FakeLockState()
    private var noted = mutableListOf<String>()
    private lateinit var machine: TurnMachine
    private val state get() = machine.state.value
    private val sent get() = messages.sent

    private val person = Conversation("one", "Karola", "WhatsApp", false, 10)
    private val family = Conversation("two", "Rodzina", "Signal", true, 20)
    private val reading = "Odpowiedź do: Karola, WhatsApp. Treść: Już jadę. Wysłać?"

    private val selected = Options(messages = true, notificationApps = setOf("wa", "sg"))
    private val direct = Incoming(person, "wa", null, "Czekam.")
    private val group = Incoming(family, "sg", "Karola", "Już jadę.")
    private val other = Incoming(person.copy(name = "Jan", time = 30), "other", null, "Tajne")

    @Test
    fun `summary orders chosen conversations and confirmation stays with the first`() {
        for (command in listOf("Co mam w powiadomieniach?", "Jakie mam powiadomienia?", "Co przyszło?", "Sprawdź powiadomienia")) {
            for (yes in listOf("tak", "pierwszą", "przeczytaj", "tak, proszę", "proszę przeczytaj")) test {
                optionsStore.options = selected
                messages.incoming = Notifications(listOf(direct, other, group, Incoming(family.copy(time = 1), "sg", null, "old")))
                start(command)
                assertEquals("Masz 2 powiadomienia: Rodzina, Signal; Karola, WhatsApp. Przeczytać pierwszą?", voice.spoken.last())
                endSpeech()
                messages.incoming = Notifications(listOf(group, Incoming(person.copy(time = 50), "wa", null, "new")))
                reply(yes)
                assertEndsWithoutSending("Rodzina, Signal: Karola: Już jadę.")
                assertFalse(noted.any { "Karola" in it || "Signal" in it || "jadę" in it || "Rodzina" in it })
            }
        }
    }

    @Test
    fun `immediate reading includes hidden text fallback and empty results`() {
        for (command in listOf("Przeczytaj wiadomość", "Przeczytaj powiadomienie", "Przeczytaj ostatnią wiadomość")) {
            for ((input, expected) in listOf(
                Notifications(listOf(other, direct)) to "Karola, WhatsApp: Czekam.",
                Notifications(listOf(direct, group)) to "Rodzina, Signal: Karola: Już jadę.",
                Notifications(listOf(Incoming(person, "wa", null, null))) to "Karola, WhatsApp: Treść jest ukryta.",
                Notifications(listOf(Incoming(family, "sg", "Karola", null))) to "Rodzina, Signal: Karola: Treść jest ukryta.",
                Notifications(listOf(other)) to "Nie ma powiadomień z wybranych aplikacji.",
                Notifications(emptyList()) to "Nie ma powiadomień z wiadomościami.",
                null to "Nie mogę odczytać powiadomień, bo OFFKA nie ma dostępu do powiadomień.",
            )) test {
                optionsStore.options = selected
                messages.incoming = input
                start(command)
                assertEndsWithoutSending(expected)
                assertEquals(if (expected.startsWith("Nie ")) TurnLook.PROBLEM else TurnLook.DONE, state.look)
            }
        }
    }

    @Test
    fun `decline silence or two unclear answers never query again`() {
        for (answer in listOf("nie", "anuluj", "nie, dziękuję", "anuluj proszę", null, "może")) test {
            optionsStore.options = selected
            messages.incoming = Notifications(listOf(direct))
            start("Co przyszło?")
            assertTrue(voice.spoken.last().startsWith("Masz 1 powiadomienie:"))
            endSpeech()
            reply(answer)
            if (answer == "może") {
                endSpeech()
                reply(answer)
            }
            assertEndsWithoutSending("Nie czytam.")
            assertEquals(1, messages.reads)
        }
    }

    @Test
    fun `same name chats with distinct keys count separately and a gone notification has no fallback`() = test {
        optionsStore.options = selected
        messages.incoming = Notifications(List(5) { Incoming(person.copy(key = "chat$it"), "wa", null, null) })
        start("Co przyszło?")
        assertTrue(voice.spoken.last().startsWith("Masz 5 powiadomień:"))
        endSpeech()
        messages.incoming = Notifications(listOf(group))
        reply("tak")
        assertEndsWithoutSending("Tej wiadomości nie ma już w powiadomieniach.")
        assertEquals(TurnLook.PROBLEM, state.look)
    }

    @Test
    fun `locked car voice button follows bypass and unreadable phone options refuse`() {
        test {
            optionsStore.options = selected.copy(lockBehavior = LockBehavior.NO_PERSONAL, carBypassLock = true)
            lockState.locked = true
            messages.incoming = Notifications(listOf(direct))
            machine.send(TurnEvent.Assist(Screen.CAR))
            runCurrent()
            hear("Co przyszło?")
            endSpeech()
            reply("tak")
            assertEndsWithoutSending("Karola, WhatsApp: Czekam.")
        }
        test {
            optionsStore.result = app.kusz.offka.core.options.OptionsResult.Unreadable
            lockState.locked = true
            start("Przeczytaj wiadomość")
            assertEndsWithoutSending(app.kusz.offka.core.options.OptionsText.UNREADABLE_REFUSAL)
            assertEquals(0, messages.reads)
        }
    }

    @Test
    fun `lock and saved options take effect during lookup or while awaiting consent`() {
        val policy = selected.copy(lockBehavior = LockBehavior.NO_PERSONAL)
        for (duringQuery in listOf(true, false)) for ((change, expected) in listOf(
            null to "Telefon jest zablokowany. Odblokuj go i powtórz polecenie.",
            policy.copy(messages = false) to "Wiadomości są wyłączone. Włącz je na ekranie Gotowość.",
            policy.copy(notificationApps = emptySet()) to "Nie wybrano aplikacji do czytania powiadomień. Wybierz je w Opcjach.",
            policy.copy(notificationApps = setOf("sg")) to
                if (duringQuery) "Nie ma powiadomień z wybranych aplikacji." else "Nie czytam.",
        )) test {
            optionsStore.options = policy
            messages.incoming = Notifications(listOf(direct))
            if (duringQuery) messages.query = CompletableDeferred()
            start("Co przyszło?")
            assertEquals(1, messages.reads)
            if (!duringQuery) endSpeech()
            if (change == null) lockState.locked = true else optionsStore.save(change)
            if (duringQuery) {
                messages.query.complete(Unit)
                runCurrent()
                assertFalse(voice.spoken.any { "Karola" in it })
            } else reply("tak")
            assertEndsWithoutSending(expected)
            assertEquals(1, messages.reads)
            assertFalse(voice.spoken.any { "Czekam" in it })
        }
    }

    @Test
    fun `notification privacy gates before lookup and again before confirmation`() {
        for ((choice, expected) in listOf(
            Options() to "Wiadomości są wyłączone. Włącz je na ekranie Gotowość.",
            Options(messages = true) to "Nie wybrano aplikacji do czytania powiadomień. Wybierz je w Opcjach.",
        )) test {
            optionsStore.options = choice
            start("Przeczytaj wiadomość")
            assertEndsWithoutSending(expected)
            assertEquals(TurnLook.PROBLEM, state.look)
            assertEquals(0, messages.reads)
        }
        for (policy in listOf(LockBehavior.NONE, LockBehavior.NO_PERSONAL)) {
            for (early in listOf(true, false)) test {
                optionsStore.options = selected.copy(lockBehavior = policy)
                messages.incoming = Notifications(listOf(group))
                lockState.locked = early
                machine.send(TurnEvent.Listen(Screen.MAIN))
                runCurrent()
                if (!early || policy != LockBehavior.NONE) hear("Co przyszło?")
                if (!early) {
                    endSpeech()
                    lockState.locked = true
                    reply("tak")
                }
                assertTrue(voice.spoken.last().startsWith("Telefon jest zablokowany"))
                assertEquals(if (early) 0 else 1, messages.reads)
            }
        }
    }

    @Test
    fun `newest person stays fixed through correction and another arrival`() = test {
        messages.open = listOf(person.copy(key = "old", name = "Jan", time = 1), family, person)
        messages.allowed = false
        start("Odpisz: już jadę")
        assertEquals(reading, voice.spoken.last())
        endSpeech()
        reply("nie")
        endSpeech()
        reply("jutro")
        assertEquals(reading.replace("Już jadę", "Jutro"), voice.spoken.last())
        endSpeech()
        messages.open = listOf(person.copy(time = 30), person.copy(key = "new", name = "Jan", time = 40))
        messages.result = CompletableDeferred(SendResult.Passed(person.app))
        reply("tak")
        assertEquals(person, sent.single().conversation)
        assertEquals(null, sent.single().number)
        assertEquals("Jutro", sent.single().text)
        assertEquals("Przekazane do WhatsApp.", voice.spoken.last())
        assertEquals(0, calling.reads)
        assertFalse(noted.any { "Karola" in it || "WhatsApp" in it || "Jutro" in it || "jadę" in it })
    }

    @Test
    fun `whole name wins and the app is asked when necessary`() = test {
        messages.open = listOf(person, person.copy(name = "Karola Praca"), person.copy(key = "sms", app = "SMS"))
        start("Odpowiedz Karoli już jadę")
        assertEquals("WhatsApp czy SMS?", voice.spoken.last())
        endSpeech()
        reply("WhatsApp")
        assertEquals(reading, voice.spoken.last())
        assertTrue(sent.isEmpty())
    }

    @Test
    fun `app qualifier and named group prompt for dictation`() {
        for ((command, label) in listOf(
            "Odpisz Karoli na WhatsApp" to "Karola, WhatsApp",
            "Odpisz w grupie Rodzina" to "grupa Rodzina, Signal",
            "Odpisz" to "Karola, WhatsApp",
        )) test {
            messages.open = listOf(person, family, person.copy(key = "sms", app = "SMS", time = 2))
            start(command)
            assertEquals("$label. Jaka treść?", voice.spoken.last())
            endSpeech()
            assertEquals(EndOfSpeech.DICTATION, voice.pauses.last())
            reply("już jadę")
            assertEquals(reading.replace("Karola, WhatsApp", label), voice.spoken.last())
        }
    }

    @Test
    fun `only an open app label after na qualifies a reply including inflected labels`() {
        for ((command, expected) in listOf(
            "Odpisz Karoli na WhatsAppie" to "Karola, WhatsApp. Jaka treść?",
            "Odpisz Karoli na Telegramie: już jadę" to reading.replace("WhatsApp", "Telegram"),
            "Odpowiedz Karoli na pewno jutro" to reading.replace("Już jadę", "Na pewno jutro"),
            "Odpisz w grupie Dom na Skale" to "grupa Dom na Skale, Signal. Jaka treść?",
            "Odpisz w grupie Na Wspólnej" to "grupa Na Wspólnej, Signal. Jaka treść?",
        )) test {
            messages.open = listOf(person, family.copy(name = "Dom na Skale"), family.copy(name = "Na Wspólnej")) +
                if ("Telegramie" in command || "WhatsAppie" in command) listOf(person.copy(app = "Telegram"))
                else emptyList()
            start(command)
            assertEquals(expected, voice.spoken.last(), command)
            assertTrue(sent.isEmpty())
        }
    }

    @Test
    fun `stopped or timed out reply is unknown and late success cannot change it`() {
        for (stop in listOf(false, true)) test {
            messages.open = listOf(person)
            messages.result = CompletableDeferred()
            start("Odpisz Karoli: już jadę")
            endSpeech()
            reply("tak")
            val id = session()
            assertEquals(1, sent.size)
            if (stop) {
                machine.send(TurnEvent.Cancel)
                runCurrent()
            } else {
                advanceTimeBy(11.seconds)
                runCurrent()
                assertEquals(listOf("Reply ReplyUnknown after 10000 ms"), noted.filter { it.startsWith("Reply ") })
                assertFalse(noted.any { "Karola" in it || "WhatsApp" in it || "jadę" in it })
                endSpeech()
            }
            val ended = assertIs<TurnState.Ended>(state)
            assertEquals(Answer.SendingEnded(SendResult.ReplyUnknown), ended.answer)
            assertEquals(
                "Nie wiem, czy odpowiedź została przekazana. Sprawdź w aplikacji wiadomości.",
                ended.answer?.text,
            )
            val late = SendResult.Passed(person.app)
            messages.result.complete(late)
            machine.send(AdapterEvent.MessageSent(id, late))
            runCurrent()
            assertEquals(ended, state)
            assertEquals(1, sent.size)
        }
    }

    @Test
    fun `no usable conversation and no listener give distinct answers`() {
        for ((open, command, expected) in listOf(
            Triple(null, "Odpisz", "Odpisywanie jest wyłączone, bo OFFKA nie ma dostępu do powiadomień."),
            Triple(emptyList(), "Odpisz", "Nie ma wiadomości, na którą mogę odpisać."),
            Triple(emptyList(), "Odpisz w grupie", "Nie ma wiadomości, na którą mogę odpisać."),
            Triple(listOf(family), "Odpisz w grupie", "Podaj nazwę grupy."),
            Triple(listOf(family), "Odpisz w grupie Praca", "Nie ma takiej grupy, na którą mogę odpisać."),
            Triple(listOf(family), "Odpisz", "Czekają tylko wiadomości z grup. Podaj nazwę grupy."),
            Triple(listOf(person), "Odpisz Tomkowi", "Nie ma wiadomości od tej osoby, na którą mogę odpisać."),
        )) test {
            messages.open = open
            start(command)
            assertEndsWithoutSending(expected)
        }
    }

    @Test
    fun `gone and refused are never retried`() {
        for ((result, expected) in listOf(
            SendResult.Gone to "Tej wiadomości już nie ma w powiadomieniach, więc nie mogę odpisać.",
            SendResult.ReplyFailed to "Nie udało się odpisać.",
        )) test {
            messages.open = listOf(person)
            messages.result = CompletableDeferred(result)
            start("Odpisz Karoli: już jadę")
            endSpeech()
            reply("tak")
            assertEquals(expected, voice.spoken.last())
            endSpeech()
            advanceTimeBy(60.seconds)
            assertEquals(1, sent.size)
            assertFalse(noted.any { "Karola" in it || "WhatsApp" in it || "jadę" in it })
        }
    }

    @Test
    fun `failed reading or a newly locked phone prevents reply`() {
        for (failed in listOf(true, false)) test {
            optionsStore.options = Options(messages = true, lockBehavior = LockBehavior.NO_PERSONAL)
            messages.open = listOf(person)
            start("Odpisz Karoli na WhatsApp: już jadę")
            assertEquals(reading, voice.spoken.last())
            if (failed) {
                endSpeech(SpeechResult.Failed)
                assertIs<TurnState.Ended>(state)
            } else {
                endSpeech()
                lockState.locked = true
                reply("tak")
                assertEquals("Telefon jest zablokowany. Odblokuj go i powtórz polecenie.", voice.spoken.last())
            }
            assertTrue(sent.isEmpty())
        }
    }

    @Test
    fun `reply cancellation and unclear answers never send`() {
        for (answers in listOf(listOf(null), listOf("anuluj"), listOf("może", "wyślij"), listOf("nie", "ok", "nie"))) test {
            messages.open = listOf(person)
            start("Odpisz: już jadę")
            for (answer in answers) {
                endSpeech()
                reply(answer)
            }
            assertEndsWithoutSending("Nie wysyłam.")
        }
    }

    @Test
    fun `reply checks switch and car lock before looking at notifications`() {
        for (enabled in listOf(true, false)) for (bypass in listOf(true, false)) test {
            optionsStore.options = Options(messages = enabled, lockBehavior = LockBehavior.NO_PERSONAL, carBypassLock = bypass)
            messages.open = listOf(person)
            lockState.locked = true
            machine.send(TurnEvent.Assist(Screen.CAR))
            runCurrent()
            hear("Odpisz: już jadę")
            assertEquals(if (enabled && bypass) 1 else 0, messages.reads)
            if (enabled && bypass) {
                assertEquals(reading, voice.spoken.last())
                endSpeech()
                machine.send(TurnEvent.CarDisconnected)
                runCurrent()
                reply("tak")
            }
            assertTrue(sent.isEmpty())
        }
    }

    private val nowak = Contact(ContactReference(1, "key1"), "Karola Nowak", listOf(mobile("111")))
    private val lis = Contact(ContactReference(2, "key2"), "Karola Lis", listOf(mobile("222")))

    private fun test(body: suspend TestScope.() -> Unit) = runTest {
        log = mutableListOf()
        voice = FakeVoice()
        calling = FakeCalling(log)
        messages = FakeMessages()
        optionsStore = FakeOptionsStore(Options(messages = true))
        apps = FakeApps(log)
        calendars = FakeCalendars(log)
        lockState = FakeLockState()
        noted = mutableListOf()
        machine = TurnMachine(
            backgroundScope, voice, voice, voice, Silence, Silence, NoHeadset, voice,
            NoHome, NoNavigation, NoNavigation, NoPlayback, NoMusic, calling, calling, calling,
            callLog = FakeCallLog(log), optionsStore = optionsStore, lockState = lockState,
            apps = apps, appNames = apps.names, appOpener = apps.onPhone, carAppOpener = apps.inCar,
            calendars = calendars, calendarChoice = calendars.choice, clockApp = FakeClockApp(),
            battery = NoBattery, volume = NoVolume, flashlight = NoFlashlight, doNotDisturb = NoDoNotDisturb,
            messages = messages,
            now = { NOW },
            eventLog = { noted += it }, clock = testScheduler.timeSource,
        )
        calling.contacts = listOf(nowak)
        body()
    }

    @Test
    fun `a suggested recipient needs its own yes before the original quoted text is confirmed`() = test {
        calling.contacts = listOf(Contact(ContactReference(3, "key3"), "Karo", listOf(mobile("333"))))
        start("SMS do Krao: „OK, GPS o 17:30!”")
        assertEquals("Czy chodzi o kontakt Karo?", voice.spoken.last())
        endSpeech()
        reply("tak")
        val reading = voice.spoken.last()
        val spoken = readAloud(reading)
        assertTrue("„okej, gie pe es o siedemnastej trzydzieści!”" in spoken, spoken)
        endSpeech()
        assertEquals(emptyList(), sent)
        reply("tak")
        assertEquals("„OK, GPS o 17:30!”", sent.single().text)
    }

    @Test
    fun `leaving or refusing a suggestion cannot act even with a late yes`() {
        for (command in listOf("SMS do Krao wrócę", "Zadzwoń do Krao")) {
            for (leave in listOf(true, false)) test {
                calling.contacts = listOf(Contact(ContactReference(3, "key3"), "Karo", listOf(mobile("333"))))
                start(command)
                val id = session()
                assertEquals("Czy chodzi o kontakt Karo?", voice.spoken.last())
                endSpeech()
                if (leave) machine.send(TurnEvent.Hidden(Screen.MAIN)) else reply("nie")
                runCurrent()
                machine.send(AdapterEvent.RecognitionEnded(id, RecognitionResult.Recognized("tak"), false, false, NOW))
                runCurrent()
                assertEquals(emptyList(), sent)
                assertFalse(log.any { it.startsWith("call ") })
            }
        }
    }

    @Test
    fun `all at once is read back, sent once after tak, and told`() = test {
        start("Wyślij SMS do Karoli: będę za 5 minut")
        assertEquals("SMS do: Karola Nowak. Treść: Będę za 5 minut. Wysłać?", voice.spoken.last())
        endSpeech()
        assertEquals(emptyList(), sent, "nothing is sent without a yes")
        reply("tak")
        val message = sent.single()
        assertEquals(listOf("Karola Nowak", "111", "Będę za 5 minut"), listOf(message.name, message.number, message.text))
        assertEquals("Wysłane.", voice.spoken.last())
        endSpeech()
        assertEquals(Answer.SendingEnded(SendResult.Sent(1)), assertIs<TurnState.Ended>(state).answer)
        assertEquals(1, sent.size)
        assertEquals(listOf("SMS Sent, 1 parts after 0 ms"), noted.filter { it.startsWith("SMS") })
    }

    @Test
    fun `without a colon the contacts tell the name from the text`() = test {
        start("Napisz do Karoli Nowak będę później")
        assertEquals("SMS do: Karola Nowak. Treść: Będę później. Wysłać?", voice.spoken.last())
    }

    @Test
    fun `a missing text is asked for and listened to with the longer pause`() = test {
        start("Wyślij SMS do Karoli")
        assertEquals("Jaka treść?", voice.spoken.last())
        endSpeech()
        assertEquals(EndOfSpeech.DICTATION, voice.pauses.last())
        reply("kup mleko")
        assertEquals("SMS do: Karola Nowak. Treść: Kup mleko. Wysłać?", voice.spoken.last())
        endSpeech()
        assertEquals(EndOfSpeech.USUAL, voice.pauses.last())
        reply("tak, wyślij")
        assertEquals("Kup mleko", sent.single().text)
    }

    @Test
    fun `a reading that was not heard in full sends nothing`() = test {
        start("Wyślij SMS do Karoli: będę za 5 minut")
        endSpeech(SpeechResult.Failed)
        assertEquals(Answer.NotSending, assertIs<TurnState.Ended>(state).answer)
        assertEquals(emptyList(), sent)
    }

    @Test
    fun `after nie the new text is sent, never the old one`() = test {
        start("Wyślij SMS do Karoli: będę za 5 minut")
        endSpeech()
        reply("nie")
        assertEquals("Jaka treść?", voice.spoken.last())
        endSpeech()
        reply("będę za 10 minut")
        endSpeech()
        reply("tak")
        assertEquals(listOf("Będę za 10 minut"), sent.map { it.text })
    }

    @Test
    fun `stopped while sending, it is not undone and its result is not known`() = test {
        messages.result = CompletableDeferred()
        start("Wyślij SMS do Karoli: będę za 5 minut")
        endSpeech()
        reply("tak")
        assertEquals(1, sent.size)
        machine.send(TurnEvent.Cancel)
        runCurrent()
        assertEquals(Answer.SendingEnded(SendResult.Unknown), assertIs<TurnState.Ended>(state).answer)
        messages.result.complete(SendResult.Sent(1))
        runCurrent()
        assertEquals(1, sent.size)
    }

    @Test
    fun `no answer from the network within 10 seconds is told as unknown`() = test {
        messages.result = CompletableDeferred()
        start("Wyślij SMS do Karoli: będę za 5 minut")
        endSpeech()
        reply("tak")
        advanceTimeBy(10.seconds + 1.seconds)
        runCurrent()
        assertEquals("Nie wiem, czy SMS wyszedł. Sprawdź w aplikacji wiadomości.", voice.spoken.last())
        assertEquals(1, sent.size)
    }

    @Test
    fun `turned off, the contacts are not read`() = test {
        optionsStore.options = Options(messages = false)
        start("Wyślij SMS do Karoli: będę za 5 minut")
        assertEquals("Wiadomości są wyłączone. Włącz je na ekranie Gotowość.", voice.spoken.last())
        assertEquals(0, calling.reads)
    }

    @Test
    fun `without the permission nothing is read`() = test {
        messages.allowed = false
        start("Wyślij SMS do Karoli: będę za 5 minut")
        assertEquals("Wiadomości są wyłączone, bo OFFKA nie ma uprawnienia do SMS-ów.", voice.spoken.last())
        assertEquals(0, calling.reads)
        assertEquals(0, calling.namesReads)
    }

    private val whatsApp = "Napisz do Karoli na WhatsApp: będę za 5 minut"
    private val recipient = nowak.copy(numbers = listOf(mobile("600 100 200")))

    @Test
    fun `only a confirmed draft opens and no SMS permission or SIM is needed`() = test {
        calling.contacts = listOf(recipient)
        messages.allowed = false
        messages.simChosen = false
        start(whatsApp)
        assertEquals("WhatsApp do: Karola Nowak. Treść: Będę za 5 minut. Przygotować?", voice.spoken.last())
        assertTrue(sent.isEmpty())
        endSpeech()
        calling.contacts = emptyList()
        reply("tak")
        assertTrue(sent.single().draft)
        assertEquals("48600100200", sent.single().number)
        assertEquals("Będę za 5 minut", sent.single().text)
        assertEquals("Otwieram WhatsApp. Sprawdź i naciśnij Wyślij.", voice.spoken.last())
        assertTrue(assertIs<TurnState.InSession>(state).appOpened)
        machine.send(TurnEvent.Hidden(Screen.MAIN))
        endSpeech()
        assertEquals(TurnState.Idle, state)
        assertFalse(noted.any { "Karola" in it || "600" in it || "minut" in it })
    }

    @Test
    fun `missing text and correction keep only the confirmed draft`() = test {
        calling.contacts = listOf(recipient)
        start("Wyślij WhatsApp do Karoli")
        assertEquals("Jaka treść?", voice.spoken.last())
        endSpeech()
        reply("pierwszy")
        endSpeech()
        reply("nie")
        endSpeech()
        reply("żółć & # + %\nlinia")
        endSpeech()
        reply("tak")
        assertEquals("Żółć & # + %\nlinia", sent.single().text)
    }

    @Test
    fun `WhatsApp mentioned within a text stays in the SMS`() {
        for (separator in listOf(":", "")) test {
            messages.draftFailure = SendResult.DraftFailure.MISSING
            start("Napisz do Karoli$separator mam nowy numer na WhatsApp")
            endSpeech()
            reply("tak")
            assertFalse(sent.single().draft)
            assertEquals("Mam nowy numer na WhatsApp", sent.single().text)
            assertEquals(1, calling.reads)
            assertEquals(1, calling.namesReads)
        }
    }

    @Test
    fun `a shorter remembered name cannot override the complete name before the marker`() = test {
        calling.contacts = listOf(recipient, lis)
        calling.names = listOf(RememberedName("do", "Karoli", lis.reference))
        start("Napisz do Karoli Nowak na WhatsApp już jadę")
        assertEquals("WhatsApp do: Karola Nowak. Treść: Już jadę. Przygotować?", voice.spoken.last())
        endSpeech()
        reply("tak")
        assertTrue(sent.single().draft)
        assertEquals("48600100200", sent.single().number)
    }

    @Test
    fun `a marker in SMS text still requires permission and a SIM`() {
        for (allowed in listOf(false, true)) test {
            messages.allowed = allowed
            messages.simChosen = false
            start("Napisz do Karoli mam nowy numer na WhatsApp")
            val problem = if (allowed) MessageProblem.NO_SIM else MessageProblem.NO_PERMISSION
            assertEquals(Answer.MessageFailed(problem), assertIs<TurnState.InSession>(state).answer)
            assertEquals(1, calling.reads)
            assertTrue(sent.isEmpty())
        }
    }

    @Test
    fun `refusal silence cancellation and ambiguity leave no draft`() {
        for (answers in listOf(listOf(null), listOf("nie", "nowa", "nie"), listOf("anuluj"), listOf("może", "wyślij"))) test {
            calling.contacts = listOf(recipient)
            start("Napisz do Karoli przez WhatsApp będę za 5 minut")
            assertEquals("WhatsApp do: Karola Nowak. Treść: Będę za 5 minut. Przygotować?", voice.spoken.last())
            for (answer in answers) {
                endSpeech()
                reply(answer)
            }
            assertEndsWithoutSending("Nie przygotowuję wiadomości.")
            assertEquals(null, assertIs<TurnState.Ended>(state).heard)
        }
    }

    @Test
    fun `lock at command or before yes stops even with personal access`() {
        for (early in listOf(true, false)) test {
            optionsStore.options = Options(messages = true, lockBehavior = LockBehavior.ALL)
            calling.contacts = listOf(recipient)
            lockState.locked = early
            start(whatsApp)
            if (!early) {
                endSpeech()
                lockState.locked = true
                reply("tak")
            }
            assertEndsWithoutSending("Na WhatsApp potrzebny jest odblokowany telefon.")
            assertEquals(null, assertIs<TurnState.Ended>(state).heard)
        }
    }

    @Test
    fun `a lock during lookup dictation reading or correction prevents any further listening`() {
        for (moment in listOf("lookup", "prompt", "dictation", "reading", "correction", "corrected text")) test {
            calling.contacts = listOf(recipient)
            if (moment == "lookup") calling.reading = CompletableDeferred()
            start(if (moment in listOf("prompt", "dictation")) "Wyślij WhatsApp do Karoli" else whatsApp)
            if (moment == "correction" || moment == "corrected text") {
                endSpeech()
                reply("nie")
            }
            val dictating = moment == "dictation" || moment == "corrected text"
            if (dictating) endSpeech()
            val starts = voice.recognitions.size
            lockState.locked = true
            when {
                moment == "lookup" -> {
                    calling.reading.complete(Unit)
                    runCurrent()
                }
                dictating -> reply("prywatny tekst")
                else -> endSpeech()
            }
            val failure = Answer.SendingEnded(SendResult.DraftFailure.LOCKED)
            assertEquals(failure, assertIs<TurnState.InSession>(state).answer, moment)
            assertEndsWithoutSending("Na WhatsApp potrzebny jest odblokowany telefon.")
            assertEquals(starts, voice.recognitions.size, moment)
            assertEquals(null, assertIs<TurnState.Ended>(state).heard)
        }
    }

    @Test
    fun `missing app car permission and invalid numbers prevent dictation`() {
        test {
            messages.draftFailure = SendResult.DraftFailure.MISSING
            start("Napisz do Karoli na WhatsApp")
            assertEquals(0, calling.namesReads)
            assertEndsWithoutSending("Nie ma aplikacji WhatsApp.")
            assertEquals(0, calling.reads)
        }
        test {
            messages.draftFailure = SendResult.DraftFailure.OVERLAY
            machine.send(TurnEvent.Assist(Screen.CAR))
            runCurrent()
            hear("Napisz do Karoli na WhatsApp")
            assertEquals(0, calling.namesReads)
            assertEquals(0, calling.reads)
            assertEndsWithoutSending("Nie mogę otworzyć WhatsApp, bo OFFKA nie ma zgody na wyświetlanie nad innymi aplikacjami.")
        }
        test {
            start(whatsApp)
            assertEndsWithoutSending("Ten numer nie działa w WhatsApp.")
        }
    }

    @Test
    fun `Android refusal is reported without retry`() = test {
        calling.contacts = listOf(recipient)
        start(whatsApp)
        endSpeech()
        messages.draftFailure = SendResult.DraftFailure.FAILED
        reply("tak")
        assertEquals("Nie udało się otworzyć WhatsApp.", voice.spoken.last())
        assertTrue(sent.single().draft)
    }

    @Test
    fun `international click to chat digits preserve country and internal zeros`() {
        for (number in listOf("600100200", "0600100200", "48600100200", "600\u00a0100\u202f200",
            "600 100 200", "+48 (600) 100-200", "0048 600.100.200")) {
            assertEquals("48600100200", internationalNumber(number))
        }
        for (number in listOf("+49 170 1002000", "0049-170-1002000")) {
            assertEquals("491701002000", internationalNumber(number))
        }
        for (number in listOf("112", "333", "060010020", "48000100200", "49600100200", "+48112", "", "0049", "+012345678", "600;100200", "+1234567890123456")) {
            assertEquals(null, internationalNumber(number))
        }
    }

    @Test
    fun `a missing text said twice is not sent`() = test {
        start("Wyślij SMS do Karoli")
        assertEquals("Jaka treść?", voice.spoken.last())
        endSpeech()
        reply(null)
        assertEquals(1, voice.spoken.count { it == "Jaka treść?" } - 1, "asked once more")
        endSpeech()
        assertEquals(EndOfSpeech.DICTATION, voice.pauses.last())
        reply(null)
        assertEquals("Nie wysyłam.", voice.spoken.last())
        endSpeech()
        assertEquals(Answer.NotSending, assertIs<TurnState.Ended>(state).answer)
        assertEquals(emptyList(), sent)
    }

    @Test
    fun `nie twice ends without sending`() = test {
        read()
        reply("nie")
        endSpeech()
        reply("będę za 10 minut")
        assertEquals("SMS do: Karola Nowak. Treść: Będę za 10 minut. Wysłać?", voice.spoken.last())
        endSpeech()
        reply("nie")
        assertEndsWithoutSending("Nie wysyłam.")
    }

    @Test
    fun `silence after the reading sends nothing and is not asked about again`() = test {
        read()
        reply(null)
        assertEndsWithoutSending("Nie wysyłam.")
        assertEquals(1, voice.spoken.count { it.startsWith("SMS do:") })
    }

    @Test
    fun `anuluj after the reading ends at once`() = test {
        read()
        reply("anuluj")
        assertEndsWithoutSending("Nie wysyłam.")
    }

    @Test
    fun `anuluj instead of the text ends at once`() = test {
        start("Wyślij SMS do Karoli")
        endSpeech()
        reply("anuluj")
        assertEndsWithoutSending("Nie wysyłam.")
    }

    @Test
    fun `anuluj with more words instead of the text ends at once too`() = test {
        start("Wyślij SMS do Karoli")
        endSpeech()
        reply("Anuluj to, proszę")
        assertEndsWithoutSending("Nie wysyłam.")
    }

    @Test
    fun `a remembered name without a colon is the recipient, and the rest the text`() = test {
        calling.contacts = listOf(nowak, lis)
        calling.names = listOf(RememberedName("do", "Karoli", lis.reference))
        start("Napisz do Karoli będę później")
        assertEquals("SMS do: Karola Lis. Treść: Będę później. Wysłać?", voice.spoken.last())
        endSpeech()
        reply("tak")
        assertEquals("222", sent.single().number)
    }

    @Test
    fun `a remembered name before a colon is the recipient`() = test {
        calling.contacts = listOf(nowak, lis)
        calling.names = listOf(RememberedName("do", "Karoli", lis.reference))
        start("Wyślij SMS do Karoli: będę za 5 minut")
        assertEquals("SMS do: Karola Lis. Treść: Będę za 5 minut. Wysłać?", voice.spoken.last())
        endSpeech()
        reply("tak")
        assertEquals("222", sent.single().number)
    }

    @Test
    fun `the name OFFKA had to ask about is remembered once the SMS was sent`() = test {
        askWhoAndSend()
        assertEquals(listOf(RememberedName("do", "Karoli", lis.reference)), calling.names)
        assertEquals(1, log.count { it == "remembered" })
    }

    @Test
    fun `the name OFFKA had to ask about is not remembered without sending`() = test {
        messages.result = CompletableDeferred(SendResult.NoNetwork)
        askWhoAndSend()
        assertEquals(emptyList(), calling.names)
        assertEquals(0, log.count { it == "remembered" })
    }

    @Test
    fun `in the car a dictated text has the longer pause and limit, and the answer the usual ones`() = test {
        machine.send(TurnEvent.Listen(Screen.CAR))
        runCurrent()
        hear("Wyślij SMS do Karoli")
        assertEquals("Jaka treść?", voice.spoken.last())
        endSpeech()
        assertEquals(30.seconds to EndOfSpeech.DICTATION, voice.limits.last() to voice.pauses.last())
        reply("będę za 5 minut")
        endSpeech()
        assertEquals(12.seconds to EndOfSpeech.USUAL, voice.limits.last() to voice.pauses.last())
    }

    /** "Karoli" fits two contacts, the user chooses one, says "tak", and the network answers. */
    private fun TestScope.askWhoAndSend() {
        calling.contacts = listOf(nowak, lis)
        start("Wyślij SMS do Karoli: będę za 5 minut")
        assertEquals("Do kogo: Karola Nowak czy Karola Lis?", voice.spoken.last())
        endSpeech()
        reply("Karola Lis")
        assertEquals("SMS do: Karola Lis. Treść: Będę za 5 minut. Wysłać?", voice.spoken.last())
        endSpeech()
        reply("tak")
        assertEquals("222", sent.single().number)
    }

    @Test
    fun `two unclear answers send nothing`() = test {
        read()
        reply("może")
        assertEquals("SMS do: Karola Nowak. Treść: Będę za 5 minut. Wysłać?", voice.spoken.last(), "asked once more")
        endSpeech()
        reply("chyba")
        assertEndsWithoutSending("Nie wysyłam.")
    }

    @Test
    fun `tak, ale nie teraz and wyślij alone are unclear and asked once more`() {
        for (unclear in listOf("Tak, ale nie teraz", "Wyślij")) test {
            read()
            reply(unclear)
            assertEquals(emptyList(), sent, unclear)
            assertEquals(2, voice.spoken.count { it.startsWith("SMS do:") }, unclear)
            assertIs<TurnState.InSession>(state)
            endSpeech()
            reply("tak, wyślij")
            assertEquals(1, sent.size, unclear)
        }
    }

    @Test
    fun `an unclear answer before the reading was heard again does not send after tak`() = test {
        read()
        reply("może")
        // The second reading fails, so the "tak" to the first one counts for nothing.
        endSpeech(SpeechResult.VoiceMissing)
        assertEquals(Answer.NotSending, assertIs<TurnState.Ended>(state).answer)
        assertEquals(emptyList(), sent)
    }

    @Test
    fun `a tak before the reading has ended sends nothing`() = test {
        start("Wyślij SMS do Karoli: będę za 5 minut")
        // No recognition has started yet, so there is nothing a "tak" could answer.
        assertEquals(0, voice.recognitions.count { !it.isCompleted })
        machine.send(
            AdapterEvent.RecognitionEnded(session(), RecognitionResult.Recognized("tak"), false, false, NOW),
        )
        runCurrent()
        assertEquals(Answer.NotSending, assertIs<TurnState.InSession>(state).answer)
        endSpeech()
        assertIs<TurnState.Ended>(state)
        voice.recognitions.filterNot { it.isCompleted }.forEach { it.complete(RecognitionResult.Recognized("tak")) }
        runCurrent()
        assertEquals(emptyList(), sent)
    }

    @Test
    fun `every way out before tak is understood sends nothing`() {
        val ways: List<Pair<String, TestScope.() -> Unit>> = listOf(
            "second press" to { machine.send(TurnEvent.Assist(Screen.MAIN)); runCurrent() },
            "stop" to { machine.send(TurnEvent.Cancel); runCurrent() },
            "sound taken by a call" to { machine.send(AdapterEvent.FocusLost(session())); runCurrent() },
            "screen hidden" to { machine.send(TurnEvent.Hidden(Screen.MAIN)); runCurrent() },
        )
        for ((name, leave) in ways) {
            // While reading, while listening for the answer, and while taking a corrected text.
            for (moment in 0..2) for (route in listOf("sms", "reply", "draft")) test {
                if (route == "draft") {
                    calling.contacts = listOf(recipient)
                    start(whatsApp)
                    if (moment > 0) endSpeech()
                } else if (route == "reply") {
                    messages.open = listOf(person)
                    start("Odpisz: już jadę")
                    assertEquals(reading, voice.spoken.last())
                    if (moment > 0) endSpeech()
                } else read(endReading = moment > 0)
                if (moment == 2) {
                    reply("nie")
                    endSpeech()
                }
                leave()
                if (route == "draft" && name != "screen hidden") {
                    val ended = assertIs<TurnState.Ended>(state)
                    assertEquals(Answer.NotPreparing, ended.answer)
                    assertEquals(null, ended.heard)
                }
                assertIsNot<TurnState.InSession>(state, "$name at $moment")
                // Whatever the adapters still give back is too late.
                voice.speeches.filterNot { it.isCompleted }.forEach { it.complete(SpeechResult.Spoken) }
                voice.recognitions.filterNot { it.isCompleted }.forEach { it.complete(RecognitionResult.Recognized("tak")) }
                runCurrent()
                assertEquals(emptyList(), sent, "$name at $moment")
            }
        }
    }

    @Test
    fun `the car disconnected before tak sends nothing`() = test {
        machine.send(TurnEvent.Assist(Screen.CAR))
        runCurrent()
        hear("Wyślij SMS do Karoli: będę za 5 minut")
        assertEquals("SMS do: Karola Nowak. Treść: Będę za 5 minut. Wysłać?", voice.spoken.last())
        endSpeech()
        machine.send(TurnEvent.CarDisconnected)
        runCurrent()
        assertIsNot<TurnState.InSession>(state)
        voice.recognitions.last().complete(RecognitionResult.Recognized("tak"))
        runCurrent()
        assertEquals(emptyList(), sent)
    }

    @Test
    fun `stopped after sending began is neither undone nor sent again`() = test {
        messages.result = CompletableDeferred()
        read()
        reply("tak")
        val id = session()
        machine.send(TurnEvent.Cancel)
        runCurrent()
        val ended = assertIs<TurnState.Ended>(state)
        assertEquals(Answer.SendingEnded(SendResult.Unknown), ended.answer)
        // A late result and a late "tak" change nothing, and nothing is sent again.
        machine.send(AdapterEvent.MessageSent(id, SendResult.Sent(1)))
        machine.send(AdapterEvent.RecognitionEnded(id, RecognitionResult.Recognized("tak"), false, false, NOW))
        runCurrent()
        assertEquals(ended, state)
        assertEquals(1, sent.size)
    }

    @Test
    fun `late results of an ended Session send nothing`() = test {
        read()
        val id = session()
        reply("nie")
        endSpeech()
        reply("anuluj")
        endSpeech()
        val ended = assertIs<TurnState.Ended>(state)
        for (late in listOf(
            AdapterEvent.SpeechEnded(id, SpeechResult.Spoken),
            AdapterEvent.RecognitionEnded(id, RecognitionResult.Recognized("tak"), false, false, NOW),
            AdapterEvent.MessageSent(id, SendResult.Sent(1)),
            AdapterEvent.ContactsRead(id, ContactsResult.Read(listOf(nowak)), needsUnlock = false),
        )) {
            machine.send(late)
            runCurrent()
            assertEquals(ended, state, "$late")
        }
        assertEquals(emptyList(), sent)
    }

    @Test
    fun `a contact renamed or renumbered after the reading gets the number read back`() = test {
        read()
        val reads = calling.reads
        calling.contacts = listOf(Contact(nowak.reference, "Karolina Kowalska", listOf(mobile("999"))))
        reply("tak")
        val message = sent.single()
        assertEquals(listOf("Karola Nowak", "111"), listOf(message.name, message.number))
        assertEquals(reads, calling.reads, "the contacts are not read again")
    }

    @Test
    fun `no network is told and not repeated`() = test {
        messages.result = CompletableDeferred(SendResult.NoNetwork)
        read()
        reply("tak")
        assertEquals("Nie udało się wysłać SMS-a, bo nie ma zasięgu.", voice.spoken.last())
        endSpeech()
        assertEquals(Answer.SendingEnded(SendResult.NoNetwork), assertIs<TurnState.Ended>(state).answer)
        advanceTimeBy(60.seconds)
        runCurrent()
        assertEquals(1, sent.size)
    }

    @Test
    fun `a refusal of the network is told and not repeated`() = test {
        messages.result = CompletableDeferred(SendResult.Refused)
        read()
        reply("tak")
        assertEquals("Nie udało się wysłać SMS-a.", voice.spoken.last())
        endSpeech()
        advanceTimeBy(60.seconds)
        runCurrent()
        assertEquals(1, sent.size)
    }

    @Test
    fun `the network silent for 10 seconds is not yet unknown before them`() = test {
        messages.result = CompletableDeferred()
        read()
        reply("tak")
        advanceTimeBy(9.seconds)
        runCurrent()
        assertEquals("SMS do: Karola Nowak. Treść: Będę za 5 minut. Wysłać?", voice.spoken.last())
        advanceTimeBy(2.seconds)
        runCurrent()
        assertEquals("Nie wiem, czy SMS wyszedł. Sprawdź w aplikacji wiadomości.", voice.spoken.last())
        endSpeech()
        assertEquals(Answer.SendingEnded(SendResult.Unknown), assertIs<TurnState.Ended>(state).answer)
        messages.result.complete(SendResult.Sent(1))
        runCurrent()
        assertEquals(Answer.SendingEnded(SendResult.Unknown), assertIs<TurnState.Ended>(state).answer)
        assertEquals(1, sent.size)
    }

    @Test
    fun `two SIM cards and none chosen send nothing`() = test {
        messages.simChosen = false
        start("Wyślij SMS do Karoli: będę za 5 minut")
        assertEquals("Wybierz w ustawieniach telefonu kartę SIM do SMS-ów.", voice.spoken.last())
        assertEquals(0, calling.reads)
        endSpeech()
        assertEquals(emptyList(), sent)
    }

    @Test
    fun `turned off, nothing is read or sent`() = test {
        optionsStore.options = Options(messages = false)
        start("Wyślij SMS do Karoli: będę za 5 minut")
        assertEquals(0, calling.namesReads)
        endSpeech()
        assertEquals(emptyList(), sent)
    }

    @Test
    fun `on a locked phone it follows the option for personal commands`() {
        for (behavior in LockBehavior.entries) test {
            optionsStore.options = Options(lockBehavior = behavior, messages = true)
            lockState.locked = true
            machine.send(TurnEvent.Listen(Screen.MAIN))
            runCurrent()
            if (behavior == LockBehavior.NONE) {
                assertEquals("Telefon jest zablokowany. Odblokuj go i powtórz polecenie.", voice.spoken.last())
            } else {
                hear("Wyślij SMS do Karoli: będę za 5 minut")
                if (behavior == LockBehavior.ALL) {
                    endSpeech()
                    reply("tak")
                    assertEquals(1, sent.size, "$behavior")
                } else {
                    assertEquals("Telefon jest zablokowany. Odblokuj go i powtórz polecenie.", voice.spoken.last())
                    assertEquals(0, calling.reads, "$behavior")
                }
            }
            if (behavior != LockBehavior.ALL) assertEquals(emptyList(), sent, "$behavior")
        }
    }

    @Test
    fun `locked during the reading with Bez danych osobistych, tak sends nothing`() = test {
        optionsStore.options = Options(lockBehavior = LockBehavior.NO_PERSONAL, messages = true)
        read()
        lockState.locked = true
        reply("tak")
        assertEquals("Telefon jest zablokowany. Odblokuj go i powtórz polecenie.", voice.spoken.last())
        assertEquals(emptyList(), sent)
    }

    @Test
    fun `in the car the Voice Button bypasses the lock as the option says`() {
        for (bypass in listOf(true, false)) test {
            optionsStore.options = Options(lockBehavior = LockBehavior.NO_PERSONAL, carBypassLock = bypass, messages = true)
            lockState.locked = true
            machine.send(TurnEvent.Assist(Screen.CAR))
            runCurrent()
            hear("Wyślij SMS do Karoli: będę za 5 minut")
            if (bypass) {
                assertEquals("SMS do: Karola Nowak. Treść: Będę za 5 minut. Wysłać?", voice.spoken.last())
                endSpeech()
                reply("tak")
                assertEquals(1, sent.size)
            } else {
                assertEquals("Telefon jest zablokowany. Odblokuj go i powtórz polecenie.", voice.spoken.last())
                assertEquals(emptyList(), sent)
            }
        }
    }

    @Test
    fun `of several numbers the only mobile one is used`() = test {
        calling.contacts = listOf(nowak.copy(numbers = listOf(home("222", isDefault = true), mobile("111"))))
        read()
        reply("tak")
        assertEquals("111", sent.single().number)
    }

    @Test
    fun `of several mobile numbers the default one is used`() = test {
        calling.contacts = listOf(nowak.copy(numbers = listOf(mobile("111"), mobile("333", isDefault = true))))
        read()
        reply("tak")
        assertEquals("333", sent.single().number)
    }

    @Test
    fun `of several numbers and none the one, OFFKA asks`() = test {
        calling.contacts = listOf(nowak.copy(numbers = listOf(mobile("111"), mobile("333"))))
        start("Wyślij SMS do Karoli: będę za 5 minut")
        assertIs<MessageQuestion.Recipient>(assertIs<TurnState.InSession>(state).question?.question)
        assertFalse(voice.spoken.last().startsWith("SMS do:"))
        endSpeech()
        reply("drugi")
        assertEquals("SMS do: Karola Nowak. Treść: Będę za 5 minut. Wysłać?", voice.spoken.last())
        endSpeech()
        reply("tak")
        assertEquals("333", sent.single().number)
    }

    /**
     * Acceptance: any sequence of events without a clear "tak" after a reading heard in full never reaches the port.
     * Random walks through the Session, with "tak" given only where it cannot send: as the text, or to a reading that
     * has not been heard in full.
     */
    @Test
    fun `no sequence without a clear tak after a full reading sends anything`() {
        val random = Random(31)
        val answers = listOf(null, "nie", "anuluj", "wyślij", "tak, ale nie teraz", "może", "Karola", "drugi", "pierwszy")
        val commands = listOf(
            "Wyślij SMS do Karoli: będę za 5 minut",
            "Wyślij SMS do Karoli",
            "Napisz do Karoli Nowak będę później",
            "Napisz SMS do Karoli",
            "Napisz do Karoli na WhatsApp", whatsApp,
        )
        repeat(300) { run ->
            test {
                calling.contacts = when (random.nextInt(3)) {
                    0 -> listOf(recipient)
                    1 -> listOf(nowak.copy(numbers = listOf(mobile("600100200"), mobile("600100201"))))
                    else -> listOf(nowak, nowak2)
                }
                start(commands.random(random))
                var steps = 0
                while (state is TurnState.InSession && steps++ < 40) {
                    val open = assertIs<TurnState.InSession>(state).question?.question
                    val speech = voice.speeches.lastOrNull()?.takeIf { !it.isCompleted }
                    val recognition = voice.recognitions.lastOrNull()?.takeIf { !it.isCompleted }
                    // Mostly the Session goes on, so that it gets as far as the reading and past it.
                    when (random.nextInt(40)) {
                        0 -> machine.send(TurnEvent.Cancel)
                        1 -> machine.send(TurnEvent.Assist(Screen.MAIN))
                        2 -> machine.send(AdapterEvent.FocusLost(session()))
                        3 -> machine.send(TurnEvent.Hidden(Screen.MAIN))
                        // A late or stray "tak", for this Session, while nothing listens for it.
                        4, 5 -> if (recognition == null) {
                            machine.send(
                                AdapterEvent.RecognitionEnded(session(), RecognitionResult.Recognized("tak"), false, false, NOW),
                            )
                        }
                        else -> when {
                            speech != null -> speech.complete(
                                if (open is MessageQuestion.ConfirmSending) {
                                    // A reading that is not heard in full, after which a "tak" is tried.
                                    listOf(SpeechResult.Failed, SpeechResult.VoiceMissing).random(random)
                                } else {
                                    listOf(SpeechResult.Spoken, SpeechResult.Spoken, SpeechResult.Failed).random(random)
                                },
                            )
                            recognition != null -> recognition.complete(
                                when (val answer = answers.random(random)) {
                                    null -> RecognitionResult.NothingHeard
                                    else -> RecognitionResult.Recognized(
                                        if (open == MessageQuestion.Text && random.nextBoolean()) "tak" else answer,
                                    )
                                },
                            )
                            else -> advanceTimeBy(1.seconds)
                        }
                    }
                    runCurrent()
                    assertEquals(emptyList(), sent, "run $run")
                }
                // Whatever is still pending is answered with "tak", too late.
                voice.speeches.filterNot { it.isCompleted }.forEach { it.complete(SpeechResult.Spoken) }
                voice.recognitions.filterNot { it.isCompleted }.forEach { it.complete(RecognitionResult.Recognized("tak")) }
                runCurrent()
                assertEquals(emptyList(), sent, "run $run")
            }
        }
    }

    private val nowak2 = Contact(ContactReference(2, "key2"), "Karol Wiśniewski", listOf(mobile("444")))

    /** The id of the running Session. */
    private fun session() = assertIs<TurnState.InSession>(state).id

    /** The whole SMS has been said in one go and read back; [endReading] lets the reading be heard in full. */
    private fun TestScope.read(endReading: Boolean = true) {
        start("Wyślij SMS do Karoli: będę za 5 minut")
        assertEquals("SMS do: Karola Nowak. Treść: Będę za 5 minut. Wysłać?", voice.spoken.last())
        if (endReading) endSpeech()
    }

    private fun TestScope.assertEndsWithoutSending(said: String) {
        assertEquals(said, voice.spoken.last())
        endSpeech()
        assertIs<TurnState.Ended>(state)
        assertEquals(emptyList(), sent)
        // A late "tak" from anywhere changes nothing.
        voice.recognitions.filterNot { it.isCompleted }.forEach { it.complete(RecognitionResult.Recognized("tak")) }
        runCurrent()
        assertEquals(emptyList(), sent)
    }

    /** Starts a Session on the main screen, in which [phrase] is heard. */
    private fun TestScope.start(phrase: String) {
        machine.send(TurnEvent.Listen(Screen.MAIN))
        runCurrent()
        hear(phrase)
    }

    /** Lets the question be heard, which [endSpeech] already did, and answers it. Null is silence. */
    private fun TestScope.reply(phrase: String?) = hear(phrase)

    private fun TestScope.hear(phrase: String?) {
        voice.recognitions.last().complete(phrase?.let(RecognitionResult::Recognized) ?: RecognitionResult.NothingHeard)
        runCurrent()
    }

    private fun TestScope.endSpeech(result: SpeechResult = SpeechResult.Spoken) {
        voice.speeches.last().complete(result)
        runCurrent()
    }

    private fun mobile(number: String, isDefault: Boolean = false) = PhoneNumber(number, NumberKind.Mobile, isDefault)

    private fun home(number: String, isDefault: Boolean = false) = PhoneNumber(number, NumberKind.Home, isDefault)

    private companion object {
        val NOW: ZonedDateTime = ZonedDateTime.of(2026, 12, 28, 12, 0, 0, 0, ZoneId.of("Europe/Warsaw"))
    }

    /** The sound, the recognizer and the voice. Recognizing and speaking wait to be answered. */
    private class FakeVoice : AudioFocus, StartSound, SpeechRecognition, Speech {
        val recognitions = mutableListOf<CompletableDeferred<RecognitionResult>>()
        val pauses = mutableListOf<EndOfSpeech>()
        val limits = mutableListOf<Duration?>()
        val speeches = mutableListOf<CompletableDeferred<SpeechResult>>()
        val spoken = mutableListOf<String>()

        override fun request(use: FocusUse, onLost: () -> Unit) = FocusResult.Granted

        override fun release() = Unit

        override suspend fun play(inHeadset: Boolean) = SoundResult.Played

        override suspend fun keepCarOpen(onOpen: () -> Unit) = onOpen()

        override suspend fun playInCar() = SoundResult.Played

        override suspend fun recognize(
            audio: AudioSource,
            startSignal: StartSignal?,
            limit: Duration?,
            endOfSpeech: EndOfSpeech,
            onPartial: (String) -> Unit,
            onProgress: (RecognitionProgress) -> Unit,
        ): RecognitionResult {
            pauses += endOfSpeech
            limits += limit
            return CompletableDeferred<RecognitionResult>().also { recognitions += it }.await()
        }

        override suspend fun speak(text: String): SpeechResult {
            spoken += text
            return CompletableDeferred<SpeechResult>().also { speeches += it }.await()
        }
    }

    private object Silence : AudioSource {
        override suspend fun record(sink: AudioSink): RecordingResult = awaitCancellation()
    }

    private object NoHeadset : Headset {
        override val microphone = Silence

        override suspend fun open() = HeadsetResult.Unavailable

        override fun close() = Unit

        override suspend fun awaitClosed() = Unit
    }

    private object NoHome : HomeStore {
        override suspend fun read() = HomeResult.NotSaved

        override suspend fun save(home: Coordinates): SaveResult = error("unused")
    }

    private object NoNavigation : Navigation {
        override suspend fun navigate(target: NavigationTarget): ActionResult = error("unused")
    }

    private object NoPlayback : Playback {
        override fun notePlaying() = Unit

        override suspend fun control(action: PlaybackAction): ActionResult = error("unused")

        override suspend fun nowPlaying(): PlaybackReading = error("unused")
    }

    private object NoMusic : Music {
        override val available = false

        override suspend fun play(name: String): ActionResult = error("unused")
    }

    private object NoBattery : Battery {
        override suspend fun read() = null
    }

    private object NoVolume : Volume {
        override suspend fun read(kind: SoundKind): StreamVolume? = null

        override suspend fun set(kind: SoundKind, level: Int): StreamVolume? = null
    }

    private object NoFlashlight : Flashlight {
        override suspend fun set(on: Boolean): Boolean? = null
    }

    private object NoDoNotDisturb : DoNotDisturb {
        override suspend fun read() = DoNotDisturbReading.NoAccess

        override suspend fun set(on: Boolean) = DoNotDisturbOutcome.NO_ACCESS
    }
}
