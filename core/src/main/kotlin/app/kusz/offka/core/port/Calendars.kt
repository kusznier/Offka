package app.kusz.offka.core.port

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/** The phone's calendars. OFFKA only reads events and adds new ones. */
interface Calendars {
    /** Reads which calendars there are. Always answers in bounded time and never throws a failure. */
    suspend fun read(): CalendarsResult

    /**
     * Reads the events of [day] in [zone], possibly with some of the days around it. Always answers in bounded time
     * and never throws a failure.
     */
    suspend fun events(day: LocalDate, zone: ZoneId): EventsResult

    /**
     * Adds the event together with its alert. Always answers in bounded time and never throws a failure. Cancelling
     * later does not undo it.
     */
    suspend fun add(event: NewEvent): AddingResult
}

enum class AddingResult {
    /** Android has confirmed it. */
    ADDED,
    REFUSED,

    /** Android did not answer in time and may still add it. */
    UNKNOWN,
}

/** The one place where it is kept which calendar the user chose. Always answers in bounded time and never throws. */
interface CalendarChoice {
    suspend fun read(): ChoiceResult

    /** Replaces an earlier choice. If this fails, the earlier one stays. */
    suspend fun save(calendar: CalendarReference): SaveResult
}

sealed interface ChoiceResult {
    data class Chosen(val calendar: CalendarReference) : ChoiceResult

    data object NotChosen : ChoiceResult

    /** The storage failed, so whether there is a choice is unknown. */
    data object Unreadable : ChoiceResult
}

sealed interface CalendarsResult {
    data class Read(val calendars: List<PhoneCalendar>) : CalendarsResult {
        override fun toString() = "Read"
    }

    data object PermissionMissing : CalendarsResult

    data object Unreadable : CalendarsResult
}

/** Finds a calendar again. Android can give the [id] of a removed calendar to a new one, which has another [mark]. */
data class CalendarReference(val id: Long, val mark: String)

/** Printing it reveals nothing. */
data class PhoneCalendar(
    val id: Long,
    val name: String,
    val account: String,
    /** Tells accounts of one name in different apps apart. */
    val accountType: String,
    val acceptsEvents: Boolean,
    /** Android marks it as the main one of its account. */
    val isMain: Boolean,
    /** The phone's calendar app shows its events. */
    val isShown: Boolean,
) {
    override fun toString() = "PhoneCalendar"
}

sealed interface EventsResult {
    data class Read(val events: List<CalendarEvent>) : EventsResult {
        override fun toString() = "Read"
    }

    data object PermissionMissing : EventsResult

    data object Unreadable : EventsResult
}

/** An event, or one repetition of it. Printing it reveals nothing. */
data class CalendarEvent(
    val name: String,
    val time: CalendarEventTime,
    /** Its calendar is shown in the phone's calendar app. */
    val isShown: Boolean = true,
    /** The user has declined it, or it was cancelled. */
    val isOff: Boolean = false,
) {
    override fun toString() = "CalendarEvent"
}

sealed interface CalendarEventTime {
    data class Hours(val start: Instant, val end: Instant) : CalendarEventTime

    /** [end] is the first day after it. */
    data class WholeDays(val start: LocalDate, val end: LocalDate) : CalendarEventTime
}

/** Printing it reveals nothing. */
data class NewEvent(
    val calendar: Long,
    val name: String,
    val time: NewEventTime,
    /** How long before the start, for a whole day before its midnight. Null for no alert. */
    val alertMinutes: Int?,
    /** Whether the user counts as busy then. */
    val isBusy: Boolean = true,
) {
    override fun toString() = "NewEvent"
}

sealed interface NewEventTime {
    /** [repetition] is null if it happens once. */
    data class Hours(
        val start: ZonedDateTime,
        val end: ZonedDateTime,
        val repetition: EventRepetition? = null,
    ) : NewEventTime

    data class WholeDay(val day: LocalDate, val everyYear: Boolean) : NewEventTime
}

/** Without an end, always on the day and at the hour of the start. Months and years without that day are left out. */
enum class EventRepetition { DAILY, WEEKLY, MONTHLY, YEARLY }
