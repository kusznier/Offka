package app.kusz.offka.core.interpret

import app.kusz.offka.core.port.PlaybackAction
import app.kusz.offka.core.resolve.editDistance

/** Interprets a phrase by rules alone, without the Model. */
fun interpret(phrase: String): Interpretation =
    navigation(phrase) ?: playback(phrase) ?: music(phrase) ?: askPlaying(phrase) ?: call(phrase)
        ?: callBack(phrase) ?: message(phrase) ?: timer(phrase) ?: alarm(phrase) ?: cancelClock(phrase)
        ?: help(phrase) ?: quickAnswer(phrase)
        ?: volume(phrase) ?: flashlight(phrase) ?: doNotDisturb(phrase) ?: app(phrase) ?: reminder(phrase)
        ?: newEvent(phrase) ?: plan(phrase) ?: NotUnderstood

/** One of the fixed questions about what OFFKA can do, with polite words anywhere and nothing else. */
private fun help(phrase: String): Command.Help? {
    val meaningful = wordsOf(phrase).map { it.normalized }.filter { it !in COURTESIES }
    return if (meaningful in HELP_QUESTIONS) Command.Help else null
}

/** Polite words, a verb, more of them or "mnie", a preposition, and the destination up to closing polite words. */
private fun navigation(phrase: String): Command.Navigate? {
    val words = wordsOf(phrase)
    val verb = words.indexOfFirst { it.normalized !in COURTESIES }
    if (verb < 0 || words[verb].normalized !in NAVIGATION_OPENINGS) return null

    val afterVerb = words.drop(verb + 1).dropWhile { it.normalized in COURTESIES || it.normalized in PASSENGERS }
    val preposition = afterVerb.firstOrNull()?.normalized?.takeIf { it in PREPOSITIONS } ?: return null
    val destination = afterVerb.drop(1).dropLastWhile { it.normalized in COURTESIES }
    if (destination.isEmpty()) return null

    if (destination.singleOrNull()?.normalized in HOME_WORDS) return Command.Navigate(Destination.Home)
    val name = phrase.substring(destination.first().range.first, destination.last().range.last + 1)
    return Command.Navigate(Destination.Place(preposition, name))
}

/** One of the fixed phrases and at most one word for what is playing, in any order. Any other word is too many. */
private fun playback(phrase: String): Command.Playback? = playback(wordsOf(phrase))

private fun playback(spoken: List<Word>): Command.Playback? {
    val words = spoken.map { it.normalized }.filter { it !in COURTESIES }
    val (objects, rest) = words.partition { it in PLAYED }
    if (objects.size > 1) return null
    return PLAYBACK_PHRASES[rest.joinToString(" ")]?.let { Command.Playback(it) }
}

/** Polite words, a verb, music words with more polite ones, and the name up to closing polite words. */
private fun music(phrase: String): Command? {
    val words = wordsOf(phrase).dropWhile { it.normalized in COURTESIES }
    val verb = words.firstOrNull()?.normalized
    val needsMusicWord = verb in OPENING_VERBS
    val spoken = when (verb) {
        in MUSIC_VERBS, in OPENING_VERBS -> words.drop(1)
        in WISHES -> {
            val wished = words.drop(1).dropWhile { it.normalized in COURTESIES }
            if (wished.firstOrNull()?.normalized != "posluchac") return null
            wished.drop(1)
        }
        else -> return null
    }

    val afterVerb = withoutListener(spoken)
    if (!needsMusicWord || afterVerb.any { it.normalized in MUSIC_WORDS }) {
        // "Zagraj następny utwór" and "Włącz muzykę dalej" ask for no name.
        playback(afterVerb)?.takeIf { it.action in SKIPS }?.let { return it }
        if (goesOn(afterVerb)) return Command.Playback(PlaybackAction.RESUME)
    }

    val introduction = afterVerb.takeWhile { it.normalized in MUSIC_WORDS || it.normalized in COURTESIES_AFTER_VERB }
    val hasMusicWord = introduction.any { it.normalized in MUSIC_WORDS }
    if (needsMusicWord && !hasMusicWord) return null

    val name = afterVerb.drop(introduction.size).dropLastWhile { it.normalized in COURTESIES_AFTER_VERB }
    return when {
        // "Odtwórz rozdział" means the audiobook that is there.
        !needsMusicWord && name.isNotEmpty() && name.all { it.normalized in PLAYED } ->
            Command.Playback(PlaybackAction.RESUME)
        name.isNotEmpty() ->
            Command.PlayMusic(phrase.substring(name.first().range.first, name.last().range.last + 1))
        // Unlike "zagraj", "odtwarzaj" says enough without a name.
        hasMusicWord || verb == "odtwarzaj" -> Command.Playback(PlaybackAction.RESUME)
        else -> null
    }
}

