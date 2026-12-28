package app.kusz.offka.core.calendar

import app.kusz.offka.core.port.CalendarChoice
import app.kusz.offka.core.port.Calendars
import app.kusz.offka.core.port.CalendarsResult
import app.kusz.offka.core.port.PhoneCalendar
import app.kusz.offka.core.port.SaveResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the "Kalendarz" screen shows. Printing it never reveals a name. */
data class CalendarState(
    /** Those that accept events. Null until they have been read, and if they cannot be. */
    val calendars: List<PhoneCalendar>? = null,
    /** The ID of the one that gets new events, chosen or not. */
    val used: Long? = null,
    val message: CalendarMessage? = null,
    val allowed: Boolean = true,
)

enum class CalendarMessage {
    /** The user has chosen the one that is used. */
    CHOSEN,

    /** One is used although none was chosen. */
    USED_WITHOUT_CHOICE,
    NOT_CHOSEN,
    CHOSEN_GONE,
    CHOICE_UNREADABLE,
    NO_CALENDAR,
    SAVE_FAILED,
    UNREADABLE,
}

/** The choice of the calendar, for one opening of the screen. Used only on the single thread of [scope]'s dispatcher. */
class CalendarSetup(
    private val scope: CoroutineScope,
    private val calendars: Calendars,
    private val choice: CalendarChoice,
) {
    private val mutableState = MutableStateFlow(CalendarState())
    val state: StateFlow<CalendarState> = mutableState.asStateFlow()

    private var loading: Job? = null

    /** The screen is visible, perhaps again. Calendars or the permission may have changed in the meantime. */
    fun shown() = load(saveFailed = false)

    fun choose(calendar: PhoneCalendar) {
        scope.launch {
            // Closing the screen right after the choice must not lose it.
            val result = withContext(NonCancellable) { choice.save(calendar.reference) }
            load(saveFailed = result == SaveResult.FAILED)
        }
    }

    private fun load(saveFailed: Boolean) {
        loading?.cancel()
        loading = scope.launch {
            val chosen = choice.read()
            val read = calendars.read()
            // Results from before a later change are outdated.
            ensureActive()
            mutableState.update {
                when (read) {
                    CalendarsResult.PermissionMissing -> CalendarState(allowed = false)
                    CalendarsResult.Unreadable -> CalendarState(message = CalendarMessage.UNREADABLE)
                    is CalendarsResult.Read -> {
                        val selection = selectCalendar(read.calendars, chosen)
                        CalendarState(
                            calendars = read.calendars.filter { it.acceptsEvents },
                            used = (selection as? CalendarSelection.Selected)?.calendar?.id,
                            message = if (saveFailed) CalendarMessage.SAVE_FAILED else selection.message(chosen),
                        )
                    }
                }
            }
        }
    }
}
