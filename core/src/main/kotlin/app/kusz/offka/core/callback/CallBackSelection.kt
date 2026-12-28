package app.kusz.offka.core.callback

import app.kusz.offka.core.port.CallLogEntry
import app.kusz.offka.core.port.CallLogKind
import app.kusz.offka.core.resolve.isDialable
import app.kusz.offka.core.resolve.sameNumber
import java.time.Instant

/** The newest eligible call from one number, with how many eligible calls that number made. */
internal data class CallBackGroup(
    val number: String,
    /** The kind of the newest call from this number. */
    val kind: CallLogKind,
    val count: Int,
    val latest: Instant,
) {
    override fun toString() = "CallBackGroup"
}

/** What the call log offers to call back. Printing it reveals nothing. */
internal sealed interface CallBackSelection {
    data object None : CallBackSelection

    data class HiddenOnly(val latest: Instant) : CallBackSelection

    data class Caller(val group: CallBackGroup) : CallBackSelection
}

/**
 * Finds the newest missed or rejected call from [since] through [until]. A number the user has spoken with afterwards
 * does not count, in either direction. Repeated calls from one number are grouped, and a hidden one is told only when
 * nothing else can be called back.
 */
internal fun selectCallBack(entries: List<CallLogEntry>, since: Instant, until: Instant): CallBackSelection {
    val groups = eligibleCallBackGroups(entries, since, until)
    groups.maxByOrNull { it.latest }?.let { return CallBackSelection.Caller(it) }

    val hidden = eligibleCallBackEntries(entries, since, until).filterNot { isDialable(it.number) }
    return hidden.maxOfOrNull { it.at }?.let(CallBackSelection::HiddenOnly) ?: CallBackSelection.None
}

/** Every callable number that can be called back, one group per number, without the hidden callers. */
internal fun eligibleCallBackGroups(
    entries: List<CallLogEntry>,
    since: Instant,
    until: Instant,
): List<CallBackGroup> {
    val eligible = eligibleCallBackEntries(entries, since, until)
    val spoken = entries.filter { entry ->
        (entry.kind == CallLogKind.INCOMING || entry.kind == CallLogKind.OUTGOING) &&
            entry.durationSeconds > 0 && isDialable(entry.number) && !entry.at.isAfter(until)
    }

    val callable = eligible.filter { entry ->
        val number = entry.number.orEmpty()
        isDialable(number) && spoken.none { call ->
            call.at.isAfter(entry.at) && sameNumber(call.number.orEmpty(), number)
        }
    }

    // Equal numbers can be written differently, and one may carry the country's code. Grouping by comparison keeps
    // those forms together.
    val clusters = mutableListOf<MutableList<CallLogEntry>>()
    for (entry in callable) {
        val number = entry.number.orEmpty()
        val cluster = clusters.firstOrNull { group -> group.any { sameNumber(it.number.orEmpty(), number) } }
        if (cluster != null) cluster += entry else clusters += mutableListOf(entry)
    }
    return clusters.map { cluster ->
        val newest = cluster.maxByOrNull { it.at } ?: error("Empty group")
        CallBackGroup(
            number = newest.number.orEmpty(),
            kind = newest.kind,
            count = cluster.size,
            latest = newest.at,
        )
    }
}

private fun eligibleCallBackEntries(entries: List<CallLogEntry>, since: Instant, until: Instant) =
    entries.filter { entry ->
        (entry.kind == CallLogKind.MISSED || entry.kind == CallLogKind.REJECTED) &&
            !entry.at.isBefore(since) && !entry.at.isAfter(until)
    }
