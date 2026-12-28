package app.kusz.offka.core.turn

import app.kusz.offka.core.interpret.Command
import app.kusz.offka.core.interpret.Topic
import app.kusz.offka.core.interpret.isConsent
import app.kusz.offka.core.interpret.isRefusal
import app.kusz.offka.core.interpret.readContentAnswer
import app.kusz.offka.core.interpret.readReminderTimeAnswer
import app.kusz.offka.core.port.EventRepetition
import app.kusz.offka.core.port.NewEvent
import app.kusz.offka.core.port.NewEventTime
import app.kusz.offka.core.port.RecognitionResult
import app.kusz.offka.core.time.PartOfDay
import app.kusz.offka.core.time.Said
import app.kusz.offka.core.time.SpokenClock
import app.kusz.offka.core.time.SpokenDay
import app.kusz.offka.core.time.SpokenHours
import app.kusz.offka.core.time.SpokenReminderTime
import app.kusz.offka.core.time.afterMidnight
import app.kusz.offka.core.time.alarmTimes
import app.kusz.offka.core.time.dayOf
import app.kusz.offka.core.time.exactly
import app.kusz.offka.core.time.meantAlarmHour
import app.kusz.offka.core.time.times
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

// The part of [transition] that sets reminders, which are short events in the calendar.

/** How much is known about a reminder the user asks for. Printing it reveals nothing. */
data class ReminderRequest(
    val content: String?,
    val time: ReminderTime,
    /** Which calendar gets it, once known. */
    val calendar: Long? = null,
    /** Android has been asked to add it, and may do so whatever happens to the Session. */
    val handedOver: Boolean = false,
    /** Something of it was said in a phrase whose end may be missing, so OFFKA asks before it adds the reminder. */
    val unsure: Boolean = false,
) {
    override fun toString() = "ReminderRequest"
}

/** The first day of a reminder. */
sealed interface ReminderDay {
    data class On(val date: LocalDate) : ReminderDay

    /** Of each week. */
    data class Weekday(val day: DayOfWeek) : ReminderDay

    /** Of each month that has it. */
    data class OfMonth(val day: Int) : ReminderDay
}

/** When to remind, as far as that has been said by [today]. */
data class ReminderTime(
    val today: LocalDate,
    val day: Said<ReminderDay>,
    /** "Jutro" or "w piątek", which mean another day after midnight. */
    val dayFromToday: Boolean,
    val hour: Said<SpokenClock>,
    /** Said without an hour, for which it then counts. */
    val part: PartOfDay?,
    /** "Za pół godziny", counted from when it was said. */
    val moment: ZonedDateTime?,
    val repetition: EventRepetition?,
)

/** [known] is the repetition said before. */
internal fun ReminderTime(spoken: SpokenReminderTime, now: ZonedDateTime, known: EventRepetition? = null): ReminderTime {
    val today = now.toLocalDate()
    val repetition = spoken.repetition ?: known
    val day = reminderDay(spoken, repetition, today)
    val fromToday = spoken.days.any { it !is SpokenDay.Date }
    val time = ReminderTime(today, day, fromToday, meantAlarmHour(spoken.hours), spoken.part, null, repetition)
    if (spoken.fromNow.isEmpty()) return time
    val moment = spoken.fromNow.distinct().singleOrNull()
        // Not "za 10 sekund", because the calendar knows only minutes.
        ?.takeIf { it >= Duration.ofMinutes(1) && spoken.hours.isEmpty() }
        ?.let { now.plus(it).upToMinute() }
        ?.takeIf { day == Said.Nothing || day == Said.Clear(ReminderDay.On(it.toLocalDate())) }
        ?: return time.copy(hour = Said.Unclear)
    return time.copy(
        day = Said.Clear(ReminderDay.On(moment.toLocalDate())),
        dayFromToday = false,
        hour = Said.Clear(exactly(moment.toLocalTime()).start),
        moment = moment,
    )
}

/** Rounded up, so that "za minutę" is never sooner. */
private fun ZonedDateTime.upToMinute(): ZonedDateTime =
    truncatedTo(ChronoUnit.MINUTES).let { if (it < this) it.plusMinutes(1) else it }

