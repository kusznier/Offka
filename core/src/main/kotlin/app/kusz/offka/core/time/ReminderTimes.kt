package app.kusz.offka.core.time

import app.kusz.offka.core.interpret.COURTESIES
import app.kusz.offka.core.interpret.Word
import app.kusz.offka.core.port.EventRepetition
import java.text.Normalizer
import java.time.DayOfWeek
import java.time.Duration
import java.util.Locale

// When to remind of something. Days and hours are those of the calendar.

/** Everything that was said about when to remind. */
data class SpokenReminderTime(
    /** Also the one of "w każdy poniedziałek". */
    val days: List<SpokenDay> = emptyList(),
    /** "Dziesiątego" of each month. */
    val monthDays: List<Int> = emptyList(),
    val hours: List<SpokenHours> = emptyList(),
    /** "Za pół godziny". */
    val fromNow: List<Duration> = emptyList(),
    /** "Rano" without an hour next to it. */
    val part: PartOfDay? = null,
    val repetition: EventRepetition? = null,
    /** "Co drugi dzień", "w poniedziałki i środy" and whatever else OFFKA cannot repeat. */
    val otherRepetition: Boolean = false,
) {
    internal val hasDay get() = days.isNotEmpty() || monthDays.isNotEmpty()
    internal val hasHour get() = hours.isNotEmpty() || fromNow.isNotEmpty()
    internal val isSaid get() = hasDay || hasHour || part != null || repetition != null || otherRepetition

    /** Whether it is to come again in a way that OFFKA cannot do. [known] is the repetition said before. */
    internal fun cannotRepeat(known: EventRepetition? = null): Boolean = otherRepetition ||
        ((repetition ?: known) == EventRepetition.DAILY && days.any { it is SpokenDay.Weekday || it == SpokenDay.Vague })

    internal operator fun plus(later: SpokenReminderTime) = SpokenReminderTime(
        days + later.days,
        monthDays + later.monthDays,
        hours + later.hours,
        fromNow + later.fromNow,
        part ?: later.part,
        repetition ?: later.repetition,
        otherRepetition || later.otherRepetition,
    )
}

/** What some words say about time, and the words that say nothing about it. */
internal class ReminderTimeWords(val time: SpokenReminderTime, val others: List<Word>)

/**
 * Reads what is not [known] yet. Once the hour is, the words can speak of other times, as in "żeby zadzwonić o
 * dziesiątej", so only their end counts. If the words are a clause that [statesFact] after the time, as in "jutro, że mam
 * dentystę o dziesiątej", less of the end does. [bareHours] as in [readTime]. [monthly] is known from before. If
 * OFFKA [askedDay], "dziesiąty" is one too.
 */
