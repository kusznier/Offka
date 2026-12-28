package app.kusz.offka.core.time

import app.kusz.offka.core.interpret.Word
import java.time.DateTimeException
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/** What was said about one thing, such as the day. */
sealed interface Said<out T> {
    data object Nothing : Said<kotlin.Nothing>

    /** Something impossible, or several things that differ. */
    data object Unclear : Said<kotlin.Nothing>

    data class Clear<T>(val value: T) : Said<T>
}

/** A day as it was said. Which one it is depends on today. */
sealed interface SpokenDay {
    /** "Dziś", "za trzy dni". */
    data class FromToday(val days: Int) : SpokenDay

    /** "W piątek" is the next one after today, and with [weeksAhead] that of a later week: "w przyszły piątek". */
    data class Weekday(val day: DayOfWeek, val weeksAhead: Int = 0) : SpokenDay

    /** "3 stycznia". It need not exist. */
    data class Date(val day: Int, val month: Int, val year: Int? = null, val nextYear: Boolean = false) : SpokenDay

    /** Some time, but no one day: "od piątku", "w weekend". */
    data object Vague : SpokenDay
}

/** Null if there is no such day. */
internal fun SpokenDay.on(today: LocalDate): LocalDate? = when (this) {
    is SpokenDay.FromToday -> today.plusDays(days.toLong())
    is SpokenDay.Weekday ->
        if (weeksAhead > 0) {
            today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).plusWeeks(weeksAhead.toLong())
                .with(TemporalAdjusters.nextOrSame(day))
        } else {
            today.with(TemporalAdjusters.next(day))
        }
    is SpokenDay.Date -> when {
        year != null -> dateOf(year, month, day)
        nextYear -> dateOf(today.year + 1, month, day)
        // Two leap years are at most eight years apart.
        else -> (0..8).firstNotNullOfOrNull { later ->
            dateOf(today.year + later, month, day)?.takeIf { it >= today }
        }
    }
    SpokenDay.Vague -> null
}

private fun dateOf(year: Int, month: Int, day: Int): LocalDate? = try {
    LocalDate.of(year, month, day)
} catch (_: DateTimeException) {
    null
}

/** The one day that all of [days] mean. It is unclear if it has passed. */
internal fun dayOf(days: List<SpokenDay>, today: LocalDate): Said<LocalDate> {
    if (days.isEmpty()) return Said.Nothing
    val dates = days.map { it.on(today) ?: return Said.Unclear }
    val different = dates.toSet()
    val day = different.singleOrNull() ?: run {
        // In "w piątek 8 stycznia" the weekday only has to agree with the date.
        val exact = days.zip(dates).filterNot { (spoken, _) -> spoken is SpokenDay.Weekday && spoken.weeksAhead == 0 }
            .map { it.second }.toSet().singleOrNull()
        exact?.takeIf { date -> different.all { it.dayOfWeek == date.dayOfWeek } }
    }
    return if (day == null || day < today) Said.Unclear else Said.Clear(day)
}

/** The day said from the word at [index] on, with the preposition before it. */
internal fun dayAt(words: List<Word>, index: Int): Found<SpokenDay>? {
    vagueDayAt(words, index)?.let { return Found(SpokenDay.Vague, it) }
    val start = index + if (words.at(index) in DAY_PREPOSITIONS) 1 else 0
    // The weekday looks at the preposition itself.
    laterWeekdayAt(words, index)?.let { return it }
    val day = dateAt(words, start) ?: numericDateAt(words, start)
    return day?.let { Found(it.value, start - index + it.length) }
        ?: weekdayAt(words, index)
        ?: fromTodayAt(words, start)?.let { Found(it.value, start - index + it.length) }
}

/** How many words say some time that is no one day. */
private fun vagueDayAt(words: List<Word>, index: Int): Int? {
    VAGUE_DAYS.find { words.reads(index, it) && weekdayAt(words, index) == null }?.let { return it.split(' ').size }
    roughlyFromNowAt(words, index)?.takeIf { it.value.days > 0 }?.let { return it.length }
    monthsFromNowAt(words, index)?.let { return it }
    daysInMonthAt(words, index)?.let { return it }
    // "Od piątku do 5 stycznia" is no single day, and neither is "po piątku".
    if (words.at(index) !in LIMITS) return null
    val start = index + 1
    val day = dateAt(words, start, "ego", "y", "ym") ?: numericDateAt(words, start) ?: fromTodayAt(words, start)
        ?: weekdayAt(words, start)
    return day?.let { 1 + it.length } ?: 2.takeIf { isWeekday(words.at(start)) || words.at(start) in NEAR_DAY_FORMS }
}

