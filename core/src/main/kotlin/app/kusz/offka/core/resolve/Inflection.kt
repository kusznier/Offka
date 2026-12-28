package app.kusz.offka.core.resolve

/** The form in which a name is said. */
internal enum class NameCase {
    /** As it is written. */
    BASE,

    /** After "do". */
    GENITIVE,

    /** After "z". */
    INSTRUMENTAL,
}

/**
 * The forms of the normalized word [base], by the usual endings of Polish names. Sometimes too many, because without
 * diacritics "ń" is "n". What such a form can be mistaken for is rarely another name.
 */
internal fun forms(base: String, case: NameCase): Set<String> = when (case) {
    NameCase.BASE -> setOf(base)
    NameCase.GENITIVE -> genitive(base)
    NameCase.INSTRUMENTAL -> instrumental(base)
}

/** Every form that can mean [base], also the one after "na", as in "na komórkę". */
internal fun allForms(base: String): Set<String> = buildSet {
    add(base)
    addAll(genitive(base))
    addAll(instrumental(base))
    if (base.length > 1 && base.endsWith('a')) add(base.dropLast(1) + "e")
}

/** The words that give [spoken] in [case]. More than one is possible: "Tomka" is said of "Tomek" and "Tomk". */
internal fun bases(spoken: String, case: NameCase): Set<String> {
    if (case == NameCase.BASE) return setOf(spoken)
    val candidates = buildSet {
        add(spoken)
        addAll(IRREGULAR.keys)
        for (ending in listOf("a", "u", "ia", "em", "iem")) {
            if (!spoken.endsWith(ending)) continue
            val stem = spoken.removeSuffix(ending)
            add(stem)
            // "Marka" is said of "Marek", "Maćka" of "Maciek".
            if (stem.length > 1) for (vowel in listOf("e", "ie")) add(stem.dropLast(1) + vowel + stem.last())
        }
        for ((ending, original) in BASE_ENDINGS) {
            if (spoken.endsWith(ending)) add(spoken.removeSuffix(ending) + original)
        }
    }
    return candidates.filterTo(mutableSetOf()) { it.length > 1 && spoken in forms(it, case) }
}

private fun genitive(base: String): Set<String> {
    IRREGULAR[base]?.let { return setOf(it.genitive) }
    if (base.length < 2 || !base.last().isLetter()) return setOf(base)
    val stem = base.dropLast(1)
    return when (base.last()) {
        // Without the base itself: "do Karola" means Karol, not Karola.
        'a' -> buildSet {
            when (stem.last()) {
                // Kasia, Kasi; Maria, Marii.
                'i' -> addAll(listOf(stem, stem + "i"))
                // Maja, Mai; Alicja, Alicji.
                'j' -> addAll(listOf(stem.dropLast(1) + "i", stem + "i"))
                // Monika, Moniki. Not a surname such as Kowalska, because Kowalski is somebody else.
                'k', 'g', 'e' -> if (!ADJECTIVAL.matches(base)) add(stem + "i")
                // Karola, Karoli; Skała, Skały.
                'l' -> addAll(listOf(stem + "i", stem + "y"))
                else -> add(stem + "y")
            }
            // Kowalska, Kowalskiej; Nowa, Nowej.
            add(stem + if (stem.last() in "kg") "iej" else "ej")
        }
        'i' -> setOf(base, base + "ego")
        'y' -> setOf(base, stem + "ego")
        'o' -> setOf(base, stem + "a", stem + if (stem.last() in "kg") "i" else "y", stem + "ona")
        'e' -> setOf(base, stem + "a", base + "go")
        'u' -> setOf(base)
        else -> buildSet {
            add(base)
            for (it in consonantStems(base)) {
                add(it + "a")
                add(it + "u")
                if (it.last() in SOFTENED) add(it + "ia")
            }
        }
    }
}

private fun instrumental(base: String): Set<String> {
    IRREGULAR[base]?.let { return setOf(it.instrumental) }
    if (base.length < 2 || !base.last().isLetter()) return setOf(base)
    val stem = base.dropLast(1)
    return when (base.last()) {
        // "Karolą" is normalized to "karola".
        'a', 'u' -> setOf(base)
        'i', 'y', 'e' -> setOf(base, base + "m")
        'o' -> setOf(base, stem + "a", stem + if (stem.last() in "kg") "iem" else "em", stem + "onem")
        else -> buildSet {
            add(base)
            for (it in consonantStems(base)) {
                if (it.last() !in "kg") add(it + "em")
                if (it.last() in "kg" || it.last() in SOFTENED) add(it + "iem")
            }
        }
    }
}

/** [base], and without its last vowel, as in Marek, Marka; Kupiec, Kupca; Kozioł, Kozła. */
private fun consonantStems(base: String): Set<String> = buildSet {
    add(base)
    DROPPED_VOWEL.matchEntire(base)?.let { add(it.groupValues[1] + it.groupValues[2]) }
}

private val DROPPED_VOWEL = Regex("(.+?)(?:i?e|io)([bcdfghjklmnprstwz])")

/** Wysocka, Kowalska, Zamoyska. Before "ska" a vowel means another kind of word: Maryśka, Małgośka. */
private val ADJECTIVAL = Regex(".{3,}cka|.{2,}(?:[^aeiouy]|[aeiou]y)ska")

/** Could be "ń", "ś", "ć" or "ź", which take an "i". */
private const val SOFTENED = "nscz"

private val BASE_ENDINGS = listOf(
    "y" to "a", "i" to "a", "i" to "ia", "i" to "ja", "ej" to "a", "iej" to "a", "ego" to "", "ego" to "y", "m" to "",
)

private class Irregular(val genitive: String, val instrumental: String)

/** Frequent among contacts, and beyond the rules. */
private val IRREGULAR = mapOf(
    "ojciec" to Irregular("ojca", "ojcem"),
    "maz" to Irregular("meza", "mezem"),
    "ksiadz" to Irregular("ksiedza", "ksiedzem"),
    "golab" to Irregular("golebia", "golebiem"),
    "rodzice" to Irregular("rodzicow", "rodzicami"),
    "dziadkowie" to Irregular("dziadkow", "dziadkami"),
)
