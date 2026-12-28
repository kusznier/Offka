package app.kusz.offka.core.time

import app.kusz.offka.core.interpret.Word

/** Everything that was said about time. Which time it is depends on now. */
data class SpokenTime(
    val days: List<SpokenDay> = emptyList(),
    val hours: List<SpokenHours> = emptyList(),
    /** "Za dwie godziny". */
    val fromNow: List<SpokenDuration> = emptyList(),
    /** "Cały dzień". */
    val wholeDay: Boolean = false,
    val repetition: Repetition? = null,
) {
    /** Whether a day or an hour was said. */
    val isSaid get() = days.isNotEmpty() || hours.isNotEmpty() || fromNow.isNotEmpty() || repetition != null
}

/** What some words say about time, and the words that say nothing about it. */
internal class TimeWords(val time: SpokenTime, val others: List<Word>)

/** With [bareHours] an hour needs no preposition: "dziesiąta" as an answer. */
internal fun readTime(words: List<Word>, bareHours: Boolean = false): TimeWords {
    val left = words.toMutableList()
    val wholeDay = left.extract(find = ::wholeDayAt).isNotEmpty()
    // Before the days: "co piątek" is not one Friday.
    val repetitions = left.extract(find = ::repetitionAt)
    // Days before hours: in "o 10 30 stycznia" the 30 is no minutes.
    val days = left.extract(find = ::dayAt)
    val hours = left.extract { all, index -> hoursAt(all, index, bareHours) }
        // "Telefon do 3 klientów o dziesiątej" has its hour. Without one the 3 could be it, so OFFKA asks.
        .ifEmpty { left.extract { all, index -> hoursAt(all, index, bareHours, doubtful = true) } }
        .toMutableList()
    val fromNow = left.extract(find = ::fromNowAt)
    val only = hours.singleOrNull()
    if (only != null && only.start.part == null) {
        // "Wieczorem kolacja o ósmej". Without an hour such a word stays in the name.
        left.extract(limit = 1, find = ::partAt).firstOrNull()
            ?.let { hours[0] = only.copy(start = only.start.copy(part = it)) }
    }
    return TimeWords(SpokenTime(days, hours, fromNow, wholeDay, repetitions.maxOrNull()), left)
}

private fun wholeDayAt(words: List<Word>, index: Int): Found<Unit>? =
    WHOLE_DAY.find { words.reads(index, it) }?.let { Found(Unit, it.split(' ').size) }

/** Takes out whatever [find] finds at any position. */
internal fun <T> MutableList<Word>.extract(limit: Int = Int.MAX_VALUE, find: (List<Word>, Int) -> Found<T>?): List<T> {
    val values = mutableListOf<T>()
    var index = 0
    while (index < size && values.size < limit) {
        val found = find(this, index)
        if (found == null) {
            index++
        } else {
            values += found.value
            subList(index, index + found.length).clear()
        }
    }
    return values
}

private val WHOLE_DAY = listOf("na caly dzien", "przez caly dzien", "caly dzien")
