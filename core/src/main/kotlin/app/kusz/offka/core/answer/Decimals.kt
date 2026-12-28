package app.kusz.offka.core.answer

import app.kusz.offka.core.interpret.Word
import app.kusz.offka.core.time.Found
import app.kusz.offka.core.time.at
import app.kusz.offka.core.time.cardinalAt
import java.math.BigDecimal
import java.math.RoundingMode

/** A number written with digits, including a decimal point or comma. */
private val NUMBER_TOKEN = Regex("""\d+(?:[.,]\d+)?""")
private val INTEGER_TOKEN = Regex("""\d+""")

/** "1.500" can be one and a half or one and a half thousand. */
private val UNCLEAR_TOKEN = Regex("""[1-9]\d{0,2}\.\d{3}""")

private val DIGIT_WORDS = mapOf(
    "zero" to 0, "jeden" to 1, "jedna" to 1, "jedno" to 1, "dwa" to 2, "dwie" to 2, "trzy" to 3,
    "cztery" to 4, "piec" to 5, "szesc" to 6, "siedem" to 7, "osiem" to 8, "dziewiec" to 9,
)

/** What a fractional word alone is worth, and how many words it takes. */
private class Fraction(val value: BigDecimal, val length: Int)

/** A number at [index], as digits or words, with a decimal point spoken as "przecinek" or "i pół". */
internal fun decimalAt(words: List<Word>, index: Int): Found<BigDecimal>? {
    val token = words.at(index)
    if (UNCLEAR_TOKEN.matches(token)) return null
    if (NUMBER_TOKEN.matches(token)) {
        val value = try {
            BigDecimal(token.replace(',', '.'))
        } catch (_: NumberFormatException) {
            return null
        }
        // "5 i pół".
        val half = if (INTEGER_TOKEN.matches(token) && words.at(index + 1) == "i") {
            fractionalWordAt(words, index + 2)
        } else {
            null
        }
        return if (half == null) Found(value, 1) else Found(value.add(half.value), 2 + half.length)
    }

    val integer = cardinalAt(canonical(words), index)
    if (integer != null) {
        var next = index + integer.length
        var value = BigDecimal(integer.value)
        if (words.at(next) == "i") {
            val fraction = fractionalWordAt(words, next + 1)
            if (fraction != null) {
                value = value.add(fraction.value)
                next += 1 + fraction.length
            }
        }
        val fraction = fractionAfterPointAt(words, next)
        if (fraction != null) {
            return Found(value.add(fraction.value), next + fraction.length - index)
        }
        return Found(value, next - index)
    }

    val fraction = fractionalWordAt(words, index) ?: return null
    return Found(fraction.value, fraction.length)
}

/** A whole number at [index], as digits or words. */
internal fun integerAt(words: List<Word>, index: Int): Found<Int>? {
    val token = words.at(index)
    if (INTEGER_TOKEN.matches(token)) return token.toIntOrNull()?.let { Found(it, 1) }
    return cardinalAt(words, index)
}

/** "pół", "ćwierć" and "półtora". */
private fun fractionalWordAt(words: List<Word>, index: Int): Fraction? = when (words.at(index)) {
    "pol" -> Fraction(BigDecimal("0.5"), 1)
    "cwierc" -> Fraction(BigDecimal("0.25"), 1)
    "poltora" -> Fraction(BigDecimal("1.5"), 1)
    "poltorej" -> Fraction(BigDecimal("1.5"), 1)
    else -> null
}

/** The fraction after "przecinek", read digit by digit or as one number of two or three digits. */
private fun fractionAfterPointAt(words: List<Word>, index: Int): Fraction? {
    if (words.at(index) != "przecinek") return null
    val start = index + 1
    fractionalWordAt(words, start)?.let { return Fraction(it.value, 1 + it.length) }
    val first = words.at(start)
    if (first in DIGIT_WORDS) {
        val digits = StringBuilder()
        var at = start
        while (words.at(at) in DIGIT_WORDS) {
            digits.append(DIGIT_WORDS.getValue(words.at(at)))
            at++
        }
        return Fraction(BigDecimal("0.$digits"), 1 + at - start)
    }
    val number = cardinalAt(words, start)?.takeIf { it.value in 10..999 } ?: return null
    val digits = number.value.toString()
    return Fraction(BigDecimal("0.$digits"), 1 + number.length)
}

