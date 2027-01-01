package app.kusz.offka.core.turn

import app.kusz.offka.core.interpret.Destination
import app.kusz.offka.core.answer.formatDecimal
import app.kusz.offka.core.answer.isTiny
import app.kusz.offka.core.answer.monthName
import app.kusz.offka.core.answer.weekdayName
import app.kusz.offka.core.options.OptionsText
import app.kusz.offka.core.port.DoNotDisturbOutcome
import app.kusz.offka.core.port.FailureReason
import app.kusz.offka.core.port.PlaybackAction
import app.kusz.offka.core.port.RecognitionResult
import app.kusz.offka.core.port.SendResult
import app.kusz.offka.core.port.SoundKind

/** Shown until listening begins. The panel shows it also before it has reported anything. */
const val STARTING_TEXT = "Przygotowuję słuchanie…"

/** The main Polish text shown for this state. */
val TurnState.displayText: String
    get() = when (this) {
        TurnState.Idle -> "Naciśnij, aby mówić."
        is TurnState.PermissionMissing -> PERMISSION_MISSING_TEXT
        is TurnState.InSession -> when (phase) {
            Phase.STARTING -> STARTING_TEXT
            Phase.LISTENING -> "Słucham"
            Phase.PROCESSING -> "Rozpoznaję…"
            Phase.ACTING -> "Wykonuję…"
            Phase.SPEAKING -> answer?.text.orEmpty()
        }
        is TurnState.Ended -> answer.text
    }

/** The smaller Polish lines under [displayText]. */
val TurnState.details: List<String>
    get() = details(includePartial = true)

private fun TurnState.details(includePartial: Boolean): List<String> =
    when (this) {
        TurnState.Idle, is TurnState.PermissionMissing -> emptyList()
        is TurnState.InSession ->
            listOfNotNull(
                partial.takeIf { includePartial && phase == Phase.LISTENING },
                answer?.text.takeIf { phase != Phase.SPEAKING },
                heard?.displayText,
                phoneNotice?.text.takeIf { phase == Phase.SPEAKING },
                note?.text,
            ) + answer.examples.takeIf { phase == Phase.SPEAKING }.orEmpty()
        is TurnState.Ended -> listOfNotNull(
            heard?.displayText,
            phoneNotice?.text,
            if (answer == Answer.PlayingDone && note == SpeechNote.VOICE_MISSING) PLAYING_VOICE_MISSING_TEXT
            else note?.text,
        ) + answer.examples
    }

/** Everything the car's screen shows for this state, in lines. Never empty, or AARE would show nothing. */
val TurnState.carText: String
    get() = when (this) {
        TurnState.Idle -> "Naciśnij przycisk głosowy, żeby zacząć."
        else -> (listOf(displayText) + details(includePartial = false)).joinToString("\n")
    }

