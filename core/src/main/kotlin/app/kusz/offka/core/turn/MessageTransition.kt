package app.kusz.offka.core.turn

import app.kusz.offka.core.interpret.Command
import app.kusz.offka.core.interpret.NewMessage
import app.kusz.offka.core.interpret.SendingAnswer
import app.kusz.offka.core.interpret.SpokenAddress
import app.kusz.offka.core.interpret.capitalized
import app.kusz.offka.core.interpret.isCancelling
import app.kusz.offka.core.interpret.isRefusal
import app.kusz.offka.core.interpret.sendingAnswer
import app.kusz.offka.core.interpret.wordsOf
import app.kusz.offka.core.names.recall
import app.kusz.offka.core.port.Contact
import app.kusz.offka.core.port.ContactsResult
import app.kusz.offka.core.port.Conversation
import app.kusz.offka.core.port.NumberKind
import app.kusz.offka.core.port.PhoneNumber
import app.kusz.offka.core.port.RecognitionResult
import app.kusz.offka.core.port.RememberedName
import app.kusz.offka.core.port.SendResult
import app.kusz.offka.core.resolve.resolveContact
import app.kusz.offka.core.resolve.split

// The part of [transition] that sends a new SMS, from the Command until Android has told how sending ended. Nothing is
// sent without a clear "tak" after a reading that was heard in full.

/** The switch has been looked at already. The permissions come next, before anything is read. */
internal fun requestMessage(state: TurnState.InSession, command: NewMessage, heard: RecognitionResult.Recognized) =
    Transition(
        state.copy(message = MessageRequest(command, cutOff = heard.cutOff)),
        listOf(
            TurnEffect.PrepareMessage(
                state.id, command is Command.SendWhatsApp, state.inCar,
                (command as? Command.SendWhatsApp)?.atMarker?.let { wordsOf(it.name).size > 1 } == true,
            ),
        ),
    )

internal fun prepareMessage(state: TurnState.InSession, event: AdapterEvent.MessagePrepared): Transition {
    val message = state.message ?: return Transition(state)
    if (event.failure != null && (!event.allowed || !event.contactsAllowed)) {
        return say(state, Answer.SendingEnded(event.failure))
    }
    val problem = when {
        !event.allowed -> MessageProblem.NO_PERMISSION
        !event.simChosen -> MessageProblem.NO_SIM
        !event.contactsAllowed -> MessageProblem.NO_CONTACTS
        else -> null
    }
    if (problem != null) return say(state, Answer.MessageFailed(problem), state.heard)
    val remembered = recallAddress(message.command?.address ?: return Transition(state), event.names)
    val known = remembered?.let { (_, address) -> message.copy(name = address.name, text = address.text) } ?: message
    return Transition(
        state.copy(message = known.copy(draftFailure = event.failure, smsProblem = event.smsProblem)),
        listOf(TurnEffect.ReadContacts(state.id, remembered?.first?.contact, state.inCar)),
    )
}

/** The remembered name that [address] begins with, the longest one, and the text after it. */
private fun recallAddress(
    address: SpokenAddress,
    names: List<RememberedName>,
): Pair<RememberedName, SpokenAddress.Split>? = when (address) {
    is SpokenAddress.Split -> names.recall(PREPOSITION, address.name)?.let { it to address }
    is SpokenAddress.Unsplit -> {
        val spoken = address.words
        val words = wordsOf(spoken)
        (words.size downTo 1).firstNotNullOfOrNull { count ->
            val name = spoken.substring(0, words[count - 1].range.last + 1).trim()
            names.recall(PREPOSITION, name)?.let { remembered ->
                val text = words.getOrNull(count)?.let { capitalized(spoken.substring(it.range.first).trimEnd()) }
                remembered to SpokenAddress.Split(name, text)
            }
        }
    }
}