/** Whether [value] has more than two decimal places and therefore has to be said with "Około". */
internal fun isRounded(value: BigDecimal): Boolean =
    value.compareTo(BigDecimal.ZERO) != 0 && value.stripTrailingZeros().scale() > 2

/** Whether [value] is above zero, but would be rounded to nothing. */
internal fun isTiny(value: BigDecimal): Boolean =
    value.signum() > 0 && value.setScale(2, RoundingMode.HALF_UP).signum() == 0

/** At most two decimal places, trailing zeros removed and a comma as the decimal separator. */
internal fun formatDecimal(value: BigDecimal): String {
    val rounded = if (value.compareTo(BigDecimal.ZERO) == 0) {
        BigDecimal.ZERO
    } else {
        val scaled = value.setScale(2, RoundingMode.HALF_UP)
        if (scaled.compareTo(BigDecimal.ZERO) == 0) BigDecimal.ZERO else scaled.stripTrailingZeros()
    }
    return rounded.toPlainString().replace('.', ',')
}

/** Whether [word] is a number written with digits or a simple cardinal word. */
internal fun isNumericWord(word: String): Boolean =
    NUMBER_TOKEN.matches(word) || word in DIGIT_WORDS || word in CARDINAL_WORDS || word in FRACTION_WORDS ||
        word in GENITIVE_CARDINALS

/** Whether any number in [phrase] is preceded by a minus sign or a dash, even with spaces between. */
internal fun hasSignedNumber(phrase: String, words: List<Word>): Boolean = words.any { word ->
    isNumericWord(word.normalized) && signBefore(phrase, word.range.first)
}

private fun signBefore(phrase: String, index: Int): Boolean {
    var at = index - 1
    while (at >= 0 && phrase[at].isWhitespace()) at--
    return at >= 0 && phrase[at] in SIGN_CHARS
}

private const val SIGN_CHARS = "-−–—"

/** Common genitive forms, as in "piętnaście procent z osiemdziesięciu", read as their cardinal. */
private val GENITIVE_CARDINALS = mapOf(
    "dwoch" to "dwa", "dwu" to "dwa", "trzech" to "trzy", "czterech" to "cztery",
    "pieciu" to "piec", "szesciu" to "szesc", "siedmiu" to "siedem", "osmiu" to "osiem",
    "dziewieciu" to "dziewiec", "dziesieciu" to "dziesiec",
    "jedenastu" to "jedenascie", "dwunastu" to "dwanascie", "trzynastu" to "trzynascie",
    "czternastu" to "czternascie", "pietnastu" to "pietnascie", "szesnastu" to "szesnascie",
    "siedemnastu" to "siedemnascie", "osiemnastu" to "osiemnascie", "dziewietnastu" to "dziewietnascie",
    "dwudziestu" to "dwadziescia", "trzydziestu" to "trzydziesci", "czterdziestu" to "czterdziesci",
    "piecdziesieciu" to "piecdziesiat", "szescdziesieciu" to "szescdziesiat",
    "siedemdziesieciu" to "siedemdziesiat", "osiemdziesieciu" to "osiemdziesiat",
    "dziewiecdziesieciu" to "dziewiecdziesiat",
    "stu" to "sto", "dwustu" to "dwiescie", "trzystu" to "trzysta", "czterystu" to "czterysta",
    "pieciuset" to "piecset", "szesciuset" to "szescset", "siedmiuset" to "siedemset",
    "osmiuset" to "osiemset", "dziewieciuset" to "dziewiecset",
)

private fun canonical(words: List<Word>): List<Word> = words.map { word ->
    val base = GENITIVE_CARDINALS[word.normalized] ?: return@map word
    Word(word.range, base, word.spelled)
}

private val FRACTION_WORDS = setOf("pol", "cwierc", "poltora", "poltorej", "przecinek")

private val CARDINAL_WORDS = setOf(
    "zero", "jeden", "jedna", "jedno", "dwa", "dwie", "trzy", "cztery", "piec", "szesc", "siedem", "osiem",
    "dziewiec", "dziesiec", "jedenascie", "dwanascie", "trzynascie", "czternascie", "pietnascie", "szesnascie",
    "siedemnascie", "osiemnascie", "dziewietnascie", "dwadziescia", "trzydziesci", "czterdziesci",
    "piecdziesiat", "szescdziesiat", "siedemdziesiat", "osiemdziesiat", "dziewiecdziesiat",
    "sto", "dwiescie", "trzysta", "czterysta", "piecset", "szescset", "siedemset", "osiemset", "dziewiecset",
)
