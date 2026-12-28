package app.kusz.offka.core.time

import app.kusz.offka.core.interpret.Word

/** How often something was said to come again. */
enum class Repetition {
    /** "Co roku". */
    YEARLY,

    /** "Co piątek", "codziennie" and the like. */
    OTHER,
}

internal fun repetitionAt(words: List<Word>, index: Int): Found<Repetition>? {
    YEARLY.find { words.reads(index, it) }?.let { return Found(Repetition.YEARLY, it.split(' ').size) }
    OFTEN.find { words.reads(index, it) }?.let { return Found(Repetition.OTHER, it.split(' ').size) }
    // "W każdy piątek", "każdego dnia".
    val each = index + if (words.at(index) in setOf("w", "we", "na")) 1 else 0
    if (words.at(each) in EACH && words.at(each + 1).let { it in EACH_TIME || isWeekday(it) }) {
        return Found(Repetition.OTHER, each + 2 - index)
    }
    if (words.at(index) != "co") return null
    val next = words.at(index + 1)
    val number = cardinalAt(words, index + 1) ?: ordinalAt(words, index + 1, "y", "a", "e")
    return when {
        next in PERIODS || isWeekday(next) -> Found(Repetition.OTHER, 2)
        number != null -> Found(Repetition.OTHER, 1 + number.length)
        else -> null
    }
}

private val YEARLY = listOf("co roku", "co rok", "corocznie", "kazdego roku")

/** "W niedziele" is not among these, because it is also "w niedzielę". */
private val OFTEN = listOf(
    "codziennie", "cotygodniowo", "comiesiecznie", "raz w", "raz na", "w weekendy", "w dni robocze",
    "w poniedzialki", "we wtorki", "w srody", "w czwartki", "w piatki", "w soboty",
)
private val EACH = setOf("kazdy", "kazda", "kazde", "kazdego", "kazdej", "kazdym")
private val EACH_TIME = setOf(
    "dzien", "dnia", "tydzien", "tygodnia", "tygodniu", "miesiac", "miesiaca", "miesiacu", "rok", "roku",
    "weekend", "ranek", "ranka", "wieczor", "wieczora",
)
private val PERIODS = setOf(
    "dzien", "dnia", "tydzien", "miesiac", "godzine", "kwadrans", "weekend", "rano", "wieczor", "noc", "kilka", "pare",
)
