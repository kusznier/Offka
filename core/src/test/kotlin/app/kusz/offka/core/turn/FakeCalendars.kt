package app.kusz.offka.core.turn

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
import kotlinx.coroutines.CompletableDeferred

/** One calendar that accepts events, unless set otherwise. Adding waits for an answer. */
internal class FakeCalendars(private val log: MutableList<String>) : Calendars {
    var result: CalendarsResult = CalendarsResult.Read(
        listOf(PhoneCalendar(1, "Calendar", "account", "type", acceptsEvents = true, isMain = false, isShown = true)),
    )
    var chosen: ChoiceResult = ChoiceResult.NotChosen
    var events: EventsResult = EventsResult.Read(emptyList())

    /** Reading the calendars waits for it. */
    var reading = CompletableDeferred(Unit)
    val added = mutableListOf<NewEvent>()
    lateinit var answer: CompletableDeferred<AddingResult>
    var asked: Pair<LocalDate, ZoneId>? = null

    val choice = object : CalendarChoice {
        override suspend fun read() = chosen

        override suspend fun save(calendar: CalendarReference): SaveResult = error("Only the screen saves a choice")
    }

    override suspend fun read(): CalendarsResult {
        log += "calendars"
        reading.await()
        return result
    }

    override suspend fun events(day: LocalDate, zone: ZoneId): EventsResult {
        asked = day to zone
        return events
    }

    override suspend fun add(event: NewEvent): AddingResult {
        added += event
        log += "add"
        return CompletableDeferred<AddingResult>().also { answer = it }.await()
    }
}
