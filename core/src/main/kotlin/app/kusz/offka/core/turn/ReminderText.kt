package app.kusz.offka.core.turn

import app.kusz.offka.core.port.EventRepetition
import java.time.DayOfWeek

// The Polish texts about reminders.

internal val ReminderQuestion.text: String
    get() = when (this) {
        ReminderQuestion.WhatAbout -> "O czym przypomnieć?"
        ReminderQuestion.When -> "Kiedy przypomnieć?"
        ReminderQuestion.WhichDay -> "Którego dnia?"
        ReminderQuestion.WhichHour -> "O której?"
        is ReminderQuestion.ConfirmReminder -> "Przypomnieć ${news.text}?"
    }

/** "jutro, 28 grudnia, o 17:00: Kupić mleko", "codziennie o 8:00: O lekach". */
internal val ReminderNews.text: String
    get() {
        val day = start.toLocalDate()
        val hour = "o ${start.toLocalTime().hourText}"
        val time = when (repetition) {
            null -> {
                val near = NEAR_DAYS.getOrNull((day.toEpochDay() - today.toEpochDay()).toInt())
                "${near?.let { "$it, ${day.date(today)}" } ?: day.textAfterIn(today, comma = true)}, $hour"
            }
            EventRepetition.DAILY -> "codziennie $hour"
            EventRepetition.WEEKLY -> "w ${EACH.getValue(day.dayOfWeek)} $hour"
            EventRepetition.MONTHLY -> "co miesiąc, ${day.dayOfMonth} dnia miesiąca, $hour"
            EventRepetition.YEARLY -> "co roku, ${day.date(day)}, $hour"
        }
        val from = if (startsLater) ", od ${day.date(today)}" else ""
        return "${time.replaceFirstChar(Char::lowercase)}$from: $content"
    }

private val EACH = mapOf(
    DayOfWeek.MONDAY to "każdy poniedziałek",
    DayOfWeek.TUESDAY to "każdy wtorek",
    DayOfWeek.WEDNESDAY to "każdą środę",
    DayOfWeek.THURSDAY to "każdy czwartek",
    DayOfWeek.FRIDAY to "każdy piątek",
    DayOfWeek.SATURDAY to "każdą sobotę",
    DayOfWeek.SUNDAY to "każdą niedzielę",
)
