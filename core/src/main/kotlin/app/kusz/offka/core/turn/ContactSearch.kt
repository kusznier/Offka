package app.kusz.offka.core.turn

import app.kusz.offka.core.interpret.Topic
import app.kusz.offka.core.interpret.isConsent
import app.kusz.offka.core.interpret.spokenChoice
import app.kusz.offka.core.port.Contact
import app.kusz.offka.core.port.PhoneNumber
import app.kusz.offka.core.resolve.Resolution
import app.kusz.offka.core.resolve.isWholeName
import app.kusz.offka.core.resolve.resolveAnswer

// Finding a contact and one of its numbers, with all questions, apart from what then happens to them: a call or a
// message.

/** What finding a contact and its number leads to. */
internal interface ContactSearch {
    /** Everything is known. */
    fun found(state: TurnState.InSession, contact: Contact, number: PhoneNumber): Transition

    fun ask(state: TurnState.InSession, question: CallQuestion): Transition

    /** The number used without a question. Null if OFFKA has to ask. Never called without [numbers]. */
    fun numberOf(numbers: List<PhoneNumber>): PhoneNumber?
}

/** The question about a contact or a number that is open, whatever it is asked for. */
internal val TurnState.contactQuestion: CallQuestion?
    get() = when (val question = openQuestion) {
        is CallQuestion -> question
        is MessageQuestion.Recipient -> question.question
        else -> null
    }

/**
 * What follows from [phrase] as the answer to [question], which is no [CallQuestion.ConfirmCall]. Null if it is no
 * clear answer.
 */
internal fun answerWho(
    state: TurnState.InSession,
    finder: ContactSearch,
    question: CallQuestion,
    phrase: String,
): Transition? = when (question) {
    is CallQuestion.IsItContact -> if (isConsent(phrase)) choose(state, finder, question.contact) else null
    is CallQuestion.WhichContact -> {
        val options = question.options.zip(contactLabels(question.options))
        val byName = pick(phrase, options) { it.first.name }
        // The digits tell namesakes apart, but are no part of the name.
        when (val chosen = if (byName == Resolution.None) pick(phrase, options) { it.second } else byName) {
            is Resolution.Unique -> choose(state, finder, chosen.option.first)
            is Resolution.Ambiguous ->
                finder.ask(state, CallQuestion.WhichContact(chosen.options.map { it.first }))
            Resolution.None -> null
        }
    }
    is CallQuestion.WhichOfMany -> {
        val left = search(state, finder, question.options, spokenChoice(phrase).name) { answer(phrase, it) }
        // An answer that tells nothing new would be asked about forever.
        left?.takeIf { it.state.contactQuestion != question }
    }
    is CallQuestion.WhoIsIt ->
        search(state, finder, question.contacts, spokenChoice(phrase).name) { answer(phrase, it) }
    is CallQuestion.WhichNumber -> {
        val options = question.options.zip(labels(question.options))
        val asSpoken = pick(phrase, options) { it.second }
        // The user's own label may be "domowy" too, so OFFKA's words come second.
        val chosen = if (asSpoken == Resolution.None) pick(kindsIn(phrase), options) { it.second } else asSpoken
        when (chosen) {
            is Resolution.Unique -> finder.found(state, question.contact, chosen.option.first)
            is Resolution.Ambiguous ->
                finder.ask(state, question.copy(options = chosen.options.map { it.first }))
            Resolution.None -> null
        }
    }
    is CallQuestion.ConfirmCall -> null
}

/**
 * What follows from the contacts that [find] finds for the name [spoken]. Null if there are none, or too many that are
 * merely similar.
 */
internal fun search(
    state: TurnState.InSession,
    finder: ContactSearch,
    contacts: List<Contact>,
    spoken: String,
    find: (List<Contact>) -> Resolution<Contact>,
): Transition? {
    val (callable, others) = contacts.partition { it.numbers.isNotEmpty() }
    val found = find(callable)
    // A contact that fits is told from a similar one even if it cannot be called.
    val fits = found is Resolution.Unique || (found is Resolution.Ambiguous && !found.similar)
    // "Mama" without a number is still who is meant by "mama", and not "Mama Tomka".
    val meansOther = others.any { isWholeName(spoken, it.name) } && callable.none { isWholeName(spoken, it.name) }
    val othersFit = find(others).let { it is Resolution.Unique || (it is Resolution.Ambiguous && !it.similar) }
    if (meansOther || !fits && othersFit) {
        return say(state, Answer.ContactWithoutNumber, state.heard)
    }
    return when (found) {
        is Resolution.Unique -> choose(state, finder, found.option)
        is Resolution.Ambiguous ->
            questionAbout(found, CallQuestion::IsItContact, CallQuestion::WhichContact, CallQuestion::WhichOfMany)
                ?.let { finder.ask(state, it) }
        Resolution.None -> null
    }
}

internal fun choose(state: TurnState.InSession, finder: ContactSearch, contact: Contact): Transition {
    val numbers = contact.differentNumbers
    val number = if (numbers.isEmpty()) null else finder.numberOf(numbers)
    return when {
        numbers.isEmpty() -> say(state, Answer.ContactWithoutNumber, state.heard)
        number != null -> finder.found(state, contact, number)
        else -> finder.ask(state, CallQuestion.WhichNumber(contact, numbers))
    }
}

private fun <T> pick(phrase: String, options: List<T>, nameOf: (T) -> String): Resolution<T> {
    val named = spokenChoice(phrase).let { resolveAnswer(it.name, it.inflected, options, nameOf) }
    return pick(phrase, Topic.CALL, options, named)
}

private fun answer(phrase: String, contacts: List<Contact>): Resolution<Contact> =
    spokenChoice(phrase).let { resolveAnswer(it.name, it.inflected, contacts, Contact::name) }

/** The kinds of numbers as OFFKA names them: "komórkowy" means "komórka". */
private fun kindsIn(phrase: String): String =
    KINDS.fold(phrase) { text, (spoken, kind) -> text.replace(spoken, kind) }

private val KINDS = listOf(
    Regex("""\bkom[óo]rkow\p{L}*""", RegexOption.IGNORE_CASE) to "komórka",
    Regex("""\bdomow\p{L}*""", RegexOption.IGNORE_CASE) to "dom",
    Regex("""\bs[łl]u[żz]bow\p{L}*""", RegexOption.IGNORE_CASE) to "praca",
)
