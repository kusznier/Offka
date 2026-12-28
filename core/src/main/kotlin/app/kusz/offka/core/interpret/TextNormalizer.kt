package app.kusz.offka.core.interpret

import java.text.Normalizer
import java.util.Locale

/** Reduces text to what matters for matching: lower case, no diacritics. Never used for text that is kept. */
internal fun normalize(text: String): String =
    Normalizer.normalize(text, Normalizer.Form.NFD)
        .replace(COMBINING_MARKS, "")
        .lowercase(Locale.ROOT)
        // The only Polish letter that Unicode does not break into a base letter and a mark.
        .replace('ł', 'l')

/** One spoken word: where it stands in the original text, its form for matching, and how it was spelled. */
internal class Word(val range: IntRange, val normalized: String, val spelled: String = normalized)

/** The words of [text] without the punctuation around them. Punctuation inside a word stays. */
internal fun wordsOf(text: String): List<Word> =
    WORD.findAll(text).map { Word(it.range, normalize(it.value), it.value) }.toList()

private val COMBINING_MARKS = Regex("""\p{M}+""")
private val WORD = Regex("""[\p{L}\p{N}](?:\S*[\p{L}\p{N}\p{M}])?""")
