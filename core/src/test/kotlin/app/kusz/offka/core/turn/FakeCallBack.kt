package app.kusz.offka.core.turn

import app.kusz.offka.core.port.CallLog
import app.kusz.offka.core.port.CallLogEntry
import app.kusz.offka.core.port.CallLogResult
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred

/** The log of calls in memory. [permission] is whether Android allows reading it. */
internal class FakeCallLog(private val log: MutableList<String>) : CallLog {
    var permission = true
    override val allowed: Boolean get() = permission
    var problem: CallLogResult = CallLogResult.Read(emptyList())
    val entries get() = (problem as? CallLogResult.Read)?.entries.orEmpty()
    var reading = CompletableDeferred(Unit)
    var readsCompleted = 0
    val since = mutableListOf<Instant>()

    fun read(entries: List<CallLogEntry>) {
        problem = CallLogResult.Read(entries)
    }

    override suspend fun read(since: Instant): CallLogResult {
        log += "callLog read"
        this.since += since
        reading.await()
        readsCompleted++
        return problem
    }
}
