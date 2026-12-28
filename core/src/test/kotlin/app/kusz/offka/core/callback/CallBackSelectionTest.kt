package app.kusz.offka.core.callback

import app.kusz.offka.core.port.CallLogEntry
import app.kusz.offka.core.port.CallLogKind
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class CallBackSelectionTest {
    private val now = Instant.parse("2026-12-27T12:00:00Z")
    private val since = now.minus(Duration.ofDays(7))

    private fun call(
        number: String?,
        kind: CallLogKind = CallLogKind.MISSED,
        minutesAgo: Long = 0,
        durationSeconds: Long = 0,
    ) = CallLogEntry(number, kind, now.minusSeconds(minutesAgo * 60), durationSeconds)

    private fun select(entries: List<CallLogEntry>) = selectCallBack(entries, since, now)

    @Test
    fun `missed and rejected calls from the last seven days count`() {
        val missed = call("600100200", CallLogKind.MISSED, minutesAgo = 30)
        val rejected = call("600100201", CallLogKind.REJECTED, minutesAgo = 20)
        assertEquals(
            CallBackGroup("600100201", CallLogKind.REJECTED, 1, rejected.at),
            assertIs<CallBackSelection.Caller>(select(listOf(missed, rejected))).group,
        )
        assertEquals(
            CallBackGroup("600100201", CallLogKind.REJECTED, 1, rejected.at),
            assertIs<CallBackSelection.Caller>(select(listOf(rejected, missed))).group,
        )
    }

    @Test
    fun `blocked and other calls never count`() {
        val entries = listOf(
            call("1", CallLogKind.BLOCKED, minutesAgo = 1),
            call("2", CallLogKind.INCOMING, minutesAgo = 2),
            call("3", CallLogKind.OUTGOING, minutesAgo = 3),
            call("4", CallLogKind.ANSWERED_EXTERNALLY, minutesAgo = 4),
            call("5", CallLogKind.VOICEMAIL, minutesAgo = 5),
            call("6", CallLogKind.OTHER, minutesAgo = 6),
        )
        assertEquals(CallBackSelection.None, select(entries))
    }

    @Test
    fun `the last seven days end at now and begin seven days earlier`() {
        val exact = CallLogEntry("1", CallLogKind.MISSED, since)
        val tooOld = CallLogEntry("2", CallLogKind.MISSED, since.minusMillis(1))
        assertEquals(CallBackSelection.Caller(CallBackGroup("1", CallLogKind.MISSED, 1, since)), select(listOf(tooOld, exact)))
        val future = CallLogEntry("3", CallLogKind.MISSED, now.plusMillis(1))
        assertEquals(CallBackSelection.Caller(CallBackGroup("1", CallLogKind.MISSED, 1, since)), select(listOf(future, exact)))
    }

    @Test
    fun `a call spoken with since does not count, in either direction, and only when it lasted`() {
        val missedIncoming = call("600100200", CallLogKind.MISSED, minutesAgo = 60)
        val missedOutgoing = call("600100201", CallLogKind.MISSED, minutesAgo = 60)
        val missedZero = call("600100202", CallLogKind.MISSED, minutesAgo = 60)
        val missedOther = call("600100203", CallLogKind.MISSED, minutesAgo = 60)
        val entries = listOf(
            missedIncoming,
            call("+48 600 100 200", CallLogKind.OUTGOING, minutesAgo = 30, durationSeconds = 42),
            missedOutgoing,
            call("+48 600 100 201", CallLogKind.INCOMING, minutesAgo = 20, durationSeconds = 1),
            missedZero,
            call("600 100 202", CallLogKind.INCOMING, minutesAgo = 10, durationSeconds = 0),
            missedOther,
            call("600 100 203", CallLogKind.MISSED, minutesAgo = 5, durationSeconds = 10),
            call("600 100 203", CallLogKind.ANSWERED_EXTERNALLY, minutesAgo = 2, durationSeconds = 30),
        )
        val groups = eligibleCallBackGroups(entries, since, now)
        assertEquals(setOf("600100202", "600 100 203"), groups.map { it.number }.toSet())
        assertEquals(2, groups.single { it.number == "600 100 203" }.count)
    }

    @Test
    fun `a spoken call before the missed one does not keep it from counting`() {
        val earlierSpoken = call("600100200", CallLogKind.OUTGOING, minutesAgo = 120, durationSeconds = 30)
        val missed = call("600100200", CallLogKind.MISSED, minutesAgo = 60)
        assertEquals(
            CallBackGroup("600100200", CallLogKind.MISSED, 1, missed.at),
            assertIs<CallBackSelection.Caller>(select(listOf(earlierSpoken, missed))).group,
        )
    }

    @Test
    fun `repeated calls from one number are grouped, with the newest kind and time`() {
        val older = call("600100200", CallLogKind.MISSED, minutesAgo = 60)
        val middle = call("600100200", CallLogKind.MISSED, minutesAgo = 40)
        val newest = call("+48 600 100 200", CallLogKind.REJECTED, minutesAgo = 10)
        assertEquals(
            CallBackGroup("+48 600 100 200", CallLogKind.REJECTED, 3, newest.at),
            assertIs<CallBackSelection.Caller>(select(listOf(older, middle, newest))).group,
        )
    }

    @Test
    fun `the same number written differently is one caller`() {
        val first = call("600100200", CallLogKind.MISSED, minutesAgo = 60)
        val second = call("+48 600-100-200", CallLogKind.MISSED, minutesAgo = 30)
        val third = call("0048 600 100 200", CallLogKind.REJECTED, minutesAgo = 10)
        val group = assertIs<CallBackSelection.Caller>(select(listOf(first, second, third))).group
        assertEquals(3, group.count)
        assertEquals("0048 600 100 200", group.number)
        assertEquals(CallLogKind.REJECTED, group.kind)
        assertEquals(third.at, group.latest)
    }

    @Test
    fun `the newest number that can be called is told`() {
        val older = call("111", CallLogKind.MISSED, minutesAgo = 60)
        val newer = call("222", CallLogKind.MISSED, minutesAgo = 10)
        assertEquals("222", assertIs<CallBackSelection.Caller>(select(listOf(older, newer))).group.number)
    }

    @Test
    fun `a hidden newest call gives way to another number that called`() {
        val callable = call("600100200", CallLogKind.MISSED, minutesAgo = 60)
        val hidden = call(null, CallLogKind.MISSED, minutesAgo = 10)
        assertEquals(
            CallBackGroup("600100200", CallLogKind.MISSED, 1, callable.at),
            assertIs<CallBackSelection.Caller>(select(listOf(callable, hidden))).group,
        )
    }

    @Test
    fun `only hidden calls leave their newest time`() {
        val older = call(null, CallLogKind.MISSED, minutesAgo = 60)
        val newer = call(null, CallLogKind.REJECTED, minutesAgo = 10)
        assertEquals(CallBackSelection.HiddenOnly(newer.at), select(listOf(older, newer)))
        // A hidden call does not hide a repeated callable one.
        val callable = call("600100200", CallLogKind.MISSED, minutesAgo = 120)
        assertIs<CallBackSelection.Caller>(select(listOf(older, callable, newer)))
    }

    @Test
    fun `a blank number is hidden too`() {
        assertEquals(CallBackSelection.HiddenOnly(call(" ", minutesAgo = 1).at), select(listOf(call(" ", minutesAgo = 1))))
    }

    @Test
    fun `a provider label without a digit is hidden like a hidden number`() {
        listOf("Unknown", "Private", "*#", "  ").forEach { label ->
            val entry = call(label, minutesAgo = 1)
            assertEquals(CallBackSelection.HiddenOnly(entry.at), select(listOf(entry)), label)
        }
        val callable = call("600100200", minutesAgo = 30)
        val label = call("Unknown", minutesAgo = 10)
        assertEquals(
            CallBackGroup("600100200", CallLogKind.MISSED, 1, callable.at),
            assertIs<CallBackSelection.Caller>(select(listOf(callable, label))).group,
        )
    }

    @Test
    fun `a foreign country code does not match a Polish local number`() {
        val local = call("600100200", minutesAgo = 60)
        val foreign = call("+1 600 100 200", minutesAgo = 30)
        val groups = eligibleCallBackGroups(listOf(local, foreign), since, now)
        assertEquals(2, groups.size)
        assertEquals(setOf("600100200", "+1 600 100 200"), groups.map { it.number }.toSet())
        assertTrue(groups.all { it.count == 1 }, groups.toString())

        // Speaking with the foreign number does not mark the Polish local number as spoken with.
        val spokenForeign = call("+1 600 100 200", CallLogKind.OUTGOING, minutesAgo = 10, durationSeconds = 30)
        assertEquals(
            CallBackGroup("600100200", CallLogKind.MISSED, 1, local.at),
            assertIs<CallBackSelection.Caller>(select(listOf(local, spokenForeign))).group,
        )
    }
}
