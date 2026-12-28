package app.kusz.offka.core.interpret

import app.kusz.offka.core.time.Said
import app.kusz.offka.core.time.SpokenAlarm
import app.kusz.offka.core.time.aboutTimeAt
import app.kusz.offka.core.time.extract
import app.kusz.offka.core.time.readAlarm
import app.kusz.offka.core.time.timerLengthAt
import java.time.Duration

// The rules for timers and alarms. A word that is not understood never leads to setting anything.

/** Polite words, "ustaw minutnik", "minutnik" or "odlicz", and how long. */
internal fun timer(phrase: String): Command.SetTimer? {
    val words = asCommand(phrase)
    val first = words.firstOrNull()?.normalized
    if (first != TIMER && first !in TIMER_VERBS && first !in COUNTING_VERBS) return null
    val left = withoutListener(words.drop(1)).toMutableList()
    val splitTimer = first == "ustaw" && left.take(2).map { it.normalized } == listOf("minut", "nik")
    if (splitTimer) {
        val firstPart = left.removeAt(0)
        left[0] = Word(firstPart.range.first..left[0].range.last, TIMER)
    }
    val lengths = left.extract(find = ::timerLengthAt).distinct()
    if (first in TIMER_VERBS) {
        if (left.firstOrNull()?.normalized != TIMER) return null
        left.removeAt(0)
        if (splitTimer && (left.isNotEmpty() || lengths.size > 1)) return null
    } else if (left.isNotEmpty() && lengths.isEmpty()) {
        // "Minutnik stop", "odlicz do dziesięciu".
        return null
    }
    return Command.SetTimer(
        when {
            left.isNotEmpty() || lengths.size > 1 -> Said.Unclear
            else -> lengths.firstOrNull()?.let { Said.Clear(it) } ?: Said.Nothing
        },
    )
}

/** Polite words, "obudź mnie", "ustaw budzik" or "budzik", when, and perhaps for what. */
internal fun alarm(phrase: String): Command.SetAlarm? {
    val words = asCommand(phrase)
    val first = words.firstOrNull()?.normalized
    val rest = when (first) {
        in WAKING_VERBS -> words.drop(1).let { if (it.firstOrNull()?.normalized in PASSENGERS) it.drop(1) else it }
        ALARM, in SETTING_VERBS -> withoutListener(words.drop(1))
        else -> return null
    }
    val read = readAlarm(rest) ?: return null
    val others = when {
        first !in SETTING_VERBS -> read.others
        read.others.firstOrNull()?.normalized == ALARM -> read.others.drop(1)
        else -> return null
    }
    // "Codziennie oprócz niedzieli" must not become every day.
    return if (withoutPurposes(rest, others).isEmpty()) Command.SetAlarm(read.alarm) else null
}

/** "Wyłącz budzik", whatever follows. OFFKA does not do it, but says so. */
internal fun cancelClock(phrase: String): Command.CancelClock? {
    val words = asCommand(phrase)
    if (words.firstOrNull()?.normalized !in CANCELLING_VERBS) return null
    val noun = words.drop(1).firstOrNull { it.normalized !in LISTENERS && it.normalized !in WHICH_ONES }
    return Command.CancelClock.takeIf { noun?.normalized in CLOCK_NOUNS }
}

/**
 * Without "do pracy" or "na pociąg", which change nothing about when the alarm is to ring. [others] are those of
 * [words] that are left. Only one word after "do" or "na" is taken for a purpose, and none that is about time.
 */
private fun withoutPurposes(words: List<Word>, others: List<Word>): List<Word> {
    val left = others.toMutableList()
    for (index in words.indices) {
        val purpose = words.getOrNull(index + 1) ?: break
        val belongs = words[index].normalized in PURPOSE_PREPOSITIONS && words[index] in left && purpose in left
        if (!belongs || aboutTimeAt(words, index + 1) || !canBePurpose(purpose.normalized)) continue
        left -= setOf(words[index], purpose)
    }
    return left
}

private fun canBePurpose(word: String) =
    word.length > 2 && word !in COMMAND_OPENINGS && word !in INFINITIVES && word !in REFUSALS && word !in EXCEPTIONS

/** The answer to how long a timer is to run. Null if that is not clear. */
internal fun readTimerAnswer(phrase: String): Duration? {
    val left = politely(phrase).toMutableList()
    val lengths = left.extract(find = ::timerLengthAt).distinct()
    return lengths.singleOrNull()?.takeIf { left.all { it.normalized in AROUND_ANSWER } }
}

/** The answer to when an alarm is to ring. Null if something in it is not understood. */
internal fun readAlarmAnswer(phrase: String): SpokenAlarm? =
    politely(phrase).let { words ->
        readAlarm(words)
            ?.takeIf { read -> withoutPurposes(words, read.others).all { it.normalized in AROUND_ANSWER } }?.alarm
    }

/** The words of [phrase], with "możesz mnie obudzić" and "proszę ustawić" as "obudź" and "ustaw". */
private fun asCommand(phrase: String): List<Word> {
    val words = politely(phrase)
    val verb = words.firstOrNull { it.normalized !in AROUND_REQUEST } ?: return words
    val imperative = IMPERATIVES[verb.normalized] ?: return words
    val isRequest = wordsOf(phrase).takeWhile { it.range != verb.range }
        .any { it.normalized in REQUESTS || it.normalized == "prosze" }
    return if (isRequest) listOf(Word(verb.range, imperative)) + words.drop(words.indexOf(verb) + 1) else words
}

private fun politely(phrase: String) = wordsOf(phrase).filter { it.normalized !in COURTESIES }

internal const val TIMER = "minutnik"
internal const val ALARM = "budzik"
internal val SETTING_VERBS = setOf("ustaw", "nastaw")

/** "Włącz budzik" is not among the commands: it would mean one that the user has made. */
internal val TIMER_VERBS = SETTING_VERBS + "wlacz"
internal val COUNTING_VERBS = setOf("odlicz")

/** "Budź mnie codziennie". */
internal val WAKING_VERBS = setOf("obudz", "budz")

internal val CANCELLING_VERBS = setOf("wylacz", "usun", "skasuj", "odwolaj", "anuluj")

internal val IMPERATIVES = mapOf(
    "ustawic" to "ustaw", "nastawic" to "nastaw", "wlaczyc" to "wlacz", "odliczyc" to "odlicz",
    "obudzic" to "obudz", "budzic" to "budz",
    "wylaczyc" to "wylacz", "usunac" to "usun", "skasowac" to "skasuj", "odwolac" to "odwolaj", "anulowac" to "anuluj",
)
private val AROUND_REQUEST = REQUESTS + LISTENERS + PASSENGERS + "czy"
private val CLOCK_NOUNS = setOf(
    TIMER, "minutnika", "minutniki", "minutnikow", ALARM, "budzika", "budziki", "budzikow",
)
private val WHICH_ONES = setOf("ten", "te", "moj", "moje", "wszystkie", "ostatni")
private val PURPOSE_PREPOSITIONS = setOf("do", "na")
private val EXCEPTIONS = setOf("ale", "lub", "albo", "oraz", "bez", "poza", "procz", "oprocz", "tylko", "chyba", "zamiast")

private val AROUND_ANSWER =
    TIMER_VERBS + COUNTING_VERBS + WAKING_VERBS + PASSENGERS + LISTENERS + setOf(TIMER, ALARM, "tak", "no", "to", "chodzi")
