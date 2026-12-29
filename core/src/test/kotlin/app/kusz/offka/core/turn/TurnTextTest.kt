package app.kusz.offka.core.turn

import app.kusz.offka.core.interpret.Command
import app.kusz.offka.core.interpret.Destination
import app.kusz.offka.core.port.App
import app.kusz.offka.core.port.CallLogKind
import app.kusz.offka.core.port.FailureReason
import app.kusz.offka.core.port.PlaybackAction
import app.kusz.offka.core.port.RecognitionResult
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TurnTextTest {
    private val heard = RecognitionResult.Recognized("Prowadź do domu")
    private fun session(phase: Phase, answer: Answer? = null, note: SpeechNote? = null) =
        TurnState.InSession(SessionId(1), phase, answer, heard.takeIf { answer != null }, note)

    @Test
    fun `without a Session the main screen names its button`() {
        assertEquals("Naciśnij, aby mówić.", TurnState.Idle.displayText)
        assertEquals(emptyList(), TurnState.Idle.details)
        assertEquals(listOf(TurnAction.LISTEN), TurnState.Idle.actions)
    }

    @Test
    fun `the first round shows only what is going on`() {
        assertEquals("Przygotowuję słuchanie…", session(Phase.STARTING).displayText)
        assertEquals("Słucham", session(Phase.LISTENING).displayText)
        assertEquals("Rozpoznaję…", session(Phase.PROCESSING).displayText)
        assertEquals(emptyList(), session(Phase.LISTENING).details)
    }

    @Test
    fun `an answer is followed by the recognized words`() {
        val state = session(Phase.SPEAKING, Answer.AskToRepeat)
        assertEquals("Nie rozumiem. Powiedz to jeszcze raz.", state.displayText)
        assertEquals(listOf("Usłyszano: Prowadź do domu"), state.details)
    }

    @Test
    fun `the examples of what OFFKA can do show only while it speaks`() {
        val answer = Answer.Capabilities(listOf(Capability.NAVIGATION))
        assertTrue("Nawigacja: „Prowadź do domu”" in session(Phase.SPEAKING, answer).details)
        assertFalse("Nawigacja: „Prowadź do domu”" in session(Phase.LISTENING, answer).details)
    }

    @Test
    fun `the request to repeat and its note stay while listening again`() {
        val state = session(Phase.LISTENING, Answer.AskToRepeat, SpeechNote.VOICE_MISSING)
        assertEquals("Słucham", state.displayText)
        assertEquals(
            listOf(
                "Nie rozumiem. Powiedz to jeszcze raz.",
                "Usłyszano: Prowadź do domu",
                "Brakuje polskiego głosu, dlatego odpowiedź jest tylko na ekranie.",
            ),
            state.details,
        )
    }

    @Test
    fun `the end shows the last answer`() {
        val state = TurnState.Ended(Answer.NotUnderstood, heard, SpeechNote.SPEECH_FAILED)
        assertEquals("Nie rozumiem. Kończę.", state.displayText)
        assertEquals(
            listOf("Usłyszano: Prowadź do domu", "Nie udało się odczytać odpowiedzi na głos."),
            state.details,
        )
    }

    @Test
    fun `missing permission is explained and leads to the settings`() {
        assertContains(TurnState.PermissionMissing(Screen.MAIN).displayText, "dostępu do mikrofonu")
        val settings = TurnAction.OPEN_APP_SETTINGS
        assertEquals(listOf(settings), TurnState.PermissionMissing(Screen.MAIN).actions)
        val askable = TurnState.PermissionMissing(Screen.MAIN, canAskAgain = true)
        assertEquals(listOf(TurnAction.LISTEN, settings), askable.actions)
        assertEquals(listOf(settings), askable.copy(screen = Screen.PANEL).actions)
    }

    @Test
    fun `each fault is named`() {
        assertContains(Answer.Fault(RecognitionResult.RecognizerMissing).text, "Brakuje aplikacji Marmalade STT")
        assertContains(Answer.Fault(RecognitionResult.PolishMissing).text, "Brakuje polskiego silnika")
        assertEquals("Mikrofon jest niedostępny.", Answer.Fault(RecognitionResult.MicrophoneUnavailable).text)
        assertEquals("Nie udało się rozpoznać mowy.", Answer.Fault(RecognitionResult.Failed).text)
        assertContains(Answer.SoundInUse.text, "zajęty przez rozmowę lub inną aplikację")
    }

    @Test
    fun `navigation answers say what is opened, or why nothing is`() {
        assertEquals("Wykonuję…", session(Phase.ACTING).displayText)
        assertEquals("Otwieram w Veli trasę do domu.", Answer.Navigating(Destination.Home).text)
        assertEquals(
            "Otwieram w Veli trasę na Dworzec Główny.",
            Answer.Navigating(Destination.Place("na", "Dworzec Główny")).text,
        )
        assertContains(Answer.NavigationFailed(FailureReason.APP_MISSING).text, "brakuje aplikacji Vela")
        assertContains(Answer.NavigationFailed(FailureReason.REFUSED).text, "Vela odrzuciła")
        assertEquals("Telefon jest zablokowany. Odblokuj go i powtórz polecenie.", Answer.NeedsUnlock.text)
        assertEquals(
            "Nie mam zapisanego adresu domu. Zapisz go w aplikacji OFFKA, na ekranie Dom.",
            Answer.HomeNotSaved.text,
        )
        assertEquals(
            "Nie udało się odczytać zapisanego domu. Zapisz go ponownie w aplikacji OFFKA, na ekranie Dom.",
            Answer.HomeUnreadable.text,
        )
    }

    @Test
    fun `navigation answers in the car name the button to tap, or the reason`() {
        assertEquals(
            "Otwieram trasę do domu. Dotknij przycisku Jedź na ekranie samochodu.",
            Answer.NavigatingInCar(Destination.Home).text,
        )
        assertEquals(
            "Szukam trasy do Krakowa. Wybierz miejsce i dotknij przycisku Jedź na ekranie samochodu.",
            Answer.NavigatingInCar(Destination.Place("do", "Krakowa")).text,
        )
        mapOf(
            FailureReason.NOT_CAR_ASSISTANT to "bo OFFKA nie jest wybranym asystentem w AARE.",
            FailureReason.CAR_REFUSED to "bo AARE odrzuciło polecenie. Sprawdź w AARE aplikację do nawigacji.",
            FailureReason.CAR_SILENT to "bo AARE nie odpowiada.",
        ).forEach { (reason, text) ->
            assertEquals("Nie udało się uruchomić nawigacji, $text", Answer.NavigationFailed(reason).text)
        }
    }

    @Test
    fun `playback answers name the command or the reason`() {
        assertEquals(
            listOf("Pauza.", "Wznawiam.", "Następny.", "Poprzedni."),
            PlaybackAction.entries.map { Answer.PlaybackDone(it).text },
        )
        mapOf(
            FailureReason.NO_NOTIFICATION_ACCESS to
                "OFFKA nie ma dostępu do powiadomień, a bez niego nie steruje odtwarzaniem. Sprawdź ekran Gotowość.",
            FailureReason.NOTHING_PLAYING to "Nic teraz nie gra.",
            FailureReason.NOT_SUPPORTED to "Ta aplikacja nie obsługuje tego polecenia.",
            FailureReason.NOT_RESUMED to "Nie udało się wznowić odtwarzania.",
        ).forEach { (reason, text) -> assertEquals(text, Answer.PlaybackFailed(reason).text) }
    }

    @Test
    fun `what is playing names the title and artist, or what is missing`() {
        assertEquals(
            "Dziwny jest ten świat, Czesław Niemen.",
            Answer.Playing("Dziwny jest ten świat", "Czesław Niemen").text,
        )
        assertEquals(
            "Dziwny jest ten świat. Wykonawcy nie znam.",
            Answer.Playing("Dziwny jest ten świat", null).text,
        )
        assertEquals("Czesław Niemen.", Answer.Playing(null, "Czesław Niemen").text)
        assertEquals("Odtwarzacz nie podaje tytułu.", Answer.Playing(null, null).text)
        assertEquals(
            "Czesław Niemen.",
            Answer.Playing("Dziwny jest ten świat", "Czesław Niemen", artistOnly = true).text,
        )
        assertEquals("Wykonawcy nie znam.", Answer.Playing("Dziwny jest ten świat", null, artistOnly = true).text)
        assertEquals("Wykonawcy nie znam.", Answer.Playing(null, null, artistOnly = true).text)
        assertEquals("Nic teraz nie gra.", Answer.PlaybackFailed(FailureReason.NOTHING_PLAYING).text)
        assertEquals("Muzyka gra dalej.", Answer.PlayingDone.text)
        val playing = Answer.Playing("Dziwny jest ten świat", "Czesław Niemen")
        assertFalse("Dziwny" in playing.toString() || "Niemen" in playing.toString(), playing.toString())
        val ended = TurnState.Ended(Answer.PlayingDone, RecognitionResult.Recognized("Co gra?"))
        assertEquals("Muzyka gra dalej.", ended.displayText)
        assertEquals("Muzyka gra dalej.\nUsłyszano: Co gra?", ended.carText)
        assertFalse("Dziwny" in ended.toString() || "Czesław" in ended.toString() || "Niemen" in ended.toString())
    }

    @Test
    fun `the end after what is playing keeps no metadata and says when the answer cannot be heard`() {
        val missing = TurnState.Ended(
            Answer.PlayingDone,
            RecognitionResult.Recognized("Co gra?"),
            SpeechNote.VOICE_MISSING,
        )
        assertEquals("Muzyka gra dalej.", missing.displayText)
        assertEquals(
            listOf(
                "Usłyszano: Co gra?",
                "Brakuje polskiego głosu, dlatego odpowiedzi nie można usłyszeć.",
            ),
            missing.details,
        )
        val failed = TurnState.Ended(
            Answer.PlayingDone,
            RecognitionResult.Recognized("Co gra?"),
            SpeechNote.SPEECH_FAILED,
        )
        assertEquals(
            listOf("Usłyszano: Co gra?", "Nie udało się odczytać odpowiedzi na głos."),
            failed.details,
        )
        val shown = listOf(missing.displayText, missing.carText, missing.toString()).joinToString("\n")
        assertFalse("tylko na ekranie" in shown, shown)
        assertFalse("Dziwny" in shown || "Czesław" in shown || "Niemen" in shown || "Spotify" in shown, shown)
    }

    @Test
    fun `answers about requested music say that it plays or why not`() {
        assertEquals("Gram.", Answer.MusicPlaying.text)
        assertEquals("Zagrać: Kult?", Answer.Ask(MusicQuestion.IsItMusic("Kult")).text)
        assertEquals("Powiedz jeszcze raz.", Answer.SayAgain.text)
        assertEquals("Nie gram.", Answer.NotPlaying.text)
        mapOf(
            FailureReason.APP_MISSING to "Nie ma aplikacji ArchiveTune.",
            FailureReason.NO_NOTIFICATION_ACCESS to
                Answer.PlaybackFailed(FailureReason.NO_NOTIFICATION_ACCESS).text,
            FailureReason.NOT_STARTED to
                "ArchiveTune nie zaczęło grać. Może nic nie znalazło albo nie ma internetu.",
        ).forEach { (reason, text) -> assertEquals(text, Answer.MusicFailed(reason).text) }
    }

    @Test
    fun `answers about apps name the app or the reason`() {
        assertEquals("Otwieram: Spotify.", Answer.OpeningApp("Spotify").text)
        assertEquals("Otworzyła się inna aplikacja: Mapy.", Answer.OtherAppOpened("Mapy").text)
        assertEquals("Aplikacja Vela nie otwiera się na ekranie samochodu.", Answer.AppNotInCar("Vela").text)
        assertEquals("Nie mam takiej aplikacji.", Answer.NoSuchApp.text)
        assertEquals("Nie otwieram.", Answer.NotOpening.text)
        assertEquals("Nie wiem, która aplikacja się otworzyła.", Answer.UnknownAppOpened.text)
        mapOf(
            FailureReason.REFUSED to ".",
            FailureReason.APPS_UNREADABLE to ".",
            FailureReason.NOT_CAR_ASSISTANT to ", bo OFFKA nie jest wybranym asystentem w AARE.",
            FailureReason.CAR_REFUSED to ", bo AARE odrzuciło polecenie.",
            FailureReason.CAR_SILENT to ", bo AARE nie odpowiada.",
        ).forEach { (reason, text) ->
            assertEquals("Nie udało się otworzyć aplikacji$text", Answer.OpeningFailed(reason).text)
        }
        listOf(Answer.OpeningApp("Vela"), Answer.OtherAppOpened("Vela"), Answer.AppNotInCar("Vela"))
            .forEach { assertFalse("Vela" in it.toString()) }
    }

    @Test
    fun `answers about calling back tell who and when, or why nobody can be called`() {
        val now = ZonedDateTime.of(2026, 12, 27, 15, 0, 0, 0, ZoneId.of("Europe/Warsaw"))
        fun at(day: Int, hour: Int, minute: Int) =
            ZonedDateTime.of(2026, 12, day, hour, minute, 0, 0, now.zone).toInstant()
        val today = at(27, 14, 20)
        fun news(kind: CallLogKind, count: Int, latest: java.time.Instant, caller: String) =
            CallBackNews(kind, count, latest, now, caller)

        assertEquals(
            "Nieodebrane od: Karola, dziś o 14:20. Oddzwonić?",
            CallBackQuestion.Confirm(news(CallLogKind.MISSED, 1, today, "Karola")).text,
        )
        assertEquals(
            "Odrzucone od: Karola, dziś o 14:20. Oddzwonić?",
            CallBackQuestion.Confirm(news(CallLogKind.REJECTED, 1, today, "Karola")).text,
        )
        assertEquals(
            "Nieodebrane 3 razy, ostatnio dziś o 14:20, od: Karola. Oddzwonić?",
            CallBackQuestion.Confirm(news(CallLogKind.MISSED, 3, today, "Karola")).text,
        )
        assertEquals(
            "Odrzucone 3 razy, ostatnio dziś o 14:20, od: Karola. Oddzwonić?",
            CallBackQuestion.Confirm(news(CallLogKind.REJECTED, 3, today, "Karola")).text,
        )
        assertEquals(
            "Nieodebrane od: Mama lub Tata, dziś o 14:20. Oddzwonić?",
            CallBackQuestion.Confirm(news(CallLogKind.MISSED, 1, today, "Mama lub Tata")).text,
        )
        assertEquals("Nieodebrane od: Karola, wczoraj o 9:05.", news(CallLogKind.MISSED, 1, at(26, 9, 5), "Karola").newsText)
        assertEquals(
            "Nieodebrane od: Karola, w piątek 25 grudnia o 14:20.",
            news(CallLogKind.MISSED, 1, at(25, 14, 20), "Karola").newsText,
        )
        assertEquals(
            "Dzwonił ktoś z ukrytego numeru, dziś o 14:20. Nie da się oddzwonić.",
            Answer.CallBackHidden(today, now).text,
        )
        assertEquals("Oddzwanianie jest wyłączone w opcjach OFFKA.", Answer.CallBackOff.text)
        assertEquals(
            "Oddzwanianie nie działa, bo OFFKA nie ma uprawnienia do rejestru połączeń.",
            Answer.CallBackNoLog.text,
        )
        assertEquals("Nie udało się odczytać połączeń.", Answer.CallBackUnreadable.text)
        assertEquals("W ostatnim tygodniu nie ma nieodebranych połączeń.", Answer.NoCallBacks.text)
        assertEquals(
            "Nie mogę oddzwonić, bo OFFKA nie ma uprawnienia do telefonu.",
            Answer.CallBackNoPhone().text,
        )
        assertEquals(
            "Nieodebrane od: Karola, dziś o 14:20. " +
                "Nie mogę oddzwonić, bo OFFKA nie ma uprawnienia do telefonu.",
            Answer.CallBackNoPhone(news(CallLogKind.MISSED, 1, today, "Karola")).text,
        )
        assertEquals("Dzwonię: Karola.", Answer.Calling("Karola").text)
        assertEquals("Nie dzwonię.", Answer.NotCalling.text)

        val hidden = news(CallLogKind.MISSED, 1, today, "Karola")
        listOf<Any>(
            hidden,
            CallBackQuestion.Confirm(hidden),
            CallBackRequest(Command.CallBack(), now),
            CallBackTarget("600100200", "Karola"),
            Answer.CallBackNoPhone(hidden),
        ).forEach { assertFalse("Karola" in it.toString() || "600" in it.toString(), it.toString()) }
    }

    @Test
    fun `apps are counted in the right form`() {
        fun question(count: Int) = AppQuestion.WhichOfManyApps(List(count) { App("$it", "$it") }).text
        assertEquals("Pasują 4 aplikacje. Powiedz pełną nazwę.", question(4))
        assertEquals("Pasuje 5 aplikacji. Powiedz pełną nazwę.", question(5))
        assertEquals("Pasuje 12 aplikacji. Powiedz pełną nazwę.", question(12))
        assertEquals("Pasują 23 aplikacje. Powiedz pełną nazwę.", question(23))
        fun namesakes(count: Int) = AppQuestion.WhichNamesake(List(count) { App("$it", "Zegar") }).text
        assertEquals("Są 2 aplikacje Zegar. Pierwsza czy druga?", namesakes(2))
        assertEquals("Są 3 aplikacje Zegar. Pierwsza, druga czy trzecia?", namesakes(3))
        assertEquals("Są 4 aplikacje Zegar. Pierwsza, druga czy trzecia?", namesakes(4))
        assertEquals("Jest 5 aplikacji Zegar. Pierwsza, druga czy trzecia?", namesakes(5))
    }

    @Test
    fun `a Session can be cancelled and an ended one started anew`() {
        Phase.entries.forEach { assertEquals(listOf(TurnAction.CANCEL), session(it).actions) }
        assertEquals(listOf(TurnAction.LISTEN_AGAIN), TurnState.Ended(Answer.Cancelled).actions)
    }

    @Test
    fun `the car shows everything in one text, which is never empty`() {
        assertEquals("Naciśnij przycisk głosowy, żeby zacząć.", TurnState.Idle.carText)
        assertContains(TurnState.PermissionMissing(Screen.MAIN).carText, "dostępu do mikrofonu")
        Phase.entries.forEach { assertFalse(session(it, Answer.AskToRepeat).carText.isBlank()) }
        assertEquals("Słucham", session(Phase.LISTENING).carText)
        val ended = TurnState.Ended(
            Answer.NavigatingInCar(Destination.Home), heard, screen = Screen.CAR, phoneNotice = PhoneNotice.CAR,
        )
        assertEquals(
            "Otwieram trasę do domu. Dotknij przycisku Jedź na ekranie samochodu.\n" +
                "Usłyszano: Prowadź do domu\n" +
                "Mikrofon samochodu nie działa, dlatego słucham przez telefon.",
            ended.carText,
        )
    }

    @Test
    fun `printing a state does not reveal the words`() {
        assertFalse("domu" in session(Phase.SPEAKING, Answer.AskToRepeat).toString())
        assertFalse("domu" in TurnState.Ended(Answer.NotUnderstood, heard).toString())
        val place = Answer.Navigating(Destination.Place("do", "Krakowa"))
        assertFalse("Krakowa" in TurnState.Ended(place).toString())
        val inCar = Answer.NavigatingInCar(Destination.Place("do", "Krakowa"))
        assertFalse("Krakowa" in TurnState.Ended(inCar).toString())
        val music = session(Phase.ACTING).copy(awaitedMusic = Command.PlayMusic("Kult"))
        assertFalse("Kult" in music.toString())
        assertFalse("Kult" in session(Phase.SPEAKING, Answer.Ask(MusicQuestion.IsItMusic("Kult"))).toString())
    }
}
