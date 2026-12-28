package app.kusz.offka.core.time

import app.kusz.offka.core.interpret.Word
import java.time.Duration
import java.time.LocalTime

enum class PartOfDay { MORNING, AFTERNOON, EVENING, NIGHT }

/** An hour as it was said. "O ósmej" can be 8:00 or 20:00. 24 is midnight at the end of a day. */
data class SpokenClock(val hour: Int, val minute: Int = 0, val part: PartOfDay? = null)

/** "O dziesiątej", or "od dziesiątej do dwunastej". [vague] is "około dziesiątej" and the like. */
data class SpokenHours(val start: SpokenClock, val end: SpokenClock? = null, val vague: Boolean = false)

/** An [end] that is not after [start] is on the next day. */
data class Hours(val start: LocalTime, val end: LocalTime? = null)

/** The one of [spoken] that is meant, if it can be told. */
internal fun meantHours(spoken: List<SpokenHours>): Said<SpokenHours> {
    val hours = spoken.distinct()
    if (hours.isEmpty()) return Said.Nothing
    return hours.singleOrNull()?.takeIf { it.times() != null }?.let { Said.Clear(it) } ?: Said.Unclear
}

/**
 * What the hours mean. An hour that could be of either half of the day and has passed [now], if that is given, is the
 * other one if it is still ahead. Null if nobody can tell.
 */
internal fun SpokenHours.times(now: LocalTime? = null): Hours? {
    // Of which day midnight is meant, nobody can tell.
    if (vague || start.hour == MIDNIGHT) return null
    val starts = start.times().ifEmpty { return null }
    val ends = end?.times()?.ifEmpty { return null }
    val sureEnd = ends?.singleOrNull()
    val likely = starts.minBy { it.likelihood }
    val usual = when {
        sureEnd == null -> likely
        // "Od siódmej do dziewiątej wieczorem": the word is about both.
        end.part != null && start.part == null -> starts.minBy { between(it, sureEnd) }
        // "Od szóstej do czternastej" does not begin in the evening.
        likely >= sureEnd -> starts.find { it < sureEnd } ?: likely
        else -> likely
    }
    val later = starts.find { now != null && usual < now && it >= now && (sureEnd == null || it < sureEnd) }
    val meant = later ?: usual
    return Hours(meant, ends?.minBy { between(meant, it) })
}

/** An hour on the clock, which means nothing else. */
internal fun exactly(time: LocalTime) =
    SpokenHours(SpokenClock(time.hour, time.minute, PartOfDay.MORNING.takeIf { time.hour in 1..11 }))

/** From [start] until [end] comes next. */
private fun between(start: LocalTime, end: LocalTime): Duration =
    Duration.between(start, end).let { if (it > Duration.ZERO) it else it.plusDays(1) }

/** What the hour can mean, at most two times. Empty if it does not fit the part of the day. */
internal fun SpokenClock.times(): List<LocalTime> {
    val hours = when {
        hour == MIDNIGHT -> listOf(0).takeIf { part == null || part == PartOfDay.NIGHT }.orEmpty()
        hour in 1..11 -> when (part) {
            null -> listOf(hour, hour + 12)
            PartOfDay.MORNING -> listOf(hour)
            PartOfDay.AFTERNOON -> listOf(hour + 12)
            PartOfDay.EVENING -> listOf(hour + 12).filter { it >= 16 }
            PartOfDay.NIGHT -> listOf(hour, hour + 12).filter { it <= 6 || it >= 21 }
        }
        else -> listOf(hour).filter {
            when (part) {
                null -> true
                PartOfDay.MORNING -> false
                PartOfDay.AFTERNOON -> it in 12..18
                PartOfDay.EVENING -> it >= 16
                PartOfDay.NIGHT -> it == 0 || it >= 21
            }
        }
    }
    return hours.map { LocalTime.of(it, minute) }
}

/** From one to six the afternoon is likely, from seven to eleven the morning. The lower, the likelier. */
private val LocalTime.likelihood get() = if (hour in 7..18) 0 else 1

/** What comes before an hour. */
private class Opening(
    val length: Int,
    /** Of the words for the hour. Empty if only what cannot be anything else is an hour. */
    val endings: List<String>,
    val preposition: String? = null,
    val vague: Boolean = false,
    val bare: Boolean = false,
)

