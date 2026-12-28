package app.kusz.offka.core.time

import app.kusz.offka.core.interpret.Word
import java.time.Duration

// How long a timer is to run. Unlike [SpokenDuration] it knows seconds, zero and several units in a row.

/** "Na dziesięć minut", "godzinę i 30 minut", "2 godziny 5 minut 10 sekund", "półtorej godziny". */
internal fun timerLengthAt(words: List<Word>, index: Int): Found<Duration>? {
    val start = index + if (words.at(index) in setOf("na", "przez")) 1 else 0
    var next = start
    var seconds = 0L
    var last: LengthUnit? = null
    while (true) {
        val part = next + if (last != null && words.at(next) in JOINING) 1 else 0
        // "Dziesięć minut pięć minut" are two lengths.
        val found = partOfLengthAt(words, part)?.takeIf { it.unit.rank < (last?.rank ?: Int.MAX_VALUE) } ?: break
        seconds += found.seconds
        last = found.unit
        next = part + found.length
    }
    val smallest = last ?: return null
    // "Godzinę i pół".
    if (smallest.rank > SECOND.rank && words.reads(next, "i pol")) {
        seconds += smallest.seconds / 2
        next += 2
    }
    return Found(Duration.ofSeconds(seconds), next - index)
}

/** Units of a lower [rank] can follow. */
private class LengthUnit(val rank: Int, val seconds: Long)

/** [length] is how many words it took. */
private class PartOfLength(val unit: LengthUnit, val seconds: Long, val length: Int)

private fun partOfLengthAt(words: List<Word>, index: Int): PartOfLength? {
    SINGLE_UNITS[words.at(index)]?.let { return PartOfLength(it, it.seconds, 1) }
    if (words.at(index) == "polgodziny") return PartOfLength(HOUR, HOUR.seconds / 2, 1)
    HALVES[words.at(index)]?.let { halves ->
        return ALL_UNITS[words.at(index + 1)]?.let { PartOfLength(it, halves * it.seconds / 2, 2) }
    }
    DECIMAL.matchEntire(words.at(index))?.destructured?.let { (whole, tenths) ->
        return ALL_UNITS[words.at(index + 1)]
            ?.let { PartOfLength(it, (10 * whole.toLong() + tenths.toLong()) * it.seconds / 10, 2) }
    }
    val count = countAt(words, index) ?: return null
    val next = index + count.length
    // "Dwie i pół godziny".
    if (words.reads(next, "i pol")) {
        ALL_UNITS[words.at(next + 2)]
            ?.let { return PartOfLength(it, count.value * it.seconds + it.seconds / 2, count.length + 3) }
    }
    return ALL_UNITS[words.at(next)]?.let { PartOfLength(it, count.value * it.seconds, count.length + 1) }
}

private fun countAt(words: List<Word>, index: Int): Found<Int>? =
    words.at(index).takeIf(LONG_NUMBER::matches)?.let { Found(it.toInt(), 1) } ?: cardinalAt(words, index)

private val JOINING = setOf("i", "oraz")
private val HALVES = mapOf("pol" to 1, "poltorej" to 3, "poltora" to 3)
private val DECIMAL = Regex("""(\d{1,3})[.,](\d)""")

/** "86400 sekund" is a day. */
private val LONG_NUMBER = Regex("""\d{1,6}""")

private val SECOND = LengthUnit(0, 1)
private val MINUTE = LengthUnit(1, 60)
private val QUARTER = LengthUnit(1, 15 * 60)
private val HOUR = LengthUnit(2, 60 * 60)
private val DAY = LengthUnit(3, 24 * 60 * 60)
private val WEEK = LengthUnit(4, 7 * 24 * 60 * 60)

/** Without a number they mean one. */
private val SINGLE_UNITS = mapOf(
    "sekunda" to SECOND, "sekunde" to SECOND,
    "minuta" to MINUTE, "minute" to MINUTE,
    "kwadrans" to QUARTER,
    "godzina" to HOUR, "godzine" to HOUR,
    "doba" to DAY, "dobe" to DAY, "dzien" to DAY,
    "tydzien" to WEEK,
)
private val ALL_UNITS = SINGLE_UNITS + mapOf(
    "sekundy" to SECOND, "sekund" to SECOND, "sek" to SECOND, "s" to SECOND,
    "minuty" to MINUTE, "minut" to MINUTE, "min" to MINUTE,
    "kwadranse" to QUARTER, "kwadransow" to QUARTER, "kwadransa" to QUARTER,
    "godziny" to HOUR, "godzin" to HOUR, "godz" to HOUR, "h" to HOUR,
    "doby" to DAY, "dob" to DAY, "dni" to DAY, "dnia" to DAY,
    "tygodnie" to WEEK, "tygodni" to WEEK, "tygodnia" to WEEK,
)
