package app.kusz.offka.core.turn

import app.kusz.offka.core.calendar.CalendarSelection
import app.kusz.offka.core.calendar.selectCalendar
import app.kusz.offka.core.interpret.AlertWish
import app.kusz.offka.core.interpret.Command
import app.kusz.offka.core.interpret.Topic
import app.kusz.offka.core.interpret.isAnniversary
import app.kusz.offka.core.interpret.isConsent
import app.kusz.offka.core.interpret.isRefusal
import app.kusz.offka.core.interpret.readEventAnswer
import app.kusz.offka.core.port.AddingResult
import app.kusz.offka.core.port.CalendarEvent
import app.kusz.offka.core.port.CalendarEventTime
import app.kusz.offka.core.port.CalendarsResult
import app.kusz.offka.core.port.EventsResult
import app.kusz.offka.core.port.NewEvent
import app.kusz.offka.core.port.NewEventTime
import app.kusz.offka.core.port.RecognitionResult
import app.kusz.offka.core.time.Hours
import app.kusz.offka.core.time.Repetition
import app.kusz.offka.core.time.Said
import app.kusz.offka.core.time.SpokenDuration
import app.kusz.offka.core.time.dayOf
import app.kusz.offka.core.time.times
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

// The part of [transition] that adds events and tells the plan of a day.

internal fun requested(command: Command.AddEvent, now: ZonedDateTime, cutOff: Boolean) = EventRequest(
    command.name,
    EventTimeWish(command.time, now),
    command.alert,
    yearly = command.time.repetition == Repetition.YEARLY,
    unsure = cutOff,
)

/** The calendar for an event or a reminder comes before the questions, which would be of no use without it. */
internal fun prepareEvent(state: TurnState.InSession, event: AdapterEvent.CalendarsRead): Transition {
    val problem = when (val result = event.result) {
        CalendarsResult.PermissionMissing -> CalendarProblem.NOT_ALLOWED
        CalendarsResult.Unreadable -> state.notAdded
        is CalendarsResult.Read -> when (val selection = selectCalendar(result.calendars, event.choice)) {
            is CalendarSelection.Selected -> return addOrAsk(state, selection.calendar.id, event.now)
            CalendarSelection.NoCalendar -> CalendarProblem.NO_CALENDAR
            CalendarSelection.NotChosen -> CalendarProblem.NOT_CHOSEN
            CalendarSelection.ChosenGone -> CalendarProblem.CHOSEN_GONE
            CalendarSelection.ChoiceUnreadable -> CalendarProblem.CHOICE_UNREADABLE
        }
    }
    return say(state, Answer.CalendarFailed(problem), state.heard)
}

private fun addOrAsk(state: TurnState.InSession, calendar: Long, now: ZonedDateTime): Transition =
    state.reminder?.let { addOrAsk(state, it.copy(calendar = calendar), now) }
        ?: state.event?.let { addOrAsk(state, it.copy(calendar = calendar), now) }
        ?: say(state, Answer.CalendarFailed(CalendarProblem.NOT_ADDED), state.heard)

private val TurnState.InSession.notAdded
    get() = if (reminder != null) CalendarProblem.REMINDER_NOT_ADDED else CalendarProblem.NOT_ADDED

/** [heard] is the answer to [question], which [open] holds. */
internal fun answerEventQuestion(
    state: TurnState.InSession,
    request: EventRequest,
    open: OpenQuestion,
    question: EventQuestion,
    heard: RecognitionResult.Recognized,
    now: ZonedDateTime,
): Transition {
    val answered = state.copy(heard = heard)
    if (isRefusal(heard.text)) return say(answered, Answer.NotAdding, heard)
    if (question is EventQuestion.ConfirmEvent) {
        // Just what was asked about, also if the hour would by now be taken for another one.
        return if (isConsent(heard.text, Topic.EVENT)) {
            addUnlessPassed(answered, request.copy(unsure = false), question.name, question.time, now)
        } else {
            askAgain(answered, open, heard)
        }
    }
    val words = readEventAnswer(heard.text, bareHours = question == EventQuestion.WhichHour)
        ?: return askAgain(answered, open, heard)
    if (words.time.repetition == Repetition.OTHER) return say(answered, Answer.CannotRepeat, heard)
    val said = EventTimeWish(words.time, now)
    val time = request.time.with(said, now)
    val completed = request.copy(
        time = time,
        alert = words.alert ?: request.alert,
        yearly = request.yearly || words.time.repetition == Repetition.YEARLY,
        unsure = request.unsure || heard.cutOff,
    )
    val next = when (question) {
        is EventQuestion.ConfirmEvent -> null
        EventQuestion.WhatName -> words.name?.let { completed.copy(name = it) }
        EventQuestion.WhichDay -> {
            val contradicts = request.time.hours is Said.Clear && time.hours !is Said.Clear
            completed.takeIf { said.day is Said.Clear && !contradicts }
        }
        EventQuestion.WhichHour -> {
            val contradicts = said.day != Said.Nothing && time.day !is Said.Clear
            completed.takeIf { (said.hours is Said.Clear || said.wholeDay) && time.hours != Said.Unclear && !contradicts }
        }
    }?.let { addOrAsk(answered, it, now) }
    // An hour that the clocks skip is no clear answer either.
    return next?.takeIf { (it.state as? TurnState.InSession)?.answer != Answer.Ask(question) } ?: askAgain(answered, open, heard)
}