private fun monthsFromNowAt(words: List<Word>, index: Int): Int? {
    if (words.at(index) != "za") return null
    if (words.at(index + 1) in LONG_UNITS) return 2
    val count = cardinalAt(words, index + 1) ?: return null
    return (2 + count.length).takeIf { words.at(index + 1 + count.length) in LONG_UNITS }
}

/** "Od 3 do 5 stycznia", "3 i 4 stycznia" and "3-5 stycznia". */
private fun daysInMonthAt(words: List<Word>, index: Int): Int? {
    val start = index + when {
        words.reads(index, "w dniach od") -> 3
        words.reads(index, "w dniach") -> 2
        words.at(index) in LIMITS || words.at(index) in DAY_PREPOSITIONS -> 1
        else -> 0
    }
    if (DAY_RANGE.matches(words.at(start)) && words.at(start + 1) in MONTHS) return start + 2 - index
    if (DATE_RANGE.matchEntire(words.at(start))?.destructured?.toList()?.map { it.toInt() }
            ?.let { (day, month, lastDay, lastMonth) -> isDate(day, month) && isDate(lastDay, lastMonth) } == true
    ) {
        return start + 1 - index
    }
    val first = dayNumberAt(words, start, "ego", "y", "ym") ?: return null
    val second = start + first.length
    if (words.at(second) !in setOf("do", "a", "i", "oraz")) return null
    return dateAt(words, second + 1, "ego", "y", "ym")?.let { second + 1 + it.length - index }
}

/** "15.01" could be a day or an hour, unless "o" comes before it. With a year it is a day. */
private fun numericDateAt(words: List<Word>, index: Int): Found<SpokenDay>? {
    val (day, month, year) = NUMERIC_DATE.matchEntire(words.at(index))?.destructured ?: return null
    if (!isDate(day.toInt(), month.toInt())) return null
    if (year.isNotEmpty()) return Found(SpokenDay.Date(day.toInt(), month.toInt(), year.toInt()), 1)
    val asHour = words.getOrNull(index - 1)?.normalized.let { it == "o" || it in HOUR_NOUNS }
    return Found(SpokenDay.Vague, 1).takeIf { !asHour && words.at(index + 1) !in COUNTED }
}

private fun isDate(day: Int, month: Int) = day in 1..31 && month in 1..12

/** [endings] are those of the number of the day in words. */
private fun dateAt(words: List<Word>, index: Int, vararg endings: String = arrayOf("ego", "y")): Found<SpokenDay>? {
    val start = index + if (words.at(index) in DAY_NOUNS) 1 else 0
    val day = dayNumberAt(words, start, *endings) ?: return null
    val month = MONTHS.indexOf(words.at(start + day.length)) + 1
    if (month == 0) return null
    val date = SpokenDay.Date(day.value, month)
    val next = start + day.length + 1
    val end = next - index
    NEXT_YEAR.find { words.reads(next, it) }
        ?.let { return Found(date.copy(nextYear = true), end + it.split(' ').size) }
    val year = yearAt(words, next) ?: return Found(date, end)
    val unit = if (words.at(next + year.length) in YEAR_NOUNS) 1 else 0
    return Found(date.copy(year = year.value), end + year.length + unit)
}

private fun dayNumberAt(words: List<Word>, index: Int, vararg endings: String): Found<Int>? =
    words.at(index).takeIf(DAY_NUMBER::matches)?.let { Found(it.toInt(), 1) } ?: ordinalAt(words, index, *endings)

/** "2027" or "dwa tysiące dwudziestego siódmego". */
private fun yearAt(words: List<Word>, index: Int): Found<Int>? {
    if (YEAR.matches(words.at(index))) return Found(words.at(index).toInt(), 1)
    if (!words.reads(index, "dwa tysiace")) return null
    return ordinalAt(words, index + 2, "ego")?.let { Found(2000 + it.value, 2 + it.length) }
}

/** "Za dwa tygodnie w piątek" is the Friday of that week. */
private fun laterWeekdayAt(words: List<Word>, index: Int): Found<SpokenDay>? {
    val weeks = fromTodayAt(words, index)?.takeIf { it.value.days >= 7 && it.value.days % 7 == 0 } ?: return null
    val weekday = weekdayAt(words, index + weeks.length)?.takeIf { it.value.weeksAhead == 0 } ?: return null
    return Found(weekday.value.copy(weeksAhead = weeks.value.days / 7), weeks.length + weekday.length)
}

