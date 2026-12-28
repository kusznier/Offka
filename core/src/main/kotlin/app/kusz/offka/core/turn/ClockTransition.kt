package app.kusz.offka.core.turn

import app.kusz.offka.core.interpret.Topic
import app.kusz.offka.core.interpret.isConsent
import app.kusz.offka.core.interpret.isRefusal
import app.kusz.offka.core.interpret.readAlarmAnswer
import app.kusz.offka.core.interpret.readTimerAnswer
import app.kusz.offka.core.port.ClockSetting
import app.kusz.offka.core.port.RecognitionResult
import app.kusz.offka.core.time.PartOfDay
import app.kusz.offka.core.time.Said
import app.kusz.offka.core.time.SpokenAlarm
import app.kusz.offka.core.time.SpokenClock
import app.kusz.offka.core.time.SpokenDay
import app.kusz.offka.core.time.afterMidnight
import app.kusz.offka.core.time.alarmTimes
import app.kusz.offka.core.time.dayOf
import app.kusz.offka.core.time.exactly
import app.kusz.offka.core.time.meantAlarmHour
import app.kusz.offka.core.time.nextTime
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

// The part of [transition] that sets timers and alarms.

/** How much is known about a timer or an alarm the user asks for. Printing it reveals nothing. */
sealed interface ClockRequest {
    /** Something of it was said in a phrase whose end may be missing, so OFFKA asks before it sets anything. */
    val unsure: Boolean

    data class Timer(val length: Said<Duration>, override val unsure: Boolean = false) : ClockRequest {
        override fun toString() = "Timer"
    }

    data class Alarm(
        val day: Said<LocalDate>,
        /** Perhaps without in which half of the day. */
        val hour: Said<SpokenClock>,
        /** Said without an hour, for which it then counts. */
        val part: PartOfDay?,
        /** Empty if it is to ring once. */
        val repeated: Set<DayOfWeek>,
        /** "Dziś" was said in the evening, so "w nocy" means the coming night. */
        val tonight: Boolean = false,
        override val unsure: Boolean = false,
    ) : ClockRequest {
        override fun toString() = "Alarm"
    }
}

/** What OFFKA has to know before it sets a timer or an alarm. */
sealed interface ClockQuestion : Question {
    data object HowLong : ClockQuestion

    data object WhichTime : ClockQuestion

    data object WhichHalfOfDay : ClockQuestion

    /** Everything is known, but from a phrase whose end may be missing. Printing it reveals nothing. */
    data class ConfirmSetting(val news: ClockNews) : ClockQuestion {
        override fun toString() = "ConfirmSetting"
    }
}

/** What OFFKA says that it sets. Printing it reveals nothing. */
sealed interface ClockNews {
    data class Timer(val length: Duration) : ClockNews {
        override fun toString() = "Timer"
    }

    data class SingleAlarm(val at: ZonedDateTime, val today: LocalDate) : ClockNews {
        override fun toString() = "SingleAlarm"
    }

    data class RepeatedAlarm(
        val time: LocalTime,
        /** As they were said. */
        val named: Set<DayOfWeek>,
        /** It rings at the midnight that ends them, and so on the days after. */
        val atTheirEnd: Boolean = false,
    ) : ClockNews {
        val days get() = if (atTheirEnd) named.map { it.plus(1) }.toSet() else named

        override fun toString() = "RepeatedAlarm"
    }
}

private val ClockNews.setting: ClockSetting
    get() = when (this) {
        is ClockNews.Timer -> ClockSetting.Timer(length)
        is ClockNews.SingleAlarm -> ClockSetting.Alarm(at.toLocalTime())
        is ClockNews.RepeatedAlarm -> ClockSetting.Alarm(time, days)
    }

internal fun requested(alarm: SpokenAlarm, now: ZonedDateTime, cutOff: Boolean): ClockRequest.Alarm {
    val day = dayOf(alarm.days, now.toLocalDate())
    val hour = meantAlarmHour(alarm.hours)
    val tonight = alarm.days.isNotEmpty() && alarm.days.all { it == SpokenDay.FromToday(0) } && now.hour >= EVENING
    if (alarm.fromNow.isEmpty()) return ClockRequest.Alarm(day, hour, alarm.part, alarm.repeated, tonight, cutOff)
    // "Za osiem godzin".
    val moment = alarm.fromNow.distinct().singleOrNull()
        ?.let { now.plus(it).truncatedTo(ChronoUnit.MINUTES) }
        // Not "za 10 sekund", because the clock knows only minutes. Of an hour that comes twice it takes the later one.
        ?.takeIf { it > now && it == it.withLaterOffsetAtOverlap() }
        ?.takeIf { hour == Said.Nothing && alarm.repeated.isEmpty() }
        ?.takeIf { day == Said.Nothing || day == Said.Clear(it.toLocalDate()) }
        ?: return ClockRequest.Alarm(day, Said.Unclear, null, alarm.repeated, tonight, cutOff)
    val exact = exactly(moment.toLocalTime()).start
    return ClockRequest.Alarm(Said.Clear(moment.toLocalDate()), Said.Clear(exact), null, emptySet(), unsure = cutOff)
}

