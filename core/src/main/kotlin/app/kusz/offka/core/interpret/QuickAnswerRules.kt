package app.kusz.offka.core.interpret

import app.kusz.offka.core.answer.Conversion
import app.kusz.offka.core.answer.Sum
import app.kusz.offka.core.answer.SumOperator
import app.kusz.offka.core.answer.decimalAt
import app.kusz.offka.core.answer.hasSignedNumber
import app.kusz.offka.core.answer.integerAt
import app.kusz.offka.core.answer.isNumericWord
import app.kusz.offka.core.answer.isUnitWord
import app.kusz.offka.core.answer.unitAt
import app.kusz.offka.core.time.SpokenDay
import app.kusz.offka.core.time.at
import app.kusz.offka.core.time.dayAt

/** Time, date and weekday questions, battery, sums and unit conversions. */
internal fun quickAnswer(phrase: String): Command? {
    val spoken = phrase.replace("%", " procent ")
    val words = withoutCourtesies(wordsOf(spoken))
    if (words.isEmpty()) return null
    timeQuestion(words)?.let { return it }
    weekdayQuestion(words)?.let { return it }
    dateQuestion(words)?.let { return it }
    batteryQuestion(words)?.let { return it }
    if (spoken.any { it in CURRENCY_SYMBOLS }) return null
    // A minus written before a number would be lost when the words are read, so it is never guessed as a positive one.
    if (hasSignedNumber(spoken, words)) return null
    calculation(words)?.let { return it }
    conversion(words)?.let { return it }
    return null
}

/** Tells a phrase that is trying to be a sum or a conversion from a bare music name. */
internal fun looksLikeMath(words: List<Word>): Boolean {
    val norm = words.map { it.normalized }
    if (norm.any { it in MATH_WORDS }) return true
    return norm.any(::isUnitWord) && norm.any(::isNumericWord)
}

private fun withoutCourtesies(words: List<Word>): List<Word> =
    words.filterNot { it.normalized in COURTESIES }

private fun timeQuestion(words: List<Word>): Command.AskTime? {
    val norm = words.map { it.normalized }
    if (norm == listOf("ktory", "jest", "czas")) return Command.AskTime
    if (norm.firstOrNull() !in setOf("ktora", "jaka")) return null
    if (norm.none { it in setOf("godzina", "godzine") }) return null
    if (norm.any { it !in TIME_QUESTION_WORDS }) return null
    return Command.AskTime
}

private fun dateQuestion(words: List<Word>): Command.AskDate? {
    val norm = words.map { it.normalized }
    if (norm.firstOrNull() !in BATTERY_OPENINGS) return null
    if (norm.any { it !in DATE_QUESTION_WORDS }) return null
    if (norm.none { it in DAY_WORDS || it in DATE_WORDS }) return null
    return Command.AskDate
}

private fun weekdayQuestion(words: List<Word>): Command.AskWeekday? {
    val norm = words.map { it.normalized }
    if (norm.firstOrNull() !in QUESTION_OPENINGS) return null
    val weekdayAt = norm.indexOf("tygodnia")
    if (weekdayAt < 0) return null
    val before = norm.subList(0, weekdayAt)
    if (before.none { it in DAY_WORDS }) return null
    if (before.any { it !in BEFORE_WEEKDAY_WORDS }) return null

    var after = weekdayAt + 1
    while (after < words.size && words[after].normalized in WEEKDAY_FILLERS) after++
    val rest = words.drop(after)
    if (rest.isEmpty()) {
        // "Jaki dzień tygodnia będzie?" asks about a day that was not said.
        if (words.lastOrNull()?.normalized in WEEKDAY_FUTURE_FILLERS) return null
        return Command.AskWeekday(SpokenDay.FromToday(0))
    }
    val day = dayAt(rest, 0) ?: return null
    if (day.length != rest.size) return null
    return Command.AskWeekday(day.value)
}

private fun batteryQuestion(words: List<Word>): Command.AskBattery? {
    val norm = words.map { it.normalized }
    if (norm.firstOrNull() !in BATTERY_OPENINGS) return null
    if (norm.none { it in BATTERY_WORDS }) return null
    if (norm.any { it !in BATTERY_QUESTION_WORDS }) return null
    return Command.AskBattery
}