private fun addOrAsk(state: TurnState.InSession, request: EventRequest, now: ZonedDateTime): Transition {
    val day = request.time.day
    val hours = request.time.hours
    val today = now.toLocalDate()
    return when {
        request.name == null -> ask(state, request, EventQuestion.WhatName)
        // Only anniversaries without an hour come every year.
        request.yearly && (hours is Said.Clear || !isAnniversary(request.name)) ->
            say(state, Answer.CannotRepeat, state.heard)
        day !is Said.Clear || day.value < today ->
            ask(state, request.copy(time = request.time.copy(day = Said.Unclear)), EventQuestion.WhichDay)
        hours is Said.Clear -> {
            val time = hours.value.times(now.toLocalTime().truncatedTo(ChronoUnit.MINUTES).takeIf { day.value == today })
                ?.let { timeOf(day.value, it, now.zone) }
                ?: return ask(
                    state,
                    request.copy(time = request.time.copy(hours = Said.Unclear)),
                    EventQuestion.WhichHour,
                )
            addUnlessPassed(state, request, request.name, time, now)
        }
        hours == Said.Nothing ->
            NewEventTime.WholeDay(day.value, isAnniversary(request.name)).let {
                addUnlessPassed(state, request, request.name, it, now)
            }
        else -> ask(state, request, EventQuestion.WhichHour)
    }
}

/** Everything is known. Only what is unsure is asked about first. */
private fun addUnlessPassed(
    state: TurnState.InSession,
    request: EventRequest,
    name: String,
    time: NewEventTime,
    now: ZonedDateTime,
): Transition = when {
    // Seconds do not count: "teraz" is still now.
    time is NewEventTime.Hours && time.start < now.truncatedTo(ChronoUnit.MINUTES) ->
        say(state, Answer.HourPassed, state.heard)
    request.unsure -> ask(state, request, EventQuestion.ConfirmEvent(name, time, now.toLocalDate()))
    else -> add(state, request, name, time, now)
}

private fun ask(state: TurnState.InSession, request: EventRequest, question: EventQuestion) =
    ask(state.copy(event = request), question)

/** Null if the clocks skip one of [hours] on [day]. */
private fun timeOf(day: LocalDate, hours: Hours, zone: ZoneId): NewEventTime.Hours? {
    val start = at(day.atTime(hours.start), zone) ?: return null
    val end = hours.end ?: return NewEventTime.Hours(start, start.plusHours(1))
    val lastDay = if (end > hours.start) day else day.plusDays(1)
    return at(lastDay.atTime(end), zone)?.let { NewEventTime.Hours(start, it) }
}

/** Null if the clocks skip [time]. */
internal fun at(time: LocalDateTime, zone: ZoneId): ZonedDateTime? =
    ZonedDateTime.of(time, zone).takeIf { it.toLocalDateTime() == time }

private fun add(
    state: TurnState.InSession,
    request: EventRequest,
    name: String,
    time: NewEventTime,
    now: ZonedDateTime,
): Transition {
    val calendar = request.calendar ?: return Transition(state)
    val alert = alert(request.alert, time, now)
    val event = NewEvent(calendar, name, time, alert.minutes)
    val answer = Answer.EventAdded(AddedEvent(name, time, alert.news, now.toLocalDate()))
    return Transition(
        // A question that has been answered.
        state.copy(phase = Phase.ACTING, answer = null, question = null, event = request.copy(handedOver = true)),
        listOf(TurnEffect.AddEvent(state.id, event, answer)),
    )
}

private class Alert(val minutes: Int?, val news: AlertNews)

private fun alert(wish: AlertWish, time: NewEventTime, now: ZonedDateTime): Alert {
    val before = when (wish) {
        AlertWish.Unwanted -> return Alert(null, AlertNews.None)
        AlertWish.Usual, AlertWish.Wanted -> null
        is AlertWish.Before -> wish.duration
    }
    val (alertAt, minutes) = when (time) {
        is NewEventTime.Hours -> {
            val duration = before ?: USUAL_ALERT
            val alertAt = time.start.minusDays(duration.days.toLong()).minusMinutes(duration.minutes.toLong())
            alertAt to Duration.between(alertAt, time.start).toMinutes()
        }
        is NewEventTime.WholeDay -> {
            val midnight = time.day.atStartOfDay()
            val duration = before?.inWholeDays() ?: USUAL_WHOLE_DAY_ALERT
            // Midnight itself would wake the user.
            val alertAt = if (duration.minutes == 0) {
                time.day.minusDays(duration.days.toLong()).atTime(WHOLE_DAY_ALERT_HOUR)
            } else {
                midnight.minusDays(duration.days.toLong()).minusMinutes(duration.minutes.toLong())
            }
            alertAt.atZone(now.zone) to Duration.between(alertAt, midnight).toMinutes()
        }
    }
    val everyYear = time is NewEventTime.WholeDay && time.everyYear
    return when {
        alertAt > now -> {
            val news = if (wish == AlertWish.Usual) AlertNews.None else AlertNews.SetFor(alertAt.toLocalDateTime())
            Alert(minutes.toInt(), news)
        }
        // The next years still need it.
        everyYear -> Alert(minutes.toInt(), AlertNews.TooLateThisTime)
        else -> Alert(null, AlertNews.TooLate)
    }
}