/** The Polish text of this answer, the same aloud and on the screen. */
val Answer.text: String
    get() = when (this) {
        Answer.AskToRepeat -> "Nie rozumiem. Powiedz to jeszcze raz."
        Answer.ChatPrompt -> "O co mam zapytać?"
        is Answer.Chat -> wording
        Answer.ChatFailed -> "Nie udało się uzyskać odpowiedzi."
        Answer.NotUnderstood -> "Nie rozumiem. Kończę."
        Answer.SayAgain -> "Powiedz jeszcze raz."
        is Answer.Navigating -> "Otwieram w Veli trasę ${destination.phrase}."
        is Answer.NavigatingInCar -> when (destination) {
            Destination.Home -> "Otwieram trasę ${destination.phrase}. Dotknij przycisku Jedź na ekranie samochodu."
            is Destination.Place ->
                "Szukam trasy ${destination.phrase}. Wybierz miejsce i dotknij przycisku Jedź na ekranie samochodu."
        }
        is Answer.NavigationFailed -> when (reason) {
            FailureReason.APP_MISSING ->
                "Nie udało się uruchomić nawigacji, bo brakuje aplikacji Vela. Zainstaluj ją lub włącz."
            FailureReason.REFUSED -> "Nie udało się uruchomić nawigacji, bo Vela odrzuciła polecenie."
            FailureReason.NOT_CAR_ASSISTANT ->
                "Nie udało się uruchomić nawigacji, bo OFFKA nie jest wybranym asystentem w AARE."
            FailureReason.CAR_REFUSED ->
                "Nie udało się uruchomić nawigacji, bo AARE odrzuciło polecenie. " +
                    "Sprawdź w AARE aplikację do nawigacji."
            FailureReason.CAR_SILENT -> "Nie udało się uruchomić nawigacji, bo AARE nie odpowiada."
            // Not from navigation.
            FailureReason.NO_NOTIFICATION_ACCESS,
            FailureReason.NOTHING_PLAYING,
            FailureReason.NOT_SUPPORTED,
            FailureReason.NOT_RESUMED,
            FailureReason.NOT_STARTED,
            FailureReason.NO_CONTACTS,
            FailureReason.NO_PHONE,
            FailureReason.CONTACTS_UNREADABLE,
            FailureReason.APPS_UNREADABLE,
            FailureReason.NOT_IN_CAR,
            -> "Nie udało się uruchomić nawigacji."
        }
        is Answer.PlaybackDone -> when (action) {
            PlaybackAction.PAUSE -> "Pauza."
            PlaybackAction.RESUME -> "Wznawiam."
            PlaybackAction.NEXT -> "Następny."
            PlaybackAction.PREVIOUS -> "Poprzedni."
        }
        is Answer.PlaybackFailed -> when (reason) {
            FailureReason.NO_NOTIFICATION_ACCESS -> NO_NOTIFICATION_ACCESS_TEXT
            FailureReason.NOTHING_PLAYING -> "Nic teraz nie gra."
            FailureReason.NOT_SUPPORTED -> "Ta aplikacja nie obsługuje tego polecenia."
            FailureReason.NOT_RESUMED -> "Nie udało się wznowić odtwarzania."
            // Not from playback.
            FailureReason.APP_MISSING,
            FailureReason.REFUSED,
            FailureReason.NOT_CAR_ASSISTANT,
            FailureReason.CAR_REFUSED,
            FailureReason.CAR_SILENT,
            FailureReason.NOT_STARTED,
            FailureReason.NO_CONTACTS,
            FailureReason.NO_PHONE,
            FailureReason.CONTACTS_UNREADABLE,
            FailureReason.APPS_UNREADABLE,
            FailureReason.NOT_IN_CAR,
            -> "Nie udało się sterować odtwarzaniem."
        }
        is Answer.Playing -> when {
            artistOnly -> artist?.let { "$it." } ?: "Wykonawcy nie znam."
            title != null && artist != null -> "$title, $artist."
            title != null -> "$title. Wykonawcy nie znam."
            artist != null -> "$artist."
            else -> "Odtwarzacz nie podaje tytułu."
        }
        Answer.PlayingDone -> "Muzyka gra dalej."
        Answer.MusicPlaying -> "Gram."
        Answer.NotPlaying -> "Nie gram."
        is Answer.MusicFailed -> when (reason) {
            FailureReason.APP_MISSING -> "Nie ma aplikacji ArchiveTune."
            FailureReason.NO_NOTIFICATION_ACCESS -> NO_NOTIFICATION_ACCESS_TEXT
            FailureReason.NOT_STARTED ->
                "ArchiveTune nie zaczęło grać. Może nic nie znalazło albo nie ma internetu."
            // Not from requested music.
            FailureReason.REFUSED,
            FailureReason.NOT_CAR_ASSISTANT,
            FailureReason.CAR_REFUSED,
            FailureReason.CAR_SILENT,
            FailureReason.NOTHING_PLAYING,
            FailureReason.NOT_SUPPORTED,
            FailureReason.NOT_RESUMED,
            FailureReason.NO_CONTACTS,
            FailureReason.NO_PHONE,
            FailureReason.CONTACTS_UNREADABLE,
            FailureReason.APPS_UNREADABLE,
            FailureReason.NOT_IN_CAR,
            -> "Nie udało się włączyć muzyki."
        }
        is Answer.Ask -> question.text
        is Answer.Calling -> "Dzwonię: $name."
        Answer.NotCalling -> "Nie dzwonię."
        Answer.CallBackOff -> OptionsText.OFF_CALLBACK
        is Answer.FunctionOff -> feature.text
        Answer.OptionsUnreadable -> OptionsText.UNREADABLE_REFUSAL
        Answer.CallBackNoLog -> "Oddzwanianie nie działa, bo OFFKA nie ma uprawnienia do rejestru połączeń."
        Answer.CallBackUnreadable -> "Nie udało się odczytać połączeń."
        Answer.NoCallBacks -> "W ostatnim tygodniu nie ma nieodebranych połączeń."
        is Answer.CallBackHidden -> hiddenCallBackText(latest, now)
        is Answer.CallBackNoPhone -> listOfNotNull(news?.newsText, NO_CALL_PHONE_TEXT).joinToString(" ")
        Answer.NoSuchContact -> "Nie mam takiego kontaktu."
        Answer.ContactWithoutNumber -> "Ten kontakt nie ma numeru."
        is Answer.CallFailed -> when (reason) {
            FailureReason.NO_CONTACTS ->
                "Dzwonienie jest wyłączone, bo OFFKA nie ma uprawnienia do kontaktów."
            FailureReason.NO_PHONE ->
                "Dzwonienie jest wyłączone, bo OFFKA nie ma uprawnienia do telefonu."
            FailureReason.CONTACTS_UNREADABLE -> "Nie udało się odczytać kontaktów."
            FailureReason.REFUSED -> CALL_FAILED_TEXT
            // Not from calls.
            FailureReason.APP_MISSING,
            FailureReason.NOT_CAR_ASSISTANT,
            FailureReason.CAR_REFUSED,
            FailureReason.CAR_SILENT,
            FailureReason.NO_NOTIFICATION_ACCESS,
            FailureReason.NOTHING_PLAYING,
            FailureReason.NOT_SUPPORTED,
            FailureReason.NOT_RESUMED,
            FailureReason.NOT_STARTED,
            FailureReason.APPS_UNREADABLE,
            FailureReason.NOT_IN_CAR,
            -> CALL_FAILED_TEXT
        }
        is Answer.MessageFailed -> when (problem) {
            MessageProblem.NO_ACCESS -> NO_REPLY_ACCESS
            MessageProblem.EMPTY -> "Nie ma wiadomości, na którą mogę odpisać."
            MessageProblem.ONLY_GROUPS -> "Czekają tylko wiadomości z grup. Podaj nazwę grupy."
            MessageProblem.NO_MATCH -> "Nie ma wiadomości od tej osoby, na którą mogę odpisać."
            MessageProblem.GROUP_NAME -> "Podaj nazwę grupy."
            MessageProblem.NO_GROUP -> "Nie ma takiej grupy, na którą mogę odpisać."
            MessageProblem.NO_PERMISSION -> "Wiadomości są wyłączone, bo OFFKA nie ma uprawnienia do SMS-ów."
            MessageProblem.NO_SIM -> NO_SIM_TEXT
            MessageProblem.NO_CONTACTS -> "Wiadomości są wyłączone, bo OFFKA nie ma uprawnienia do kontaktów."
            MessageProblem.CONTACTS_UNREADABLE -> "Nie udało się odczytać kontaktów."
        }
        is Answer.Notification -> wording
        Answer.NotSending -> "Nie wysyłam."
        is Answer.SendingEnded -> when (result) {
            SendResult.DraftOpened -> "Otwieram WhatsApp. Sprawdź i naciśnij Wyślij."
            SendResult.DraftFailure.LOCKED -> "Na WhatsApp potrzebny jest odblokowany telefon."
            SendResult.DraftFailure.MISSING -> "Nie ma aplikacji WhatsApp."
            SendResult.DraftFailure.OVERLAY ->
                "Nie mogę otworzyć WhatsApp, bo OFFKA nie ma zgody na wyświetlanie nad innymi aplikacjami."
            SendResult.DraftFailure.INVALID_NUMBER -> "Ten numer nie działa w WhatsApp."
            SendResult.DraftFailure.FAILED -> "Nie udało się otworzyć WhatsApp."
            is SendResult.Passed -> "Przekazane do ${result.app}."
            SendResult.Gone -> "Tej wiadomości już nie ma w powiadomieniach, więc nie mogę odpisać."
            SendResult.ReplyFailed -> "Nie udało się odpisać."
            SendResult.ReplyUnknown -> "Nie wiem, czy odpowiedź została przekazana. Sprawdź w aplikacji wiadomości."
            SendResult.NoAccess -> NO_REPLY_ACCESS
            is SendResult.Sent -> "Wysłane."
            SendResult.NoNetwork -> "Nie udało się wysłać SMS-a, bo nie ma zasięgu."
            SendResult.Refused -> SENDING_FAILED_TEXT
            SendResult.NoSimChosen -> NO_SIM_TEXT
            SendResult.Unknown -> "Nie wiem, czy SMS wyszedł. Sprawdź w aplikacji wiadomości."
            SendResult.NotAllowed -> "Nie udało się wysłać SMS-a, bo OFFKA nie ma uprawnienia do SMS-ów."
        }
        Answer.NotPreparing -> "Nie przygotowuję wiadomości."
        is Answer.OpeningApp -> "Otwieram: $name."
        is Answer.OtherAppOpened -> "Otworzyła się inna aplikacja: $name."
        Answer.UnknownAppOpened -> "Nie wiem, która aplikacja się otworzyła."
        Answer.NotOpening -> "Nie otwieram."
        Answer.NoSuchApp -> "Nie mam takiej aplikacji."
        is Answer.AppNotInCar -> "Aplikacja $name nie otwiera się na ekranie samochodu."
        is Answer.OpeningFailed -> when (reason) {
            FailureReason.NOT_CAR_ASSISTANT ->
                "Nie udało się otworzyć aplikacji, bo OFFKA nie jest wybranym asystentem w AARE."
            FailureReason.CAR_REFUSED -> "Nie udało się otworzyć aplikacji, bo AARE odrzuciło polecenie."
            FailureReason.CAR_SILENT -> "Nie udało się otworzyć aplikacji, bo AARE nie odpowiada."
            FailureReason.REFUSED, FailureReason.APPS_UNREADABLE -> OPENING_FAILED_TEXT
            // Not from opening apps, or with an answer of its own.
            FailureReason.APP_MISSING,
            FailureReason.NO_NOTIFICATION_ACCESS,
            FailureReason.NOTHING_PLAYING,
            FailureReason.NOT_SUPPORTED,
            FailureReason.NOT_RESUMED,
            FailureReason.NOT_STARTED,
            FailureReason.NO_CONTACTS,
            FailureReason.NO_PHONE,
            FailureReason.CONTACTS_UNREADABLE,
            FailureReason.NOT_IN_CAR,
            -> OPENING_FAILED_TEXT
        }
        is Answer.EventAdded -> event.text
        Answer.NotAdding -> "Nie dodaję."
        Answer.CannotRepeat -> "Nie umiem dodawać powtarzanych wydarzeń."
        Answer.HourPassed -> "Ta godzina już minęła."
        is Answer.ReminderSet -> "Przypomnę ${news.text}."
        Answer.NotReminding -> "Nie ustawiam przypomnienia."
        Answer.CannotRepeatSo -> "Umiem powtarzać codziennie, co tydzień, co miesiąc i co roku."
        is Answer.CalendarFailed -> problem.text
        is Answer.Plan -> plan.text
        is Answer.SettingClock -> "Ustawiam ${news.text}."
        Answer.NotSetting -> "Nic nie ustawiam."
        Answer.TimerTooLong -> "Minutnik może trwać najwyżej dobę."
        Answer.TimerTooShort -> "Minutnik musi trwać co najmniej sekundę."
        Answer.ClockNotCancelled -> "Budzików i minutników nie odwołuję. Zrobisz to w aplikacji zegara."
        Answer.AlarmTooFar -> "Budzik mogę ustawić tylko na najbliższą dobę."
        is Answer.ClockFailed -> clockProblemText(kind, problem)
        is Answer.Capabilities -> capabilitiesText(kinds)
        is Answer.Time -> "Jest $hour:${minute.toString().padStart(2, '0')}."
        is Answer.Date ->
            "${capitalized(weekdayName(date.dayOfWeek))}, ${date.dayOfMonth} ${monthName(date.monthValue)} ${date.year}."
        is Answer.Weekday -> "${capitalized(weekdayName(day))}."
        is Answer.Battery -> "${reading.percent} procent." + if (reading.charging) " Ładuje się." else ""
        Answer.BatteryUnreadable -> "Nie udało się odczytać baterii."
        is Answer.Calculated -> if (isTiny(value)) "Mniej niż 0,01." else (if (rounded) "Około " else "") + formatDecimal(value) + "."
        Answer.CannotDivideByZero -> "Nie da się dzielić przez zero."
        Answer.CannotConvert -> "Nie da się tego przeliczyć."
        is Answer.VolumeAt -> when (kind) {
            SoundKind.MUSIC -> "Muzyka na $percent procent."
            SoundKind.ASSISTANT -> "Mówię na $percent procent."
        }
        is Answer.VolumeAtLimit -> when (kind) {
            SoundKind.MUSIC -> if (loud) "Muzyka jest już najgłośniej." else "Muzyka jest już najciszej."
            SoundKind.ASSISTANT -> if (loud) "Mówię już najgłośniej." else "Mówię już najciszej."
        }
        Answer.VolumeFailed -> "Nie udało się zmienić głośności."
        is Answer.Flashlight -> if (on) "Latarka włączona." else "Latarka wyłączona."
        is Answer.FlashlightFailed -> if (on) "Nie udało się włączyć latarki." else "Nie udało się wyłączyć latarki."
        is Answer.DoNotDisturb -> when (outcome) {
            DoNotDisturbOutcome.ENABLED -> "Nie przeszkadzać włączone."
            DoNotDisturbOutcome.DISABLED -> "Nie przeszkadzać wyłączone."
            DoNotDisturbOutcome.ALREADY_OFF -> "Nie przeszkadzać jest wyłączone."
            DoNotDisturbOutcome.USER_CONTROLLED -> "Ten tryb włączono na telefonie, więc nie mogę go wyłączyć."
            DoNotDisturbOutcome.NO_ACCESS ->
                "Nie przeszkadzać jest wyłączone w OFFKA, bo nie ma on dostępu do powiadomień."
            DoNotDisturbOutcome.FAILED ->
                if (on) "Nie udało się włączyć nie przeszkadzać." else "Nie udało się wyłączyć nie przeszkadzać."
        }
        Answer.NeedsUnlock -> "Telefon jest zablokowany. Odblokuj go i powtórz polecenie."
        Answer.HomeNotSaved -> "Nie mam zapisanego adresu domu. Zapisz go w aplikacji OFFKA, na ekranie Dom."
        Answer.HomeUnreadable ->
            "Nie udało się odczytać zapisanego domu. Zapisz go ponownie w aplikacji OFFKA, na ekranie Dom."
        Answer.CarMicrophoneSilent -> "Mikrofon samochodu nie odpowiada. Naciśnij przycisk jeszcze raz."
        Answer.HeadsetMicrophoneSilent -> "Mikrofon słuchawek nie działa. Spróbuj jeszcze raz."
        is Answer.Fault -> reason.faultText
        Answer.SoundInUse -> "Dźwięk jest zajęty przez rozmowę lub inną aplikację."
        Answer.Cancelled -> "Przerwano."
        Answer.CancelledWhileAdding -> "Przerwano. Wydarzenie mogło już zostać dodane."
        Answer.CancelledWhileReminding -> "Przerwano. Przypomnienie mogło już zostać ustawione."
    }

