package app.kusz.offka.core.interpret

// Answers to OFFKA's own questions. Read only while a question is open.

/** What a question is about, which decides the words that can surround its answer. */
internal enum class Topic(val verbs: Set<String>, val others: Set<String>, val nouns: Set<String>) {
    CALL(CALLING_VERBS, setOf("polacz"), setOf("numer", "kontakt")),

    // "te" is also "tę".
    APP(APP_VERBS, LISTENERS + "te", APP_NOUNS),
    EVENT(ADDING_VERBS, emptySet(), emptySet()),
    REMINDER(REMINDING_VERBS + "ustaw", LISTENERS, setOf(REMINDER_NOUN)),
    SET_TIMER(TIMER_VERBS + COUNTING_VERBS, LISTENERS, setOf(TIMER)),
    SET_ALARM(TIMER_VERBS + WAKING_VERBS, LISTENERS + PASSENGERS, setOf(ALARM)),
}

/** A choice in the user's own words. Printing it reveals nothing. */
internal class SpokenChoice(
    val name: String,
    /** As in "do Karoli", so the name is inflected. */
    val inflected: Boolean,
    /** With the "mi" before it, if there was one. It may be a part of the name, as in "Mi Home". */
    val nameWithMi: String? = null,
)

/** "Nie", "żaden" or "anuluj", whatever follows. */
internal fun isRefusal(phrase: String): Boolean =
    wordsOf(phrase).firstOrNull { it.normalized !in COURTESIES }?.normalized in REFUSALS

/** [phrase] without the "tak" it begins with. */
internal fun withoutYes(phrase: String): String {
    val rest = wordsOf(phrase).dropWhile { it.normalized == "tak" || it.normalized in COURTESIES }
    return if (rest.isEmpty()) phrase else phrase.substring(rest.first().range.first)
}

/** "Tak", and nothing that could take it back. */
internal fun isConsent(phrase: String, topic: Topic = Topic.CALL): Boolean {
    val words = wordsOf(phrase).map { it.normalized }.filterNot {
        when (topic) {
            Topic.CALL, Topic.EVENT -> it in COURTESIES || it in topic.verbs
            Topic.REMINDER, Topic.SET_TIMER, Topic.SET_ALARM ->
                it in COURTESIES || it in topic.verbs || it in topic.others || it in topic.nouns
            Topic.APP -> surrounds(it, topic)
        }
    }
    return words.isNotEmpty() && words.all { it == "tak" }
}

/** A clear yes to the question about calling back: "tak", "oddzwoń" or "zadzwoń", with polite words. */
internal fun isCallbackConsent(phrase: String): Boolean {
    val words = wordsOf(phrase).map { it.normalized }.filterNot { it in COURTESIES }
    // "Od dzwoń" is one verb written down as two words.
    return words.isNotEmpty() && (words.all { it in CALLBACK_YES || isCallBackImperative(listOf(it)) } ||
        isCallBackImperative(words.dropWhile { it == "tak" }))
}

/** An answer to the reading back of a message. */
internal enum class SendingAnswer {
    /** "Tak", also "tak, wyślij". */
    SEND,

    /** "Nie", after which the text may be given again. */
    REFUSE,

    /** "Anuluj", which always ends at once. */
    CANCEL,

    /** Anything else, also "wyślij" alone and "tak, ale nie teraz". */
    UNCLEAR,
}

/** What [phrase] answers to the reading back of a message. Only a clear yes sends. */
internal fun sendingAnswer(phrase: String): SendingAnswer {
    val words = wordsOf(phrase).map { it.normalized }.filterNot { it in COURTESIES }
    return when {
        isCancelling(phrase) -> SendingAnswer.CANCEL
        words.firstOrNull() == "nie" -> SendingAnswer.REFUSE
        words.firstOrNull() == "tak" && words.all { it == "tak" || it == "wyslij" || isMessageNoun(it) } ->
            SendingAnswer.SEND
        else -> SendingAnswer.UNCLEAR
    }
}

/** "Anuluj" anywhere, unlike "nie". */
internal fun isCancelling(phrase: String): Boolean = wordsOf(phrase).any { it.normalized in CANCELLING }

private val CANCELLING = setOf("anuluj", "anulowac", "anulujemy")

private val CALLBACK_YES = setOf("tak") + CALL_BACK_VERBS + "zadzwon"

/** The position from "pierwszy", "drugi" or "trzeci", counted from 0. */
internal fun spokenPosition(phrase: String, topic: Topic = Topic.CALL): Int? {
    val word = wordsOf(spokenChoice(phrase, topic).name).singleOrNull()?.normalized ?: return null
    return POSITIONS.indexOfFirst { word in it }.takeIf { it >= 0 }
}

/** What was chosen, without words such as "do", "numer" or "proszę" around it. */
internal fun spokenChoice(phrase: String, topic: Topic = Topic.CALL): SpokenChoice {
    val words = wordsOf(phrase)
    val opening = words.takeWhile { surrounds(it.normalized, topic) }
    // "Drugi numer, proszę".
    val name = words.drop(opening.size).dropLastWhile { it.normalized in COURTESIES || it.normalized in topic.nouns }
    // A contact or an app may be named with such words only.
    if (name.isEmpty()) return SpokenChoice(phrase, inflected = false)
    return SpokenChoice(
        phrase.substring(name.first().range.first, name.last().range.last + 1),
        inflected = opening.any { it.normalized in CHOICE_PREPOSITIONS },
        nameWithMi = opening.lastOrNull()?.takeIf { it.normalized in LISTENERS }
            ?.let { phrase.substring(it.range.first, name.last().range.last + 1) },
    )
}

/** Whether [word] can stand before an answer without being a part of it. */
private fun surrounds(word: String, topic: Topic) =
    word in OPENINGS || word in topic.verbs || word in topic.others || word in topic.nouns

internal val REFUSALS = setOf("nie", "zaden", "zadna", "zadne", "zadnego", "zadnej", "zadnym", "anuluj")
private val CHOICE_PREPOSITIONS = setOf("do", "z", "ze", "na", "o")
internal val OPENINGS = COURTESIES + CHOICE_PREPOSITIONS +
    setOf("mnie", "chodzi", "to", "ten", "ta", "tego", "tej")

/** Also the forms after "do", "na" and "z". Normalized, so that "druga" is also "drugą". */
private val POSITIONS = listOf(
    setOf("pierwszy", "pierwsza", "pierwsze", "pierwszego", "pierwszej", "pierwszym"),
    setOf("drugi", "druga", "drugie", "drugiego", "drugiej", "drugim"),
    setOf("trzeci", "trzecia", "trzecie", "trzeciego", "trzeciej", "trzecim"),
)