private fun weekdayAt(words: List<Word>, index: Int): Found<SpokenDay.Weekday>? {
    val before = NEXT_WEEK.any { words.reads(index, it) }
    var next = index + if (before) 3 else 0
    if (words.at(next) in DAY_PREPOSITIONS) next++
    val adjective = words.at(next)
    val nextOne = adjective in NEXT_ONES
    if (nextOne || adjective in THIS_ONES) next++
    val day = WEEKDAYS[words.at(next)] ?: return null
    next++
    val after = NEXT_WEEK.any { words.reads(next, it) }
    if (after) next += 3
    return Found(SpokenDay.Weekday(day, if (before || nextOne || after) 1 else 0), next - index)
}

internal fun weekdayNamed(word: String): DayOfWeek? = WEEKDAYS[word]

internal fun isWeekday(word: String) = word in WEEKDAYS || word in WEEKDAY_FORMS

private fun fromTodayAt(words: List<Word>, index: Int): Found<SpokenDay.FromToday>? {
    NEAR_DAYS[words.at(index)]?.let { return Found(SpokenDay.FromToday(it), 1) }
    if (words.at(index) != "za") return null
    val duration = durationAt(words, index + 1)?.takeIf { it.value.days > 0 } ?: return null
    return Found(SpokenDay.FromToday(duration.value.days), 1 + duration.length)
}

private val DAY_PREPOSITIONS = setOf("w", "we", "na")
private val DAY_NOUNS = setOf("dzien", "dnia", "dniu")
private val NEAR_DAYS = mapOf("dzis" to 0, "dzisiaj" to 0, "jutro" to 1, "pojutrze" to 2)
private val THIS_ONES = setOf("ten", "ta", "te", "najblizszy", "najblizsza")
private val NEXT_ONES = setOf("przyszly", "przyszla", "nastepny", "nastepna")
private val NEXT_WEEK = listOf("w przyszlym tygodniu", "w nastepnym tygodniu")
private val NEXT_YEAR = listOf("przyszlego roku", "w przyszlym roku")
private val YEAR_NOUNS = setOf("roku", "rok", "r")
private val DAY_NUMBER = Regex("""\d{1,2}""")
private val YEAR = Regex("""(19|20)\d\d""")
private val NUMERIC_DATE = Regex("""(\d{1,2})\.(\d{1,2})(?:\.(\d{4}))?""")
private val DAY_RANGE = Regex("""\d{1,2}[-–—]\d{1,2}""")
private val DATE_RANGE = Regex("""(\d{1,2})\.(\d{1,2})[-–—](\d{1,2})\.(\d{1,2})""")

/** Before a day these tell that it is not the day itself. */
private val LIMITS = setOf("od", "do", "przed", "po", "okolo", "kolo", "miedzy", "pomiedzy")
private val VAGUE_DAYS = NEXT_WEEK + listOf(
    "w tym tygodniu", "w weekend", "w ten weekend", "w przyszly weekend", "w tym miesiacu", "w przyszlym miesiacu",
)
private val LONG_UNITS = setOf("miesiac", "miesiace", "miesiecy", "rok", "lata", "lat")
private val NEAR_DAY_FORMS = setOf("jutra", "jutrem", "pojutrza")

/** After "od", "do", "po", "przed" and "między". */
private val WEEKDAY_FORMS = setOf(
    "poniedzialku", "poniedzialkiem", "wtorku", "wtorkiem", "srody", "srodzie", "czwartku", "czwartkiem",
    "piatku", "piatkiem", "soboty", "sobocie", "niedzieli",
)

/** Also after "w" and "na". */
private val WEEKDAYS = mapOf(
    "poniedzialek" to DayOfWeek.MONDAY,
    "wtorek" to DayOfWeek.TUESDAY,
    "sroda" to DayOfWeek.WEDNESDAY,
    "srode" to DayOfWeek.WEDNESDAY,
    "czwartek" to DayOfWeek.THURSDAY,
    "piatek" to DayOfWeek.FRIDAY,
    "sobota" to DayOfWeek.SATURDAY,
    "sobote" to DayOfWeek.SATURDAY,
    "niedziela" to DayOfWeek.SUNDAY,
    "niedziele" to DayOfWeek.SUNDAY,
)

internal val MONTHS = listOf(
    "stycznia", "lutego", "marca", "kwietnia", "maja", "czerwca",
    "lipca", "sierpnia", "wrzesnia", "pazdziernika", "listopada", "grudnia",
)
