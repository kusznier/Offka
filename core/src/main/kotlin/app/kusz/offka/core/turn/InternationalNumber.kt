package app.kusz.offka.core.turn

/** Click-to-chat takes international digits only. Never silently strip extensions or dial commands. */
internal fun internationalNumber(raw: String): String? {
    val compact = raw.filterNot { it.isWhitespace() || Character.isSpaceChar(it) || it in "().-" }
    val digits = when {
        compact.startsWith("+") -> compact.drop(1)
        compact.startsWith("00") -> compact.drop(2)
        compact.length == 10 && compact.startsWith("0") -> "48${compact.drop(1)}"
        compact.length == 11 && compact.startsWith("48") -> compact
        compact.length == 9 -> "48$compact"
        else -> return null
    }
    if (digits.length !in 7..15 || digits.first() == '0' || digits.any { it !in '0'..'9' }) return null
    if (digits.startsWith("48") && (digits.length != 11 || digits[2] == '0')) return null
    return digits
}
