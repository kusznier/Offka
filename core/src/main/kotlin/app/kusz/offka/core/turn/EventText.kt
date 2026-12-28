package app.kusz.offka.core.turn

import app.kusz.offka.core.port.NewEventTime
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

// The Polish texts about the calendar.

internal val EventQuestion.text: String
    get() = when (this) {
        EventQuestion.WhatName -> "Jak nazwać wydarzenie?"
        EventQuestion.WhichDay -> "Na jaki dzień?"
        EventQuestion.WhichHour -> "O której?"
        is EventQuestion.ConfirmEvent -> "Dodać: ${summary(name, time, today)}?"
    }

/** "Dentysta, piątek 8 stycznia, od 10:00 do 11:00". */
private fun summary(name: String, time: NewEventTime, today: LocalDate): String {
    val hours = when (time) {
        is NewEventTime.Hours -> {
            val start = time.start.toLocalDateTime()
            val end = time.end.toLocalDateTime()
            val nextDay = if (end.toLocalDate() == start.toLocalDate()) "" else " następnego dnia"
            "od ${start.hourText} do ${end.hourText}$nextDay"
        }
        is NewEventTime.WholeDay -> if (time.everyYear) "cały dzień, co roku" else "cały dzień"
    }
    return "$name, ${time.firstDay.text(today)}, $hours"
}

private val NewEventTime.firstDay: LocalDate
    get() = when (this) {
        is NewEventTime.Hours -> start.toLocalDate()
        is NewEventTime.WholeDay -> day
    }

internal val AddedEvent.text: String
    get() {
        val alertText = when (alert) {
            AlertNews.None -> ""
            is AlertNews.SetFor -> {
                val on = alert.time.toLocalDate()
                val alertDay = if (on == time.firstDay) "" else "${on.text(today)}, "
                " Przypomnienie: ${alertDay}o ${alert.time.hourText}."
            }
            AlertNews.TooLate -> " Bez przypomnienia, bo jest już za późno."
            AlertNews.TooLateThisTime -> " Tym razem bez przypomnienia, bo jest już za późno."
        }
        return "Dodane: ${summary(name, time, today)}.$alertText"
    }

internal val CalendarProblem.text: String
    get() = when (this) {
        CalendarProblem.NOT_ALLOWED -> "Kalendarz jest wyłączony, bo OFFKA nie ma uprawnienia do kalendarza."
        CalendarProblem.NO_CALENDAR -> "Nie ma kalendarza, do którego można dodać wydarzenie."
        CalendarProblem.NOT_CHOSEN -> "Wybierz kalendarz w aplikacji OFFKA, na ekranie Kalendarz."
        CalendarProblem.CHOSEN_GONE -> "Nie ma już wybranego kalendarza. Wybierz inny w aplikacji OFFKA."
        CalendarProblem.CHOICE_UNREADABLE -> "Nie udało się odczytać wybranego kalendarza."
        CalendarProblem.MAYBE_ADDED -> "Nie wiem, czy wydarzenie zostało dodane. Sprawdź kalendarz."
        CalendarProblem.NOT_ADDED -> "Nie udało się dodać wydarzenia."
        CalendarProblem.REMINDER_NOT_ADDED -> "Nie udało się ustawić przypomnienia."
        CalendarProblem.REMINDER_MAYBE_ADDED -> "Nie wiem, czy przypomnienie zostało ustawione. Sprawdź kalendarz."
        CalendarProblem.NOT_READ -> "Nie udało się odczytać kalendarza."
    }

internal val DayPlan.text: String
    get() {
        val near = NEAR_DAYS.getOrNull((day.toEpochDay() - today.toEpochDay()).toInt())
        if (events.isEmpty()) {
            val still = if (someEnded) "już " else ""
            return "${near ?: day.textAfterIn(today)} nie masz ${still}nic w kalendarzu."
        }
        val named = events.joinToString(", ") { "${it.time.text} ${it.name.ifBlank { "wydarzenie bez nazwy" }}" }
        val others = when {
            more == 0 -> ""
            more == 1 -> " i jeszcze 1 wydarzenie"
            isFew(more) -> " i jeszcze $more wydarzenia"
            else -> " i jeszcze $more wydarzeń"
        }
        return "${near ?: day.text(today).replaceFirstChar(Char::uppercase)}: $named$others."
    }

private val PlannedTime.text: String
    get() = when (this) {
        is PlannedTime.From -> "o ${time.hourText}"
        is PlannedTime.Until -> "do ${time.hourText}"
        PlannedTime.WholeDay -> "cały dzień"
    }

/** "piątek 8 stycznia", and the year if it is not the next such day. */
private fun LocalDate.text(today: LocalDate): String = "${WEEKDAYS.getValue(dayOfWeek).name} ${date(today)}"

/** "W piątek 8 stycznia". */
internal fun LocalDate.textAfterIn(today: LocalDate, comma: Boolean = false): String =
    "${WEEKDAYS.getValue(dayOfWeek).afterIn}${if (comma) "," else ""} ${date(today)}"

internal fun LocalDate.date(today: LocalDate): String {
    val nextSuchDay = this < today.plusYears(1)
    return "$dayOfMonth ${MONTHS[monthValue - 1]}" + if (nextSuchDay) "" else " $year"
}

private val LocalDateTime.hourText get() = toLocalTime().hourText

internal val LocalTime.hourText get() = "$hour:${minute.toString().padStart(2, '0')}"

private class WeekdayText(val name: String, val afterIn: String)

private val WEEKDAYS = mapOf(
    DayOfWeek.MONDAY to WeekdayText("poniedziałek", "W poniedziałek"),
    DayOfWeek.TUESDAY to WeekdayText("wtorek", "We wtorek"),
    DayOfWeek.WEDNESDAY to WeekdayText("środa", "W środę"),
    DayOfWeek.THURSDAY to WeekdayText("czwartek", "W czwartek"),
    DayOfWeek.FRIDAY to WeekdayText("piątek", "W piątek"),
    DayOfWeek.SATURDAY to WeekdayText("sobota", "W sobotę"),
    DayOfWeek.SUNDAY to WeekdayText("niedziela", "W niedzielę"),
)

private val MONTHS = listOf(
    "stycznia", "lutego", "marca", "kwietnia", "maja", "czerwca",
    "lipca", "sierpnia", "września", "października", "listopada", "grudnia",
)
internal val NEAR_DAYS = listOf("Dziś", "Jutro", "Pojutrze")
