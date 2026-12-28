package app.kusz.offka.core.interpret

import app.kusz.offka.core.time.Found
import app.kusz.offka.core.time.SpokenTime
import app.kusz.offka.core.time.at
import app.kusz.offka.core.time.dayAt
import app.kusz.offka.core.time.durationAt
import app.kusz.offka.core.time.extract
import app.kusz.offka.core.time.readTime
import app.kusz.offka.core.time.reads
import java.util.Locale

// The rules for the calendar.

/** Polite words, a verb, and in any order the name, the day, the hour and the wish for an alert. */
internal fun newEvent(phrase: String): Command.AddEvent? {
    val words = wordsOf(phrase).dropWhile { it.normalized in COURTESIES }
    if (words.firstOrNull()?.normalized !in ADDING_VERBS) return null
    val event = readEvent(phrase, withoutListener(words.drop(1))) ?: return null
    // "Dodaj mleko do listy na jutro".
    if (!event.inCalendar && event.forOther) return null
    if (!event.inCalendar && !event.called && !event.time.isSaid) return null
    return Command.AddEvent(event.name, event.time, event.alert ?: AlertWish.Usual)
}

/** What was said about an event, in the command or in an answer. */
internal class EventWords(
    /** Null if nothing is left for it. */
    val name: String?,
    val time: SpokenTime,
    /** Null if nothing was said about it. */
    val alert: AlertWish?,
    val inCalendar: Boolean,
    /** "Wydarzenie" was said. */
    val called: Boolean,
    /** Meant for something else than the calendar, such as a list. */
    val forOther: Boolean,
)

/** An answer to a question about an event. With [bareHours] an hour needs no preposition. */
internal fun readEventAnswer(phrase: String, bareHours: Boolean = false): EventWords? =
    readEvent(phrase, wordsOf(phrase), bareHours)

/** Null if a part about an alert is not understood, because it must not be taken for the event itself. */
private fun readEvent(phrase: String, words: List<Word>, bareHours: Boolean = false): EventWords? {
    val left = words.toMutableList()
    val inCalendar = left.extract(find = ::calendarAt).isNotEmpty()
    val wishAt = left.indices.find { alertWishAt(left, it) != null }
    val wish = wishAt?.let { alertWishAt(left, it) }
    if (wishAt != null && wish != null) {
        if (!standsAlone(left, wishAt, wish)) return null
        left.subList(wishAt, wishAt + wish.length).clear()
    }
    if (left.indices.any { aboutAlertAt(left, it) }) return null

    val read = readTime(left, bareHours)
    val others = trimmed(read.others)
    val start = if (others.firstOrNull()?.normalized == "nowe") 1 else 0
    return EventWords(
        eventName(phrase, if (others.at(start) == EVENT) trimmed(others.drop(start + 1)) else others),
        read.time,
        wish?.value,
        inCalendar,
        called = others.any { it.normalized == EVENT },
        forOther = left.indices.any { otherTargetAt(left, it) },
    )
}

/** Whether what follows the [wish] is not about the alert, as "wieczorem" is in "dzień wcześniej wieczorem". */
private fun standsAlone(words: List<Word>, index: Int, wish: Found<AlertWish>): Boolean {
    if (wish.value == AlertWish.Unwanted) return true
    val rest = words.drop(index + wish.length).dropWhile { it.normalized in COURTESIES }
    if (rest.isEmpty()) return true
    // "Przypomnij godzinę wcześniej jutro o dziesiątej" can only be the time of the event, if it has no other.
    val inDays = (wish.value as? AlertWish.Before)?.duration?.days ?: 0
    return inDays == 0 && dayAt(rest, 0) != null && !readTime(words.take(index)).time.isSaid
}

/** Something about an alert that has not been understood. */
private fun aboutAlertAt(words: List<Word>, index: Int): Boolean {
    if (words.at(index) in REMINDING_WORDS) return true
    return durationAt(words, index)?.let { words.at(index + it.length) in EARLIER_WORDS } == true
}

/** "Do listy", "do mojej playlisty", "w notatkach". */
private fun otherTargetAt(words: List<Word>, index: Int): Boolean {
    val targets = OTHER_TARGETS[words.at(index)] ?: return false
    return words.at(index + 1) in targets || (words.at(index + 1) in OWN && words.at(index + 2) in targets)
}

/** Whether an event of this name comes every year. Not "prezent na osiemnaste urodziny". */
internal fun isAnniversary(name: String): Boolean {
    val words = wordsOf(name).map { it.normalized }
    val anniversary = words.indexOfFirst { it in ANNIVERSARIES }
    return anniversary >= 0 && words.take(anniversary).none { it in NAME_PREPOSITIONS }
}