/** Without "mi" right after the verb, also with polite words before it. Later it belongs to the name. */
internal fun withoutListener(afterVerb: List<Word>): List<Word> {
    val listener = afterVerb.indexOfFirst { it.normalized !in COURTESIES_AFTER_VERB }
    return if (afterVerb.getOrNull(listener)?.normalized in LISTENERS) afterVerb.drop(listener + 1) else afterVerb
}

/** "dalej" and at most one word for what is playing, in any order. */
private fun goesOn(afterVerb: List<Word>): Boolean {
    val (objects, rest) = afterVerb.map { it.normalized }.filter { it !in COURTESIES }.partition { it in PLAYED }
    return objects.size <= 1 && rest == listOf("dalej")
}

/** "Zadzwoń do" and "połącz mnie z", with polite words between them. */
private val CALL_PREFIXES by lazy {
    listOf(
        CommandPrefix(CALLING_VERBS, emptySet(), setOf("do")),
        CommandPrefix(setOf("polacz"), emptySet(), setOf("z", "ze")) {
            if (it.firstOrNull()?.normalized in PASSENGERS) 1 else -1
        },
    )
}

/** Polite words, "zadzwoń do" or "połącz mnie z" with more of them, and the name up to closing polite words. */
private fun call(phrase: String): Command.Call? {
    val words = wordsOf(phrase).dropWhile { it.normalized in COURTESIES }
    val rest = CALL_PREFIXES.firstNotNullOfOrNull { it.slot(words) } ?: return null
    return callTo(phrase, rest)
}

/** The call to the name following the matched preposition. */
private fun callTo(phrase: String, rest: List<Word>): Command.Call? {
    val preposition = rest.first().normalized
    val name = rest.drop(1).dropLastWhile { it.normalized in COURTESIES }
    if (name.isEmpty()) return null
    return Command.Call(preposition, phrase.substring(name.first().range.first, name.last().range.last + 1))
}

/** "Oddzwoń", the questions about the last caller, and "Oddzwoń do" with a name, with polite words anywhere. */
private fun callBack(phrase: String): Command.CallBack? {
    val words = wordsOf(phrase)
    val meaningful = words.filter { it.normalized !in COURTESIES }.map { it.normalized }
    if (meaningful in CALLBACK_QUESTIONS) return Command.CallBack()

    val spoken = words.dropWhile { it.normalized in COURTESIES }
    val verb = (1..2).firstOrNull { count ->
        isAlmostCallingBack(spoken.take(count).joinToString("") { it.normalized })
    } ?: return null
    val afterVerb = spoken.drop(verb).dropWhile { it.normalized in COURTESIES }
    if (afterVerb.isEmpty()) return Command.CallBack()
    if (afterVerb.first().normalized != "do") return null
    val name = afterVerb.drop(1).dropLastWhile { it.normalized in COURTESIES }
    if (name.isEmpty()) return null
    // "Oddzwoń do niego" is about whoever called.
    if (name.singleOrNull()?.normalized in CALLERS) return Command.CallBack()
    return Command.CallBack(phrase.substring(name.first().range.first, name.last().range.last + 1))
}

/** Any form of "oddzwoń", or a word close to it. OFFKA always asks before it calls, so a wrong guess does no harm. */
private fun isAlmostCallingBack(verb: String) = CALL_BACK_FORM.matches(verb) ||
    // "Dzwoń" is close too, but means a call.
    verb.startsWith("o") && CALL_BACK_VERBS.any { editDistance(verb, it) <= MOST_WRONG_LETTERS }

/** "Oddzwoń" as a yes, also as the recognizer writes it down: "odzwoń", "ogdzwoń", "od dzwoń". */
internal fun isCallBackImperative(words: List<String>) = CALL_BACK_IMPERATIVE.matches(words.joinToString(""))

/**
 * The call that [phrase] may be, for one that [interpret] does not understand: like [call], but the verb before "do" is
 * only almost right, as in "Zadzwonię do Kasi", or also split in two, as in "Za dzwon do Kasi". It is only a guess, so
 * the name has to fit a contact, and the user has to confirm it.
 */