private fun calculation(words: List<Word>): Command.Calculate? {
    var rest = words
    if (rest.firstOrNull()?.normalized == "ile") rest = rest.drop(1)
    while (rest.firstOrNull()?.normalized in CALCULATION_OPENINGS) rest = rest.drop(1)
    if (rest.any { it.normalized in CURRENCY_WORDS }) return null
    val left = decimalAt(rest, 0) ?: return null
    var at = left.length
    val token = rest.at(at)
    val (operator, length) = when {
        token == "razy" -> SumOperator.TIMES to 1
        token == "plus" || token == "dodac" -> SumOperator.PLUS to 1
        token == "minus" || token == "odjac" -> SumOperator.MINUS to 1
        token in setOf("podzielic", "podziel") && rest.at(at + 1) == "przez" -> SumOperator.DIVIDED_BY to 2
        token == "procent" && rest.at(at + 1) in setOf("z", "ze") -> SumOperator.PERCENT_OF to 2
        else -> return null
    }
    at += length
    val right = decimalAt(rest, at) ?: return null
    at += right.length
    if (at != rest.size) return null
    return Command.Calculate(Sum(left.value, operator, right.value))
}

private fun conversion(words: List<Word>): Command.Convert? {
    if (words.firstOrNull()?.normalized != "ile") return null
    var rest = words.drop(1)
    while (rest.firstOrNull()?.normalized in CALCULATION_OPENINGS) rest = rest.drop(1)
    if (rest.any { it.normalized in CURRENCY_WORDS }) return null
    decimalAt(rest, 0)?.let { amount ->
        val from = unitAt(rest, amount.length) ?: return@let
        val at = amount.length + from.length
        if (rest.at(at) !in CONVERSION_PREPOSITIONS) return@let
        val to = unitAt(rest, at + 1) ?: return@let
        if (at + 1 + to.length != rest.size) return@let
        return Command.Convert(Conversion(amount.value, from.value, to.value))
    }
    val to = unitAt(rest, 0) ?: return null
    if (rest.at(to.length) != "to") return null
    val amount = decimalAt(rest, to.length + 1) ?: return null
    val from = unitAt(rest, to.length + 1 + amount.length) ?: return null
    if (to.length + 1 + amount.length + from.length != rest.size) return null
    return Command.Convert(Conversion(amount.value, from.value, to.value))
}

private val QUESTION_OPENINGS = setOf("jaki", "jaka", "ktory", "ktora")

private val TIME_QUESTION_WORDS = setOf("ktora", "jaka", "godzina", "godzine", "jest", "to", "mamy")

private val DAY_WORDS = setOf("dzien", "dnia", "dniu")
private val DATE_WORDS = setOf("data", "date", "daty", "datę")
private val DATE_QUESTION_WORDS = QUESTION_OPENINGS + DAY_WORDS + DATE_WORDS + setOf(
    "mamy", "jest", "dzis", "dzisiaj", "dzisiejszy", "dzisiejsza", "dzisiejszego", "dzisiejszej", "teraz",
    "to",
)
private val BEFORE_WEEKDAY_WORDS = QUESTION_OPENINGS + DAY_WORDS + setOf(
    "dzis", "dzisiaj", "mamy", "jest", "to", "ma", "bedzie", "byl", "byla", "wypada", "przypada",
)
private val WEEKDAY_FILLERS = setOf(
    "bedzie", "jest", "wypada", "wypadnie", "przypada", "przypadnie", "to", "ma", "mamy", "dnia", "dniu",
)
private val WEEKDAY_FUTURE_FILLERS = setOf("bedzie", "wypadnie", "przypadnie")

private val BATTERY_WORDS = setOf("bateria", "baterii", "baterie", "akumulator", "akumulatora", "akumulatorze")
private val BATTERY_OPENINGS = QUESTION_OPENINGS + "ile"
private val BATTERY_QUESTION_WORDS = BATTERY_OPENINGS + BATTERY_WORDS + setOf(
    "ile", "mam", "masz", "jest", "poziom", "stan", "naladowana", "naladowany", "na", "w", "telefonie",
    "telefonu", "procent", "zostalo", "zostala", "jeszcze", "mi", "nam",
)

private val CALCULATION_OPENINGS = setOf("to", "wynosi", "jest")
private val CONVERSION_PREPOSITIONS = setOf("w", "we", "na")
private const val CURRENCY_SYMBOLS = "\$€£¥₽"

private val MATH_WORDS = setOf(
    "razy", "plus", "dodac", "minus", "odjac", "podzielic", "podziel", "procent",
)

private val CURRENCY_WORDS = setOf(
    "zl", "zloty", "zlotych", "zlotego", "zlotymi", "pln", "euro", "eur", "usd", "dolar", "dolara", "dolary",
    "dolarow", "dolarze", "szterling", "szterlingow", "frank", "frankow", "chf", "gbp", "korona",
    "koron", "krona", "jen", "yuan",
)
