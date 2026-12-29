package app.kusz.offka.core.options

import app.kusz.offka.core.interpret.normalize

/** The Polish texts of the "Opcje" screen and its refusals. */
object OptionsText {
    const val WAKE = "Aktywacja głosem"
    const val TITLE = "Opcje"
    const val LOCK_SECTION = "Na zablokowanym telefonie"
    const val CAR_BYPASS = "W samochodzie działa mimo blokady"
    const val FUNCTIONS_SECTION = "Funkcje"
    const val CALLS = "Dzwonienie"
    const val CALLBACK = "Oddzwanianie"
    const val CALENDAR = "Kalendarz i przypomnienia"
    const val MUSIC = "Muzyka i odtwarzanie"
    const val APPS = "Otwieranie aplikacji"
    const val MESSAGES = "Wiadomości"
    const val NOTIFICATION_APPS = "Powiadomienia czytane na głos"
    const val NO_NOTIFICATION_APPS = "Brak aplikacji do wyboru."

    fun matchesNotificationApp(label: String, search: String) = normalize(search.trim()) in normalize(label)

    const val PANEL_GLANCE = "Panel po krótkiej odpowiedzi"
    const val ANSWERS = "Odpowiedzi"
    const val SPEAK = "Mów"
    const val SCREEN_ONLY = "Tylko na ekranie"
    const val START_SOUND = "Dźwięk startowy"
    const val SOUND_AFTER_ANSWER = "Dźwięk startowy po odpowiedzi"

    const val SAVE_FAILED = "Nie udało się zapisać."
    const val LOST = "Zapisane opcje zostały utracone. Zmień dowolną opcję, aby zapisać je ponownie."

    const val OFF_CALLS = "Dzwonienie jest wyłączone w opcjach OFFKA."
    const val OFF_CALLBACK = "Oddzwanianie jest wyłączone w opcjach OFFKA."
    const val OFF_CALENDAR = "Kalendarz i przypomnienia są wyłączone w opcjach OFFKA."
    const val OFF_MUSIC = "Muzyka i odtwarzanie są wyłączone w opcjach OFFKA."
    const val OFF_APPS = "Otwieranie aplikacji jest wyłączone w opcjach OFFKA."
    const val OFF_MESSAGES = "Wiadomości są wyłączone. Włącz je na ekranie Gotowość."

    const val UNREADABLE_REFUSAL =
        "Nie udało się odczytać opcji. Odblokuj telefon i sprawdź ekran Opcje."
}