internal fun readReminderTime(
    words: List<Word>,
    known: SpokenReminderTime = SpokenReminderTime(),
    bareHours: Boolean = false,
    monthly: Boolean = false,
    askedDay: Boolean = false,
    statesFact: Boolean = false,
): ReminderTimeWords {
    val left = words.toMutableList()
    if (known.hasHour || statesFact) return ReminderTimeWords(left.extractAtEnd(known, statesFact), left)

    // Before the days: "w każdy piątek" is not one Friday.
    val repeated = when {
        known.repetition != null || known.otherRepetition -> emptyList()
        known.isSaid -> listOfNotNull(left.takeRepetitionAtEnd())
        else -> left.extract(find = ::spokenRepetitionAt)
    }
    val repetition = known.repetition ?: repeated.commonRepetition()
    val everyMonth = monthly || repetition == EventRepetition.MONTHLY
    val fromNow = left.extract(find = ::lengthFromNowAt)
    val days = when {
        known.hasDay -> emptyList()
        repetition == EventRepetition.DAILY -> left.extractDaysOfDaily(words)
        else -> left.extractDays(everyMonth)
    }
    val monthDays = when {
        !everyMonth || known.hasDay || days.isNotEmpty() -> emptyList()
        else -> {
            // In an answer about the hour "10 rano" is one.
            val digits = !bareHours || repeated.isNotEmpty()
            left.extract { all, index -> dayOfMonthAt(all, index, alone = askedDay, digits) }
        }
    }
    // "Od poniedziałku do piątku" is no one day, but it could be meant to come again.
    val range = !known.hasDay && days.all { it == SpokenDay.Vague } &&
        words.indices.any { rangeOfDaysAt(words, it) != null }
    val hours = left.extract { all, index -> hoursAt(all, index, bareHours) } + left.extract(find = ::soonAt)
    val hasPart = known.part != null || fromNow.isNotEmpty() || hours.any { it.start.part != null }
    val part = if (hasPart) null else left.extract(limit = 1, find = ::partAt).firstOrNull()
    val weekdays = repeated.mapNotNull { it.weekday }.distinct()
    val several = weekdays.size > 1 || (repeated.isNotEmpty() && repeated.commonRepetition() == null)
    return ReminderTimeWords(
        SpokenReminderTime(
            days + weekdays.map { SpokenDay.Weekday(it) },
            monthDays,
            hours,
            fromNow,
            part,
            repeated.commonRepetition(),
            otherRepetition = range || several,
        ),
        left,
    )
}

/**
 * This time, whose repetition may be the one that is [known], as one that OFFKA lacks if [words] name an end or an
 * exception of it. [others] of them are left.
 */
internal fun SpokenReminderTime.limitedBy(
    words: List<Word>,
    others: List<Word>,
    known: EventRepetition?,
): SpokenReminderTime {
    val repeated = repetition ?: known ?: return this
    val limited = words.indices.any { limitAt(words, it, repeated) != null } ||
        others.indices.any { others.at(it) == "od" && dayAt(others, it)?.value == SpokenDay.Vague }
    return if (limited) copy(otherRepetition = true) else this
}

/** What comes last can still be about the reminder: "o ósmej, żeby wziąć leki, codziennie". */
private fun MutableList<Word>.extractAtEnd(known: SpokenReminderTime, statesFact: Boolean): SpokenReminderTime {
    while (lastOrNull()?.normalized in COURTESIES) removeAt(lastIndex)
    var time = SpokenReminderTime()
    while (true) {
        val all = known + time
        val repeated = if (all.repetition == null && !all.otherRepetition) takeRepetitionAtEnd() else null
        if (repeated != null) {
            time += SpokenReminderTime(
                days = listOfNotNull(repeated.weekday?.let { SpokenDay.Weekday(it) }),
                repetition = repeated.repetition,
                otherRepetition = repeated.repetition == null,
            )
            continue
        }
        val dayWanted = !all.hasDay && all.fromNow.isEmpty()
        val near = if (dayWanted) takeEnd(::nearDayAt) else null
        if (near != null) {
            time += SpokenReminderTime(days = listOf(near))
            continue
        }
        if (dayWanted && all.repetition == EventRepetition.MONTHLY) {
            val ofMonth = takeEnd { words, index -> dayOfMonthAt(words, index, alone = false) }
            if (ofMonth != null) {
                time += SpokenReminderTime(monthDays = listOf(ofMonth))
                continue
            }
        }
        val hour = all.hours.singleOrNull()
        // "Że mam koncert wieczorem" tells when that is.
        val partWanted = !statesFact && hour != null && hour.start.part == null && all.part == null
        val part = if (partWanted) takeEnd(::partAt) else null
        if (part != null) {
            time += SpokenReminderTime(part = part)
            continue
        }
        // "Żeby pójść do dentysty w piątek": the day of the one or of the other, so OFFKA asks and keeps the words.
        // What comes every day has no such day: "codziennie o ósmej, żeby uczyć się na egzamin w piątek".
        val unclear = dayWanted && !statesFact && all.repetition != EventRepetition.DAILY &&
            endsWith { words, index -> dayAt(words, index)?.takeIf { it.value != SpokenDay.Vague } }
        return if (unclear) time + SpokenReminderTime(days = listOf(SpokenDay.Vague)) else time
    }
}

