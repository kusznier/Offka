package app.kusz.offka.core.time

import app.kusz.offka.core.interpret.Word
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime

// When an alarm is to ring. Unlike in the calendar, no half of the day is likelier than the other.

/** Everything that was said about an alarm. */
data class SpokenAlarm(
    val days: List<SpokenDay> = emptyList(),
    val hours: List<SpokenHours> = emptyList(),
    /** "Za osiem godzin". */
    val fromNow: List<Duration> = emptyList(),
    /** "Rano" without an hour. */
    val part: PartOfDay? = null,
    /** "W dni robocze". Empty if it is to ring once. */
    val repeated: Set<DayOfWeek> = emptySet(),
)

internal class AlarmWords(val alarm: SpokenAlarm, val others: List<Word>)

/** Null if a repetition was said that the clock does not have, or one together with a day. */
internal fun readAlarm(words: List<Word>): AlarmWords? {
    val left = words.mapTo(mutableListOf()) { word ->
        // "Budzik na 7.10" is an hour. In the calendar it could be a day as well.
        HOUR_WITH_DOT.matchEntire(word.normalized)?.destructured
            ?.let { (hour, minute) -> Word(word.range, "$hour:$minute") } ?: word
    }
    // Before the days: "w soboty" is not one Saturday.
    val repeated = left.extract(find = ::repeatedDaysAt).distinct()
    val fromNow = left.extract(find = ::lengthFromNowAt)
    val read = readTime(left, bareHours = true)
    val time = read.time
    val impossible =
        repeated.size > 1 || time.repetition != null || time.wholeDay || time.fromNow.isNotEmpty()
    if (impossible || (repeated.isNotEmpty() && time.days.isNotEmpty())) return null
    val others = read.others.toMutableList()
    val hasHour = time.hours.isNotEmpty() || fromNow.isNotEmpty()
    val part = if (hasHour) null else others.extract(limit = 1, find = ::partAt).firstOrNull()
    return AlarmWords(
        SpokenAlarm(time.days, time.hours, fromNow, part, repeated.firstOrNull().orEmpty()),
        others,
    )
}

/** "Za osiem godzin", with every length of a timer. "Za trzy dni" is a day, and "za kwadrans ósma" an hour. */
internal fun lengthFromNowAt(words: List<Word>, index: Int): Found<Duration>? {
    if (words.at(index) != "za" || dayAt(words, index) != null || beforeHourAt(words, index) != null) return null
    return timerLengthAt(words, index + 1)?.let { Found(it.value, 1 + it.length) }
}

/** Whether the word at [index] says something about time, though perhaps nothing that OFFKA understands. */
internal fun aboutTimeAt(words: List<Word>, index: Int): Boolean {
    val word = words.at(index)
    return word.any(Char::isDigit) || word in TIME_NOUNS || isWeekday(word) || word in SEVERAL_WEEKDAYS ||
        cardinalAt(words, index) != null || timerLengthAt(words, index) != null ||
        ordinalAt(words, index, "y", "a", "e", "ego", "ej", "ym") != null
}

/** The one hour of [spoken] that is meant, though perhaps not in which half of the day. */
internal fun meantAlarmHour(spoken: List<SpokenHours>): Said<SpokenClock> {
    val hours = spoken.distinct()
    if (hours.isEmpty()) return Said.Nothing
    val only = hours.singleOrNull()?.takeIf { it.end == null && !it.vague && it.start.alarmTimes().isNotEmpty() }
    return only?.let { Said.Clear(it.start) } ?: Said.Unclear
}

/** Two times if it was not said in which half of the day. Empty if the hour does not fit the part of the day. */
internal fun SpokenClock.alarmTimes(): List<LocalTime> =
    if (afterMidnight) listOf(LocalTime.of(0, minute)) else times()

/** "O północy" and "o dwunastej w nocy" come at the end of the day they are said about. */
internal val SpokenClock.afterMidnight get() = hour == MIDNIGHT || (hour == 12 && part == PartOfDay.NIGHT)

/** When the clock rings at [time] next. Null if the clocks skip that hour then. */
internal fun nextTime(time: LocalTime, now: ZonedDateTime): ZonedDateTime? {
    // As the clock app does it, also when the clocks go back.
    fun on(daysAhead: Long) = now.toLocalDate().plusDays(daysAhead).atTime(time).atZone(now.zone).withLaterOffsetAtOverlap()
    val next = on(0).takeIf { it > now } ?: on(1)
    return next.takeIf { it.toLocalTime() == time }
}