internal fun searchRecipient(state: TurnState.InSession, event: AdapterEvent.ContactsRead): Transition {
    val message = state.message ?: return Transition(state)
    return when (val result = event.result) {
        ContactsResult.PermissionMissing ->
            say(state, Answer.MessageFailed(MessageProblem.NO_CONTACTS), state.heard)
        ContactsResult.Unreadable ->
            say(state, Answer.MessageFailed(MessageProblem.CONTACTS_UNREADABLE), state.heard)
        is ContactsResult.Read -> {
            val remembered = result.referenced.values.firstOrNull()
            val contacts = result.contacts.withoutCopies()
            val command = message.command ?: return Transition(state)
            val marker = (command as? Command.SendWhatsApp)?.atMarker
            val spoken = command.address.split(contacts, Contact::name)
            val sms = marker != null && spoken.text != null && wordsOf(spoken.name).size < wordsOf(marker.name).size
            val address = when {
                sms -> spoken
                marker != null -> marker
                remembered != null && message.name != null -> SpokenAddress.Split(message.name, message.text)
                else -> spoken
            }
            val prepared = if (sms) {
                message.smsProblem?.let { return say(state, Answer.MessageFailed(it)) }
                message.copy(command = Command.SendSms(address), draftFailure = null)
            } else {
                message.draftFailure?.let { return say(state, Answer.SendingEnded(it)) }
                message
            }
            val named = prepared.copy(name = address.name, text = address.text)
            val acting = state.copy(message = named)
            val finding = MessageFinding(named)
            if (remembered != null && message.name == address.name) return choose(acting, finding, remembered)
            search(acting, finding, contacts, address.name) { resolveContact(address.name, it, Contact::name) }
                ?: finding.ask(acting, CallQuestion.WhoIsIt(contacts))
        }
    }
}

/** [heard] is the answer to [question], which [open] holds. */
internal fun answerMessageQuestion(
    state: TurnState.InSession,
    message: MessageRequest,
    open: OpenQuestion,
    question: MessageQuestion,
    heard: RecognitionResult.Recognized,
): Transition {
    val answered = state.copy(heard = heard)
    return when (question) {
        // "Anuluj" ends at once, and is told as any other end without sending.
        is MessageQuestion.Recipient -> when {
            isCancelling(heard.text) || isRefusal(heard.text) -> say(answered, Answer.NotSending, heard)
            else -> answerWho(answered, MessageFinding(message), question.question, heard.text)
                ?: askAgain(answered, open, heard)
        }
        // "Anuluj" ends at once, also here.
        is MessageQuestion.Which -> chooseConversation(answered, message, open, question.options, heard)
        is MessageQuestion.ReplyText, MessageQuestion.Text ->
            if (isCancelling(heard.text)) {
                say(answered, Answer.NotSending, heard)
            } else {
                read(answered, message.copy(text = capitalized(heard.text.trim())))
            }
        is MessageQuestion.ConfirmSending -> when (sendingAnswer(heard.text)) {
            SendingAnswer.SEND -> send(answered, message, question, heard)
            // The text is taken once more, and the recipient stays as it was read back.
            SendingAnswer.REFUSE ->
                if (message.corrected) {
                    say(answered, Answer.NotSending, heard)
                } else {
                    ask(
                        answered.copy(message = message.copy(text = null, corrected = true, readInFull = false)),
                        MessageQuestion.Text,
                    )
                }
            SendingAnswer.CANCEL -> say(answered, Answer.NotSending, heard)
            // The same reading once more, which has to be heard in full again.
            SendingAnswer.UNCLEAR -> askAgain(answered.copy(message = message.copy(readInFull = false)), open, heard)
        }
    }
}

/**
 * A message exactly as it was read back and confirmed with "tak". Only the state machine can make one (AD-5): its only
 * implementation is private to this file, so no other part of OFFKA can send anything. Printing it reveals nothing.
 */
sealed interface ConfirmedMessage {
    /** The full name of the contact, as read back. */
    val name: String