internal fun almostCall(phrase: String): Command.Call? {
    val words = wordsOf(phrase).dropWhile { it.normalized in COURTESIES }
    // "Nie dzwonię do Kasi" is the opposite.
    if (words.firstOrNull()?.normalized == "nie") return null
    return (1..2).firstNotNullOfOrNull { count ->
        val verb = words.take(count).joinToString("") { it.normalized }
        val rest = words.drop(count).dropWhile { it.normalized in COURTESIES }
        if (isAlmostCalling(verb) && rest.firstOrNull()?.normalized == "do") callTo(phrase, rest) else null
    }
}

/** Any form of the verbs, or a word close to one. "Dzwoń" is too short for the latter: "dzwonek" is close to it. */
private fun isAlmostCalling(verb: String) = verb in CALLING_VERBS || CALLING_FORM.matches(verb) ||
    CALLING_VERBS.any { it.length > "dzwon".length && editDistance(verb, it) <= MOST_WRONG_LETTERS }

/** Polite words, a verb, more of them, a word for an app if it was said, and the name up to closing polite words. */
private fun app(phrase: String): Command.OpenApp? {
    val words = wordsOf(phrase).dropWhile { it.normalized in COURTESIES }
    val verb = words.firstOrNull()?.normalized?.takeIf { it in APP_VERBS } ?: return null
    val spoken = words.drop(1)
    val afterListener = withoutListener(spoken)
    val afterVerb = afterListener.dropWhile { it.normalized in COURTESIES_AFTER_VERB }
    val isApp = afterVerb.firstOrNull()?.normalized in APP_NOUNS
    // "Włącz następny" and "Włącz Spotify muzykę" are about music, though not clear enough to be carried out.
    if (!isApp && verb in OPENING_VERBS && (aboutMusic(afterVerb) || aboutPhoneControl(afterVerb))) return null
    val name = afterVerb.drop(if (isApp) 1 else 0).dropWhile { it.normalized in COURTESIES_AFTER_VERB }
        .dropLastWhile { it.normalized in COURTESIES_AFTER_VERB }
    if (name.isEmpty()) return null
    val end = name.last().range.last + 1
    // Only a "mi" right before the name can belong to it.
    val mi = spoken.getOrNull(spoken.size - afterListener.size - 1)
        ?.takeIf { afterListener.size < spoken.size && name.first() === afterListener.first() }
    return Command.OpenApp(
        phrase.substring(name.first().range.first, end),
        nameWithMi = mi?.let { phrase.substring(it.range.first, end) },
    )
}

private fun aboutMusic(afterVerb: List<Word>) = playback(afterVerb) != null || goesOn(afterVerb) ||
    afterVerb.any { it.normalized in PLAYED || it.normalized in MUSIC_WORDS }

// All normalized. "jedz" is therefore both "jedź" and "jedz", which the preposition usually settles.
internal val NAVIGATION_VERBS = setOf(
    "prowadz", "poprowadz", "zaprowadz", "doprowadz", "nawiguj",
    "jedz", "pojedz", "jedzmy", "pojedzmy", "zawiez", "wiez",
)
private val NAVIGATION_OPENINGS = NAVIGATION_VERBS + "nawigoj"
internal val CALLING_VERBS = setOf("zadzwon", "dzwon", "zatelefonuj")
internal val CALL_BACK_VERBS = setOf("oddzwon")

/** The recognizer writes "oddzwoń" as it sounds: "odzwoń", "ogdzwoń", "otdzwoń", "oczwoń". */
private const val CALL_BACK_STEM = "o[bcdgkt]{0,2}zwon"
private val CALL_BACK_IMPERATIVE = Regex(CALL_BACK_STEM)

/** Also "oddzwonię", "oddzwonić", "oddzwoni", "oddzwonił". */
private val CALL_BACK_FORM = Regex("$CALL_BACK_STEM(i|ie|ic|il|my|cie|imy)?")
private val HELP_QUESTIONS = setOf(
    listOf("co", "potrafisz"),
    listOf("co", "umiesz"),
    listOf("pomoz", "mi"),
    listOf("pomoc"),
    listOf("w", "czym", "mozesz", "pomoc"),
    listOf("w", "czym", "mozesz", "mi", "pomoc"),
    listOf("co", "potrafisz", "zrobic"),
    listOf("co", "potrafisz", "robic"),
    listOf("co", "umiesz", "zrobic"),
    listOf("co", "umiesz", "robic"),
)
private val CALLERS = setOf("niego", "niej", "nich")
private val CALLBACK_QUESTIONS = setOf(
    listOf("kto", "dzwonil"),
    listOf("kto", "do", "mnie", "dzwonil"),
    listOf("kto", "dzwonil", "do", "mnie"),
)

