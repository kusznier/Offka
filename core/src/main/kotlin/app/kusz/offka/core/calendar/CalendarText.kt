package app.kusz.offka.core.calendar

import app.kusz.offka.core.port.ChoiceResult
import app.kusz.offka.core.port.PhoneCalendar

/** The Polish texts of the "Kalendarz" screen that never change. */
object CalendarText {
    /** Also the label of the button that opens the screen. */
    const val TITLE = "Kalendarz"
    const val HINT = "Do tego kalendarza OFFKA dodaje wydarzenia."
    const val OPEN_APP_SETTINGS = "Otwórz ustawienia aplikacji"
    const val NO_ACCESS = "OFFKA nie ma uprawnienia do kalendarza. Zezwól na kalendarz w ustawieniach aplikacji."
}

val PhoneCalendar.title: String
    get() = name.ifBlank { "Kalendarz bez nazwy" }

/** What tells calendars of one name apart, and what is special about this one. */
val PhoneCalendar.description: String
    get() = listOfNotNull(
        account.takeIf { it.isNotBlank() && it != name },
        "ukryty w aplikacji kalendarza".takeIf { !isShown },
    ).joinToString(", ")

internal fun CalendarSelection.message(choice: ChoiceResult): CalendarMessage = when (this) {
    is CalendarSelection.Selected ->
        if (choice is ChoiceResult.Chosen) CalendarMessage.CHOSEN else CalendarMessage.USED_WITHOUT_CHOICE
    CalendarSelection.NoCalendar -> CalendarMessage.NO_CALENDAR
    CalendarSelection.NotChosen -> CalendarMessage.NOT_CHOSEN
    CalendarSelection.ChosenGone -> CalendarMessage.CHOSEN_GONE
    CalendarSelection.ChoiceUnreadable -> CalendarMessage.CHOICE_UNREADABLE
}

val CalendarState.statusText: String?
    get() = when (message) {
        null -> null
        CalendarMessage.CHOSEN -> "Kalendarz wybrany."
        CalendarMessage.USED_WITHOUT_CHOICE -> "Nic nie wybrano, więc OFFKA używa zaznaczonego kalendarza."
        CalendarMessage.NOT_CHOSEN -> "Wybierz kalendarz. Bez tego OFFKA nie doda wydarzenia."
        CalendarMessage.CHOSEN_GONE -> "Nie ma już wybranego kalendarza. Wybierz inny."
        CalendarMessage.CHOICE_UNREADABLE -> "Nie udało się odczytać wybranego kalendarza. Wybierz go jeszcze raz."
        CalendarMessage.NO_CALENDAR -> "Nie ma kalendarza, do którego można dodać wydarzenie."
        CalendarMessage.SAVE_FAILED -> "Nie udało się zapisać wyboru."
        CalendarMessage.UNREADABLE -> "Nie udało się odczytać kalendarzy."
    }
