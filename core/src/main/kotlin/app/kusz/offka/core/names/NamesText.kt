package app.kusz.offka.core.names

import app.kusz.offka.core.interpret.normalize
import app.kusz.offka.core.port.App
import app.kusz.offka.core.port.AppName
import app.kusz.offka.core.port.RememberedName

/** The Polish texts of the "Nazwy kontaktów i aplikacji" screen that never change. */
object NamesText {
    /** Also the label of the button that opens the screen. */
    const val TITLE = "Nazwy kontaktów i aplikacji"
    const val HINT =
        "Gdy OFFKA zapyta, do kogo zadzwonić, zapamiętuje Twój wybór pod nazwą, której użyto. " +
            "Tak samo zapamiętuje nazwę aplikacji, gdy potwierdzisz, że o nią chodzi. " +
            "Możesz też dodać nazwę tutaj."
    const val NAME_LABEL = "Nazwa, np. Karo lub audiobooki"
    const val CHOOSE_CONTACT = "Wybierz kontakt"
    const val CHOOSE_APP = "Wybierz aplikację"
    const val FILTER_LABEL = "Szukaj aplikacji"
    const val READING_APPS = "Wczytuję listę aplikacji…"
    const val NO_APP_FITS = "Żadna aplikacja nie pasuje."
    const val CONTACTS = "Kontakty"
    const val APPS = "Aplikacje"
    const val REMOVE = "Usuń"
    const val REPLACE = "Zmień"
    const val CANCEL = "Anuluj"
    const val OPEN_APP_SETTINGS = "Otwórz ustawienia aplikacji"
    const val NO_CONTACTS_ACCESS = "OFFKA nie ma dostępu do kontaktów. Zezwól na kontakty w ustawieniach aplikacji."
}

/** The name as it was said, "do Karoli", or as it was typed. */
val RememberedName.title: String
    get() = listOfNotNull(preposition, name).joinToString(" ")

/** Tells the "Usuń" buttons apart for a screen reader. */
val RememberedName.removeLabel: String
    get() = "${NamesText.REMOVE}: $title"

val NamedContact.contactText: String
    get() = when (contact) {
        is ContactState.Found -> contact.name
        ContactState.Gone -> "Tego kontaktu już nie ma."
        ContactState.Unknown -> "Nie udało się odczytać kontaktu."
    }

/** Not the same as for a contact of that name. */
val AppName.removeLabel: String
    get() = "${NamesText.REMOVE} nazwę aplikacji: $name"

val NamedApp.appText: String
    get() = when (app) {
        is AppState.Found -> app.name
        AppState.Gone -> "Tej aplikacji nie ma w telefonie."
        AppState.Unknown -> "Nie udało się rozpoznać aplikacji."
    }

val AppChoice.title: String
    get() = "Wybierz aplikację dla nazwy „$name”"

/**
 * The apps to choose from whose names contain [filter], with what to show of them. Those of one name are told apart by
 * their packages.
 */
fun AppChoice.labels(filter: String = ""): List<Pair<App, String>> {
    val all = apps.orEmpty()
    val counts = all.groupingBy { normalize(it.name) }.eachCount()
    return all.filter { normalize(filter.trim()) in normalize(it.name) }
        .map { it to if (counts[normalize(it.name)] == 1) it.name else "${it.name} (${it.packageName})" }
}

/** Says which app has the name, and asks whether to give it to the other. */
val Replacement.text: String
    get() = taken.joinToString(" ") {
        when (val app = it.app) {
            is AppState.Found -> "Nazwę „${it.named.name}” ma już aplikacja ${app.name}."
            AppState.Gone -> "Nazwę „${it.named.name}” ma już aplikacja, której nie ma w telefonie."
            AppState.Unknown -> "Nazwa „${it.named.name}” jest już zapisana, ale nie udało się rozpoznać jej aplikacji."
        }
    } + " Czy nazwa „${new.name}” ma teraz oznaczać aplikację ${app.name}?"

/** Shown in place of the names if there are none. */
val NamesState.emptyText: String?
    get() = if (names?.isEmpty() == true && appNames?.isEmpty() == true) "Nie ma jeszcze żadnych nazw." else null

val NamesState.statusText: String?
    get() = when (message) {
        null -> null
        NamesMessage.ADDED -> "Nazwa zapisana."
        NamesMessage.REMOVED -> "Nazwa usunięta."
        NamesMessage.SAVE_FAILED -> "Nie udało się zapisać zmiany."
        NamesMessage.UNREADABLE -> "Nie udało się odczytać nazw."
        NamesMessage.BAD_NAME -> "Nazwa musi zawierać litery lub cyfry."
        NamesMessage.BAD_APP_NAME -> "Wpisz samą nazwę, z literami lub cyframi. Słowa takie jak „aplikacja” i „proszę” OFFKA pomija."
        NamesMessage.APPS_UNREADABLE -> "Nie udało się odczytać listy aplikacji."
        NamesMessage.BAD_CONTACT -> "Nie udało się odczytać wybranego kontaktu."
        NamesMessage.NO_CONTACT_LIST -> "W telefonie nie ma listy kontaktów, z której można wybrać."
    }
