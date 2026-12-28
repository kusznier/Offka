package app.kusz.offka.core.resolve

import app.kusz.offka.core.interpret.normalize

/** Which of the options a spoken name means. */
internal sealed interface Resolution<out T> {
    /** The only one with an exact or inflected form of the name. */
    data class Unique<T>(val option: T) : Resolution<T>

    /** The user has to be asked. */
    data class Ambiguous<T>(
        val options: List<T>,
        /** None of them fits, not even if there is only one. Its name merely sounds like the spoken one. */
        val similar: Boolean,
    ) : Resolution<T>

    data object None : Resolution<Nothing>
}

/**
 * Finds the options named [spoken]: every spoken word has to be a form of a different word of the option's name. Only
 * if there is none, the most similar ones are taken.
 */
internal fun <T> resolve(spoken: String, options: List<T>, nameOf: (T) -> String): Resolution<T> {
    val words = nameWords(spoken)
    if (words.isEmpty()) return Resolution.None
    val named = options.map { it to nameWords(nameOf(it)) }
    return certain(named.filter { (_, name) -> fits(words, name) }.map { it.first }) ?: similar(words, named)
}

/**
 * Like [resolve], but without merely similar options, which saves most of the work. [onComparison] is called for each
 * two words that are compared, and is there only to count them.
 */
internal fun <T> resolveFitting(
    spoken: String,
    options: List<T>,
    onComparison: () -> Unit = {},
    nameOf: (T) -> String,
): Resolution<T> {
    val words = nameWords(spoken)
    if (words.isEmpty()) return Resolution.None
    return certain(options.filter { fits(words, nameWords(nameOf(it)), onComparison) }) ?: Resolution.None
}

/**
 * Like [resolve], for an answer to a question about [options]. An option whose whole name was said wins over one of
 * which it is only a part. Unless the name was said [inflected], the name exactly as written wins over its forms.
 */
internal fun <T> resolveAnswer(
    spoken: String,
    inflected: Boolean,
    options: List<T>,
    nameOf: (T) -> String,
): Resolution<T> {
    val words = nameWords(spoken)
    val whole = options.filter { isWholeName(spoken, nameOf(it)) }
    val exact = if (inflected) emptyList() else whole.filter { nameWords(nameOf(it)).sorted() == words.sorted() }
    return certain(exact) ?: certain(whole) ?: resolve(spoken, options, nameOf)
}

/** Whether [spoken] is the whole of [name] and not only a part, also inflected. */
internal fun isWholeName(spoken: String, name: String): Boolean {
    val words = nameWords(spoken)
    return nameWords(name).let { it.size == words.size && fits(words, it) }
}

/** The normalized words of a name. A double surname is two words, and an emoji none. */
internal fun nameWords(name: String): List<String> =
    NAME_WORD.findAll(normalize(name).replace(APOSTROPHE, "")).map { it.value }.toList()

/** Whether each of [spoken] fits a different one of [words], in any order. */
internal fun <A, B> fitsEach(spoken: List<A>, words: List<B>, fit: (A, B) -> Boolean): Boolean =
    lowestCost(spoken, words) { a, b -> if (fit(a, b)) 0 else null } != null

internal fun fits(spoken: List<String>, name: List<String>): Boolean = fits(spoken, name) {}

private fun fits(spoken: List<String>, name: List<String>, onComparison: () -> Unit) = fitsEach(spoken, name) { a, b ->
    onComparison()
    // No form changes the first letter. Checking it first keeps a search among a thousand contacts quick.
    a.first() == b.first() && a in allForms(b)
}

internal fun <T> certain(options: List<T>): Resolution<T>? = when (options.size) {
    0 -> null
    1 -> Resolution.Unique(options.single())
    else -> Resolution.Ambiguous(options, similar = false)
}

private fun <T> similar(spoken: List<String>, named: List<Pair<T, List<String>>>): Resolution<T> =
    closest(named) { name -> lowestCost(spoken, name) { a, b -> distance(a, b, usualLimit(a)) } }
        ?.let { Resolution.Ambiguous(it.options, similar = true) } ?: Resolution.None

/** The options that come closest to what was said, all at the same [cost]. */
internal class Closest<T>(val options: List<T>, val cost: Int)

/** Those of [named] with the lowest cost of their name. A name without a cost is not similar. Null if none is. */
internal fun <T, N> closest(named: List<Pair<T, N>>, cost: (N) -> Int?): Closest<T>? {
    val costs = named.mapNotNull { (option, name) -> cost(name)?.let { option to it } }
    val lowest = costs.minOfOrNull { it.second } ?: return null
    return Closest(costs.filter { it.second == lowest }.map { it.first }, lowest)
}

/** The lowest sum of costs with a different one of [words] for each of [spoken]. Null if one of them fits none. */
internal fun <A, B> lowestCost(spoken: List<A>, words: List<B>, cost: (A, B) -> Int?): Int? {
    if (spoken.isEmpty()) return 0
    if (spoken.size > words.size) return null
    return words.indices.mapNotNull { index ->
        val first = cost(spoken.first(), words[index]) ?: return@mapNotNull null
        lowestCost(spoken.drop(1), words.filterIndexed { other, _ -> other != index }, cost)?.let { first + it }
    }.minOrNull()
}

/** How many letters [spoken] is away from a form of [word]. Null if more than [limit]. */
internal fun distance(spoken: String, word: String, limit: Int): Int? =
    allForms(word).filter { it.length - spoken.length in -limit..limit }
        .minOfOrNull { editDistance(spoken, it) }?.takeIf { it <= limit }

/** How many letters a merely similar name may be away. Short names differ too little. */
internal fun usualLimit(spoken: String): Int = when {
    spoken.length < 5 -> 0
    spoken.length < 8 -> 1
    else -> 2
}

internal fun editDistance(a: String, b: String): Int {
    var previous = IntArray(b.length + 1) { it }
    for (i in a.indices) {
        val current = IntArray(b.length + 1)
        current[0] = i + 1
        for (j in b.indices) {
            val replaced = previous[j] + if (a[i] == b[j]) 0 else 1
            current[j + 1] = minOf(replaced, previous[j + 1] + 1, current[j] + 1)
        }
        previous = current
    }
    return previous[b.length]
}

private val NAME_WORD = Regex("""[\p{L}\p{N}]+""")
private val APOSTROPHE = Regex("['’]")