/** Not "na jutro", which mostly tells what something is for: "kupić bilety na jutro". */
private fun nearDayAt(words: List<Word>, index: Int): Found<SpokenDay>? =
    dayAt(words, index)
        ?.takeIf { it.value is SpokenDay.FromToday && words.at(index) != "na" && words.at(index - 1) != "na" }

private fun <T> List<Word>.endsWith(find: (List<Word>, Int) -> Found<T>?): Boolean {
    val start = indices.find { index -> find(this, index)?.let { index + it.length == size } == true } ?: return false
    return at(start) != "na"
}

/** Takes out what [find] finds, if nothing but polite words follows it. */
private fun <T> MutableList<Word>.takeEnd(find: (List<Word>, Int) -> Found<T>?): T? {
    val end = indexOfLast { it.normalized !in COURTESIES } + 1
    for (index in 0 until end) {
        val found = find(this, index)?.takeIf { index + it.length == end } ?: continue
        subList(index, size).clear()
        return found.value
    }
    return null
}

/** Also "codziennie oprócz niedzieli", but as a repetition that OFFKA lacks. */
private fun MutableList<Word>.takeRepetitionAtEnd(): SpokenRepetition? {
    takeEnd(::spokenRepetitionAt)?.let { return it }
    val end = indexOfLast { it.normalized !in COURTESIES } + 1
    val limit = (0 until end).find { index ->
        limitAt(this, index, EventRepetition.DAILY)?.let { index + it >= end } == true
    } ?: return null
    val before = take(limit).dropLastWhile { it.normalized in BEFORE_LIMITS }.toMutableList()
    before.takeEnd(::spokenRepetitionAt) ?: return null
    subList(before.size, size).clear()
    return SpokenRepetition(null)
}

/** "Codziennie w piątek" is not possible, but "codziennie o egzaminie w piątek" is. [words] are all that was said. */
private fun MutableList<Word>.extractDaysOfDaily(words: List<Word>): List<SpokenDay> {
    val content = toMutableList()
    content.extractDays(monthly = false)
    content.extract { all, index -> hoursAt(all, index, bare = false) }
    var next = 0
    return extract { all, index ->
        if (index < next) return@extract null
        val found = dayAt(all, index) ?: return@extract null
        val before = words.getOrNull(words.indexOf(all[index]) - 1)
        if (found.value is SpokenDay.Weekday && before in content) {
            // All of "w piątek" stays, not only its "w".
            next = index + found.length
            null
        } else {
            found
        }
    }
}

/** With another day said, "do piątku" is a part of what to remind of: "jutro o oddaniu książki do piątku". */
private fun MutableList<Word>.extractDays(monthly: Boolean): List<SpokenDay> {
    var next = 0
    val clear = extract { words, index ->
        if (index < next) return@extract null
        val found = dayAt(words, index)
        if (found?.value == SpokenDay.Vague) {
            next = index + found.length
            null
        } else {
            found
        }
    }
    return clear.ifEmpty { extract(find = ::dayAt) }
        .ifEmpty { if (monthly) emptyList() else extract(find = ::dayWithoutMonthAt) }
}

/** "Dziesiątego o ósmej": of which month is not said, unless it comes each month. */
private fun dayWithoutMonthAt(words: List<Word>, index: Int): Found<SpokenDay>? {
    val day = dayOfMonthAt(words, index, alone = false) ?: return null
    val next = words.at(index + day.length)
    return Found(SpokenDay.Vague, day.length).takeIf { next.isEmpty() || next in AFTER_TIME }
}

/**
 * "Dziesiątego", "dnia 10", "10 dnia miesiąca", and with [digits] "10" at the beginning. [alone] also "dziesiąty".
 * There may be no such day.
 */