private fun reminderDay(spoken: SpokenReminderTime, repetition: EventRepetition?, today: LocalDate): Said<ReminderDay> {
    val days = spoken.days.distinct()
    if (repetition == EventRepetition.MONTHLY && spoken.monthDays.isNotEmpty()) {
        val ofMonth = spoken.monthDays.distinct().singleOrNull()?.takeIf { days.isEmpty() && it in 1..31 }
            ?: return Said.Unclear
        return Said.Clear(ReminderDay.OfMonth(ofMonth))
    }
    val isWeekday = days.any { it is SpokenDay.Weekday }
    if (isWeekday && repetition == EventRepetition.WEEKLY) {
        val only = days.singleOrNull() as? SpokenDay.Weekday
        if (only?.weeksAhead == 0) return Said.Clear(ReminderDay.Weekday(only.day))
    }
    // "Co miesiąc w piątek" is not the same date each month.
    val byDate = repetition == EventRepetition.MONTHLY || repetition == EventRepetition.YEARLY
    if (isWeekday && byDate && days.none { it is SpokenDay.Date }) return Said.Unclear
    return when (val day = dayOf(days, today)) {
        Said.Nothing -> Said.Nothing
        Said.Unclear -> Said.Unclear
        is Said.Clear -> Said.Clear(ReminderDay.On(day.value))
    }
}

/** What is known after [answer]. Null if that contradicts what was said before. */
private fun ReminderTime.with(answer: ReminderTime): ReminderTime? {
    if (repetition != null && repetition != answer.repetition) return null
    // "Jutro" said before midnight is asked for again after it.
    val isOver = dayFromToday && today != answer.today && (day as? Said.Clear)?.value is ReminderDay.On
    val known = if (isOver) Said.Unclear else day
    val newDay = when {
        answer.day == Said.Nothing -> known
        known !is Said.Clear -> answer.day
        else -> Said.Clear(bothDays(known.value, (answer.day as? Said.Clear)?.value ?: return null, today) ?: return null)
    }
    val newHour = when {
        answer.hour == Said.Nothing -> hour
        hour !is Said.Clear -> answer.hour
        else -> Said.Clear(bothHours(hour.value, (answer.hour as? Said.Clear)?.value ?: return null) ?: return null)
    }
    return ReminderTime(
        answer.today,
        newDay,
        if (answer.day == Said.Nothing) dayFromToday else answer.dayFromToday,
        newHour,
        answer.part ?: part,
        answer.moment ?: moment,
        answer.repetition,
    )
}

/** The day that fits [known] and [answer], where one can be more exact. Null if they contradict each other. */
private fun bothDays(known: ReminderDay, answer: ReminderDay, today: LocalDate): ReminderDay? = when {
    known == answer -> known
    // "W piątek", and then "w każdy piątek", unless that Friday is a later one.
    known is ReminderDay.On && answer is ReminderDay.Weekday ->
        (if (known.date <= today.plusWeeks(1)) answer else known).takeIf { known.date.dayOfWeek == answer.day }
    known is ReminderDay.Weekday && answer is ReminderDay.On -> answer.takeIf { it.date.dayOfWeek == known.day }
    known is ReminderDay.On && answer is ReminderDay.OfMonth -> known.takeIf { it.date.dayOfMonth == answer.day }
    known is ReminderDay.OfMonth && answer is ReminderDay.On -> answer.takeIf { it.date.dayOfMonth == known.day }
    else -> null
}

/** The same for the hour: "o ósmej", and then "o ósmej rano". */
private fun bothHours(known: SpokenClock, answer: SpokenClock): SpokenClock? {
    val times = known.alarmTimes()
    val answered = answer.alarmTimes()
    return if (times.none { it in answered }) null else if (answered.size < times.size) answer else known
}

/** What of [ReminderTime] need not be read from what else is said. */
private val ReminderTime.known: SpokenReminderTime
    get() = SpokenReminderTime(
        days = if (day == Said.Nothing) emptyList() else listOf(SpokenDay.Vague),
        hours = (hour as? Said.Clear)?.let { listOf(SpokenHours(it.value)) }.orEmpty(),
        part = part,
        repetition = repetition,
    )

