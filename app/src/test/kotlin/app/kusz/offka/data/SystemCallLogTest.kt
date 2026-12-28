package app.kusz.offka.data

import android.Manifest
import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.CallLog
import app.kusz.offka.core.port.CallLogEntry
import app.kusz.offka.core.port.CallLogKind
import app.kusz.offka.core.port.CallLogResult
import java.time.Instant
import java.util.concurrent.CountDownLatch
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowLog

@RunWith(RobolectricTestRunner::class)
class SystemCallLogTest {
    private val application: Application = RuntimeEnvironment.getApplication()
    private val provider = Robolectric.buildContentProvider(FakeProvider::class.java)
        .create(CallLog.AUTHORITY).get()
    private val callLog = SystemCallLog(application)

    @AfterTest
    fun tearDown() = provider.hanging.countDown()

    private fun allow() = shadowOf(application).grantPermissions(Manifest.permission.READ_CALL_LOG)

    private fun call(
        number: String? = "600 100 200",
        type: Int = CallLog.Calls.INCOMING_TYPE,
        date: Long = 1_800_000_000_000,
        duration: Long = 0,
        presentation: Int = CallLog.Calls.PRESENTATION_ALLOWED,
    ): Map<String, Any?> = mapOf(
        CallLog.Calls.NUMBER to number,
        CallLog.Calls.TYPE to type,
        CallLog.Calls.DATE to date,
        CallLog.Calls.DURATION to duration,
        CallLog.Calls.NUMBER_PRESENTATION to presentation,
    )

    @Test
    fun `calls from the given time are read newest first, without their number in the log`() = runBlocking {
        allow()
        val since = Instant.parse("2026-12-20T12:00:00Z")
        val older = 1_800_000_000_000
        val newer = 1_800_000_100_000
        provider.calls += call(date = older)
        provider.calls += call(date = newer, duration = 42)

        val result = assertIs<CallLogResult.Read>(callLog.read(since))
        assertEquals(
            listOf(
                CallLogEntry("600 100 200", CallLogKind.INCOMING, Instant.ofEpochMilli(newer), 42),
                CallLogEntry("600 100 200", CallLogKind.INCOMING, Instant.ofEpochMilli(older), 0),
            ),
            result.entries,
        )
        assertEquals(CallLog.Calls.CONTENT_URI, provider.uri)
        assertEquals(
            listOf(
                CallLog.Calls.NUMBER,
                CallLog.Calls.TYPE,
                CallLog.Calls.DATE,
                CallLog.Calls.DURATION,
                CallLog.Calls.NUMBER_PRESENTATION,
            ),
            provider.projection?.toList(),
        )
        assertEquals("${CallLog.Calls.DATE} >= ?", provider.selection)
        assertEquals(listOf(since.toEpochMilli().toString()), provider.arguments?.toList())
        assertEquals("${CallLog.Calls.DATE} DESC", provider.order)
        val logged = ShadowLog.getLogs().filter { it.tag == "SystemCallLog" }
        assertTrue(logged.any { "Calls: Read, 2 entries" in it.msg }, logged.toString())
        assertFalse(logged.any { "600" in it.msg }, logged.toString())
    }

    @Test
    fun `every kind of call is mapped, and numbers without presentation or digits are hidden`() = runBlocking {
        allow()
        val kinds = listOf(
            CallLog.Calls.INCOMING_TYPE to CallLogKind.INCOMING,
            CallLog.Calls.OUTGOING_TYPE to CallLogKind.OUTGOING,
            CallLog.Calls.MISSED_TYPE to CallLogKind.MISSED,
            CallLog.Calls.VOICEMAIL_TYPE to CallLogKind.VOICEMAIL,
            CallLog.Calls.REJECTED_TYPE to CallLogKind.REJECTED,
            CallLog.Calls.BLOCKED_TYPE to CallLogKind.BLOCKED,
            CallLog.Calls.ANSWERED_EXTERNALLY_TYPE to CallLogKind.ANSWERED_EXTERNALLY,
            99 to CallLogKind.OTHER,
        )
        provider.calls += kinds.map { (type, _) -> call(number = "60$type", type = type, duration = type.toLong()) }
        val entries = assertIs<CallLogResult.Read>(callLog.read(Instant.EPOCH)).entries
        assertEquals(kinds.map { it.second }, entries.map { it.kind })
        assertEquals(kinds.map { "60${it.first}" }, entries.map { it.number })
        assertEquals(kinds.map { it.first.toLong() }, entries.map { it.durationSeconds })

        provider.calls.clear()
        provider.calls += listOf(
            call(number = "600", presentation = CallLog.Calls.PRESENTATION_RESTRICTED),
            call(number = "601", presentation = CallLog.Calls.PRESENTATION_UNKNOWN),
            call(number = "602", presentation = CallLog.Calls.PRESENTATION_PAYPHONE),
            call(number = "603", presentation = CallLog.Calls.PRESENTATION_UNAVAILABLE),
            call(number = "  ", presentation = CallLog.Calls.PRESENTATION_ALLOWED),
            call(number = null, presentation = CallLog.Calls.PRESENTATION_ALLOWED),
            call(number = "Unknown", presentation = CallLog.Calls.PRESENTATION_ALLOWED),
            call(number = "*#", presentation = CallLog.Calls.PRESENTATION_ALLOWED),
            call(number = " *100# ", presentation = CallLog.Calls.PRESENTATION_ALLOWED),
            call(number = " 604 ", presentation = CallLog.Calls.PRESENTATION_ALLOWED, duration = -5),
        )
        val hidden = assertIs<CallLogResult.Read>(callLog.read(Instant.EPOCH)).entries
        assertEquals(
            listOf(null, null, null, null, null, null, null, null, "*100#", "604"),
            hidden.map { it.number },
        )
        assertEquals(0, hidden.last().durationSeconds)
    }

