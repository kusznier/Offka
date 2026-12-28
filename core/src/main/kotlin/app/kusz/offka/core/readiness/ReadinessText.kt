package app.kusz.offka.core.readiness

import app.kusz.offka.core.port.CheckResult
import app.kusz.offka.core.port.MissingPermission
import app.kusz.offka.core.port.ReadinessItem

/** The Polish texts of the "Gotowość" screen that never change. */
object ReadinessText {
    /** Also the label of the button that opens the screen. */
    const val TITLE = "Gotowość"

    /** AARE tells nobody which navigation app it will use. */
    const val CHECK_YOURSELF =
        "Sprawdź w samochodzie: AARE używa ostatnio otwartej nawigacji. " +
            "Otwórz raz Velę z listy aplikacji AARE."

    /**
     * Marmalade tells nobody which engine is chosen, so this is advice only, never a problem. It names where to look,
     * for when Marmalade has no screen to open.
     */
    const val MARMALADE_ADVICE =
        "W Marmalade STT, na karcie Silniki, wybierz Cohere Transcribe 2 Nano lub Canary 1B v2 " +
            "i ustaw w nim język polski. Jeśli go nie ma, najpierw go pobierz. " +
            "W sekcji Advanced włącz „Keep the engine loaded after use”, " +
            "aby silnik pozostał załadowany po użyciu i OFFKA szybciej zaczynał słuchać."
}

/** One item as it is shown. */
data class ReadinessLine(
    val item: ReadinessItem,
    val title: String,
    val text: String,
    /** The screen where the user can fix it, if there is one. */
    val fix: ReadinessFix?,
    /** What helps beyond the check, shown under the text. Never a problem. */
    val advice: String? = null,
)

/** The screens where problems are fixed. */
enum class ReadinessFix(val label: String) {
    ASSISTANT_SETTINGS("Otwórz ustawienia asystenta"),
    APP_SETTINGS("Otwórz ustawienia aplikacji"),
    SPEECH_SETTINGS("Otwórz ustawienia mowy"),
    NOTIFICATION_ACCESS("Otwórz dostęp do powiadomień"),
    DISPLAY_OVER_APPS("Otwórz zgodę na wyświetlanie"),
    MARMALADE("Otwórz Marmalade STT"),
    HOME("Otwórz ekran Dom"),
    AARE("Otwórz AARE"),
    OPTIONS("Otwórz Opcje"),
}

/** Every item, with what needs the user's attention first. */
val ReadinessState.lines: List<ReadinessLine>
    get() = results.entries.sortedBy { (_, result) -> result.order }.map { (item, result) -> line(item, result) }

/**
 * Whether something surely does not work as it should. Not what the user turned off, and not what could not be checked,
 * about which it would be a guess.
 */
val ReadinessState.hasProblem: Boolean
    get() = results.values.any { it.order == PROBLEM }

private const val PROBLEM = 0

private val CheckResult?.order
    get() = when (this) {
        CheckResult.APP_MISSING, CheckResult.NOT_SET_UP, CheckResult.OTHER_APP_USED -> PROBLEM
        CheckResult.NOT_CHECKED -> 1
        null -> 2
        CheckResult.OFF, CheckResult.OPTIONAL_APP_MISSING, is CheckResult.Missing -> 3
        CheckResult.READY -> 4
    }

private fun line(item: ReadinessItem, result: CheckResult?): ReadinessLine =
    plainLine(item, result).copy(advice = advice(item, result))

/** Whenever Marmalade is installed, whatever its check returned: it cannot tell which engine is chosen. */
private fun advice(item: ReadinessItem, result: CheckResult?): String? {
    val installed = result == CheckResult.READY || result == CheckResult.NOT_SET_UP || result == CheckResult.NOT_CHECKED
    return ReadinessText.MARMALADE_ADVICE.takeIf { item == ReadinessItem.RECOGNITION && installed }
}

