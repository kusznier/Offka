package app.kusz.offka.core.port

import app.kusz.offka.core.turn.ConfirmedMessage

/** Sends SMS messages and hands replies to notification actions. Used on one thread. */
interface Messages {
    /** Null when the ordinary WhatsApp can be opened from this screen. */
    fun draftProblem(inCar: Boolean): SendResult.DraftFailure? = SendResult.DraftFailure.MISSING

    /** Only while enabled. Null means the listener is unavailable. */
    suspend fun conversations(): List<Conversation>? = null

    /** Null when notification access is unavailable. */
    suspend fun notifications(apps: Set<String>): Notifications? = null

    /** Whether Android lets OFFKA send SMS messages. Without it nothing is read and nothing is sent. */
    val allowed: Boolean

    /** Whether Android knows which SIM card sends SMS messages, as it does with one card or with one chosen. */
    val simChosen: Boolean

    /**
     * Sends [message] once and waits for all SMS parts or the reply handoff. The state machine stops
     * waiting after [SEND_TIMEOUT_SECONDS] seconds. Never repeats it, never throws a failure, and cancelling, also by
     * that limit, does not undo it.
     */
    suspend fun send(message: ConfirmedMessage): SendResult

    companion object {
        /** After this the result is [SendResult.Unknown] for SMS or [SendResult.ReplyUnknown] for a reply. */
        const val SEND_TIMEOUT_SECONDS = 10
    }
}

/** How sending ended. Printing it reveals nothing but its kind and the number of parts. */
sealed interface SendResult {
    data object DraftOpened : SendResult
    enum class DraftFailure : SendResult { LOCKED, MISSING, OVERLAY, INVALID_NUMBER, FAILED }

    class Passed(val app: String) : SendResult {
        override fun toString() = "Passed"
    }
    data object Gone : SendResult
    data object ReplyFailed : SendResult
    data object ReplyUnknown : SendResult
    data object NoAccess : SendResult
    /** Android reported every part as sent. */
    data class Sent(val parts: Int) : SendResult

    /** No network, as in plane mode. */
    data object NoNetwork : SendResult

    /** The network or Android refused it. */
    data object Refused : SendResult

    /** There are several SIM cards and none is chosen for SMS messages. */
    data object NoSimChosen : SendResult

    /** Not every part was reported within [Messages.SEND_TIMEOUT_SECONDS] seconds. It may have been sent. */
    data object Unknown : SendResult

    /** The permission to send SMS messages is missing. */
    data object NotAllowed : SendResult
}

class Notifications(val chosen: List<Incoming>, val hasMessaging: Boolean = chosen.isNotEmpty())

class Incoming(
    val conversation: Conversation,
    val packageName: String,
    val sender: String?,
    val text: String?,
    val shortcut: String? = null,
)

data class Conversation(
    val key: String,
    val name: String,
    val app: String,
    val group: Boolean,
    val time: Long,
) {
    override fun toString() = "Conversation"
}