private fun openingAt(words: List<Word>, index: Int, bare: Boolean): Opening {
    var next = index
    // "Najpóźniej o dziesiątej".
    val rough = ROUGH_WORDS.find { words.reads(index, it) }
    if (rough != null) next += rough.split(' ').size
    if (words.reads(next, "w godzinach")) {
        val from = if (words.at(next + 2) == "od") 3 else 2
        return Opening(next + from - index, listOf("ej"), "od", rough != null)
    }
    val preposition = words.at(next).takeIf { it in HOUR_PREPOSITIONS }
    if (preposition != null) next++
    // "Około", also as in "o około dziesiątej". The others only by themselves.
    val limit = words.at(next).takeIf { it in ABOUT || (preposition == null && it in HOUR_LIMITS) }
    if (limit != null) next++
    val noun = words.at(next) in HOUR_NOUNS
    if (noun) next++
    val said = limit ?: preposition
    val endings = when {
        said == null -> if (noun || bare) listOf("a", "ej") else emptyList()
        said in WITH_A -> listOf("a")
        else -> listOf("ej")
    }
    // A rough word alone, as in "jakoś", is a part of the name.
    if (rough != null && said == null) return Opening(0, emptyList())
    return Opening(next - index, endings, said, limit != null || rough != null, bare = said == null && !noun)
}

/**
 * The hours said from the word at [index] on, with the preposition before them. [bare] ones have none, as in an
 * answer. With [doubtful] also a number that may count what follows, as in "do 3 klientów".
 */
internal fun hoursAt(words: List<Word>, index: Int, bare: Boolean, doubtful: Boolean = false): Found<SpokenHours>? {
    roughlyFromNowAt(words, index)?.takeIf { it.value.minutes > 0 }
        ?.let { return Found(SpokenHours(SpokenClock(0), vague = true), it.length) }
    val opening = openingAt(words, index, bare)
    var next = index + opening.length
    rangeAt(words, next)?.let { range ->
        return Found(range.value.copy(vague = opening.vague), opening.length + range.length)
    }
    val start = clockAt(words, next, opening) ?: return null
    next += start.length
    if (!doubtful && opening.preposition in COUNTING_LIMITS && words[next - 1].isNumber && start.length == 1 &&
        words.at(next).length > 2
    ) {
        return null
    }
    // "O 3 osoby" could be either, so OFFKA asks.
    val vague = opening.vague || (opening.preposition == "o" && words[next - 1].isNumber && words.at(next) in COUNTED)
    val joining = if (opening.preposition in BETWEEN) setOf("a", "i") else setOf("do")
    if (words.at(next) in joining) {
        val endOpening = Opening(1, if (opening.preposition in BETWEEN) listOf("a") else listOf("ej"), words.at(next))
        clockAt(words, next + 1, endOpening)
            ?.let { return Found(SpokenHours(start.value, it.value, vague), next + 1 + it.length - index) }
    }
    return Found(SpokenHours(start.value, vague = vague), next - index)
}

/** "10:00-12:00" and "10-12", written as one word. */
private fun rangeAt(words: List<Word>, index: Int): Found<SpokenHours>? {
    val numbers = RANGE.matchEntire(words.at(index))?.groupValues?.drop(1)?.map { it.toIntOrNull() ?: 0 } ?: return null
    val start = SpokenClock(numbers[0], numbers[1])
    val end = SpokenClock(numbers[2], numbers[3])
    if (!start.exists || !end.exists || words.at(index + 1) in COUNTED) return null
    val part = partAt(words, index + 1)
    return Found(SpokenHours(start, end.copy(part = part?.value)), 1 + (part?.length ?: 0))
}

private fun clockAt(words: List<Word>, index: Int, opening: Opening): Found<SpokenClock>? {
    val clock = fixedAt(words, index, opening)
        ?: beforeHourAt(words, index)
        ?: afterHourAt(words, index)
        ?: digitsAt(words, index, opening)
        ?: ordinalHourAt(words, index, opening.endings)
        ?: return null
    val part = partAt(words, index + clock.length) ?: return clock
    return Found(clock.value.copy(part = part.value), clock.length + part.length)
}

private fun fixedAt(words: List<Word>, index: Int, opening: Opening): Found<SpokenClock>? = when {
    words.reads(index, "w poludnie") -> Found(SpokenClock(12), 2)
    // Not "na południe", which is a direction.
    opening.bare && opening.endings.isNotEmpty() && words.at(index) == "poludnie" -> Found(SpokenClock(12), 1)
    opening.bare && opening.endings.isNotEmpty() && words.at(index) == "polnoc" -> Found(SpokenClock(MIDNIGHT), 1)
    opening.endings.isEmpty() -> null
    words.at(index) == "poludnia" -> Found(SpokenClock(12), 1)
    words.at(index) in setOf("polnocy", "polnoca") -> Found(SpokenClock(MIDNIGHT), 1)
    else -> null
}