/** "Co mam jutro?", "Jaki mam plan na piątek?" and nothing more, because that would be a search. */
internal fun plan(phrase: String): Command.ReadPlan? {
    val words = wordsOf(phrase).filter { it.normalized !in COURTESIES }
    val question = PLAN_QUESTIONS.find { words.reads(0, it) } ?: return null
    val left = words.drop(question.split(' ').size).toMutableList()
    val inCalendar = left.extract(find = ::calendarAt).isNotEmpty()
    val read = readTime(left)
    if (read.others.isNotEmpty() || read.time != SpokenTime(days = read.time.days)) return null
    // "Co mam" alone asks nothing.
    if (read.time.days.isEmpty() && !inCalendar && "plan" !in question) return null
    return Command.ReadPlan(read.time.days)
}

/** What was said of [words] in [phrase], with a capital first letter. */
internal fun eventName(phrase: String, words: List<Word>): String? {
    if (words.isEmpty()) return null
    val name = StringBuilder()
    var last: Word? = null
    for (word in words) {
        val between = last?.let { phrase.substring(it.range.last + 1, word.range.first) }.orEmpty()
        // The punctuation between neighbors stays. Between others there was something that is no part of the name.
        name.append(if (between.none(Char::isLetterOrDigit)) between else " ")
        name.append(phrase, word.range.first, word.range.last + 1)
        last = word
    }
    return name.toString().replaceFirstChar { it.titlecase(Locale.ROOT) }
}

/** Without the polite and joining words around, which are left over from what was taken out. */
internal fun trimmed(words: List<Word>): List<Word> =
    words.dropWhile { it.normalized in COURTESIES || it.normalized in JOINING_WORDS }
        .dropLastWhile { it.normalized in COURTESIES || it.normalized in JOINING_WORDS }

internal fun calendarAt(words: List<Word>, index: Int): Found<Unit>? =
    CALENDAR.find { words.reads(index, it) }?.let { Found(Unit, it.split(' ').size) }

/** "I przypomnij mi dwie godziny wcześniej", "bez przypomnienia". */
private fun alertWishAt(words: List<Word>, index: Int): Found<AlertWish>? {
    var next = index
    if (words.at(next) in JOINING_WORDS) next++
    if (words.reads(next, "bez przypomnienia")) return Found(AlertWish.Unwanted, next + 2 - index)
    val asNoun = words.reads(next, "z przypomnieniem")
    if (!asNoun && words.at(next) !in REMINDING_VERBS) return null
    next += if (asNoun) 2 else 1
    val wanted = Found(AlertWish.Wanted, next - index).takeIf { asNoun }
    while (words.at(next) in LISTENERS || words.at(next) in COURTESIES) next++
    if (words.reads(next, "o tym")) next += 2
    if (next >= words.size) return Found(AlertWish.Wanted, next - index)
    val start = if (words.at(next) == "na") next + 1 else next
    val duration = durationAt(words, start) ?: return wanted
    val end = start + duration.length
    if (words.at(end) !in EARLIER) return wanted
    return Found(AlertWish.Before(duration.value), end + 1 - index)
}

private const val EVENT = "wydarzenie"
internal val ADDING_VERBS = setOf("dodaj", "zapisz", "wpisz", "wstaw")
internal val REMINDING_VERBS = setOf("przypomnij", "przypominaj")
private val REMINDING_WORDS = REMINDING_VERBS + setOf("przypomnieniem", "przypomnienia", "przypomnisz")
private val EARLIER = setOf("wczesniej", "przed", "przedtem")
internal val EARLIER_WORDS = setOf("wczesniej", "przedtem")
private val JOINING_WORDS = setOf("i", "oraz", "a")
private val CALENDAR = listOf(
    "do kalendarza", "do mojego kalendarza", "w kalendarzu", "w moim kalendarzu",
)
private val OWN = setOf("mojej", "mojego", "moich", "moja", "naszej", "nasza", "swojej", "tej", "te", "nowej")

/** By the preposition. Not "do biblioteki", where one can also go. */
private val OTHER_TARGETS = mapOf(
    "do" to setOf(
        "listy", "notatek", "notatki", "notatnika", "playlisty", "koszyka", "ulubionych", "zakupow", "kontaktow",
        "zadan", "zakladek",
    ),
    "na" to setOf("liste", "liscie", "playliste", "playliscie"),
    "w" to setOf("notatkach", "notatniku", "zadaniach", "kontaktach", "koszyku"),
)
private val PLAN_QUESTIONS = listOf(
    "co mam w planie", "co mam zaplanowane", "co mam", "jaki mam plan", "jakie mam plany", "jaki jest plan",
)

/** Also "rocznicę". */
private val ANNIVERSARIES = setOf("urodziny", "imieniny", "rocznica", "rocznice")
private val NAME_PREPOSITIONS = setOf("na", "o", "po", "przed", "w", "we", "z", "ze", "za", "do", "dla", "od", "u")