private fun dayOfMonthAt(words: List<Word>, index: Int, alone: Boolean, digits: Boolean = true): Found<Int>? {
    var next = index
    val nounBefore = words.at(next) in DAY_OF_MONTH
    if (nounBefore) next++
    val written = DAY_WITH_ENDING.matchEntire(words.at(next))?.let { Found(it.groupValues[1].toInt(), 1) }
    val plain = words.at(next).takeIf(DAY_NUMBER::matches)?.let { Found(it.toInt(), 1) }
    val ordinal = if (alone) ordinalAt(words, next, "ego", "y") else ordinalAt(words, next, "ego")
    val number = written ?: plain ?: ordinal ?: return null
    next += number.length
    val nounAfter = words.at(next) in DAY_OF_MONTH
    if (nounAfter) next++
    if (words.at(next) == "miesiaca") next++
    val onlyDigits = number === plain && !nounBefore && !nounAfter
    // "Co miesiąc 10 o ósmej", but not "2 bilety".
    if (onlyDigits) {
        val first = index == 0 || (alone && words.take(index).all { it.normalized in COURTESIES || it.normalized == "na" })
        val last = words.at(next).isEmpty() || words.at(next) in AFTER_TIME || words.at(next) in COURTESIES
        if (!digits || !first || !last) return null
    }
    return Found(number.value, next - index)
}

/** "Za chwilę": nobody can tell when that is. */
private fun soonAt(words: List<Word>, index: Int): Found<SpokenHours>? =
    SOON.find { words.reads(index, it) }?.let { Found(SpokenHours(SpokenClock(0), vague = true), it.split(' ').size) }

/** [repetition] is null if OFFKA does not have it. */
private class SpokenRepetition(val repetition: EventRepetition?, val weekday: DayOfWeek? = null)

/** Null if there is none, or none that OFFKA has. */
private fun List<SpokenRepetition>.commonRepetition(): EventRepetition? = map { it.repetition }.distinct().singleOrNull()

private fun spokenRepetitionAt(words: List<Word>, index: Int): Found<SpokenRepetition>? {
    REPETITIONS.forEach { (repetition, phrases) ->
        phrases.find { words.reads(index, it) }
            ?.let { return Found(SpokenRepetition(repetition), it.split(' ').size) }
    }
    OTHER_REPETITIONS.find { words.reads(index, it) }
        ?.let { return Found(SpokenRepetition(null), it.split(' ').size) }
    if (words.at(index) != "od") {
        repeatedDaysAt(words, index)?.let { days ->
            val repetition = when (days.value.size) {
                DayOfWeek.entries.size -> SpokenRepetition(EventRepetition.DAILY)
                1 -> SpokenRepetition(EventRepetition.WEEKLY, days.value.single())
                else -> SpokenRepetition(null)
            }
            return Found(repetition, days.length)
        }
    }
    // "W niedzielę" is once, and only its spelling tells.
    if (words.at(index) == "w" && words.at(index + 1) == "niedziele" && 'ę' !in words[index + 1].spelledInLowerCase) {
        return Found(SpokenRepetition(EventRepetition.WEEKLY, DayOfWeek.SUNDAY), 2)
    }
    val other = otherRepetitionAt(words, index) ?: return null
    // "Co drugi dzień", "raz na dwa tygodnie".
    val period = words.at(index + other)
    return Found(SpokenRepetition(null), if (period in PERIODS || isWeekday(period)) other + 1 else other)
}