/** "Codziennie", "w dni robocze", "w weekendy", "w poniedziałki, środy i piątki", "w każdą sobotę". */
internal fun repeatedDaysAt(words: List<Word>, index: Int): Found<Set<DayOfWeek>>? {
    EVERY_DAY.find { words.reads(index, it) }
        ?.let { return Found(DayOfWeek.entries.toSet(), it.split(' ').size) }
    rangeOfDaysAt(words, index)?.let { return it }
    var next = index + if (words.at(index) in DAY_WORDS) 1 else 0
    val each = words.at(next) in EACH_DAY
    if (each) next++
    val days = mutableSetOf<DayOfWeek>()
    var certain = each
    while (true) {
        var start = next
        if (days.isNotEmpty()) {
            if (words.at(start) in JOINING_DAYS) start++
            if (words.at(start) in DAY_WORDS) start++
            if (each && words.at(start) in EACH_DAY) start++
        }
        val group = groupOfDaysAt(words, start, each) ?: break
        days += group.value
        // "W niedziele" could be "w niedzielę" as well, unless other days next to it tell.
        certain = certain || words.at(start) !in SUNDAYS
        next = start + group.length
    }
    return Found(days.toSet(), next - index).takeIf { certain && days.isNotEmpty() }
}

/** "Od poniedziałku do piątku", also over the end of a week. */
internal fun rangeOfDaysAt(words: List<Word>, index: Int): Found<Set<DayOfWeek>>? {
    if (words.at(index) != "od" || words.at(index + 2) != "do") return null
    val first = WEEKDAYS_IN_RANGE[words.at(index + 1)] ?: return null
    val last = WEEKDAYS_IN_RANGE[words.at(index + 3)] ?: return null
    if (first == last) return null
    return Found(generateSequence(first) { it.plus(1) }.takeWhile { it != last }.toSet() + last, 4)
}

/** With [each] the days are in the singular. */
private fun groupOfDaysAt(words: List<Word>, index: Int, each: Boolean): Found<Set<DayOfWeek>>? {
    if (WORKING_DAYS.any { words.reads(index, it) }) return Found(DayOfWeek.entries.toSet() - WEEKEND, 2)
    if (words.at(index) == "weekendy" || (each && words.at(index) == "weekend")) return Found(WEEKEND, 1)
    val day = (if (each) weekdayNamed(words.at(index)) else null) ?: SEVERAL_WEEKDAYS[words.at(index)]
    return day?.let { Found(setOf(it), 1) }
}

private val HOUR_WITH_DOT = Regex("""([01]?\d|2[0-3])\.([0-5]\d)""")
private val TIME_NOUNS = setOf(
    "weekend", "weekendu", "weekendy", "dzien", "dnia", "dni", "tydzien", "tygodnia", "tygodnie", "miesiac",
    "miesiaca", "miesiace", "rok", "roku", "lata", "jutra", "jutro", "dzis", "dzisiaj", "pojutrze", "pojutrza",
    "swieta", "swieto", "swiat", "wigilie", "wigilii", "sylwestra", "wielkanoc", "wielkanocy", "ferie",
    "ferii", "wakacje", "wakacji", "rano", "rana", "ranek", "ranka", "poranek", "poranka", "wieczor", "wieczora",
    "noc", "nocy", "swit", "switu", "zmierzch", "zmierzchu", "poludnie", "poludnia", "popoludnie", "popoludnia",
    "polnoc", "polnocy", "godziny", "minuty", "pol", "chwile", "moment", "pozniej", "wczesniej", "zawsze", "stale",
    // "Do odwołania" means every day.
    "odwolania",
)

internal val WEEKEND = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)
private val EVERY_DAY = listOf("codziennie", "co dzien", "co dnia", "kazdego dnia", "w kazdy dzien")
private val WEEKDAYS_IN_RANGE = mapOf(
    "poniedzialku" to DayOfWeek.MONDAY,
    "wtorku" to DayOfWeek.TUESDAY,
    "srody" to DayOfWeek.WEDNESDAY,
    "czwartku" to DayOfWeek.THURSDAY,
    "piatku" to DayOfWeek.FRIDAY,
    "soboty" to DayOfWeek.SATURDAY,
    "niedzieli" to DayOfWeek.SUNDAY,
)
private val WORKING_DAYS = listOf("dni robocze", "dni powszednie")
private val DAY_WORDS = setOf("w", "we", "na")
private val EACH_DAY = setOf("co", "kazdy", "kazda")
private val JOINING_DAYS = setOf("i", "oraz")
private val SUNDAYS = setOf("niedziele")
private val SEVERAL_WEEKDAYS = mapOf(
    "poniedzialki" to DayOfWeek.MONDAY,
    "wtorki" to DayOfWeek.TUESDAY,
    "srody" to DayOfWeek.WEDNESDAY,
    "czwartki" to DayOfWeek.THURSDAY,
    "piatki" to DayOfWeek.FRIDAY,
    "soboty" to DayOfWeek.SATURDAY,
    "niedziele" to DayOfWeek.SUNDAY,
)
