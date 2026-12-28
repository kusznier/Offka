package app.kusz.offka.core.resolve

/** Without spaces and the like. What is dialled after the connection stays. */
internal fun dialledNumber(number: String): String =
    number.filter { it.isDigit() || it in "*#,;" }.removePrefix("00")

/** Accept phone formatting and dialing controls, but never strip a label or URI down to its digits. */
fun isDialable(number: String?): Boolean {
    val value = number?.trim() ?: return false
    return value.removePrefix("+").all { it in '0'..'9' || it in " ().-*#,;" } &&
        dialledNumber(value).any(Char::isDigit)
}

/** "+48 600 100 200" and "600-100-200" are the same number. */
internal fun sameNumber(first: String, second: String): Boolean {
    val firstNumber = dialledNumber(first)
    val secondNumber = dialledNumber(second)
    if (!firstNumber.any(Char::isDigit) || !secondNumber.any(Char::isDigit)) return false
    if (firstNumber == secondNumber) return true
    val (shorter, longer) = listOf(firstNumber, secondNumber).sortedBy { it.length }
    // Only a Polish country code may be left out of a 9-digit Polish number.
    return shorter.length == FULL_LENGTH &&
        shorter.all(Char::isDigit) &&
        longer.length == FULL_LENGTH + 2 &&
        longer.startsWith("48") &&
        longer.all(Char::isDigit) &&
        longer.drop(2) == shorter
}

/** A number as OFFKA says it, whole and in groups: "600 100 200" or "+48 600 100 200". */
internal fun displayNumber(number: String): String {
    val trimmed = number.trim()
    // Dialing control symbols cannot be regrouped without changing what is dialled.
    if (trimmed.any { it in "*#,;" }) return trimmed
    val digits = trimmed.filter(Char::isDigit)
    if (digits.isEmpty()) return trimmed

    val polish = when {
        digits.startsWith("0048") -> true
        digits.length == 11 && digits.startsWith("48") -> true
        trimmed.startsWith("+") && digits.startsWith("48") -> true
        else -> false
    }
    if (polish) {
        val national = if (digits.startsWith("0048")) digits.drop(4) else digits.drop(2)
        return "+48 " + groupDigits(national)
    }
    val prefix = if (trimmed.startsWith("+")) "+" else ""
    return prefix + groupDigits(digits)
}

private fun groupDigits(digits: String): String {
    if (digits.length <= 3) return digits
    val groups = mutableListOf<String>()
    var start = 0
    while (digits.length - start > 4) {
        groups += digits.substring(start, start + 3)
        start += 3
    }
    val rest = digits.substring(start)
    when (rest.length) {
        0 -> Unit
        4 -> {
            groups += rest.take(2)
            groups += rest.drop(2)
        }
        else -> groups += rest
    }
    return groups.joinToString(" ")
}

/** Of a Polish number without the country's. */
private const val FULL_LENGTH = 9