/** What keeps the clock from being used comes before the questions, which would be of no use then. */
internal fun prepareClock(state: TurnState.InSession, event: AdapterEvent.ClockChecked): Transition {
    val request = state.clock ?: return Transition(state)
    if (event.problem != null) return say(state, Answer.ClockFailed(event.kind, event.problem), state.heard)
    return setOrAsk(state, request, event.now)
}

/** [heard] is the answer to [question], which [open] holds. */
internal fun answerClockQuestion(
    state: TurnState.InSession,
    request: ClockRequest,
    open: OpenQuestion,
    question: ClockQuestion,
    heard: RecognitionResult.Recognized,
    now: ZonedDateTime,
): Transition {
    val answered = state.copy(heard = heard)
    if (isRefusal(heard.text)) return say(answered, Answer.NotSetting, heard)
    if (question is ClockQuestion.ConfirmSetting) {
        val topic = if (question.news is ClockNews.Timer) Topic.SET_TIMER else Topic.SET_ALARM
        return if (isConsent(heard.text, topic)) {
            confirmed(answered, question.news, now)
        } else {
            confirmAgain(answered, open, question, heard, now)
        }
    }
    val completed = when (request) {
        is ClockRequest.Timer ->
            readTimerAnswer(heard.text)?.let { ClockRequest.Timer(Said.Clear(it), unsure = heard.cutOff) }
        is ClockRequest.Alarm -> readAlarmAnswer(heard.text)?.let {
            val answer = requested(it, now, request.unsure || heard.cutOff)
            if (question == ClockQuestion.WhichHalfOfDay) request.inHalfOf(answer) else request.at(answer)
        }
    } ?: return askAgain(answered, open, heard)
    val next = setOrAsk(answered, completed, now)
    // An answer that leads to the same question has not been a clear one.
    val asking = (next.state as? TurnState.InSession)?.takeIf { it.answer == Answer.Ask(question) }
    return if (asking != null) {
        askAgain(answered.copy(clock = asking.clock), open, heard)
    } else {
        next
    }
}

/** As [askAgain], but what is asked about is told as of [now]: "jutro" may have become "dziś". */
internal fun confirmAgain(
    state: TurnState.InSession,
    open: OpenQuestion,
    question: ClockQuestion.ConfirmSetting,
    heard: RecognitionResult.Recognized?,
    now: ZonedDateTime,
): Transition {
    val news = question.news.asOf(now) ?: return say(state, Answer.HourPassed, heard)
    return askAgain(state, open.copy(question = ClockQuestion.ConfirmSetting(news)), heard)
}

/** What is known after [answer] to when the alarm is to ring. Null if they contradict each other. */
private fun ClockRequest.Alarm.at(answer: ClockRequest.Alarm): ClockRequest.Alarm? {
    val days = withDaysOf(answer) ?: return null
    val said = answer.hour
    if (said !is Said.Clear) return days.copy(part = answer.part ?: part)
    val clock = if (said.value.part == null) said.value.copy(part = part) else said.value
    return days.copy(hour = Said.Clear(clock))
}

/** The same after the answer to in which half of the day. It must fit the hour that was said before. */
private fun ClockRequest.Alarm.inHalfOf(answer: ClockRequest.Alarm): ClockRequest.Alarm? {
    val clock = (hour as? Said.Clear)?.value ?: return null
    val days = withDaysOf(answer) ?: return null
    val half = when (val said = answer.hour) {
        Said.Unclear -> null
        Said.Nothing -> answer.part?.let { clock.copy(part = it) }
        is Said.Clear -> {
            val meant = said.value.alarmTimes().singleOrNull()
            // "Siedemnasta" is enough for half past five.
            clock.alarmTimes().find { it == meant || (meant?.minute == 0 && it.hour == meant.hour) }
                ?.let { exactly(it).start }
        }
    }
    return half?.takeIf { it.alarmTimes().size == 1 }?.let { days.copy(hour = Said.Clear(it)) }
}

private fun ClockRequest.Alarm.withDaysOf(answer: ClockRequest.Alarm): ClockRequest.Alarm? {
    val isNew = answer.day != Said.Nothing || answer.repeated.isNotEmpty()
    val isKnown = day != Said.Nothing || repeated.isNotEmpty()
    return when {
        !isNew || (day == answer.day && repeated == answer.repeated) -> copy(unsure = answer.unsure)
        isKnown -> null
        else -> copy(
            day = answer.day, repeated = answer.repeated, tonight = answer.tonight, unsure = answer.unsure,
        )
    }
}

