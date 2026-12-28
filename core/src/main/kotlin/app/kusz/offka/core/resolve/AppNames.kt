package app.kusz.offka.core.resolve

import kotlin.math.abs

/**
 * Finds the apps that [spoken] names, like [resolveAnswer] finds contacts. What was written together also matches what
 * was written apart, and the other way round: "Archive Tune" and "ArchiveTune", "K9" and "K-9". [spokenWithMi] is
 * [spoken] with the "mi" before it, which belongs to the name only if there is an app of such a name.
 *
 * If no name fits, the most similar ones are taken, first by their letters. Those that sound like the spoken name take
 * their place only if they come closer to it, and never that of a name with "mi" if "mi" was not compared.
 *
 * This runs on the main thread. [onComparison] is called for each two words that are compared, by letters or by sound,
 * also if their distance is already known. It is there only to count them, because they take most of the time.
 */
internal fun <T> resolveApp(
    spoken: String,
    options: List<T>,
    spokenWithMi: String? = null,
    onComparison: () -> Unit = {},
    nameOf: (T) -> String,
): Resolution<T> {
    val words = nameWords(spoken)
    val wordsWithMi = spokenWithMi?.let(::nameWords).orEmpty()
    val names = options.map { it to nameWords(nameOf(it)) }
    val spelled = names.map { (option, name) -> option to spellings(name) }
    (fitting(wordsWithMi, spelled) ?: fitting(words, spelled))?.let { return it }

    val letters = WordDistances(::letterLimit, ::allForms, onComparison)
    val byLetters = letters.closest(spellings(words), spelled)
    val withMiByLetters = letters.closest(spellings(wordsWithMi), spelled)
    val closest = byLetters ?: withMiByLetters

    val sounding = names.map { (option, name) -> option to soundSpellings(name) }
    val sounds = WordDistances(::soundLimit, ::soundForms, onComparison)
    val bySound = listOfNotNull(
        if (withMiByLetters == null) sounds.closest(soundSpellings(words), sounding) else null,
        sounds.closest(soundSpellings(wordsWithMi), sounding),
    ).minByOrNull { it.cost }
    val found = if (closest == null || bySound != null && bySound.cost < closest.cost) bySound else closest
    return found?.let { Resolution.Ambiguous(it.options, similar = true) } ?: Resolution.None
}

/** Those whose whole name was said win over those of which it is only a part. Null if there are none. */
private fun <T> fitting(words: List<String>, named: List<Pair<T, List<List<String>>>>): Resolution<T>? {
    if (words.isEmpty()) return null
    val said = spellings(words)
    fun find(fit: (List<String>, List<String>) -> Boolean) = certain(
        named.filter { (_, names) -> names.any { name -> said.any { fit(it, name) } } }.map { it.first },
    )
    return find { a, b -> a.size == b.size && a.sorted() == b.sorted() }
        ?: find { a, b -> a.size == b.size && fits(a, b) }
        ?: find(::fits)
}

/** Compares spoken words with those of names. The same ones meet again and again, so their distances are kept. */
private class WordDistances(
    private val limitOf: (String) -> Int,
    private val formsOf: (String) -> Set<String>,
    private val onComparison: () -> Unit,
) {
    private val forms = HashMap<String, Set<String>>()
    private val distances = HashMap<Pair<String, String>, Int>()

    /** The options with the lowest cost of one of their names. Null if none is similar. */
    fun <T> closest(said: List<List<String>>, named: List<Pair<T, List<List<String>>>>): Closest<T>? =
        closest(named) { names ->
            val longest = names.maxOfOrNull { it.size } ?: 0
            val short = said.filter { it.size <= longest }
            // Most spellings hold a word that fits none, which is quicker to see than to try all combinations.
            val words = names.flatten().distinct()
            val fitting = short.flatten().distinct().filterTo(HashSet()) { a -> words.any { distance(a, it) != null } }
            val possible = short.filter(fitting::containsAll)
            names.flatMap { name -> possible.mapNotNull { lowestCost(it, name, ::distance) } }.minOrNull()
        }

    private fun distance(spoken: String, word: String): Int? {
        onComparison()
        val limit = limitOf(spoken)
        // Forms are slow to make, and most words are too short or too long anyway.
        if (abs(spoken.length - word.length) > limit + LONGEST_ENDING) return null
        return distances.getOrPut(spoken to word) {
            forms.getOrPut(word) { formsOf(word) }.filter { abs(it.length - spoken.length) <= limit }
                .minOfOrNull { editDistance(spoken, it) } ?: Int.MAX_VALUE
        }.takeIf { it <= limit }
    }
}

private fun soundSpellings(words: List<String>) = sounds(words).flatMap(::spellings).distinct()

/** [words] in every way of writing neighbors together. Only the first few can be joined, to keep the search short. */
internal fun spellings(words: List<String>): List<List<String>> {
    if (words.isEmpty()) return emptyList()
    val joinable = words.take(MOST_JOINED)
    val rest = words.drop(MOST_JOINED)
    return joinable.drop(1).fold(listOf(joinable.take(1))) { spellings, word ->
        spellings.flatMap { listOf(it + word, it.dropLast(1) + (it.last() + word)) }
    }.map { it + rest }
}

/** A foreign name written down as it sounds differs more: "audiobuk szelf" is Audiobookshelf. */
private fun letterLimit(spoken: String): Int = if (spoken.length < LONG_NAME) usualLimit(spoken) else 3

/** This makes at most 16 spellings. */
private const val MOST_JOINED = 5

/** By how many letters a form can differ from its word in length: "Hugo", "Hugonem". */
private const val LONGEST_ENDING = 3
private const val LONG_NAME = 12
