package app.kusz.offka.core.time

import app.kusz.offka.core.interpret.Word

// Numbers in words and digits. All words are normalized, so "piątą" is "piata".

/** What was read from some words, and how many of them it took. */
internal class Found<out T>(val value: T, val length: Int)

internal fun List<Word>.at(index: Int): String = getOrNull(index)?.normalized.orEmpty()

/** Whether the words from [index] on begin with [phrase]. */
internal fun List<Word>.reads(index: Int, phrase: String): Boolean =
    phrase.split(' ').withIndex().all { (offset, word) -> at(index + offset) == word }

/** "trzy", "dwadzieścia pięć", "sto dwadzieścia" or "25". */
internal fun cardinalAt(words: List<Word>, index: Int): Found<Int>? {
    if (SHORT_NUMBER.matches(words.at(index))) return Found(words.at(index).toInt(), 1)
    val hundreds = HUNDREDS[words.at(index)] ?: return belowHundredAt(words, index)
    val rest = belowHundredAt(words, index + 1)?.takeIf { it.value > 0 } ?: return Found(hundreds, 1)
    return Found(hundreds + rest.value, 1 + rest.length)
}

private fun belowHundredAt(words: List<Word>, index: Int): Found<Int>? {
    val word = words.at(index)
    SMALL_CARDINALS[word]?.let { return Found(it, 1) }
    val tens = TENS[word] ?: return null
    val unit = SMALL_CARDINALS[words.at(index + 1)]?.takeIf { it in 1..9 } ?: return Found(tens, 1)
    return Found(tens + unit, 2)
}

/** An ordinal from 1 to 39 with one of [endings], such as "ej" for "ósmej". Both words of a longer one have the same. */
internal fun ordinalAt(words: List<Word>, index: Int, vararg endings: String): Found<Int>? {
    for (ending in endings) {
        val number = position(words.at(index), ending) ?: continue
        if (number < 20) return Found(number, 1)
        val unit = position(words.at(index + 1), ending)?.takeIf { it < 10 } ?: return Found(number, 1)
        return Found(number + unit, 2)
    }
    return null
}

private fun position(word: String, ending: String): Int? {
    val index = ORDINAL_STEMS.indexOfFirst { inflected(it, ending) == word }
    return when {
        index < 0 -> null
        index == ORDINAL_STEMS.lastIndex -> 30
        else -> index + 1
    }
}

/** Endings are those of "ósmy", which "drugi" and "trzeci" change. */
private fun inflected(stem: String, ending: String) = when {
    stem == "drug" && ending != "a" -> "drugi" + ending.removePrefix("y")
    stem == "trzeci" -> stem + ending.removePrefix("y")
    else -> stem + ending
}

/** From 1 to 20, and then 30. */
private val ORDINAL_STEMS = listOf(
    "pierwsz", "drug", "trzeci", "czwart", "piat", "szost", "siodm", "osm", "dziewiat", "dziesiat",
    "jedenast", "dwunast", "trzynast", "czternast", "pietnast", "szesnast", "siedemnast", "osiemnast",
    "dziewietnast", "dwudziest", "trzydziest",
)

private val SMALL_CARDINALS = listOf(
    "zero", "jeden", "dwa", "trzy", "cztery", "piec", "szesc", "siedem", "osiem", "dziewiec", "dziesiec",
    "jedenascie", "dwanascie", "trzynascie", "czternascie", "pietnascie", "szesnascie", "siedemnascie",
    "osiemnascie", "dziewietnascie",
).withIndex().associate { (number, word) -> word to number } + mapOf("jedna" to 1, "jedno" to 1, "dwie" to 2)

private val TENS = mapOf(
    "dwadziescia" to 20, "trzydziesci" to 30, "czterdziesci" to 40, "piecdziesiat" to 50, "szescdziesiat" to 60,
    "siedemdziesiat" to 70, "osiemdziesiat" to 80, "dziewiecdziesiat" to 90,
)
private val HUNDREDS = mapOf(
    "sto" to 100, "dwiescie" to 200, "trzysta" to 300, "czterysta" to 400, "piecset" to 500, "szescset" to 600,
    "siedemset" to 700, "osiemset" to 800, "dziewiecset" to 900,
)
private val SHORT_NUMBER = Regex("""\d{1,3}""")