/** How many words say a repetition that OFFKA does not have. */
private fun otherRepetitionAt(words: List<Word>, index: Int): Int? {
    // "Co kwartał", "każdego lata".
    if ((words.at(index) == "co" || words.at(index) in EACH_ONE) && words.at(index + 1) in OTHER_PERIODS) return 2
    // "Dwa razy dziennie".
    cardinalAt(words, index)?.let { count ->
        val next = index + count.length
        if (words.at(next) == "razy" && words.at(next + 1) in setOf("dziennie", "w", "na")) return count.length + 2
    }
    // "Każdego dziesiątego", "w każdy pierwszy poniedziałek".
    if (words.at(index) in EACH_ONE) {
        ordinalAt(words, index + 1, "y", "a", "ego", "ej")?.let { return 1 + it.length }
    }
    // "Jeszcze raz w piątek" is once, but "raz na dwa tygodnie" is not.
    if (words.at(index) == "raz") return 3.takeIf { words.at(index + 1) == "na" && cardinalAt(words, index + 2) != null }
    return repetitionAt(words, index)?.length
}

private val Word.spelledInLowerCase get() = Normalizer.normalize(spelled, Normalizer.Form.NFC).lowercase(Locale.ROOT)

/** How many words name an exception or an end of what comes again with [repetition]. OFFKA has neither. */
private fun limitAt(words: List<Word>, index: Int, repetition: EventRepetition): Int? = when (words.at(index)) {
    "oprocz", "procz", "poza", "wyjatkiem", "bez" -> exceptionAt(words, index + 1)
    // "Ale nie w niedzielę".
    "nie" -> if (words.at(index + 1) in setOf("w", "we")) exceptionAt(words, index + 1) else null
    "przez" -> lengthOfPeriodAt(words, index + 1, repetition)
    "do" -> endAt(words, index + 1, repetition)
    else -> null
}?.let { 1 + it }

/** "Niedzieli", "soboty i niedzieli", "weekendów". */
private fun exceptionAt(words: List<Word>, index: Int): Int? {
    var next = index
    while (true) {
        var start = next
        if (next > index && words.at(start) in setOf("i", "oraz")) start++
        if (words.at(start) in setOf("w", "we")) start++
        val word = words.at(start)
        if (!isWeekday(word) && word !in SEVERAL_FREE_DAYS && FREE_DAYS.none(word::startsWith)) break
        next = start + 1
    }
    return (next - index).takeIf { it > 0 }
}

/** "Tydzień", "cały miesiąc", "najbliższe dwa tygodnie". Not "cały dzień", which belongs to what to remind of. */
private fun lengthOfPeriodAt(words: List<Word>, index: Int, repetition: EventRepetition): Int? {
    var next = index
    while (words.at(next) in BEFORE_LENGTHS) next++
    cardinalAt(words, next)?.let { next += it.length }
    val lasting = if (repetition == EventRepetition.YEARLY) setOf("lata", "lat") else LASTING
    return (next + 1 - index).takeIf { words.at(next) in lasting }
}

/**
 * "Piątku", "marca", "5 stycznia", "końca roku", "odwołania". What comes once a year can have such a deadline itself,
 * as in "złożyć PIT do 30 kwietnia", and what comes once a month "do dziesiątego".
 */
private fun endAt(words: List<Word>, index: Int, repetition: EventRepetition): Int? {
    if (words.at(index) == "odwolania" || YEAR.matches(words.at(index))) return 1
    if (repetition == EventRepetition.YEARLY) return null
    if (words.at(index) in MONTHS || words.at(index) in SEASONS) return 1
    if (words.at(index) == "konca") {
        val period = index + if (words.at(index + 1) in WHICH_PERIODS) 2 else 1
        return (period + 1 - index).takeIf { words.at(period).let { it in ENDING || it in MONTHS || it in SEASONS } }
    }
    if (words.at(index) in WHICH_PERIODS && words.at(index + 1).let { it in ENDING || isWeekday(it) }) return 2
    dayAt(words, index - 1)?.takeIf { it.value == SpokenDay.Vague }?.let { return it.length - 1 }
    if (repetition == EventRepetition.MONTHLY) return null
    val day = dayOfMonthAt(words, index, alone = false)?.takeIf { !words.at(index).all(Char::isDigit) } ?: return null
    return day.length.takeIf { words.at(index + it).isEmpty() || words.at(index + it) in AFTER_TIME }
}

