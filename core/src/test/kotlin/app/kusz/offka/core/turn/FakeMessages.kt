package app.kusz.offka.core.turn

import app.kusz.offka.core.port.Messages
import app.kusz.offka.core.port.Notifications
import app.kusz.offka.core.port.Conversation
import app.kusz.offka.core.port.SendResult
import kotlinx.coroutines.CompletableDeferred

/** Sending in memory. Records every message it is given, which in a test is the proof that something was sent. */
internal class FakeMessages : Messages {
    var incoming: Notifications? = null
    var query = CompletableDeferred(Unit)
    override suspend fun notifications(apps: Set<String>): Notifications? {
        reads++
        query.await()
        return incoming
    }
    var open: List<Conversation>? = emptyList()
    var reads = 0
    override suspend fun conversations(): List<Conversation>? {
        reads++
        return open
    }
    var draftFailure: SendResult.DraftFailure? = null
    override fun draftProblem(inCar: Boolean) = draftFailure
    override var allowed = true
    override var simChosen = true

    /** Every message given to [send], in order. */
    val sent = mutableListOf<ConfirmedMessage>()

    /** Sending waits for it. Never completed, it is the network that says nothing. */
    var result = CompletableDeferred<SendResult>(SendResult.Sent(1))

    override suspend fun send(message: ConfirmedMessage): SendResult {
        sent += message
        return if (message.draft) draftFailure ?: SendResult.DraftOpened else result.await()
    }
}