/** "Wpół do ósmej" and "za piętnaście ósma". */
internal fun beforeHourAt(words: List<Word>, index: Int): Found<SpokenClock>? {
    HALF_TO.find { words.reads(index, it) }?.let { half ->
        val length = half.split(' ').size
        val hour = hourNumberAt(words, index + length, "ej") ?: return null
        return Found(before(hour.value, 30), length + hour.length)
    }
    if (words.at(index) != "za") return null
    val minutes = minutesAt(words, index + 1) ?: return null
    val hour = ordinalAt(words, index + 1 + minutes.length, "a")?.takeIf { it.value <= MIDNIGHT } ?: return null
    return Found(before(hour.value, minutes.value), 1 + minutes.length + hour.length)
}

/** Half to one is after twelve, not after zero. */
private fun before(hour: Int, minutes: Int) = SpokenClock(if (hour == 1) 12 else hour - 1, 60 - minutes)

/** "Kwadrans po ósmej". */
private fun afterHourAt(words: List<Word>, index: Int): Found<SpokenClock>? {
    val minutes = minutesAt(words, index)?.takeIf { words.at(index + it.length) == "po" } ?: return null
    val hour = ordinalAt(words, index + minutes.length + 1, "ej")?.takeIf { it.value < MIDNIGHT } ?: return null
    return Found(SpokenClock(hour.value, minutes.value), minutes.length + 1 + hour.length)
}

private fun minutesAt(words: List<Word>, index: Int): Found<Int>? =
    if (words.at(index) == "kwadrans") Found(15, 1) else cardinalAt(words, index)?.takeIf { it.value in 1..59 }

/** "10:30", and if something introduces it also "10.30", "10" and "10 30". */
private fun digitsAt(words: List<Word>, index: Int, opening: Opening): Found<SpokenClock>? {
    val introduced = opening.endings.isNotEmpty()
    EXACT.matchEntire(words.at(index))?.let { match ->
        val (hour, separator, minute) = match.destructured
        val clock = SpokenClock(hour.toInt(), minute.toInt())
        return Found(clock, 1).takeIf { clock.exists && (introduced || separator == ":") }
    }
    if (!introduced || !DIGITS.matches(words.at(index))) return null
    val clock = withMinutes(words, index, Found(words.at(index).toInt(), 1)) ?: return null
    // "Na 3 osoby" is no hour, and neither is "na 18 urodziny".
    val next = words.at(index + clock.length)
    val counts = next in COUNTED || (opening.preposition == "na" && next in BIRTHDAYS)
    return clock.takeIf { clock.length > 1 || !counts || opening.preposition == "o" }
}

private fun ordinalHourAt(words: List<Word>, index: Int, endings: List<String>): Found<SpokenClock>? {
    for (ending in endings) {
        val hour = ordinalAt(words, index, ending) ?: Found(0, 1).takeIf { words.at(index) == "zerow$ending" } ?: continue
        val clock = withMinutes(words, index, hour) ?: return null
        if (clock.length > hour.length) return clock
        // "O pierwszej pomocy", "na osiemnastą rocznicę".
        val next = words.at(index + hour.length)
        val belongs = next in ORDERED.getValue(ending) || (hour.value <= 4 && next in FIRST_FEW.getValue(ending))
        return clock.takeIf { !belongs }
    }
    return null
}

/** "Dziesiątej trzydzieści" and "dziesiątej zero pięć". In "o 10 30 osób" the 30 is no minutes. */
private fun withMinutes(words: List<Word>, index: Int, hour: Found<Int>): Found<SpokenClock>? {
    val next = index + hour.length
    val minutes = when {
        TWO_DIGITS.matches(words.at(next)) -> Found(words.at(next).toInt(), 1)
        words.at(next) == "zero" -> cardinalAt(words, next + 1)?.takeIf { it.value in 0..9 }?.let { Found(it.value, 2) }
        else -> cardinalAt(words, next)?.takeIf { it.value in 10..59 }
    }?.takeIf { it.value < 60 && words.at(next + it.length) !in COUNTED }
    val clock = SpokenClock(hour.value, minutes?.value ?: 0)
    return Found(clock, hour.length + (minutes?.length ?: 0)).takeIf { clock.exists }
}

private val Word.isNumber get() = DIGITS.matches(normalized)

