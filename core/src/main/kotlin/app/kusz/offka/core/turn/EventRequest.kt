package app.kusz.offka.core.turn

import app.kusz.offka.core.interpret.AlertWish
import app.kusz.offka.core.port.NewEventTime
import app.kusz.offka.core.time.Said
import app.kusz.offka.core.time.SpokenDay
import app.kusz.offka.core.time.SpokenHours
import app.kusz.offka.core.time.SpokenTime
import app.kusz.offka.core.time.dayOf
import app.kusz.offka.core.time.exactly
import app.kusz.offka.core.time.meantHours
import app.kusz.offka.core.time.times
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/** How much is known about an event the user asks for. Printing it reveals nothing. */
data class EventRequest(
    val name: String?,
    val time: EventTimeWish,
    val alert: AlertWish,
    /** "Co roku" was said. */
    val yearly: Boolean = false,
    /** Which calendar gets it, once known. */
    val calendar: Long? = null,
    /** Android has been asked to add it, and may do so whatever happens to the Session. */
    val handedOver: Boolean = false,
    /** Something of it was said in a phrase whose end may be missing, so OFFKA asks before it adds the event. */
    val unsure: Boolean = false,
) {
    override fun toString() = "EventRequest"
}

/** When the event is to be, as far as that has been said by [today]. */
data class EventTimeWish(
    val today: LocalDate,
    val day: Said<LocalDate>,
    /** "Jutro" or "w piątek", which mean another day after midnight. */
    val dayFromToday: Boolean,
    /** Nothing said means the whole day. */
    val hours: Said<SpokenHours>,
    /** "Cały dzień" was said. */
    val wholeDay: Boolean,
)

internal fun EventTimeWish(spoken: SpokenTime, now: ZonedDateTime): EventTimeWish {
    val today = now.toLocalDate()
    val day = dayOf(spoken.days, today)
    val hours = meantHours(spoken.hours)
    val fromToday = spoken.days.any { it !is SpokenDay.Date }
    if (spoken.fromNow.isEmpty()) {
        // "Cały dzień o ósmej": neither counts, and the answer decides.
        if (spoken.wholeDay && hours != Said.Nothing) {
            return EventTimeWish(today, day, fromToday, Said.Unclear, wholeDay = false)
        }
        return EventTimeWish(today, day, fromToday, hours, spoken.wholeDay)
    }
    val moment = spoken.fromNow.distinct().singleOrNull()
        ?.let { now.plusMinutes(it.minutes.toLong()).truncatedTo(ChronoUnit.MINUTES) }
        ?.takeIf { hours == Said.Nothing && !spoken.wholeDay }
    val momentDay = moment?.toLocalDate()?.let { Said.Clear(it) } ?: Said.Unclear
    return EventTimeWish(
        today,
        if (day == Said.Nothing || day == momentDay) momentDay else Said.Unclear,
        dayFromToday = false,
        moment?.let { Said.Clear(exactly(it.toLocalTime())) } ?: Said.Unclear,
        wholeDay = false,
    )
}

/** What is known after [answer]. Where it contradicts what was said before, that is unclear. */
internal fun EventTimeWish.with(answer: EventTimeWish, now: ZonedDateTime): EventTimeWish {
    // "Jutro" said before midnight is asked for again after it.
    val known = if (dayFromToday && today != answer.today && day is Said.Clear) Said.Unclear else day
    val newDay = when {
        answer.day == Said.Nothing -> known
        known !is Said.Clear || known == answer.day -> answer.day
        else -> Said.Unclear
    }
    val newHours = when {
        answer.wholeDay && answer.hours == Said.Nothing -> if (hours is Said.Clear) Said.Unclear else Said.Nothing
        answer.hours == Said.Nothing -> hours
        wholeDay -> Said.Unclear
        hours !is Said.Clear || sameHours(hours, answer.hours, newDay, now) -> answer.hours
        else -> Said.Unclear
    }
    return EventTimeWish(
        answer.today,
        newDay,
        if (answer.day == Said.Nothing) dayFromToday else answer.dayFromToday,
        newHours,
        // Once it has been doubted, the answer about the hour decides.
        (wholeDay || answer.wholeDay) && newHours == Said.Nothing,
    )
}

private fun sameHours(
    first: Said.Clear<SpokenHours>,
    second: Said<SpokenHours>,
    day: Said<LocalDate>,
    now: ZonedDateTime,
): Boolean {
    val time = now.toLocalTime().takeIf { day == Said.Clear(now.toLocalDate()) }
    return second is Said.Clear && first.value.times(time) == second.value.times(time)
}

/** What OFFKA has to know before it adds an event. */
sealed interface EventQuestion : Question {
    data object WhatName : EventQuestion

    data object WhichDay : EventQuestion

    /** Only if what was said is not clear. Without an hour the event lasts all day. */
    data object WhichHour : EventQuestion

    /** Everything is known, but from a phrase whose end may be missing. Printing it reveals nothing. */
    data class ConfirmEvent(val name: String, val time: NewEventTime, val today: LocalDate) : EventQuestion {
        override fun toString() = "ConfirmEvent"
    }
}

/** An event as it was added. Printing it reveals nothing. */
data class AddedEvent(
    val name: String,
    val time: NewEventTime,
    val alert: AlertNews,
    /** The day it was added on. */
    val today: LocalDate,
) {
    override fun toString() = "AddedEvent"
}

/** What the user has to know about the alert. */
sealed interface AlertNews {
    /** It is as usual, or as little as the user asked for. */
    data object None : AlertNews

    /** The one the user asked for. */
    data class SetFor(val time: LocalDateTime) : AlertNews

    /** Its time has passed, so there is none. */
    data object TooLate : AlertNews

    /** Its time has passed for the first of the yearly events only. */
    data object TooLateThisTime : AlertNews
}

enum class CalendarProblem {
    NOT_ALLOWED,

    /** No calendar accepts events. */
    NO_CALENDAR,
    NOT_CHOSEN,
    CHOSEN_GONE,

    /** The storage failed, so whether one was chosen is unknown. */
    CHOICE_UNREADABLE,

    /** Android refused the event or gave no list of calendars. */
    NOT_ADDED,

    /** Android was given the event, but did not answer in time. */
    MAYBE_ADDED,

    /** As [NOT_ADDED], for a reminder. */
    REMINDER_NOT_ADDED,

    /** As [MAYBE_ADDED], for a reminder. */
    REMINDER_MAYBE_ADDED,
    NOT_READ,
}

/** What is said about one day. Printing it reveals nothing. */
data class DayPlan(
    val day: LocalDate,
    val today: LocalDate,
    /** At most three. */
    val events: List<PlannedEvent>,
    /** How many more there are. */
    val more: Int,
    /** Some events of today have ended and are not among these. */
    val someEnded: Boolean,
) {
    override fun toString() = "DayPlan"
}

data class PlannedEvent(val name: String, val time: PlannedTime) {
    override fun toString() = "PlannedEvent"
}

/** When an event is, as seen on one day. */
sealed interface PlannedTime {
    data class From(val time: LocalDateTime) : PlannedTime

    /** It began on an earlier day. */
    data class Until(val time: LocalDateTime) : PlannedTime

    data object WholeDay : PlannedTime
}