private fun setOrAsk(state: TurnState.InSession, request: ClockRequest, now: ZonedDateTime): Transition =
    when (request) {
        is ClockRequest.Timer -> {
            val length = (request.length as? Said.Clear)?.value
            when {
                length == null -> ask(state, request, ClockQuestion.HowLong)
                length.isZero -> say(state, Answer.TimerTooShort, state.heard)
                length > LONGEST_TIMER -> say(state, Answer.TimerTooLong, state.heard)
                else -> setUnlessUnsure(state, request, ClockNews.Timer(length), now)
            }
        }
        is ClockRequest.Alarm -> setOrAskAlarm(state, request, now)
    }

private fun setOrAskAlarm(state: TurnState.InSession, request: ClockRequest.Alarm, now: ZonedDateTime): Transition {
    val today = now.toLocalDate()
    if (request.day == Said.Unclear) {
        // The hour may have been about that day, so the answer has to name it anew.
        return ask(state, request.copy(day = Said.Nothing, hour = Said.Unclear), ClockQuestion.WhichTime)
    }
    val day = (request.day as? Said.Clear)?.value
    // No hour of such a day is the next one.
    if (day != null && day > today.plusDays(1)) return say(state, Answer.AlarmTooFar, state.heard)
    val clock = (request.hour as? Said.Clear)?.value ?: return ask(state, request, ClockQuestion.WhichTime)
    val times = clock.alarmTimes()
    if (times.isEmpty()) return ask(state, request.copy(hour = Said.Unclear), ClockQuestion.WhichTime)
    if (request.repeated.isNotEmpty()) {
        val time = times.singleOrNull() ?: return ask(state, request, ClockQuestion.WhichHalfOfDay)
        return setUnlessUnsure(state, request, ClockNews.RepeatedAlarm(time, request.repeated, clock.afterMidnight), now)
    }

    val next = times.map { nextTime(it, now) }
    val inComingNight = request.tonight && clock.part == PartOfDay.NIGHT && times.all { it.hour <= LAST_HOUR_OF_NIGHT }
    val ringsOn = if (clock.afterMidnight || inComingNight) day?.plusDays(1) else day
    // The day may leave only one half of it. A skipped hour is still one that can have been meant.
    val possible = next.filter { ringsOn == null || it == null || it.toLocalDate() == ringsOn }
    if (ringsOn != null && possible.isEmpty()) {
        return say(state, if (ringsOn <= today) Answer.HourPassed else Answer.AlarmTooFar, state.heard)
    }
    // An hour that the clocks skip.
    if (possible.all { it == null }) return ask(state, request.copy(hour = Said.Unclear), ClockQuestion.WhichTime)
    val at = possible.singleOrNull() ?: return ask(state, request, ClockQuestion.WhichHalfOfDay)
    return setUnlessUnsure(state, request, ClockNews.SingleAlarm(at, today), now)
}

/** Everything is known. Only what is unsure is asked about first. */
private fun setUnlessUnsure(state: TurnState.InSession, request: ClockRequest, news: ClockNews, now: ZonedDateTime) =
    if (request.unsure) ask(state, request, ClockQuestion.ConfirmSetting(news)) else confirmed(state, news, now)

private fun confirmed(state: TurnState.InSession, news: ClockNews, now: ZonedDateTime): Transition {
    val current = news.asOf(now) ?: return say(state, Answer.HourPassed, state.heard)
    return Transition(
        // A question that has been answered.
        state.copy(phase = Phase.ACTING, answer = null, question = null),
        listOf(TurnEffect.SetClock(state.id, current.setting, Answer.SettingClock(current))),
    )
}

/** Null if its time has passed, because the clock would take it for tomorrow's. */
private fun ClockNews.asOf(now: ZonedDateTime): ClockNews? =
    if (this is ClockNews.SingleAlarm) copy(today = now.toLocalDate()).takeIf { at > now } else this

private fun ask(state: TurnState.InSession, request: ClockRequest, question: ClockQuestion) =
    ask(state.copy(clock = request), question)

internal fun clockSet(state: TurnState.InSession, event: AdapterEvent.ClockAnswered): Transition = say(
    state.copy(clock = null),
    event.problem?.let { Answer.ClockFailed(event.kind, it) } ?: event.answer,
    state.heard,
)

/** From this hour on the night of "dziś" is the coming one. */
private const val EVENING = 16
private const val LAST_HOUR_OF_NIGHT = 6
private val LONGEST_TIMER = Duration.ofHours(24)
