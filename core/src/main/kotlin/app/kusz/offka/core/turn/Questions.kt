package app.kusz.offka.core.turn

import app.kusz.offka.core.interpret.Topic
import app.kusz.offka.core.interpret.spokenPosition
import app.kusz.offka.core.port.RecognitionResult
import app.kusz.offka.core.resolve.Resolution

// What questions about a contact, a number, an app, an event, a reminder, the clock and music have in common.

/** What OFFKA has to know before it can carry a Command out. */
sealed interface Question

/** A question that waits for the user's answer. */
data class OpenQuestion(
    val question: Question,
    /** It has had its one unclear answer. */
    val askedAgain: Boolean = false,
)

/** How many options OFFKA names in one question. */
internal const val MOST_NAMED = 3

internal val Question.text: String
    get() = when (this) {
        is CallQuestion -> text
        is CallBackQuestion -> text
        is AppQuestion -> text
        is EventQuestion -> text
        is ReminderQuestion -> text
        is ClockQuestion -> text
        is MusicQuestion -> text
        is ReadFirst -> summary
        is MessageQuestion -> text
    }

internal fun alternatives(names: List<String>) =
    if (names.size == 1) names.single() else names.dropLast(1).joinToString(", ") + " czy " + names.last()

/** [few] is the noun after 2, 3, 4, 22 and so on, [many] after the others. */
internal fun fitting(count: Int, few: String, many: String): String =
    if (isFew(count)) "Pasują $count $few" else "Pasuje $count $many"

/** Whether a noun after [count] is as after 2, "aplikacje", and not as after 5, "aplikacji". Not for 1. */
internal fun isFew(count: Int): Boolean = count % 10 in 2..4 && count % 100 !in 12..14

/** Asks [question], which has its own retry. */
internal fun ask(state: TurnState.InSession, question: Question): Transition =
    say(state.copy(question = OpenQuestion(question)), Answer.Ask(question), state.heard)

/** The question that tells the options of [found] apart. Null if they are merely similar and too many to name. */
internal fun <T, Q : Question> questionAbout(
    found: Resolution.Ambiguous<T>,
    isIt: (T) -> Q,
    which: (List<T>) -> Q,
    whichOfMany: (List<T>) -> Q,
): Q? = when {
    found.similar && found.options.size == 1 -> isIt(found.options.single())
    found.options.size <= MOST_NAMED -> which(found.options)
    found.similar -> null
    else -> whichOfMany(found.options)
}

/** [open] had no clear answer. [heard] is null if nothing was said. */
internal fun askAgain(
    state: TurnState.InSession,
    open: OpenQuestion,
    heard: RecognitionResult.Recognized?,
): Transition {
    val question = open.question
    return when {
        // Music is only a guess, which is not worth asking about twice.
        !open.askedAgain && question !is MusicQuestion ->
            say(state.copy(question = open.copy(askedAgain = true)), Answer.Ask(question), heard)
        heard != null && (question is CallQuestion.WhoIsIt ||
            question is MessageQuestion.Recipient && question.question is CallQuestion.WhoIsIt) ->
            say(state, Answer.NoSuchContact, heard)
        else -> say(state, question.givenUp, heard)
    }
}

/** What is said when the user refuses, or gives no clear answer twice. */
internal val Question.givenUp: Answer
    get() = when (this) {
        is CallQuestion -> Answer.NotCalling
        is CallBackQuestion -> Answer.NotCalling
        is AppQuestion -> Answer.NotOpening
        is EventQuestion -> Answer.NotAdding
        is ReminderQuestion -> Answer.NotReminding
        is ClockQuestion -> Answer.NotSetting
        is MusicQuestion -> Answer.NotUnderstood
        is ReadFirst -> notReading
        is MessageQuestion -> Answer.NotSending
    }

/**
 * The one of the named [options] that [phrase] means, or fewer of them than before. [named] is what it means as a name,
 * of which a merely similar one is not enough. Otherwise its position counts.
 */
internal fun <T> pick(phrase: String, topic: Topic, options: List<T>, named: Resolution<T>): Resolution<T> {
    val narrowed = named is Resolution.Ambiguous && !named.similar && named.options.size < options.size
    if (named is Resolution.Unique || narrowed) return named
    val position = spokenPosition(phrase, topic) ?: return Resolution.None
    return options.take(MOST_NAMED).getOrNull(position)?.let { Resolution.Unique(it) } ?: Resolution.None
}
