package app.kusz.offka.core.interpret

/** Match only the introduction. The returned slot retains the original words, including the preposition. */
internal class CommandPrefix(
    private val verbs: Set<String>,
    private val optional: Set<String>,
    private val prepositions: Set<String>,
    private val nounLength: (List<Word>) -> Int = { 0 },
) {
    fun slot(words: List<Word>): List<Word>? {
        val start = if (verbs.isEmpty()) words else {
            if (words.firstOrNull()?.normalized !in verbs) return null
            words.drop(1).dropWhile { it.normalized in optional || it.normalized in COURTESIES }
        }
        val length = nounLength(start)
        if (length < 0) return null
        val rest = start.drop(length).dropWhile { it.normalized in COURTESIES }
        return rest.takeIf { it.size >= 2 && it.first().normalized in prepositions }
    }
}