/** What OFFKA has to know before it sets a reminder. */
sealed interface ReminderQuestion : Question {
    data object WhatAbout : ReminderQuestion

    /** Nothing was said about the time. */
    data object When : ReminderQuestion

    data object WhichDay : ReminderQuestion

    data object WhichHour : ReminderQuestion

    /** Everything is known, but from a phrase whose end may be missing. Printing it reveals nothing. */
    data class ConfirmReminder(val news: ReminderNews) : ReminderQuestion {
        override fun toString() = "ConfirmReminder"
    }
}

/** What OFFKA says about a reminder. Printing it reveals nothing. */
data class ReminderNews(
    val content: String,
    /** The first time. */
    val start: ZonedDateTime,
    val repetition: EventRepetition?,
    /** It skips times that would come before [start]. */
    val startsLater: Boolean,
    val today: LocalDate,
) {
    override fun toString() = "ReminderNews"
}

internal fun requested(command: Command.Remind, now: ZonedDateTime, cutOff: Boolean) =
    ReminderRequest(command.content, ReminderTime(command.time, now), unsure = cutOff)

/** [heard] is the answer to [question], which [open] holds. */
internal fun answerReminderQuestion(
    state: TurnState.InSession,
    request: ReminderRequest,
    open: OpenQuestion,
    question: ReminderQuestion,
    heard: RecognitionResult.Recognized,
    now: ZonedDateTime,
): Transition {
    val answered = state.copy(heard = heard)
    if (isRefusal(heard.text)) return say(answered, Answer.NotReminding, heard)
    if (question is ReminderQuestion.ConfirmReminder) {
        return if (isConsent(heard.text, Topic.REMINDER)) {
            addConfirmed(answered, request.copy(unsure = false), question.news, now)
        } else {
            confirmAgain(answered, open, question, heard, now)
        }
    }
    val content: String?
    val spoken: SpokenReminderTime
    if (question == ReminderQuestion.WhatAbout) {
        val words = readContentAnswer(heard.text, request.time.known) ?: return askAgain(answered, open, heard)
        content = words.content
        spoken = words.time
    } else {
        content = request.content
        spoken = readReminderTimeAnswer(
            heard.text,
            request.time.repetition,
            askedDay = question == ReminderQuestion.WhichDay,
        )
    }
    if (spoken.cannotRepeat(request.time.repetition)) return say(answered, Answer.CannotRepeatSo, heard)
    val time = request.time.with(ReminderTime(spoken, now, request.time.repetition))
        ?: return askAgain(answered, open, heard)
    val next = addOrAsk(
        answered,
        request.copy(content = content, time = time, unsure = request.unsure || heard.cutOff),
        now,
    )
    // An answer that leads to the same question has not been a clear one, but what it says counts.
    val asking = (next.state as? TurnState.InSession)?.takeIf { it.answer == Answer.Ask(question) } ?: return next
    return askAgain(answered.copy(reminder = asking.reminder), open, heard)
}

/** As [askAgain], but what is asked about is told as of [now]: "jutro" may have become "dziś". */
internal fun confirmAgain(
    state: TurnState.InSession,
    open: OpenQuestion,
    question: ReminderQuestion.ConfirmReminder,
    heard: RecognitionResult.Recognized?,
    now: ZonedDateTime,
): Transition {
    var news = question.news.copy(today = now.toLocalDate())
    if (!news.start.isAhead(now)) {
        val request = state.reminder?.takeIf { it.time.hasNext } ?: return say(state, Answer.HourPassed, heard)
        val next = request.time.next(now) as? ReminderStart.At
            ?: return addOrAsk(state.copy(heard = heard), request, now)
        news = news.copy(start = next.start, startsLater = next.later)
    }
    return askAgain(state, open.copy(question = ReminderQuestion.ConfirmReminder(news)), heard)
}

/** Just as it was confirmed, or the next time if that has passed meanwhile. */
private fun addConfirmed(
    state: TurnState.InSession,
    request: ReminderRequest,
    news: ReminderNews,
    now: ZonedDateTime,
): Transition = when {
    news.start.isAhead(now) -> add(state, request, news.copy(today = now.toLocalDate()))
    request.time.hasNext -> addOrAsk(state, request, now)
    else -> say(state, Answer.HourPassed, state.heard)
}

