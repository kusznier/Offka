package app.kusz.offka.core.interpret

import app.kusz.offka.core.answer.hasSignedNumber
import app.kusz.offka.core.answer.integerAt
import app.kusz.offka.core.port.SoundKind
import app.kusz.offka.core.port.StepAmount
import app.kusz.offka.core.port.VolumeChange
import app.kusz.offka.core.port.VolumeDirection
import app.kusz.offka.core.time.at

/** Volume, flashlight and Do Not Disturb commands. */
internal fun volume(phrase: String): Command.ChangeVolume? {
    val prepared = phrase.replace("%", " procent ")
    val words = strippedCommandWords(prepared)
    if (words.isEmpty()) return null
    if (hasSignedNumber(prepared, words)) return null
    val norm = words.map { it.normalized }
    if (norm.any { it in OTHER_AUDIO_WORDS }) return null
    percentVolume(words)?.let { return Command.ChangeVolume(VolumeChange.Percent(it)) }
    if (muteVolume(norm)) return Command.ChangeVolume(VolumeChange.Mute)
    volumeStep(norm)?.let { return Command.ChangeVolume(it) }
    return null
}

internal fun flashlight(phrase: String): Command.SetFlashlight? {
    val words = strippedCommandWords(phrase)
    if (words.isEmpty()) return null
    val first = words.first().normalized
    val on = when (first) {
        in FLASHLIGHT_ON -> true
        in FLASHLIGHT_OFF -> false
        else -> return null
    }
    val rest = afterVerbWords(words)
    if (rest.size != 1 || rest.first().normalized !in FLASHLIGHT_NOUNS) return null
    return Command.SetFlashlight(on)
}

internal fun doNotDisturb(phrase: String): Command.SetDoNotDisturb? {
    val words = strippedCommandWords(phrase)
    if (words.isEmpty()) return null
    val first = words.first().normalized
    val on = when (first) {
        in DND_ON -> true
        in DND_OFF -> false
        else -> return null
    }
    val phrase = afterVerbWords(words).map(Word::normalized)
    return if (
        phrase == listOf("nie", "przeszkadzac") ||
        phrase == listOf("tryb", "nie", "przeszkadzac") ||
        phrase == listOf("nie", "przeszkadzac", "tryb") ||
        phrase == listOf("nieprzeszkadzac") ||
        phrase == listOf("tryb", "nieprzeszkadzac") ||
        phrase == listOf("nieprzeszkadzac", "tryb")
    ) {
        Command.SetDoNotDisturb(on)
    } else {
        null
    }
}

/** What follows the verb, without polite words or a "mi"/"nam" around the object. */
private fun afterVerbWords(words: List<Word>): List<Word> = words.drop(1)
    .dropWhile { it.normalized in COURTESIES || it.normalized in LISTENERS }
    .dropLastWhile { it.normalized in COURTESIES }

/** Whether a phrase after an opening verb is about a phone control, so it is not taken for an app's name. */
internal fun aboutPhoneControl(afterVerb: List<Word>): Boolean = afterVerb.any {
    it.normalized in FLASHLIGHT_NOUNS || it.normalized in VOLUME_NOUNS || it.normalized in GLOSNOSC_WORDS ||
        it.normalized in VOLUME_WORDS || it.normalized == "nie" || it.normalized == "przeszkadzac" ||
        it.normalized == "nieprzeszkadzac"
}

/** Whether any of [words] is about the volume, also in a phrase that is no clear command. */
internal fun namesVolume(words: List<Word>): Boolean = words.any {
    it.normalized in QUIETER_WORDS || it.normalized in LOUDER_WORDS || it.normalized in MUTE_WORDS ||
        it.normalized in PERCENT_NOUNS
}

/** Polite words, request words and an infinitive prefix before the actual command verb. */
internal fun strippedCommandWords(phrase: String): List<Word> {
    val words = wordsOf(phrase).dropWhile { it.normalized in COURTESIES }
        .dropLastWhile { it.normalized in COURTESIES }
    var at = 0
    if (words.getOrNull(at)?.normalized == "czy") at++
    while (words.getOrNull(at)?.normalized in REQUESTS) at++
    if (words.getOrNull(at)?.normalized in WISHES) at++
    while (words.getOrNull(at)?.normalized in COURTESIES) at++
    if (words.getOrNull(at)?.normalized in LISTENERS) at++
    return words.drop(at)
}

private fun percentVolume(words: List<Word>): Int? {
    val norm = words.map { it.normalized }
    if (norm.lastOrNull() != "procent") return null
    val end = words.size - 1
    val na = norm.indexOfLast { it == "na" }
    if (na >= 0) {
        val prefix = norm.subList(0, na)
        if (prefix.isEmpty() || prefix.none { it in PERCENT_NOUNS }) return null
        if (prefix.any { it !in PERCENT_PREFIX_WORDS }) return null
        val number = integerAt(words, na + 1) ?: return null
        if (na + 1 + number.length != end) return null
        return number.value.takeIf { it in 0..100 }
    }
    // Without "na", the words before the number have to name the volume.
    for (start in 1 until end) {
        val prefix = norm.subList(0, start)
        if (prefix.none { it in PERCENT_NOUNS }) continue
        if (prefix.any { it !in PERCENT_PREFIX_WORDS }) return null
        val number = integerAt(words, start) ?: continue
        if (start + number.length == end) return number.value.takeIf { it in 0..100 }
    }
    return null
}

