package app.kusz.offka.core.turn

import app.kusz.offka.core.interpret.almostCall
import app.kusz.offka.core.interpret.isConsent
import app.kusz.offka.core.interpret.isRefusal
import app.kusz.offka.core.names.recall
import app.kusz.offka.core.port.ActionResult
import app.kusz.offka.core.port.Contact
import app.kusz.offka.core.port.ContactsResult
import app.kusz.offka.core.port.FailureReason
import app.kusz.offka.core.port.PhoneNumber
import app.kusz.offka.core.port.RecognitionResult
import app.kusz.offka.core.port.RememberedName
import app.kusz.offka.core.resolve.resolveContact
import app.kusz.offka.core.resolve.resolveFitting

// The part of [transition] that arranges a call, from the Command until Android has taken the call over.

internal fun prepareCall(state: TurnState.InSession, event: AdapterEvent.CallPrepared): Transition {
    val command = state.call?.command ?: return Transition(state)
    val failure = when {
        !event.contactsAllowed -> FailureReason.NO_CONTACTS
        !event.allowed -> FailureReason.NO_PHONE
        else -> null
    }
    if (failure != null) {
        return state.call.guess?.let { notGuessed(state, it) }
            ?: say(state, Answer.CallFailed(failure), state.heard)
    }
    val remembered = event.names.recall(command.preposition, command.name)
    return Transition(state, listOf(TurnEffect.ReadContacts(state.id, remembered?.contact, state.inCar)))
}

internal fun searchContacts(state: TurnState.InSession, event: AdapterEvent.ContactsRead): Transition {
    val call = state.call ?: return Transition(state)
    if (call.guess != null) {
        return searchGuessed(state, call, call.guess, event) ?: notGuessed(state, call.guess)
    }
    return when (val result = event.result) {
        ContactsResult.PermissionMissing ->
            say(state, Answer.CallFailed(FailureReason.NO_CONTACTS), state.heard)
        ContactsResult.Unreadable ->
            say(state, Answer.CallFailed(FailureReason.CONTACTS_UNREADABLE), state.heard)
        is ContactsResult.Read -> {
            val remembered = result.referenced.values.firstOrNull()
            if (remembered != null) return choose(state, CallFinding(call), remembered)
            val contacts = result.contacts.withoutCopies()
            search(state, CallFinding(call), contacts, call.command.name) {
                resolveContact(call.command.name, it, Contact::name)
            }
                ?: ask(state, call, CallQuestion.WhoIsIt(contacts))
        }
    }
}

/**
 * Null unless the name of a call that is only a guess fits a contact that can be called. A similar one would be a
 * second guess, and that there is no number is no answer to a phrase that may be no call.
 */
private fun searchGuessed(
    state: TurnState.InSession,
    call: CallRequest,
    guess: CallGuess,
    event: AdapterEvent.ContactsRead,
): Transition? {
    val result = event.result
    // The phone may have been locked in the meantime.
    if (result !is ContactsResult.Read || event.needsUnlock) return null
    val acting = state.copy(answer = null, question = null, heard = guess.heard)
    val remembered = result.referenced.values.firstOrNull()
    val found = if (remembered != null) {
        choose(acting, CallFinding(call), remembered)
    } else {
        search(acting, CallFinding(call), result.contacts.withoutCopies(), call.command.name) {
            resolveFitting(call.command.name, it, nameOf = Contact::name)
        }
    }
    return found?.takeIf { (it.state as? TurnState.InSession)?.answer is Answer.Ask }
}

/** Goes on as if no call had been guessed. */
private fun notGuessed(state: TurnState.InSession, guess: CallGuess): Transition {
    val before = state.copy(call = null)
    val open = state.question
    return if (open != null && guess.refusesMusic != null) {
        withoutMusic(before, open, guess.heard, guess.refusesMusic)
    } else {
        notACommand(before, guess.heard, guess.musicAvailable)
    }
}

/**
 * [heard] is the answer to [question], which [open] holds. With [needsUnlock] the phone has been locked since, and then
 * nothing more is asked about a call that is only a guess.
 */