/** Whether there is another time after the first. There is none if it is only once, on a day that was said. */
private val ReminderTime.hasNext get() = repetition != null || day == Said.Nothing

internal fun addOrAsk(state: TurnState.InSession, request: ReminderRequest, now: ZonedDateTime): Transition {
    val content = request.content ?: return ask(state, request, ReminderQuestion.WhatAbout)
    return when (val next = request.time.next(now)) {
        ReminderStart.Passed -> say(state, Answer.HourPassed, state.heard)
        is ReminderStart.Unknown -> {
            val time = when (next.question) {
                // What was said of it is of no use, and must not contradict the answer.
                ReminderQuestion.WhichDay -> request.time.copy(day = Said.Unclear)
                ReminderQuestion.WhichHour -> request.time.copy(
                    hour = Said.Unclear,
                    part = request.time.part.takeIf { request.time.hour !is Said.Clear },
                    moment = null,
                )
                else -> request.time
            }
            ask(state, request.copy(time = time), next.question)
        }
        is ReminderStart.At -> {
            val news = ReminderNews(content, next.start, request.time.repetition, next.later, now.toLocalDate())
            if (request.unsure) {
                ask(state, request, ReminderQuestion.ConfirmReminder(news))
            } else {
                add(state, request, news)
            }
        }
    }
}

private fun ask(state: TurnState.InSession, request: ReminderRequest, question: ReminderQuestion) =
    ask(state.copy(reminder = request), question)

private fun add(state: TurnState.InSession, request: ReminderRequest, news: ReminderNews): Transition {
    val calendar = request.calendar
        ?: return say(state, Answer.CalendarFailed(CalendarProblem.REMINDER_NOT_ADDED), state.heard)
    val time = NewEventTime.Hours(news.start, news.start.plusMinutes(REMINDER_MINUTES), news.repetition)
    return Transition(
        // A question that has been answered.
        state.copy(phase = Phase.ACTING, answer = null, question = null, reminder = request.copy(handedOver = true)),
        listOf(
            TurnEffect.AddEvent(
                state.id,
                NewEvent(calendar, news.content, time, alertMinutes = 0, isBusy = false),
                Answer.ReminderSet(news),
            ),
        ),
    )
}

private sealed interface ReminderStart {
    /** [later] if it skips times that would come before. */
    data class At(val start: ZonedDateTime, val later: Boolean = false) : ReminderStart

    data class Unknown(val question: ReminderQuestion) : ReminderStart

    data object Passed : ReminderStart
}

/** The first time to remind that [isAhead]. */
private fun ReminderTime.next(now: ZonedDateTime): ReminderStart {
    val today = now.toLocalDate()
    val said = (day as? Said.Clear)?.value
    val needsDay = repetition == EventRepetition.MONTHLY || repetition == EventRepetition.YEARLY
    when {
        day == Said.Nothing && hour == Said.Nothing && part == null && repetition == null ->
            return ReminderStart.Unknown(ReminderQuestion.When)
        day == Said.Unclear || (needsDay && said == null) || (moment == null && said is ReminderDay.On && said.date < today) ->
            return ReminderStart.Unknown(ReminderQuestion.WhichDay)
    }
    if (moment != null && repetition == null) {
        return if (moment.isAhead(now)) ReminderStart.At(moment) else ReminderStart.Passed
    }
    val askHour = ReminderStart.Unknown(ReminderQuestion.WhichHour)
    val clock = (hour as? Said.Clear)?.value?.let { if (it.part == null) it.copy(part = part) else it } ?: return askHour
    if (repetition != null) {
        val time = (if (said == null) clock.onAnyDay() else SpokenHours(clock).times()?.start) ?: return askHour
        fun first(days: Sequence<LocalDate>) =
            days.take(MOST_TRIED_DAYS).firstNotNullOfOrNull { on -> aheadAt(on.atTime(time), now) }
        val start = moment?.takeIf { it.isAhead(now) }
            ?: first(repetition.daysFrom(said ?: ReminderDay.On(today), today, daily = said == null)) ?: return askHour
        val soonest = first(repetition.daysFrom(start.toLocalDate(), today))
        return ReminderStart.At(start, later = soonest != null && soonest.toLocalDate() < start.toLocalDate())
    }
    if (said is ReminderDay.On) {
        val time = SpokenHours(clock).times(now.toLocalTime().takeIf { said.date == today })?.start ?: return askHour
        // Null if the clocks skip it.
        at(said.date.atTime(time), now.zone) ?: return askHour
        return aheadAt(said.date.atTime(time), now)?.let { ReminderStart.At(it) } ?: ReminderStart.Passed
    }
    val time = clock.onAnyDay() ?: return askHour
    aheadAt(today.atTime(time), now)?.let { return ReminderStart.At(it) }
    val skippedToday = at(today.atTime(time), now.zone) == null && today.atTime(time) > now.toLocalDateTime()
    if (skippedToday) return askHour
    return aheadAt(today.plusDays(1).atTime(time), now)?.let { ReminderStart.At(it) } ?: askHour
}

