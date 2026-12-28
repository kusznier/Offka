package app.kusz.offka.core.interpret

import app.kusz.offka.core.port.EventRepetition
import app.kusz.offka.core.time.SpokenReminderTime
import app.kusz.offka.core.time.at
import app.kusz.offka.core.time.durationAt
import app.kusz.offka.core.time.limitedBy
import app.kusz.offka.core.time.readReminderTime

// The rule for reminders.

/** Polite words, "przypomnij", "ustaw przypomnienie" or "dodaj przypomnienie", and in any order what and when. */
internal fun reminder(phrase: String): Command.Remind? {
    val read = readReminder(phrase, afterOpening(wordsOf(phrase)) ?: return null) ?: return null
    return Command.Remind(read.content, read.time)
}

/** Null if [words] do not begin like the command. */
private fun afterOpening(words: List<Word>): List<Word>? {
    val command = words.dropWhile { it.normalized in COURTESIES }
    val rest = withoutListener(command.drop(1))
    if (command.at(0) in REMINDING_VERBS) return rest
    // "Przypomnij" as the recognizer writes it, only with "mi" after it. "Przypomni mi się" is no command.
    if (command.at(0) == "przypomni") {
        if (rest.size == command.size - 1) return null
        val body = rest.dropWhile { it.normalized in COURTESIES }
        return if (body.at(0) == "sie") null else body
    }
    if (command.at(0) != "ustaw" && command.at(0) !in ADDING_VERBS) return null
    val noun = withoutCalendar(rest).dropWhile { it.normalized in COURTESIES || it.normalized == "nowe" }
    return if (noun.at(0) == REMINDER_NOUN) withoutListener(withoutCalendar(noun.drop(1))) else null
}

/** "Do kalendarza" next to "przypomnienie" says nothing new. */
private fun withoutCalendar(words: List<Word>) = words.drop(calendarAt(words, 0)?.length ?: 0)

/** What was said about a reminder, in the command or in an answer. */
internal class ReminderWords(
    /** With a capital first letter. Null if nothing is left for it. */
    val content: String?,
    val time: SpokenReminderTime,
)

/** An answer to what to remind of. Of what is [known] nothing more is read, so that it stays in the content. */
internal fun readContentAnswer(phrase: String, known: SpokenReminderTime): ReminderWords? =
    wordsOf(phrase).let { readReminder(phrase, afterOpening(it) ?: it, known) }

/**
 * An answer to when to remind of what comes again with [repetition], if that is known. An hour needs no preposition,
 * unless [askedDay]: then a bare number is a day or nothing.
 */
internal fun readReminderTimeAnswer(
    phrase: String,
    repetition: EventRepetition?,
    askedDay: Boolean,
): SpokenReminderTime {
    val words = wordsOf(phrase)
    val monthly = repetition == EventRepetition.MONTHLY
    val read = readReminderTime(words, bareHours = !askedDay, monthly = monthly, askedDay = askedDay)
    val time = read.time.limitedBy(words, read.others, repetition)
    // "Na 10" is not the hour either.
    return if (askedDay && !time.hasDay) time.copy(hours = emptyList()) else time
}

/** Null if it was said how long before something to remind, because OFFKA does not know when that is. */
private fun readReminder(
    phrase: String,
    words: List<Word>,
    known: SpokenReminderTime = SpokenReminderTime(),
): ReminderWords? {
    val joining = words.indices.find { joinsContent(phrase, words[it]) }
    val first = readReminderTime(words.take(joining ?: words.size), known)
    if (first.others.indices.any { saysEarlier(first.others, it) }) return null
    val opening = trimmed(first.others)
    if (joining == null) {
        return ReminderWords(contentOf(phrase, opening), first.time.limitedBy(words, first.others, known.repetition))
    }

    val clause = words.drop(joining + 1)
    val knownNow = known + first.time
    // "Jutro, że mam dentystę o dziesiątej": that is when the user has to be there.
    val statesTime = isThat(phrase, words[joining]) && knownNow.isSaid
    val second = readReminderTime(clause, knownNow, statesFact = statesTime)
    val content = trimmed(second.others)
    val joinsMore = opening.isNotEmpty() && !isAboutThis(opening)
    val all = when {
        // "Powiedzieć Karoli, żeby kupiła mleko".
        joinsMore -> opening + words[joining] + content
        // "Żebym kupił mleko" would lose its person.
        words[joining].normalized in PERSONAL_JOINING && content.isNotEmpty() -> listOf(words[joining]) + content
        else -> content
    }
    val time = first.time + second.time
    return ReminderWords(contentOf(phrase, all), time.limitedBy(words, first.others + second.others, known.repetition))
}

private fun contentOf(phrase: String, words: List<Word>) = if (isAboutThis(words)) null else eventName(phrase, words)

/** "O tym", which only announces what follows. */
private fun isAboutThis(words: List<Word>) = words.map { it.normalized }.let { it == listOf("o") || it == listOf("o", "tym") }

private fun joinsContent(phrase: String, word: Word) =
    word.normalized in JOINING_CONTENT || word.normalized in PERSONAL_JOINING || isThat(phrase, word)

/** "Że", which without its dot is another word: "o spotkaniu ze Zbyszkiem". */
private fun isThat(phrase: String, word: Word) = phrase.substring(word.range).equals("że", ignoreCase = true)

private fun saysEarlier(words: List<Word>, index: Int) =
    durationAt(words, index)?.let { words.at(index + it.length) in EARLIER_WORDS } == true

internal const val REMINDER_NOUN = "przypomnienie"
private val JOINING_CONTENT = setOf("zeby", "aby", "by")
private val PERSONAL_JOINING = setOf("zebym", "zebysmy", "abym", "abysmy")