private fun plainLine(item: ReadinessItem, result: CheckResult?): ReadinessLine {
    val problem = problem(item, result)
    return when (result) {
        null -> ReadinessLine(item, item.title, "Sprawdzam…", fix = null)
        // Marmalade's engine is chosen there, so it opens also when ready.
        CheckResult.READY -> ReadinessLine(
            item,
            item.title,
            "Gotowe",
            fix = ReadinessFix.MARMALADE.takeIf { item == ReadinessItem.RECOGNITION },
        )
        CheckResult.OPTIONAL_APP_MISSING ->
            ReadinessLine(item, item.title, "Wyłączone. Brakuje aplikacji ${item.title}.", fix = null)
        CheckResult.OFF -> ReadinessLine(item, item.title, "Wyłączone w opcjach.", fix = ReadinessFix.OPTIONS)
        is CheckResult.Missing -> ReadinessLine(
            item,
            item.title,
            "Wyłączone. ${result.permission.text}",
            fix = result.permission.fix,
        )
        CheckResult.NOT_SET_UP -> ReadinessLine(item, item.title, "${problem.effect} ${problem.advice}", problem.fix)
        CheckResult.APP_MISSING, CheckResult.OTHER_APP_USED ->
            ReadinessLine(item, item.title, "${problem.effect} ${problem.advice}", problem.fix)
        // Without the effect: saying that something does not work would be a guess.
        CheckResult.NOT_CHECKED ->
            ReadinessLine(item, item.title, "Nie udało się sprawdzić. ${problem.advice}", problem.fix)
    }
}

private val MissingPermission.text: String
    get() = when (this) {
        MissingPermission.CONTACTS -> "Brakuje uprawnienia do kontaktów."
        MissingPermission.PHONE -> "Brakuje uprawnienia do telefonu."
        MissingPermission.BLUETOOTH_CONNECT -> "Brakuje uprawnienia do urządzeń w pobliżu."
        MissingPermission.NOTIFICATIONS -> "Brakuje dostępu do powiadomień."
        MissingPermission.CALENDAR -> "Brakuje uprawnienia do kalendarza."
        MissingPermission.CALL_LOG -> "Brakuje uprawnienia do rejestru połączeń."
        MissingPermission.SEND_SMS -> "Brakuje uprawnienia do SMS-ów."
    }

private val MissingPermission.fix: ReadinessFix
    get() = when (this) {
        MissingPermission.CONTACTS,
        MissingPermission.PHONE,
        MissingPermission.BLUETOOTH_CONNECT,
        MissingPermission.CALENDAR,
        MissingPermission.CALL_LOG,
        MissingPermission.SEND_SMS,
        -> ReadinessFix.APP_SETTINGS
        MissingPermission.NOTIFICATIONS -> ReadinessFix.NOTIFICATION_ACCESS
    }

private val ReadinessItem.title: String
    get() = when (this) {
        ReadinessItem.ASSISTANT -> "Asystent cyfrowy"
        ReadinessItem.MICROPHONE -> "Mikrofon"
        ReadinessItem.HEADSET -> "Słuchawki"
        ReadinessItem.RECOGNITION -> "Marmalade STT"
        ReadinessItem.VOICE -> "Polski głos"
        ReadinessItem.PLAYBACK -> "Dostęp do powiadomień"
        ReadinessItem.HOME -> "Dom"
        ReadinessItem.CALLS -> "Kontakty i telefon"
        ReadinessItem.CALL_BACK -> "Oddzwanianie"
        ReadinessItem.CALENDAR -> "Kalendarz"
        ReadinessItem.APPS -> "Otwieranie aplikacji"
        ReadinessItem.MESSAGES -> "Wiadomości"
        ReadinessItem.WHATSAPP -> "WhatsApp"
        ReadinessItem.CLOCK -> "Minutniki i budziki"
        ReadinessItem.VELA -> "Vela"
        ReadinessItem.ARCHIVETUNE -> "ArchiveTune"
        ReadinessItem.AARE -> "AARE"
    }

/** What stops working, how to fix it, and where. */
private class Problem(val effect: String, val advice: String, val fix: ReadinessFix? = null)

