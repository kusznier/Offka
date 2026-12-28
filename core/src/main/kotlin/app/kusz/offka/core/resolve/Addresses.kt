package app.kusz.offka.core.resolve

import app.kusz.offka.core.interpret.SpokenAddress
import app.kusz.offka.core.interpret.capitalized
import app.kusz.offka.core.interpret.wordsOf

/**
 * The name and the text of [address], told apart by [options] when no colon did: the most words from the beginning that
 * fit a contact are the name, and the rest is the text. Only if no beginning fits, the most that are merely similar to
 * a name. If none is even that, all of it is the name, which then finds no contact.
 */
internal fun <T> SpokenAddress.split(options: List<T>, nameOf: (T) -> String): SpokenAddress.Split = when (this) {
    is SpokenAddress.Split -> this
    is SpokenAddress.Unsplit -> splitAddress(words, options, nameOf)
}

/** Like [split], for the words after "do". */
internal fun <T> splitAddress(spoken: String, options: List<T>, nameOf: (T) -> String): SpokenAddress.Split {
    val words = wordsOf(spoken)
    val longest = options.maxOfOrNull { nameWords(nameOf(it)).size } ?: 0
    val beginnings = (minOf(longest, words.size) downTo 1).map { count ->
        count to spoken.substring(0, words[count - 1].range.last + 1)
    }
    val (taken, name) =
        beginnings.firstOrNull { (_, name) -> resolveFitting(name, options, nameOf = nameOf) != Resolution.None }
            ?: beginnings.firstOrNull { (_, name) -> resolveContact(name, options, nameOf) != Resolution.None }
            ?: return SpokenAddress.Split(spoken.trim(), text = null)
    val text = words.getOrNull(taken)?.let { capitalized(spoken.substring(it.range.first).trimEnd()) }
    return SpokenAddress.Split(name.trim(), text)
}
