package app.kusz.offka.core.calendar

import app.kusz.offka.core.port.CalendarReference
import app.kusz.offka.core.port.ChoiceResult
import app.kusz.offka.core.port.PhoneCalendar
import java.security.MessageDigest

/** The mark is a hash, so that no name is stored. A renamed calendar counts as another one. */
internal val PhoneCalendar.reference: CalendarReference
    get() {
        val identity = listOf(accountType, account, name).joinToString("\u0000")
        val hash = MessageDigest.getInstance("SHA-256").digest(identity.toByteArray())
        return CalendarReference(id, hash.joinToString("") { "%02x".format(it) })
    }

/** Which calendar gets new events. */
internal sealed interface CalendarSelection {
    data class Selected(val calendar: PhoneCalendar) : CalendarSelection

    /** No calendar accepts events. */
    data object NoCalendar : CalendarSelection

    /** The user has to choose one. */
    data object NotChosen : CalendarSelection

    /** The chosen one was removed or no longer accepts events. */
    data object ChosenGone : CalendarSelection

    /** Whether one was chosen is unknown, so any calendar could be the wrong one. */
    data object ChoiceUnreadable : CalendarSelection
}

/**
 * The chosen one. Without a choice the only one that is shown and accepts events, or of several the only main one. A
 * hidden one never without a choice, because the user could not see its events.
 */
internal fun selectCalendar(calendars: List<PhoneCalendar>, choice: ChoiceResult): CalendarSelection {
    val accepting = calendars.filter { it.acceptsEvents }
    if (accepting.isEmpty()) return CalendarSelection.NoCalendar
    return when (choice) {
        is ChoiceResult.Chosen -> accepting.find { it.reference == choice.calendar }?.let(CalendarSelection::Selected)
            ?: CalendarSelection.ChosenGone
        ChoiceResult.NotChosen -> {
            val shown = accepting.filter { it.isShown }
            (shown.singleOrNull() ?: shown.singleOrNull { it.isMain })?.let(CalendarSelection::Selected)
                ?: CalendarSelection.NotChosen
        }
        ChoiceResult.Unreadable -> CalendarSelection.ChoiceUnreadable
    }
}
