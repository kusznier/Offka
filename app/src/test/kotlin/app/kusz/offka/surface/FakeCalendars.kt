package app.kusz.offka.surface

import app.kusz.offka.core.port.AddingResult
import app.kusz.offka.core.port.CalendarChoice
import app.kusz.offka.core.port.CalendarReference
import app.kusz.offka.core.port.Calendars
import app.kusz.offka.core.port.CalendarsResult
import app.kusz.offka.core.port.ChoiceResult
import app.kusz.offka.core.port.EventsResult
import app.kusz.offka.core.port.NewEvent
import app.kusz.offka.core.port.PhoneCalendar
import app.kusz.offka.core.port.SaveResult
import java.time.LocalDate
import java.time.ZoneId

/** Calendars and the choice in memory. */
class FakeCalendars(private val calendars: List<PhoneCalendar> = emptyList()) : Calendars {
    var allowed = true
    var chosen: CalendarReference? = null

    override suspend fun read(): CalendarsResult =
        if (allowed) CalendarsResult.Read(calendars) else CalendarsResult.PermissionMissing

    override suspend fun events(day: LocalDate, zone: ZoneId): EventsResult = EventsResult.Read(emptyList())

    override suspend fun add(event: NewEvent): AddingResult = error("No screen adds events")

    val choice = object : CalendarChoice {
        override suspend fun read() = chosen?.let(ChoiceResult::Chosen) ?: ChoiceResult.NotChosen

        override suspend fun save(calendar: CalendarReference): SaveResult {
            chosen = calendar
            return SaveResult.SAVED
        }
    }
}