private fun problem(item: ReadinessItem, result: CheckResult?): Problem = when (item) {
    ReadinessItem.ASSISTANT -> Problem(
        "Gest asystenta nie uruchamia OFFKA.",
        "Wybierz OFFKA jako asystenta cyfrowego.",
        ReadinessFix.ASSISTANT_SETTINGS,
    )
    ReadinessItem.MICROPHONE -> Problem(
        "OFFKA nie słyszy poleceń.",
        "Zezwól na mikrofon w ustawieniach aplikacji.",
        ReadinessFix.APP_SETTINGS,
    )
    ReadinessItem.HEADSET ->
        if (result == CheckResult.OTHER_APP_USED) {
            Problem("Przycisk słuchawek uruchamia inną aplikację.", "Naciśnij go i wybierz OFFKA, Zawsze.")
        } else {
            Problem(
                "OFFKA nie słyszy przez słuchawki Bluetooth.",
                "Zezwól na urządzenia w pobliżu w ustawieniach aplikacji.",
                ReadinessFix.APP_SETTINGS,
            )
        }
    ReadinessItem.RECOGNITION ->
        if (result == CheckResult.APP_MISSING) {
            Problem("OFFKA nie rozpoznaje mowy.", "Zainstaluj lub włącz Marmalade STT.")
        } else {
            Problem(
                "OFFKA nie rozpoznaje polskiej mowy.",
                "W Marmalade STT, na karcie Silniki, pobierz silnik z językiem polskim.",
                ReadinessFix.MARMALADE,
            )
        }
    ReadinessItem.VOICE -> Problem(
        "Odpowiedzi są tylko na ekranie.",
        "Wybierz silnik mowy z polskim głosem.",
        ReadinessFix.SPEECH_SETTINGS,
    )
    ReadinessItem.PLAYBACK -> Problem(
        "Czytanie powiadomień, odpowiadanie na wiadomości, sterowanie odtwarzaniem, pytanie „co gra” i tryb Nie przeszkadzać nie działają.",
        "Zezwól OFFKA na dostęp do powiadomień.",
        ReadinessFix.NOTIFICATION_ACCESS,
    )
    ReadinessItem.HOME -> Problem(
        "„Prowadź do domu” nie działa.",
        "Zapisz dom na ekranie Dom.",
        ReadinessFix.HOME,
    )
    ReadinessItem.CALLS -> Problem(
        "Dzwonienie do kontaktów nie działa.",
        "Zezwól na kontakty i telefon w ustawieniach aplikacji.",
        ReadinessFix.APP_SETTINGS,
    )
    ReadinessItem.CALL_BACK -> Problem(
        "Oddzwanianie nie działa.",
        "Zezwól na rejestr połączeń w ustawieniach aplikacji.",
        ReadinessFix.APP_SETTINGS,
    )
    ReadinessItem.APPS -> Problem("Otwieranie aplikacji nie działa.", "Sprawdź ekran Opcje.", ReadinessFix.OPTIONS)
    ReadinessItem.WHATSAPP -> Problem(
        "Przygotowanie wiadomości w WhatsApp nie działa.",
        "Zezwól na kontakty w ustawieniach aplikacji.",
        ReadinessFix.APP_SETTINGS,
    )
    ReadinessItem.MESSAGES -> Problem(
        "Wysyłanie SMS-ów nie działa.",
        "Zezwól na SMS-y w ustawieniach aplikacji.",
        ReadinessFix.APP_SETTINGS,
    )
    ReadinessItem.CALENDAR -> Problem(
        "Dodawanie i czytanie wydarzeń nie działa.",
        "Zezwól na kalendarz w ustawieniach aplikacji.",
        ReadinessFix.APP_SETTINGS,
    )
    ReadinessItem.CLOCK ->
        if (result == CheckResult.APP_MISSING) {
            Problem("Ustawianie minutników i budzików nie działa.", "Zainstaluj lub włącz aplikację zegara.")
        } else {
            Problem(
                "Ustawianie minutników i budzików nie działa.",
                "Zezwól OFFKA na wyświetlanie nad innymi aplikacjami: znajdź OFFKA na liście, która się otworzy.",
                ReadinessFix.DISPLAY_OVER_APPS,
            )
        }
    ReadinessItem.VELA -> Problem("Nawigacja z telefonu nie działa.", "Zainstaluj lub włącz Velę.")
    ReadinessItem.ARCHIVETUNE -> Problem("Muzyka na życzenie nie działa.", "Zainstaluj ArchiveTune.")
    ReadinessItem.AARE ->
        if (result == CheckResult.APP_MISSING) {
            Problem("OFFKA nie działa w samochodzie.", "Zainstaluj lub włącz AARE.")
        } else {
            Problem(
                "Przycisk głosowy nie uruchamia OFFKA, a nawigacja w samochodzie nie działa.",
                "Wybierz OFFKA w ustawieniu AARE „Asystent głosowy”.",
                ReadinessFix.AARE,
            )
        }
}