/** This answer as said aloud, after the notice that the phone's sound is used if that is due. */
internal fun Answer.spokenText(phoneNotice: PhoneNotice?): String =
    if (phoneNotice != null) "${phoneNotice.text} $text" else text

/** The Polish label of the button for this action. */
val TurnAction.label: String
    get() = when (this) {
        TurnAction.LISTEN -> "Mów"
        TurnAction.LISTEN_AGAIN -> "Słuchaj ponownie"
        TurnAction.CANCEL -> "Przerwij"
        TurnAction.OPEN_APP_SETTINGS -> "Otwórz ustawienia aplikacji"
    }

private val Destination.phrase: String
    get() = when (this) {
        Destination.Home -> "do domu"
        is Destination.Place -> "$preposition $name"
    }

private val RecognitionResult.Recognized.displayText get() = "Usłyszano: $text"

private val PhoneNotice.text: String
    get() = when (this) {
        PhoneNotice.CAR -> "Mikrofon samochodu nie działa, dlatego słucham przez telefon."
        PhoneNotice.HEADSET_NOT_ALLOWED ->
            "Mikrofon słuchawek jest wyłączony, bo OFFKA nie ma uprawnienia do urządzeń w pobliżu. " +
                "Słucham przez telefon."
    }

private val SpeechNote.text: String
    get() = when (this) {
        SpeechNote.VOICE_MISSING -> "Brakuje polskiego głosu, dlatego odpowiedź jest tylko na ekranie."
        SpeechNote.SPEECH_FAILED -> "Nie udało się odczytać odpowiedzi na głos."
    }

