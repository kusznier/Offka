package app.kusz.offka.core.turn

import app.kusz.offka.core.interpret.Command
import app.kusz.offka.core.interpret.NewMessage
import app.kusz.offka.core.port.Conversation
import app.kusz.offka.core.port.SendResult

/** How far a requested SMS has got. Printing it reveals nothing. */
data class MessageRequest(
    val command: NewMessage? = null,
    /** A trailing marker can belong to the SMS body. Resolve the name before reporting this failure. */
    val draftFailure: SendResult.DraftFailure? = null,
    val smsProblem: MessageProblem? = null,
    val conversation: Conversation? = null,
    /** The end of [command] may be missing, so its name is not one to remember. */
    val cutOff: Boolean = false,
    /** The name as told from the text. Null until the contacts have been read. */
    val name: String? = null,
    /** As recognized, with a capital first letter. Null until it is known. */
    val text: String? = null,
    /** OFFKA had to ask who is meant, so the name is remembered once the SMS has been sent. */
    val askedWho: Boolean = false,
    val target: CallTarget? = null,
    /** The text has been taken once more after a "nie". A second "nie" ends. */
    val corrected: Boolean = false,
    /** The open reading has been said in full, which alone lets a "tak" send. */
    val readInFull: Boolean = false,
    /** Android has been given the message. It is never given again. */
    val sending: Boolean = false,
) {
    val draft get() = command is Command.SendWhatsApp
    override fun toString() = "MessageRequest"
}

/** What OFFKA has to know before it sends an SMS. Printing it reveals neither names nor the text. */
sealed interface MessageQuestion : Question {
    /** Who the message is for, or which number, asked as for a call. */
    data class Recipient(val question: CallQuestion) : MessageQuestion

    /** Listened to with the longer pause of a dictated text. */
    data object Text : MessageQuestion
    class ReplyText(val conversation: Conversation) : MessageQuestion
    class Which(val options: List<Conversation>) : MessageQuestion

    /** The reading of everything that is to be sent. Only a "tak" to it sends. */
    data class ConfirmSending(
        val target: CallTarget?,
        val text: String,
        val conversation: Conversation? = null,
        val draft: Boolean = false,
    ) : MessageQuestion {
        init { require((target == null) != (conversation == null)) }
        override fun toString() = "ConfirmSending"
    }
}

internal val MessageQuestion.text: String
    get() = when (this) {
        is MessageQuestion.Recipient -> question.text
        MessageQuestion.Text -> "Jaka treść?"
        is MessageQuestion.ReplyText -> "${conversation.label}. Jaka treść?"
        is MessageQuestion.Which -> choiceText(options)
        is MessageQuestion.ConfirmSending -> {
            if (draft) "WhatsApp do: ${requireNotNull(target).contact.name}. Treść: ${sentence(text)} Przygotować?"
            else {
                val to = conversation?.let { "Odpowiedź do: ${it.label}" } ?: "SMS do: ${requireNotNull(target).contact.name}"
                "$to. Treść: ${sentence(text)} Wysłać?"
            }
        }
    }

/** [text] read as a sentence of its own, which only the reading ends with a full stop. */
private fun sentence(text: String) = if (text.isNotEmpty() && text.last() in ".?!…") text else "$text."

/** Why an SMS cannot even be read back. */
enum class MessageProblem {
    NO_ACCESS, EMPTY, ONLY_GROUPS, NO_MATCH, GROUP_NAME, NO_GROUP,
    /** OFFKA may not send SMS messages. */
    NO_PERMISSION,

    /** Several SIM cards, and none chosen for SMS messages. */
    NO_SIM,
    NO_CONTACTS,
    CONTACTS_UNREADABLE,
}

/** The kind alone, for the log. */
internal val SendResult.kind: String
    get() = when (this) {
        SendResult.DraftOpened -> "DraftOpened"
        is SendResult.DraftFailure -> name
        is SendResult.Passed -> "Passed"
        SendResult.Gone -> "Gone"
        SendResult.ReplyFailed -> "ReplyFailed"
        SendResult.ReplyUnknown -> "ReplyUnknown"
        SendResult.NoAccess -> "NoAccess"
        is SendResult.Sent -> "Sent"
        SendResult.NoNetwork -> "NoNetwork"
        SendResult.Refused -> "Refused"
        SendResult.NoSimChosen -> "NoSimChosen"
        SendResult.Unknown -> "Unknown"
        SendResult.NotAllowed -> "NotAllowed"
    }