    @Test
    fun `the worker checks the switch before querying the provider`() = runBlocking {
        allow()
        assertEquals(null, callLog.readIfEnabled(Instant.EPOCH) { false })
        assertEquals(0, provider.queries)
    }

    @Test
    fun `labels and unsupported addresses with digits are hidden`() = runBlocking {
        allow()
        provider.calls += listOf(call("Unknown123"), call("sip:123@example.org"), call("tel:123"))
        val entries = assertIs<CallLogResult.Read>(callLog.read(Instant.EPOCH)).entries
        assertEquals(listOf(null, null, null), entries.map { it.number })
    }

    @Test
    fun `without the permission nothing is queried`() = runBlocking {
        assertEquals(CallLogResult.PermissionMissing, callLog.read(Instant.EPOCH))
        assertEquals(0, provider.queries)
        assertFalse(callLog.allowed)
    }

    @Test
    fun `a refused provider means the permission is missing`() = runBlocking {
        allow()
        provider.failure = SecurityException("secret 600")
        assertEquals(CallLogResult.PermissionMissing, callLog.read(Instant.EPOCH))
        assertFalse(ShadowLog.getLogs().any { "secret" in it.msg || "secret" in it.throwable?.message.orEmpty() })
    }

    @Test
    fun `a failing provider is unreadable, and only the kind of failure is logged`() = runBlocking {
        allow()
        provider.failure = IllegalStateException("secret 600")
        assertEquals(CallLogResult.Unreadable, callLog.read(Instant.EPOCH))
        val logged = ShadowLog.getLogs().filter { it.tag == "SystemCallLog" }
        assertTrue(logged.any { "IllegalStateException" in it.msg }, logged.toString())
        assertFalse(logged.any { "secret" in it.msg || "600" in it.msg }, logged.toString())
    }

    @Test
    fun `a silent provider is given up on`() = runTest {
        allow()
        provider.hangs = true
        assertEquals(CallLogResult.Unreadable, SystemCallLog(application, 50.milliseconds).read(Instant.EPOCH))
    }

    class FakeProvider : ContentProvider() {
        val calls = mutableListOf<Map<String, Any?>>()
        var failure: RuntimeException? = null
        var hangs = false
        val hanging = CountDownLatch(1)
        var queries = 0
        var uri: Uri? = null
        var projection: Array<out String>? = null
        var selection: String? = null
        var arguments: Array<out String>? = null
        var order: String? = null

        override fun query(
            uri: Uri, columns: Array<String>?, selection: String?, arguments: Array<String>?, order: String?,
        ): Cursor {
            queries++
            this.uri = uri
            projection = columns
            this.selection = selection
            this.arguments = arguments
            this.order = order
            if (hangs) hanging.await()
            failure?.let { throw it }
            val cursor = MatrixCursor(checkNotNull(columns))
            val since = arguments?.firstOrNull()?.toLong() ?: Long.MIN_VALUE
            calls
                .filter { (it[CallLog.Calls.DATE] as Long) >= since }
                .sortedByDescending { it[CallLog.Calls.DATE] as Long }
                .forEach { row -> cursor.addRow(columns.map(row::getValue)) }
            return cursor
        }

        override fun onCreate() = true
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri = error("OFFKA changes no calls")
        override fun delete(uri: Uri, selection: String?, arguments: Array<String>?): Int =
            error("OFFKA changes no calls")
        override fun update(uri: Uri, values: ContentValues?, selection: String?, arguments: Array<String>?): Int =
            error("OFFKA changes no calls")
    }
}