internal fun answerCallQuestion(
    state: TurnState.InSession,
    asked: CallRequest,
    open: OpenQuestion,
    question: CallQuestion,
    heard: RecognitionResult.Recognized,
    needsUnlock: Boolean,
): Transition {
    // Only these questions name one contact, and only a "tak" answers them. Choosing among contacts or numbers can be
    // misheard, and is no yes. After a phrase that may be no call, neither is that a contact is meant.
    val confirmed = question is CallQuestion.ConfirmCall ||
        question is CallQuestion.IsItContact && asked.guess == null
    val call = asked.copy(confirmed = confirmed)
    // "Zadzwonię do Lis" chooses like "do Lis".
    val asksWho = question is CallQuestion.WhichContact || question is CallQuestion.WhichOfMany ||
        question is CallQuestion.WhoIsIt
    val phrase = almostCall(heard.text)?.takeIf { asksWho }?.let { "${it.preposition} ${it.name}" } ?: heard.text
    val answered = state.copy(heard = heard)
    if (isRefusal(heard.text)) return say(answered, Answer.NotCalling, heard)
    val next = when (question) {
        is CallQuestion.ConfirmCall ->
            question.target.takeIf { isConsent(phrase) }?.let { announce(answered, call, it.contact, it.number) }
        else -> answerWho(answered, CallFinding(call), question, phrase)
    }
    val following = next ?: askAgain(answered, open, heard)
    val asksMore = (following.state as? TurnState.InSession)?.answer is Answer.Ask
    return if (asked.guess != null && needsUnlock && asksMore) say(answered, Answer.NeedsUnlock, heard) else following
}

/** The name has been said aloud. Android may cover OFFKA with its own screen before it answers. */
internal fun placeCall(state: TurnState.InSession): Transition {
    val number = when {
        state.call != null -> state.call.target?.number?.number ?: return Transition(state)
        state.callBack != null -> state.callBack.target?.number ?: return Transition(state)
        else -> return Transition(state)
    }
    return Transition(
        state.copy(phase = Phase.ACTING, appOpened = true),
        listOf(TurnEffect.PlaceCall(state.id, number)),
    )
}

/** The sound is kept until the call has it. Otherwise music would come back for a moment. */
internal fun callPlaced(state: TurnState.InSession, result: ActionResult): Transition {
    val call = state.call ?: return Transition(state)
    val target = call.target ?: return Transition(state)
    return when (result) {
        ActionResult.Started -> {
            val name = RememberedName(call.command.preposition, call.command.name, target.contact.reference)
            Transition(
                state.copy(call = call.copy(placed = true)),
                listOfNotNull(
                    TurnEffect.RememberName(name).takeIf { call.askedWho && !call.cutOff },
                    TurnEffect.AwaitCallSound(state.id),
                ),
            )
        }
        ActionResult.NeedsUnlock -> say(state, Answer.NeedsUnlock, state.heard)
        is ActionResult.Failed -> say(state, Answer.CallFailed(result.reason), state.heard)
    }
}

/** A call: one number is used without a question only if it is the only one or the default one. */
private class CallFinding(private val call: CallRequest) : ContactSearch {
    override fun found(state: TurnState.InSession, contact: Contact, number: PhoneNumber) =
        announce(state, call, contact, number)

    override fun ask(state: TurnState.InSession, question: CallQuestion) = ask(state, call, question)

    override fun numberOf(numbers: List<PhoneNumber>) = numbers.singleOrNull() ?: numbers.firstOrNull { it.isDefault }
}

/** Everything is known. OFFKA always asks before it calls. */
private fun announce(
    state: TurnState.InSession,
    call: CallRequest,
    contact: Contact,
    number: PhoneNumber,
): Transition {
    val target = CallTarget(contact, number)
    return if (call.confirmed) {
        say(state.copy(question = null, call = call.copy(target = target)), Answer.Calling(contact.name), state.heard)
    } else {
        ask(state, call, CallQuestion.ConfirmCall(target))
    }
}

private fun ask(state: TurnState.InSession, call: CallRequest, question: Question): Transition {
    val aboutWho = question !is CallQuestion.WhichNumber && question !is CallQuestion.ConfirmCall
    val asked = call.copy(askedWho = call.askedWho || aboutWho)
    return ask(state.copy(call = asked), question)
}