/** "24 godziny" before a whole day is a day before, and so at a reasonable hour too. */
private fun SpokenDuration.inWholeDays() =
    if (minutes % MINUTES_OF_DAY == 0) SpokenDuration(days + minutes / MINUTES_OF_DAY) else this

internal fun eventAdded(state: TurnState.InSession, event: AdapterEvent.AddingEnded): Transition = say(
    state.copy(event = null, reminder = null),
    when (event.result) {
        AddingResult.ADDED -> event.answer
        AddingResult.REFUSED -> Answer.CalendarFailed(state.notAdded)
        AddingResult.UNKNOWN -> Answer.CalendarFailed(
            if (state.reminder != null) CalendarProblem.REMINDER_MAYBE_ADDED else CalendarProblem.MAYBE_ADDED,
        )
    },
    state.heard,
)

/** Null if it is unclear which day is meant. */
internal fun readPlan(state: TurnState.InSession, command: Command.ReadPlan, now: ZonedDateTime): Transition? {
    val day = when (val said = dayOf(command.days, now.toLocalDate())) {
        Said.Nothing -> now.toLocalDate()
        Said.Unclear -> return null
        is Said.Clear -> said.value
    }
    return Transition(state, listOf(TurnEffect.ReadEvents(state.id, day, now.zone)))
}

internal fun tellPlan(state: TurnState.InSession, event: AdapterEvent.EventsRead): Transition = say(
    state,
    when (val result = event.result) {
        EventsResult.PermissionMissing -> Answer.CalendarFailed(CalendarProblem.NOT_ALLOWED)
        EventsResult.Unreadable -> Answer.CalendarFailed(CalendarProblem.NOT_READ)
        is EventsResult.Read -> Answer.Plan(planOf(event.day, result.events, event.now))
    },
    state.heard,
)

/** Those with an hour first, by their start, and then those of the whole day. */
private fun planOf(day: LocalDate, events: List<CalendarEvent>, now: ZonedDateTime): DayPlan {
    val planned = events.filter { it.isShown && !it.isOff }
        .mapNotNull { event -> plannedTime(event.time, day, now.zone)?.let { event to it } }
    val (ended, left) = planned.partition { (event, _) ->
        event.time is CalendarEventTime.Hours && event.time.end <= now.toInstant()
    }
    val sorted = left.sortedWith(
        compareBy({ (_, time) -> time == PlannedTime.WholeDay }, { (event, _) -> event.time.startIn(now.zone) }),
    ).map { (event, time) -> PlannedEvent(event.name, time) }
    return DayPlan(
        day,
        now.toLocalDate(),
        sorted.take(MOST_NAMED),
        more = (sorted.size - MOST_NAMED).coerceAtLeast(0),
        someEnded = ended.isNotEmpty(),
    )
}

private fun CalendarEventTime.startIn(zone: ZoneId): LocalDateTime = when (this) {
    is CalendarEventTime.Hours -> LocalDateTime.ofInstant(start, zone)
    is CalendarEventTime.WholeDays -> start.atStartOfDay()
}

/** Null if the event is not on [day]. */
private fun plannedTime(time: CalendarEventTime, day: LocalDate, zone: ZoneId): PlannedTime? {
    val midnight = day.atStartOfDay()
    val nextMidnight = midnight.plusDays(1)
    return when (time) {
        is CalendarEventTime.WholeDays ->
            PlannedTime.WholeDay.takeIf { time.start <= day && (time.end > day || time.start == day) }
        is CalendarEventTime.Hours -> {
            val start = LocalDateTime.ofInstant(time.start, zone)
            val end = LocalDateTime.ofInstant(time.end, zone)
            when {
                start >= nextMidnight || (start < midnight && end <= midnight) -> null
                start >= midnight -> PlannedTime.From(start)
                end < nextMidnight -> PlannedTime.Until(end)
                else -> PlannedTime.WholeDay
            }
        }
    }
}

private const val MINUTES_OF_DAY = 24 * 60
private val USUAL_ALERT = SpokenDuration(minutes = 60)
private val USUAL_WHOLE_DAY_ALERT = SpokenDuration(days = 1)
private val WHOLE_DAY_ALERT_HOUR = LocalTime.of(9, 0)
