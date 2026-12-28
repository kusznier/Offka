package app.kusz.offka.core.time

import app.kusz.offka.core.interpret.Word

/** "Pół godziny", "dwa dni". Days are kept apart, because not each has 24 hours. */
data class SpokenDuration(val days: Int = 0, val minutes: Int = 0)

internal fun durationAt(words: List<Word>, index: Int): Found<SpokenDuration>? {
    if (words.reads(index, "pol godziny")) return Found(SpokenDuration(minutes = 30), 2)
    if (words.reads(index, "poltorej godziny")) return Found(SpokenDuration(minutes = 90), 2)
    SINGLE[words.at(index)]?.let { return Found(it, 1) }
    val count = cardinalAt(words, index) ?: return null
    if (count.value == 0) return null
    // "Dwie i pół godziny".
    if (words.reads(index + count.length, "i pol godziny")) {
        return Found(SpokenDuration(minutes = 60 * count.value + 30), count.length + 3)
    }
    val unit = UNITS[words.at(index + count.length)] ?: return null
    return Found(SpokenDuration(unit.days * count.value, unit.minutes * count.value), count.length + 1)
}

/** "Za dwie godziny" and "za godzinę i piętnaście minut", but not a number of days. */
internal fun fromNowAt(words: List<Word>, index: Int): Found<SpokenDuration>? {
    if (words.at(index) != "za") return null
    val first = durationAt(words, index + 1)?.takeIf { it.value.days == 0 } ?: return null
    val next = index + 1 + first.length
    val second = durationAt(words, next + 1)?.takeIf { it.value.days == 0 && words.at(next) in setOf("i", "oraz") }
        ?: return Found(first.value, next - index)
    return Found(SpokenDuration(minutes = first.value.minutes + second.value.minutes), next + 1 + second.length - index)
}

/** "Za około dwie godziny", "za kilka dni". Nobody can tell which time that is. */
internal fun roughlyFromNowAt(words: List<Word>, index: Int): Found<SpokenDuration>? {
    if (words.at(index) != "za" || words.at(index + 1) !in ROUGHLY) return null
    val duration = durationAt(words, index + 2) ?: UNITS[words.at(index + 2)]?.let { Found(it, 1) } ?: return null
    return Found(duration.value, 2 + duration.length)
}

private val ROUGHLY = setOf("okolo", "jakies", "jakas", "niecale", "niecala", "kilka", "pare", "kilkanascie")
private val MINUTE = SpokenDuration(minutes = 1)
private val HOUR = SpokenDuration(minutes = 60)
private val DAY = SpokenDuration(days = 1)
private val WEEK = SpokenDuration(days = 7)

private val SINGLE = mapOf(
    "minute" to MINUTE,
    "kwadrans" to SpokenDuration(minutes = 15),
    "godzine" to HOUR,
    "dzien" to DAY,
    "tydzien" to WEEK,
)
private val UNITS = mapOf(
    "minute" to MINUTE, "minuty" to MINUTE, "minut" to MINUTE,
    "godzine" to HOUR, "godziny" to HOUR, "godzin" to HOUR,
    "dzien" to DAY, "dni" to DAY,
    "tydzien" to WEEK, "tygodnie" to WEEK, "tygodni" to WEEK,
)
