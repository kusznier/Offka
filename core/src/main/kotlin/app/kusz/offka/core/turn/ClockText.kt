package app.kusz.offka.core.turn

import app.kusz.offka.core.port.ClockKind
import app.kusz.offka.core.port.ClockProblem
import app.kusz.offka.core.time.WEEKEND
import java.time.DayOfWeek
import java.time.Duration

// The Polish texts about timers and alarms.

internal val ClockQuestion.text: String
    get() = when (this) {
        ClockQuestion.HowLong -> "Na jak długo?"
        ClockQuestion.WhichTime -> "Na którą godzinę?"
        ClockQuestion.WhichHalfOfDay -> "Rano czy po południu?"
        is ClockQuestion.ConfirmSetting -> "Ustawić ${news.text}?"
    }

/** "minutnik na 10 minut", "budzik na jutro, 6:30", "budzik w dni robocze, 6:30". */
internal val ClockNews.text: String
    get() = when (this) {
        is ClockNews.Timer -> "minutnik na ${length.text}"
        is ClockNews.SingleAlarm ->
            "budzik na ${if (at.toLocalDate() == today) "dziś" else "jutro"}, ${at.toLocalTime().hourText}"
        is ClockNews.RepeatedAlarm ->
            "budzik ${if (atTheirEnd) nightsText(named) else repetitionText(named)}, ${time.hourText}"
    }

internal fun clockProblemText(kind: ClockKind, problem: ClockProblem): String = when (problem) {
    ClockProblem.NOT_ALLOWED ->
        "Minutniki i budziki są wyłączone, bo OFFKA nie ma zgody na wyświetlanie nad innymi aplikacjami."
    ClockProblem.NO_CLOCK -> "Nie ma aplikacji zegara."
    ClockProblem.REFUSED -> when (kind) {
        ClockKind.TIMER -> "Nie udało się ustawić minutnika."
        ClockKind.ALARM -> "Nie udało się ustawić budzika."
    }
}

/** "godzinę i 30 minut", as after "na". */
private val Duration.text: String
    get() = joined(
        listOfNotNull(
            counted(toHours(), "godzinę", "godziny", "godzin"),
            counted(toMinutesPart().toLong(), "minutę", "minuty", "minut"),
            counted(toSecondsPart().toLong(), "sekundę", "sekundy", "sekund"),
        ),
    )

private fun counted(count: Long, one: String, few: String, many: String): String? = when {
    count == 0L -> null
    count == 1L -> one
    isFew(count.toInt()) -> "$count $few"
    else -> "$count $many"
}

private fun repetitionText(days: Set<DayOfWeek>): String = when (days) {
    DayOfWeek.entries.toSet() -> "codziennie"
    DayOfWeek.entries.toSet() - WEEKEND -> "w dni robocze"
    WEEKEND -> "w weekendy"
    else -> {
        val preposition = if (days.min() == DayOfWeek.TUESDAY) "we" else "w"
        "$preposition ${joined(days.sorted().map(SEVERAL::getValue))}"
    }
}

/** "w nocy z soboty na niedzielę", because "w soboty, 0:00" could be the night before. */
private fun nightsText(days: Set<DayOfWeek>): String = when (days) {
    DayOfWeek.entries.toSet() -> "codziennie"
    DayOfWeek.entries.toSet() - WEEKEND -> "w nocy po każdym dniu roboczym"
    else -> "w nocy " + joined(days.sorted().map { "${FROM.getValue(it)} na ${TO.getValue(it.plus(1))}" })
}

private fun joined(parts: List<String>) =
    if (parts.size == 1) parts.single() else parts.dropLast(1).joinToString(", ") + " i " + parts.last()

private val FROM = mapOf(
    DayOfWeek.MONDAY to "z poniedziałku",
    DayOfWeek.TUESDAY to "z wtorku",
    DayOfWeek.WEDNESDAY to "ze środy",
    DayOfWeek.THURSDAY to "z czwartku",
    DayOfWeek.FRIDAY to "z piątku",
    DayOfWeek.SATURDAY to "z soboty",
    DayOfWeek.SUNDAY to "z niedzieli",
)
private val TO = mapOf(
    DayOfWeek.MONDAY to "poniedziałek",
    DayOfWeek.TUESDAY to "wtorek",
    DayOfWeek.WEDNESDAY to "środę",
    DayOfWeek.THURSDAY to "czwartek",
    DayOfWeek.FRIDAY to "piątek",
    DayOfWeek.SATURDAY to "sobotę",
    DayOfWeek.SUNDAY to "niedzielę",
)
private val SEVERAL = mapOf(
    DayOfWeek.MONDAY to "poniedziałki",
    DayOfWeek.TUESDAY to "wtorki",
    DayOfWeek.WEDNESDAY to "środy",
    DayOfWeek.THURSDAY to "czwartki",
    DayOfWeek.FRIDAY to "piątki",
    DayOfWeek.SATURDAY to "soboty",
    DayOfWeek.SUNDAY to "niedziele",
)