private fun hourNumberAt(words: List<Word>, index: Int, ending: String): Found<Int>? {
    val digits = words.at(index).takeIf(DIGITS::matches)?.let { Found(it.toInt(), 1) }
    return (digits ?: ordinalAt(words, index, ending))?.takeIf { it.value in 1..MIDNIGHT }
}

private val SpokenClock.exists get() = minute < 60 && (hour < MIDNIGHT || (hour == MIDNIGHT && minute == 0))

internal fun partAt(words: List<Word>, index: Int): Found<PartOfDay>? =
    PARTS.entries.find { words.reads(index, it.key) }?.let { Found(it.value, it.key.split(' ').size) }

internal const val MIDNIGHT = 24
private val HOUR_PREPOSITIONS = setOf("o", "na", "od")

/** After these the hour is only a limit. */
private val ABOUT = setOf("okolo", "kolo", "ok")
private val BETWEEN = setOf("miedzy", "pomiedzy")
private val HOUR_LIMITS = BETWEEN + setOf("po", "przed", "do")
private val COUNTING_LIMITS = setOf("do", "po", "przed")
private val WITH_A = BETWEEN + setOf("na", "przed")
private val ROUGH_WORDS = listOf("mniej wiecej", "najpozniej", "najwczesniej", "gdzies", "jakos")
internal val HOUR_NOUNS = setOf("godzina", "godzinie", "godzine", "godziny")

/** The recognizer may write it in two words. */
private val HALF_TO = listOf("wpol do", "w pol do")
private val PARTS = mapOf(
    "rano" to PartOfDay.MORNING,
    "nad ranem" to PartOfDay.MORNING,
    "przed poludniem" to PartOfDay.MORNING,
    "po poludniu" to PartOfDay.AFTERNOON,
    "popoludniu" to PartOfDay.AFTERNOON,
    "w poludnie" to PartOfDay.AFTERNOON,
    "wieczorem" to PartOfDay.EVENING,
    "w nocy" to PartOfDay.NIGHT,
    "po polnocy" to PartOfDay.NIGHT,
)
private val EXACT = Regex("""(\d{1,2})([:.])(\d\d)""")
private val DIGITS = Regex("""\d{1,2}""")
private val TWO_DIGITS = Regex("""\d\d""")

private val RANGE = Regex("""(\d{1,2})(?:[:.](\d\d))?[-–—](\d{1,2})(?:[:.](\d\d))?""")

/** What is counted: "na 3 osoby". */
internal val COUNTED = setOf(
    "osoby", "osob", "ludzi", "gosci", "dzieci", "minut", "minuty", "minutach", "godzin", "godziny", "godzinach",
    "dzien", "dni", "dniach", "tygodnie", "tygodni", "tygodniach", "miesiace", "miesiecy", "lata", "lat", "razy",
    "sztuki", "sztuk", "procent", "zloty", "zlote", "zlotych", "kilometry", "kilometrow", "km", "stopni",
)
private val BIRTHDAYS = setOf("urodziny", "imieniny")

/** What is often counted by ordinals, by the ending of the ordinal. */
private val ORDERED = mapOf(
    "ej" to setOf("klasy", "klasie", "rocznicy", "kategorii", "edycji"),
    "a" to setOf("klase", "rocznice", "edycje"),
)

/**
 * What is rarely more than the fourth: "o pierwszej pomocy", "na drugą dawkę". Only in the case that follows such an
 * ordinal, so that "o drugiej zmianę opon" keeps its hour.
 */
private val FIRST_FEW = mapOf(
    "ej" to setOf(
        "pomocy", "dawki", "dawce", "babci", "cioci", "corki", "corce", "siostry", "siostrze", "zony", "zonie",
        "dziewczyny", "dziewczynie", "zmiany", "zmianie", "komunii", "wojny", "wojnie", "swiatowej", "polowy",
        "polowie", "tury", "turze", "rundy", "rundzie", "ligi", "lidze", "grupy", "grupie", "strony", "stronie",
        "reki", "linii", "raty", "szczepionki", "sesji", "lekcji", "randki", "randce", "wizyty", "czesci", "fazy",
        "fazie", "pracy", "operacji", "ciazy",
    ),
    "a" to setOf(
        "pomoc", "dawke", "dawka", "babcie", "babcia", "zmiane", "zmiana", "komunie", "komunia", "wojne", "wojna",
        "polowe", "ture", "runde", "grupe", "strone", "reke", "rate", "szczepionke", "randke", "randka", "czesc",
        "faze",
    ),
)