/** "-ł", "-ła", "-łem", "-łabym" and so on. */
private const val PAST = "l(em|es|a|am|as|o|i|y|ismy|iscie|ysmy|yscie|bym|bys|by|abym|abys|aby)?"

/** "Zadzwonię", "dzwoniłaś", "zadzwońcie", "zatelefonujesz", "telefonował". */
private val CALLING_FORM = Regex(
    "(za)?(dzwon(i|ie|isz|imy|icie|ia|my|cie|ic|i$PAST)|telefon(uj|uje|ujesz|ujemy|ujecie|uja|ujmy|ujcie|owac|owa$PAST))",
)

/** Enough for "zadwoń" and "zatwoń". */
private const val MOST_WRONG_LETTERS = 2

internal val COURTESIES = setOf("prosze", "cie", "hej", "teraz", "dziekuje", "dzieki")

// Only an opening "hej" is a greeting. Later it is how the band Hey may be written.
internal val COURTESIES_AFTER_VERB = COURTESIES - "hej"
internal val PASSENGERS = setOf("mnie", "nas")
internal val LISTENERS = setOf("mi", "nam")

// Without "w", which mostly gives a direction: "jedź w prawo".
private val PREPOSITIONS = setOf("do", "na", "nad", "pod")
private val HOME_WORDS = setOf("dom", "domu")

// Normalized, so that "nastepna" is also "następną".
internal val PLAYBACK_PHRASES = mapOf(
    // "pausa" is how Marmalade often writes "pauza".
    PlaybackAction.PAUSE to listOf("pauza", "pausa", "zapauzuj", "wstrzymaj", "zatrzymaj", "stop"),
    PlaybackAction.RESUME to listOf("wznow", "graj dalej", "odtwarzaj dalej"),
    PlaybackAction.NEXT to listOf("nastepny", "nastepna", "nastepne"),
    PlaybackAction.PREVIOUS to listOf("poprzedni", "poprzednia", "poprzednie"),
).flatMap { (action, phrases) -> phrases.map { it to action } }.toMap()

private val SKIPS = setOf(PlaybackAction.NEXT, PlaybackAction.PREVIOUS)

internal val MUSIC_VERBS = setOf(
    "zagraj", "graj", "pusc", "puszczaj", "zapusc", "odtworz", "odtwarzaj",
    "posluchajmy", "poslucham", "posluchalbym", "posluchalabym",
)

/** Before "posłuchać" they mean the same as [MUSIC_VERBS]. */
internal val WISHES = setOf("chce", "chcialbym", "chcialabym")

// These also open apps, so only a music word tells that music is meant.
internal val OPENING_VERBS = setOf("wlacz", "wlaczaj", "uruchom", "odpal")
internal val APP_VERBS = OPENING_VERBS + "otworz"
internal val APP_NOUNS = setOf("aplikacja", "aplikacje", "aplikacji", "apka", "apke")

/** "utwór" and "piosenka" in every form. */
private val TITLED_SONGS = setOf(
    "utwor", "utworu", "utworowi", "utworem", "utworze", "utwory", "utworow", "utworom", "utworami", "utworach",
    "piosenka", "piosenki", "piosence", "piosenke", "piosenko", "piosenek", "piosenkom", "piosenkami", "piosenkach",
)

/** Also "muzyka". */
internal val SONGS = TITLED_SONGS +
    setOf("muzyka", "muzyki", "muzyce", "muzyke", "muzyko", "muzyk", "muzykom", "muzykami", "muzykach")

/** Also "rozdział" and "odtwarzanie". */
internal val PLAYED = SONGS + setOf(
    "rozdzial", "rozdzialu", "rozdzialowi", "rozdzialem", "rozdziale", "rozdzialy", "rozdzialow", "rozdzialom",
    "rozdzialami", "rozdzialach",
    "odtwarzanie", "odtwarzania", "odtwarzaniu", "odtwarzaniem",
)

/** "utwór", "piosenka", "album" and "płyta", after which a title follows. */
internal val TITLED_WORDS = TITLED_SONGS + setOf(
    "album", "albumu", "albumowi", "albumem", "albumie", "albumy", "albumow", "albumom", "albumami", "albumach",
    "plyta", "plyty", "plycie", "plyte", "plyto", "plyt", "plytom", "plytami", "plytach",
)

/** Also "muzyka" and "zespół". */
internal val MUSIC_WORDS = SONGS + TITLED_WORDS + setOf(
    "zespol", "zespolu", "zespolowi", "zespolem", "zespole", "zespoly", "zespolow", "zespolom", "zespolami",
    "zespolach",
)