private val YEAR = Regex("""20\d\d""")
private val BEFORE_LIMITS = setOf("z", "ale", "tylko", "az", "i")
private val FREE_DAYS = listOf("weekend", "sobot", "niedziel", "swiat", "swiet")
private val SEVERAL_FREE_DAYS = setOf(
    "poniedzialki", "poniedzialkow", "poniedzialkami", "wtorki", "wtorkow", "wtorkami", "srod", "srodami",
    "czwartki", "czwartkow", "czwartkami", "piatki", "piatkow", "piatkami", "dni", "dniami",
)
private val BEFORE_LENGTHS =
    setOf("caly", "cale", "najblizszy", "najblizsze", "nastepny", "nastepne", "kolejne", "kilka", "pare")
private val LASTING =
    setOf("dni", "tydzien", "tygodnie", "tygodni", "miesiac", "miesiace", "miesiecy", "rok", "lata", "lat")
private val ENDING = setOf("tygodnia", "miesiaca", "roku", "kwartalu", "semestru")
private val WHICH_PERIODS = setOf("tego", "przyszlego", "nastepnego", "przyszlej", "nastepnej")
private val SEASONS =
    setOf("weekendu", "swiat", "wakacji", "ferii", "wielkanocy", "sylwestra", "wiosny", "lata", "jesieni", "zimy")

private val REPETITIONS = mapOf(
    EventRepetition.DAILY to listOf("raz dziennie"),
    EventRepetition.WEEKLY to
        listOf("co tydzien", "kazdego tygodnia", "raz w tygodniu", "raz na tydzien", "cotygodniowo"),
    EventRepetition.MONTHLY to
        listOf("co miesiac", "kazdego miesiaca", "raz w miesiacu", "raz na miesiac", "comiesiecznie"),
    EventRepetition.YEARLY to listOf("co roku", "co rok", "corocznie", "kazdego roku", "raz w roku", "raz na rok"),
)
private val OTHER_REPETITIONS = listOf(
    "co chwile", "co jakis czas", "co pol roku", "co pol", "co poltorej", "kwartalnie", "polrocznie",
    "co dzien roboczy", "kazdego dnia roboczego", "w kazdy dzien roboczy",
)

/** Also the months: "co styczeń", "każdego stycznia". */
private val OTHER_PERIODS = MONTHS + setOf(
    "kwartal", "kwartalu", "semestr", "semestru", "polrocze", "polrocza", "sezon", "sezonu", "dekade", "dobe",
    "minute", "sekunde", "popoludnie", "popoludnia", "poranek", "poranka", "wiosne", "wiosny", "lato", "lata",
    "jesien", "jesieni", "zime", "zimy", "swieta", "styczen", "luty", "marzec", "kwiecien", "maj", "czerwiec",
    "lipiec", "sierpien", "wrzesien", "pazdziernik", "listopad", "grudzien",
)
private val PERIODS = setOf(
    "dzien", "dni", "tydzien", "tygodnie", "tygodni", "tygodniu", "miesiac", "miesiace", "miesiecy", "miesiacu",
    "rok", "roku", "lata", "lat", "godzine", "godziny", "godzin", "minute", "minuty", "minut",
    "kwartal", "kwartaly", "kwartalow",
)
private val EACH_ONE = setOf("kazdy", "kazda", "kazde", "kazdego", "kazdej")
private val SOON = listOf("za chwile", "za chwileczke", "za moment", "za jakis czas")
private val DAY_OF_MONTH = setOf("dnia", "dzien")
private val DAY_NUMBER = Regex("""\d{1,2}""")
private val DAY_WITH_ENDING = Regex("""(\d{1,2})-?(?:go|ego|tego)""")

/** What can follow a time and begins something else. */
private val AFTER_TIME = setOf("o", "na", "rano", "wieczorem", "po", "w")
