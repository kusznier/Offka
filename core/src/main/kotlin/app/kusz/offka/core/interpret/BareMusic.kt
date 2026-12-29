package app.kusz.offka.core.interpret

// Names of music said without a verb that makes them a Command, and the answers to whether they are to be played.

/**
 * The artist, title or album that [phrase] may be, for a phrase that [interpret] does not understand. Null if it begins
 * like another command or a question, is too long, or holds no name. It is only a guess, so the user has to confirm it.
 */
internal fun bareMusicName(phrase: String): String? {
    val words = wordsOf(phrase)
    if (words.size > LONGEST_BARE_NAME) return null
    nameAfterInfinitive(words)?.let { return textOf(phrase, it) }
    // A sum or a conversion is never guessed to be a name of music.
    if (looksLikeMath(words)) return null

    val opening = words.dropWhile { it.normalized in COURTESIES || it.normalized in SMALL_TALK }
    if (asks(opening)) return null
    // "Muzykę włącz" and "możesz do mnie zadzwonić" are commands too, though not understood.
    val first = opening.firstOrNull { it.normalized !in BEFORE_VERBS }?.normalized ?: return null
    // "Trochę słońca" and "Daj mi tę noc" may be titles. "Trochę głośniej" and "daj muzykę ciszej" are about the volume.
    fun startsCommand(word: String) = word in COMMAND_OPENINGS && word !in VOLUME_LEAD_INS
    if (startsCommand(first) || first in INFINITIVES || startsCommand(opening.first().normalized)) return null
    // "W czym możesz pomóc" asks for help. "W" alone often opens a title.
    if (opening.take(2).map { it.normalized } == listOf("w", "czym")) return null
    if (first in VOLUME_LEAD_INS && namesVolume(opening)) return null
    // As after a verb, where "hej" can belong to the name. "Muzyka" and "zespół" can too: "Muzyka Końca Lata".
    return textOf(
        phrase,
        words.dropWhile { it.normalized in TITLED_WORDS || it.normalized in COURTESIES_AFTER_VERB }
            .dropLastWhile { it.normalized in COURTESIES_AFTER_VERB },
    )
}

/**
 * Whether [phrase] says that it is about music: "album GTA 6", "zespół Kult", "możesz puścić Kult". Without that, a
 * phrase no rule understands is far more often a command written down wrongly than a title.
 */
internal fun mentionsMusic(phrase: String): Boolean {
    val words = wordsOf(phrase)
    val opening = words.dropWhile { it.normalized in COURTESIES || it.normalized in SMALL_TALK }
    return opening.firstOrNull()?.normalized in MUSIC_WORDS || nameAfterInfinitive(words) != null
}

/** "Kult" of "możesz mi puścić Kult". Null if there is no such verb, or no name. */
private fun nameAfterInfinitive(words: List<Word>): List<Word>? {
    val wished = words.dropWhile {
        it.normalized in COURTESIES || it.normalized in REQUESTS || it.normalized in WISHES || it.normalized in LISTENERS
    }
    val verb = wished.firstOrNull()?.normalized
    if (verb !in MUSIC_INFINITIVES && verb !in OPENING_INFINITIVES) return null
    val afterVerb = withoutListener(wished.drop(1))
    val introduction = afterVerb.takeWhile { it.normalized in MUSIC_WORDS || it.normalized in COURTESIES_AFTER_VERB }
    if (verb in OPENING_INFINITIVES && introduction.none { it.normalized in MUSIC_WORDS }) return null
    return afterVerb.drop(introduction.size).dropLastWhile { it.normalized in COURTESIES_AFTER_VERB }
        .takeIf { name -> name.any { it.normalized !in PLAYED } }
}

/** "Jaka jest pogoda", "o której zachodzi słońce". */
private fun asks(words: List<Word>): Boolean {
    val afterPreposition = if (words.firstOrNull()?.normalized in QUESTION_PREPOSITIONS) words.drop(1) else words
    return afterPreposition.firstOrNull()?.normalized in QUESTION_WORDS
}

/** What the user answered to whether the named music is to be played. */
internal sealed interface MusicAnswer {
    data object Yes : MusicAnswer

    /** Something else is to be said instead. */
    data object No : MusicAnswer

    data object Cancel : MusicAnswer

    data class Instead(val command: Command) : MusicAnswer