    /** The number, fixed before the reading and never looked up again. */
    val number: String?
    val draft: Boolean
    val inCar: Boolean
    val conversation: Conversation?

    /** As recognized, with a capital first letter. */
    val text: String
}

private class ReadBackMessage(
    override val name: String,
    override val number: String?,
    override val conversation: Conversation?,
    override val text: String,
    override val draft: Boolean,
    override val inCar: Boolean,
) : ConfirmedMessage {
    override fun toString() = "ConfirmedMessage"
}

/** The only place where a [ConfirmedMessage] is made, and the only one that sends. */
private fun send(
    state: TurnState.InSession,
    message: MessageRequest,
    question: MessageQuestion.ConfirmSending,
    heard: RecognitionResult.Recognized,
): Transition {
    if (message.sending) return Transition(state)
    // Exactly what was read back, after a reading heard in full and a clear "tak".
    if (!message.readInFull || sendingAnswer(heard.text) != SendingAnswer.SEND) {
        return say(state, Answer.NotSending, heard)
    }
    val confirmed = ReadBackMessage(
        question.conversation?.name ?: requireNotNull(question.target).contact.name,
        question.target?.number?.number, question.conversation, question.text, question.draft, state.inCar,
    )
    return Transition(
        state.copy(phase = Phase.ACTING, answer = null, question = null, message = message.copy(sending = true)),
        listOf(TurnEffect.SendMessage(state.id, confirmed)),
    )
}

/** Told as it is, and never sent again. */
internal fun messageSent(state: TurnState.InSession, result: SendResult): Transition {
    val message = state.message ?: return Transition(state)
    if (!message.sending) return Transition(state)
    val target = message.target
    val name = message.name
    val successful = result is SendResult.Sent || result == SendResult.DraftOpened
    if (message.draft && result != SendResult.DraftOpened && result !is SendResult.DraftFailure) {
        return say(state, Answer.SendingEnded(SendResult.DraftFailure.FAILED))
    }
    val remember = if (successful && target != null && name != null && message.askedWho && !message.cutOff) {
        TurnEffect.RememberName(RememberedName(PREPOSITION, name, target.contact.reference))
    } else {
        null
    }
    val said = say(state.copy(appOpened = result == SendResult.DraftOpened), Answer.SendingEnded(result), state.heard)
    return said.copy(effects = listOfNotNull(remember) + said.effects)
}

/** Everything that is to be sent is known, and is read back. */
internal fun read(state: TurnState.InSession, message: MessageRequest): Transition {
    val question = message.text?.let {
        MessageQuestion.ConfirmSending(message.target, it, message.conversation, message.draft)
    } ?: message.conversation?.let { MessageQuestion.ReplyText(it) } ?: MessageQuestion.Text
    return ask(state.copy(message = message.copy(readInFull = false)), question)
}

/** An SMS: of several numbers the only mobile one, or else the default one. */
private class MessageFinding(private val message: MessageRequest) : ContactSearch {
    override fun found(state: TurnState.InSession, contact: Contact, number: PhoneNumber): Transition {
        val selected = if (message.draft) {
            val digits = internationalNumber(number.number)
                ?: return say(state, Answer.SendingEnded(SendResult.DraftFailure.INVALID_NUMBER))
            PhoneNumber(digits, number.kind, number.isDefault)
        } else number
        return read(state, message.copy(target = CallTarget(contact, selected)))
    }

    override fun ask(state: TurnState.InSession, question: CallQuestion): Transition {
        val asked = message.copy(askedWho = message.askedWho || question !is CallQuestion.WhichNumber)
        return ask(state.copy(message = asked), MessageQuestion.Recipient(question))
    }

    override fun numberOf(numbers: List<PhoneNumber>) = numbers.singleOrNull()
        ?: numbers.singleOrNull { it.kind == NumberKind.Mobile }
        ?: numbers.firstOrNull { it.isDefault }
}

/** What is said before the name in "napisz do Karoli", which tells its grammatical form. */
private const val PREPOSITION = "do"
