package app.kusz.offka.core.resolve

/** Lower costs rank first. Only the exact pass can ever return Unique. */
internal fun <T> resolveContact(spoken: String, options: List<T>, nameOf: (T) -> String): Resolution<T> {
    val exact = resolveFitting(spoken, options, nameOf = nameOf)
    if (exact != Resolution.None) return exact
    val words = nameWords(spoken)
    if (words.size !in 1..4 || words.any { it.length > 40 }) return Resolution.None
    var best = Int.MAX_VALUE
    val tied = mutableListOf<T>()
    for (option in options) {
        val name = nameWords(nameOf(option))
        if (name.size > 8) continue
        val cost = lowestCost(words, name, ::contactCost) ?: continue
        if (cost < best) {
            tied.clear()
            best = cost
        }
        // Four tied names trigger the existing "too many" fallback.
        if (cost == best && tied.size < 4) tied.add(option)
    }
    return if (tied.isEmpty()) Resolution.None else Resolution.Ambiguous(tied, similar = true)
}

private fun sound(word: String) = word.replace("rz", "z").replace("ch", "h")
    .replace("ca", "ka").replace("co", "ko").replace("cu", "ku")

private fun contactCost(spoken: String, base: String): Int? {
    if (spoken == base) return 0
    if (base.length > 40) return null
    val forms = allForms(base)
    if (spoken in forms) return 0
    if (spoken.length < 4 || base.length < 4 || !spoken.all(Char::isLetter) || !base.all(Char::isLetter)) return null
    val key = sound(spoken)
    if (forms.any { sound(it) == key }) return 1
    if (swapped(spoken, base) || spoken == base + base.last()) return 2
    val limit = usualLimit(spoken)
    val edits = distance(spoken, base, limit) ?: return null
    val prefix = spoken.commonPrefixWith(base).length
    return edits * 10 - prefix.coerceAtMost(5) + if (spoken.length == base.length) 0 else 1
}

private fun swapped(a: String, b: String): Boolean {
    if (a.length != b.length) return false
    val i = a.indices.firstOrNull { a[it] != b[it] } ?: return false
    return i < a.lastIndex && a[i] == b[i + 1] && a[i + 1] == b[i] &&
        a.regionMatches(i + 2, b, i + 2, a.length - i - 2)
}