private fun muteVolume(norm: List<String>): Boolean {
    var rest = norm
    if (rest.firstOrNull() !in MUTE_WORDS) return false
    rest = rest.drop(1)
    if (rest.firstOrNull() in LISTENERS) rest = rest.drop(1)
    return rest.isEmpty() || rest.size == 1 &&
        (rest.first() in VOLUME_NOUNS || rest.first() in GLOSNOSC_WORDS)
}

private fun volumeStep(norm: List<String>): VolumeChange.Step? {
    var direction: VolumeDirection? = null
    var amount = StepAmount.NORMAL
    var assistant = false
    var music = false
    for (word in norm) {
        when {
            word in QUIETER_WORDS -> {
                if (direction != null) return null
                direction = VolumeDirection.QUIETER
            }
            word in LOUDER_WORDS -> {
                if (direction != null) return null
                direction = VolumeDirection.LOUDER
            }
            word == "duzo" -> amount = StepAmount.LARGE
            word in ASSISTANT_WORDS -> assistant = true
            word in VOLUME_NOUNS || word in GLOSNOSC_WORDS -> music = true
            word in STEP_FILLERS -> Unit
            else -> return null
        }
    }
    if (direction == null || assistant && music) return null
    return VolumeChange.Step(if (assistant) SoundKind.ASSISTANT else SoundKind.MUSIC, direction, amount)
}

private val QUIETER_WORDS = setOf(
    "ciszej", "scisz", "sciszaj", "sciszyc", "przycisz", "przyciszaj", "przyciszyc", "zmniejsz",
    "zmniejszyc", "obniz", "obnizyc",
)
private val LOUDER_WORDS = setOf(
    "glosniej", "podglos", "podglosnij", "podglosnic", "przyglos", "przyglosnic", "zwieksz", "zwiekszyc",
    "podnies", "podniesc",
)
private val MUTE_WORDS = setOf("wycisz", "wyciszaj", "wyciszyc")
private val ASSISTANT_WORDS = setOf("mow", "mowic", "mowcie", "mowisz")
private val STEP_FILLERS = setOf("zrob", "daj", "ustaw", "troche", "odrobine", "nieco", "mi", "nam")
private val VOLUME_NOUNS = setOf("muzyka", "muzyki", "muzyke", "dzwiek", "dzwieku")
private val OTHER_AUDIO_WORDS = setOf(
    "dzwonek", "dzwonka", "dzwonku", "dzwonk", "dzwonki", "dzwonkow", "dzwonkiem", "dzwonkach",
    "alarm", "alarmu", "alarmie", "alarmy", "alarmow", "alarmami", "alarmach", "alarmem",
    "polaczenie", "polaczen", "polaczenia", "polaczeniami", "polaczeniu", "polaczeniem", "polaczeniach",
    "telefon", "telefonu", "telefonie", "budzik", "budzika", "budziki", "budzikow", "budzikiem",
    "powiadomienie", "powiadomien", "powiadomienia", "powiadomieniem", "powiadomieniami", "powiadomieniach",
    "ring",
)
private val VOLUME_WORDS = QUIETER_WORDS + LOUDER_WORDS + MUTE_WORDS + ASSISTANT_WORDS
private val GLOSNOSC_WORDS = setOf("glosnosc", "glosnosci")
private val PERCENT_NOUNS = VOLUME_NOUNS + GLOSNOSC_WORDS
private val PERCENT_PREFIX_WORDS = PERCENT_NOUNS + setOf(
    "ustaw", "zmien", "przestaw", "ustawic", "zmienic", "przestawic", "daj", "zrob", "wlacz", "mi", "nam",
)

private val FLASHLIGHT_ON = setOf("wlacz", "wlaczaj", "wlaczyc", "wlaczac", "uruchom", "uruchomic", "odpal", "odpalic")
private val FLASHLIGHT_OFF = setOf("wylacz", "wylaczaj", "wylaczyc", "wylaczac", "zgas", "zgaszaj", "zgasic")
private val FLASHLIGHT_NOUNS = setOf("latarka", "latarki", "latarke", "latarko", "latarkach", "latarkami")

private val DND_ON = FLASHLIGHT_ON
private val DND_OFF = FLASHLIGHT_OFF + setOf(
    "usun", "skasuj", "odwolaj", "anuluj", "zdejmij", "zdejmowac", "usunac", "skasowac", "odwolac",
    "anulowac", "zdjac",
)

/** All words that may begin a volume command; a bare music name never does. */
internal val VOLUME_VERBS: Set<String> = VOLUME_WORDS + setOf(
    "zrob", "daj", "ustaw", "duzo", "troche", "odrobine", "nieco",
    "glosnosc", "glosnosci", "dzwiek", "dzwieku", "zmien", "przestaw",
)

/** All words that may begin a flashlight command. */
internal val FLASHLIGHT_VERBS: Set<String> = FLASHLIGHT_ON + FLASHLIGHT_OFF

/** All words that may begin a Do Not Disturb command. */
internal val DO_NOT_DISTURB_VERBS: Set<String> = DND_ON + DND_OFF