    data object Unclear : MusicAnswer

    /** Almost a call, as [almostCall] tells. If its name fits no contact, [otherwise] is the answer. */
    data class Perhaps(val call: Command.Call, val otherwise: MusicAnswer) : MusicAnswer
}

/** Reads the answer [phrase] to whether [name] is to be played. */
internal fun musicAnswer(phrase: String, name: String): MusicAnswer {
    val words = wordsOf(phrase)
    if (agrees(words) || repeats(phrase, words, name)) return MusicAnswer.Yes

    val opening = words.dropWhile { it.normalized in COURTESIES || it.normalized in YES || it.normalized in FILLERS }
    val refused = opening.firstOrNull()?.normalized == "nie"
    val rest = opening.dropWhile { it.normalized == "nie" || (refused && it.normalized in COURTESIES) }
    if (rest.firstOrNull()?.normalized == "anuluj") return MusicAnswer.Cancel
    // "Nie, zagraj to" is not clear enough to play anything.
    if (rest.isNotEmpty() && !(refused && (agrees(rest) || forbids(phrase, opening, rest)))) {
        val command = interpret(phrase.substring(rest.first().range.first))
        if (command is Command) return MusicAnswer.Instead(command)
    }
    val answer = if (refused || opening.firstOrNull()?.normalized in REFUSALS) MusicAnswer.No else MusicAnswer.Unclear
    // "Nie dzwonię do Kasi" is no call, but "Nie, zadzwonię do Kasi" is.
    if (rest.isEmpty() || refused && !isApart(phrase, opening, rest)) return answer
    return almostCall(phrase.substring(rest.first().range.first))?.let { MusicAnswer.Perhaps(it, answer) } ?: answer
}

/** "Tak", "no dobra" or a verb without a name, as in "puść mi to". Nothing that could take it back or name other music. */
private fun agrees(words: List<Word>): Boolean {
    // Later "hej" may be the name of a band.
    val spoken = words.dropWhile { it.normalized in COURTESIES }.map { it.normalized }
    return spoken.any { it in YES || it in AGREEING_VERBS } &&
        spoken.all { it in YES || it in AGREEING_VERBS || it in AROUND_YES }
}

/** Whether [phrase] is [name] once more, with or without a "tak". */
private fun repeats(phrase: String, words: List<Word>, name: String): Boolean {
    fun isAround(word: Word) = word.normalized in YES || word.normalized in FILLERS || word.normalized in COURTESIES
    val rest = words.dropWhile(::isAround).dropLastWhile(::isAround)
    val said = listOfNotNull(phrase, rest.takeIf { it.isNotEmpty() }?.let { textOf(phrase, it) })
    return (said + said.mapNotNull(::bareMusicName)).any { spelled(it) == spelled(name) }
}

private fun spelled(name: String) = wordsOf(name).map { it.normalized }

/**
 * Whether the "nie" before [rest] belongs to its verb, as in "nie graj Niemena". Punctuation tells them apart. Without
 * it the verb does: nobody says "nie zagraj", so that is "nie, zagraj".
 */
private fun forbids(phrase: String, opening: List<Word>, rest: List<Word>): Boolean =
    !isApart(phrase, opening, rest) && rest.first().normalized in FORBIDDEN_VERBS

/** Whether there is punctuation between the last "nie" before [rest] and [rest]. */
private fun isApart(phrase: String, opening: List<Word>, rest: List<Word>): Boolean {
    val no = opening.take(opening.size - rest.size).last { it.normalized == "nie" }
    val between = phrase.substring(no.range.last + 1, rest.first().range.first)
    return !between.all { it.isLetterOrDigit() || it.isWhitespace() }
}

private fun textOf(phrase: String, words: List<Word>) =
    phrase.substring(words.first().range.first, words.last().range.last + 1)

private const val LONGEST_BARE_NAME = 8

/** They begin a volume command only together with a word about the volume. */
private val VOLUME_LEAD_INS = setOf("troche", "duzo", "odrobine", "nieco", "daj", "zrob", "mow", "mowcie", "mowisz")

