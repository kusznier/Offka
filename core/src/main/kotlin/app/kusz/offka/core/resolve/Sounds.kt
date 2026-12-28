package app.kusz.offka.core.resolve

// How names of apps sound, to find those that the recognizer wrote down by ear: "odiobuk szelf" is Audiobookshelf.

/**
 * What [nameWords] sound like, each word as a string in which equal letters are equal sounds. More than one way: a name
 * can be read as Polish or as English, and a Pole hears the English "w" as "ł".
 */
internal fun sounds(nameWords: List<String>): Set<List<String>> = setOf(
    nameWords.map(::polishSound),
    nameWords.map { polishSound(polishSpelling(it, w = "w")) },
    nameWords.map { polishSound(polishSpelling(it, w = "l")) },
)

/** The forms of a word that [sounds] gave. "Fejsbuka" is said of "fejsbuk" too. */
internal fun soundForms(sound: String): Set<String> = allForms(sound).mapTo(mutableSetOf()) { it.replace('y', 'i') }

/** By how many sounds a name may be away. Less than with letters, because much is equal here that is not there. */
internal fun soundLimit(spoken: String): Int = when {
    spoken.length < 6 -> 0
    spoken.length < 10 -> 1
    else -> 2
}

/** The sound of a normalized word that is spelled as in Polish. A capital letter is a sound written with two. */
internal fun polishSound(word: String): String =
    POLISH_SOUNDS.fold(word) { text, (spelled, sound) -> text.replace(spelled, sound) }.replace(DOUBLED, "$1")

/** A normalized English word as a Pole would write it down, with [w] for its "w". */
internal fun polishSpelling(word: String, w: String): String =
    ENGLISH_SPELLINGS.fold(word) { text, (spelled, written) -> text.replace(spelled, written) }.replace("W", w)

/** In this order. "ż" is already "z", and "ó" is "o". What follows an English rule goes through these too. */
private val POLISH_SOUNDS = listOf(
    "y" to "i", "sz" to "S", "cz" to "C", "dz" to "D", "x" to "ks",
    // "Audio" is often written down as "odio", and "home" as "houm".
    "au" to "o", "ou" to "o",
    // "Jutiub", "jutjub" and "jutub".
    "tiu" to "tu", "tju" to "tu",
    "ai" to "aj", "ei" to "ej",
)
private val DOUBLED = Regex("""(\D)\1+""")

/** In this order. "W" marks the English "w", unlike the one that "v" becomes. */
private val ENGLISH_SPELLINGS = listOf(
    "^wha" to "Wo", "w" to "W", "v" to "w",
    "tion" to "szyn", "tch" to "ch", "chr" to "kr", "ph" to "f", "th" to "t", "ck" to "k", "qu" to "kW",
    // Before "ch" gives a "c" of its own.
    "c(?=[eiy])" to "s", "c(?!h)" to "k", "ch" to "cz", "sh" to "sz",
    "j" to "dz", "g(?=e)" to "dz",
    "^you" to "ju", "^y(?=[aeiou])" to "j",
    "oo" to "u", "ee" to "i", "ea" to "i", "ai" to "ej", "ay" to "ej", "igh" to "aj", "ify$" to "ifaj",
    // The silent "e" of "face" and "drive", also in "Facebook", "Viber", "Files" and "ArchiveTune".
    "a([^aeiouylnr])e(?=$|[^aeiouylnr])" to "ej$1", "[iy]([^aeiouy])er$" to "aj$1er",
    "[iy]([^aeiouy])e(?=$|s$|t[aou])" to "aj$1",
    "([^aeiouy])e$" to "$1",
).map { (spelled, written) -> Regex(spelled) to written }
