package app.kusz.offka.core.port

import java.time.Instant

/** The phone's log of calls. OFFKA only reads it, and only while calling back is turned on. */
interface CallLog {
    /** Whether Android lets OFFKA read the log. Checked before anything is read. */
    val allowed: Boolean

    /**
     * Reads calls not older than [since]. Always answers in bounded time and never throws a failure. A call without a
     * number to call back has a null [CallLogEntry.number].
     */
    suspend fun read(since: Instant): CallLogResult

    /** Check on the querying worker, after any dispatch delay. Null means the switch was turned off. */
    suspend fun readIfEnabled(since: Instant, enabled: suspend () -> Boolean): CallLogResult? =
        if (enabled()) read(since) else null
}

enum class CallLogKind {
    INCOMING,
    OUTGOING,
    MISSED,
    REJECTED,
    BLOCKED,
    ANSWERED_EXTERNALLY,
    VOICEMAIL,
    OTHER,
}

/** One entry of the phone's log. Printing it reveals nothing. */
data class CallLogEntry(
    val number: String?,
    val kind: CallLogKind,
    val at: Instant,
    val durationSeconds: Long = 0,
) {
    override fun toString() = "CallLogEntry"
}

sealed interface CallLogResult {
    data class Read(val entries: List<CallLogEntry>) : CallLogResult {
        override fun toString() = "Read"
    }

    data object PermissionMissing : CallLogResult

    data object Unreadable : CallLogResult
}