/** The first words of everything OFFKA can be told to do. New commands belong here too, which a test checks. */
internal val COMMAND_OPENINGS = NAVIGATION_VERBS + CALLING_VERBS + "polacz" + APP_VERBS + ADDING_VERBS +
    REMINDING_VERBS + TIMER_VERBS + COUNTING_VERBS + WAKING_VERBS + CANCELLING_VERBS + TIMER + ALARM +
    MUSIC_VERBS + WISHES + PLAYBACK_PHRASES.keys.map { it.substringBefore(' ') } + "anuluj" + CALL_BACK_VERBS + "kto" +
    setOf("co", "czego", "jaki", "jaka", "jakie") +
    setOf("co", "jakie", "sprawdz", "przeczytaj") +
    VOLUME_VERBS + FLASHLIGHT_VERBS + DO_NOT_DISTURB_VERBS + MESSAGE_VERBS + REPLY_VERBS +
    "nawigoj" + "przypomni" + setOf("pomoc", "pomoz")

internal val REQUESTS = setOf("mozesz", "moglbys", "moglabys")
private val MUSIC_INFINITIVES =
    setOf("zagrac", "puscic", "puszczac", "zapuscic", "odtworzyc", "odtwarzac", "posluchac")

/** These also open apps, like [OPENING_VERBS]. */
private val OPENING_INFINITIVES = setOf("wlaczyc", "wlaczac", "uruchomic", "odpalic")

/** Of every command. */
internal val INFINITIVES = MUSIC_INFINITIVES + OPENING_INFINITIVES + IMPERATIVES.keys + setOf(
    "zadzwonic", "dzwonic", "zatelefonowac", "telefonowac", "polaczyc", "otworzyc",
    "oddzwonic",
    "nawigowac", "prowadzic", "poprowadzic", "zaprowadzic", "doprowadzic", "jechac", "pojechac", "zawiezc",
    "dodac", "zapisac", "wpisac", "wstawic", "przypomniec", "przypominac",
    "zatrzymac", "wstrzymac", "zapauzowac", "wznowic",
    "sciszyc", "przyciszyc", "podglosnic", "wyciszyc", "zmniejszyc", "zwiekszyc", "zmienic", "przestawic",
    "obnizyc", "podniesc", "mowic", "wylaczac", "zdjac", "zdejmowac", "zgasic",
)

/** What can come between the beginning and the verb. */
private val BEFORE_VERBS = MUSIC_WORDS + PLAYED + REQUESTS + LISTENERS + PASSENGERS + COURTESIES + "do"

/** Also in other forms, as in "jaka jest stolica Australii". */
private val QUESTION_WORDS = setOf(
    "co", "czego", "czemu", "czym", "jak", "kiedy", "ile", "ilu", "czy", "gdzie", "skad", "dokad", "dlaczego",
    "kto", "kogo", "komu", "kim",
    "jaki", "jaka", "jakie", "jakiego", "jakiej", "jakiemu", "jakim", "jakich", "jakimi",
    "ktory", "ktora", "ktore", "ktorego", "ktorej", "ktoremu", "ktorym", "ktorych", "ktorymi",
)
private val QUESTION_PREPOSITIONS =
    setOf("o", "na", "w", "we", "z", "ze", "do", "od", "za", "po", "dla", "u", "przez", "pod", "przed", "a", "i")

/** "Zgadza" is a part of "zgadza się". */
private val YES = setOf("tak", "jasne", "dobrze", "dobra", "ok", "okej", "pewnie", "zgadza")
private val FILLERS = setOf("no", "sie")

/** Without "anuluj", which begins a command. */
private val SMALL_TALK = YES + FILLERS + (REFUSALS - "anuluj") + setOf("dalej", "halo", "koniec", "cicho", "czesc")

private val AGREEING_VERBS = MUSIC_VERBS + OPENING_VERBS + MUSIC_INFINITIVES + OPENING_INFINITIVES
private val AROUND_YES = OPENINGS - "hej" + FILLERS + LISTENERS + REQUESTS + WISHES + MUSIC_WORDS + "te"

/**
 * The verbs that follow "nie" when something is not to be done. Also "obudź": an alarm that was not wished is worse than
 * asking again.
 */
private val FORBIDDEN_VERBS = WISHES + REQUESTS + WAKING_VERBS + setOf(
    "graj", "puszczaj", "odtwarzaj", "posluchajmy", "poslucham", "posluchalbym", "posluchalabym",
    "wlaczaj", "dzwon", "nawiguj", "prowadz", "jedz", "jedzmy", "wiez", "przypominaj",
)
