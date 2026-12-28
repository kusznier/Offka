package app.kusz.offka.core.answer

import java.time.DayOfWeek

/** The Polish weekday names, lower case, as used inside a sentence. */
internal fun weekdayName(day: DayOfWeek): String = when (day) {
    DayOfWeek.MONDAY -> "poniedziałek"
    DayOfWeek.TUESDAY -> "wtorek"
    DayOfWeek.WEDNESDAY -> "środa"
    DayOfWeek.THURSDAY -> "czwartek"
    DayOfWeek.FRIDAY -> "piątek"
    DayOfWeek.SATURDAY -> "sobota"
    DayOfWeek.SUNDAY -> "niedziela"
}

/** The Polish month names in the genitive, as used with a day of the month. */
internal val MONTH_NAMES = listOf(
    "stycznia", "lutego", "marca", "kwietnia", "maja", "czerwca",
    "lipca", "sierpnia", "września", "października", "listopada", "grudnia",
)

internal fun monthName(month: Int): String = MONTH_NAMES[month - 1]