private val RecognitionResult.faultText: String
    get() = when (this) {
        RecognitionResult.PermissionMissing -> PERMISSION_MISSING_TEXT
        RecognitionResult.MicrophoneUnavailable -> "Mikrofon jest niedostępny."
        RecognitionResult.RecognizerMissing ->
            "Brakuje aplikacji Marmalade STT, która rozpoznaje mowę. Zainstaluj ją lub włącz."
        RecognitionResult.PolishMissing ->
            "Brakuje polskiego silnika rozpoznawania mowy. Zainstaluj go w aplikacji Marmalade STT."
        is RecognitionResult.Recognized,
        RecognitionResult.NothingHeard,
        RecognitionResult.Stopped,
        RecognitionResult.Failed,
        ->
            "Nie udało się rozpoznać mowy."
    }

private const val CALL_FAILED_TEXT = "Nie udało się zadzwonić."
private const val NO_CALL_PHONE_TEXT = "Nie mogę oddzwonić, bo OFFKA nie ma uprawnienia do telefonu."
private const val NO_SIM_TEXT = "Wybierz w ustawieniach telefonu kartę SIM do SMS-ów."
private const val SENDING_FAILED_TEXT = "Nie udało się wysłać SMS-a."
private const val OPENING_FAILED_TEXT = "Nie udało się otworzyć aplikacji."
private const val NO_NOTIFICATION_ACCESS_TEXT =
    "OFFKA nie ma dostępu do powiadomień, a bez niego nie steruje odtwarzaniem. Sprawdź ekran Gotowość."
private const val PLAYING_VOICE_MISSING_TEXT =
    "Brakuje polskiego głosu, dlatego odpowiedzi nie można usłyszeć."
private const val PERMISSION_MISSING_TEXT =
    "OFFKA potrzebuje dostępu do mikrofonu, żeby rozpoznać, co mówisz. Zezwól na mikrofon w ustawieniach aplikacji."

private fun capitalized(text: String): String = text.replaceFirstChar { it.uppercaseChar() }