/** [time], the second one if it comes twice and only that is ahead. Null if none is, or the clocks skip it. */
private fun aheadAt(time: LocalDateTime, now: ZonedDateTime): ZonedDateTime? {
    val first = at(time, now.zone) ?: return null
    return listOf(first, first.withLaterOffsetAtOverlap()).find { it.isAhead(now) }
}

/** Far enough for Android to have the event before its alert is due. */
private fun ZonedDateTime.isAhead(now: ZonedDateTime) = this >= now.plusSeconds(MARGIN_SECONDS)

/** The likely time. Midnight is clear as long as no day is said with it. */
private fun SpokenClock.onAnyDay(): LocalTime? =
    if (afterMidnight) LocalTime.of(0, minute) else SpokenHours(this).times()?.start

/** The days it can fall on, from [day] on. With [daily] every day can be the first. */
private fun EventRepetition.daysFrom(day: ReminderDay, today: LocalDate, daily: Boolean = false): Sequence<LocalDate> =
    when (day) {
        is ReminderDay.On -> when {
            daily || this == EventRepetition.DAILY -> generateSequence(day.date) { it.plusDays(1) }
            this == EventRepetition.WEEKLY -> generateSequence(day.date) { it.plusWeeks(1) }
            this == EventRepetition.MONTHLY -> daysOfMonths(day.date.dayOfMonth, day.date)
            else -> sameDays(day.date, day.date.year)
        }
        is ReminderDay.Weekday ->
            generateSequence(today.with(TemporalAdjusters.nextOrSame(day.day))) { it.plusWeeks(1) }
        is ReminderDay.OfMonth -> daysOfMonths(day.day, today)
    }

/** The days on which what begins on [start] could have begun, from [today] on. */
private fun EventRepetition.daysFrom(start: LocalDate, today: LocalDate): Sequence<LocalDate> = when (this) {
    EventRepetition.DAILY -> daysFrom(ReminderDay.On(today), today)
    EventRepetition.WEEKLY -> daysFrom(ReminderDay.Weekday(start.dayOfWeek), today)
    EventRepetition.MONTHLY -> daysFrom(ReminderDay.OfMonth(start.dayOfMonth), today)
    EventRepetition.YEARLY -> sameDays(start, today.year)
}

/** The same date in each year that has it. */
private fun sameDays(date: LocalDate, year: Int): Sequence<LocalDate> =
    generateSequence(year) { it + 1 }.map { YearMonth.of(it, date.month) }.mapNotNull { it.day(date.dayOfMonth) }

private fun daysOfMonths(day: Int, from: LocalDate): Sequence<LocalDate> =
    generateSequence(YearMonth.from(from)) { it.plusMonths(1) }.mapNotNull { it.day(day) }

private fun YearMonth.day(day: Int): LocalDate? = if (isValidDay(day)) atDay(day) else null

/** An event that has ended gets no alert, so it must have some length. */
private const val REMINDER_MINUTES = 15L

/** Longer than the 5 seconds after which the calendar counts as silent. */
private const val MARGIN_SECONDS = 10L
private const val MOST_TRIED_DAYS = 10
