package app.kusz.offka.data

import android.Manifest
import android.content.ContentResolver
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.provider.CallLog
import app.kusz.offka.Log
import app.kusz.offka.core.port.CallLog as CallLogPort
import app.kusz.offka.core.port.CallLogEntry
import app.kusz.offka.core.port.CallLogKind
import app.kusz.offka.core.port.CallLogResult
import app.kusz.offka.core.resolve.isDialable
import java.time.Instant
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull

/** Android's log of calls. Only reads it, and only while calling back is turned on. */
class SystemCallLog(
    private val context: Context,
    private val timeLimit: Duration = 5.seconds,
) : CallLogPort {
    private val resolver: ContentResolver get() = context.contentResolver

    /** Not the caller's, because a query cannot be interrupted, and the caller must not wait for its end. */
    private val queries = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override val allowed: Boolean
        get() = context.checkSelfPermission(Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED

    override suspend fun read(since: Instant): CallLogResult =
        readIfEnabled(since) { true } ?: CallLogResult.Unreadable

    override suspend fun readIfEnabled(since: Instant, enabled: suspend () -> Boolean): CallLogResult? {
        val started = TimeSource.Monotonic.markNow()
        val result = if (!allowed) {
            CallLogResult.PermissionMissing
        } else {
            val answer = inTime {
                QueryAnswer(if (enabled()) query(since) else null)
            } ?: QueryAnswer(CallLogResult.Unreadable)
            answer.result ?: return null
        }
        val entries = (result as? CallLogResult.Read)?.entries?.size ?: 0
        Log.i(TAG, "Calls: $result, $entries entries in ${started.elapsedNow().inWholeMilliseconds} ms")
        return result
    }

    /** A skipped query has no result. A timeout has no answer. */
    private class QueryAnswer(val result: CallLogResult?)

    private suspend fun inTime(access: suspend () -> QueryAnswer): QueryAnswer? {
        val query = queries.async { access() }
        return try {
            withTimeoutOrNull(timeLimit) { query.await() }
        } finally {
            // Only keeps a query that has not begun from being made.
            query.cancel()
        }
    }

    private fun query(since: Instant): CallLogResult = try {
        val cursor = resolver.query(
            CallLog.Calls.CONTENT_URI,
            COLUMNS,
            "${CallLog.Calls.DATE} >= ?",
            arrayOf(since.toEpochMilli().toString()),
            "${CallLog.Calls.DATE} DESC",
        ) ?: throw IllegalStateException("No answer")
        cursor.use { it.entries() }
    } catch (_: SecurityException) {
        // The permission was withdrawn in the meantime. The message can hold a number.
        CallLogResult.PermissionMissing
    } catch (e: RuntimeException) {
        Log.w(TAG, "Calls could not be read: ${e.javaClass.simpleName}")
        CallLogResult.Unreadable
    }

    private fun Cursor.entries(): CallLogResult = CallLogResult.Read(
        buildList {
            while (moveToNext()) add(entry())
        },
    )

    private fun Cursor.entry(): CallLogEntry {
        val allowed = getInt(4) == CallLog.Calls.PRESENTATION_ALLOWED
        val number = getString(0)?.trim()?.takeIf { allowed && isDialable(it) }
        val kind = when (getInt(1)) {
            CallLog.Calls.INCOMING_TYPE -> CallLogKind.INCOMING
            CallLog.Calls.OUTGOING_TYPE -> CallLogKind.OUTGOING
            CallLog.Calls.MISSED_TYPE -> CallLogKind.MISSED
            CallLog.Calls.VOICEMAIL_TYPE -> CallLogKind.VOICEMAIL
            CallLog.Calls.REJECTED_TYPE -> CallLogKind.REJECTED
            CallLog.Calls.BLOCKED_TYPE -> CallLogKind.BLOCKED
            CallLog.Calls.ANSWERED_EXTERNALLY_TYPE -> CallLogKind.ANSWERED_EXTERNALLY
            else -> CallLogKind.OTHER
        }
        return CallLogEntry(
            number = number,
            kind = kind,
            at = Instant.ofEpochMilli(getLong(2)),
            durationSeconds = getLong(3).coerceAtLeast(0),
        )
    }

    private companion object {
        const val TAG = "SystemCallLog"
        val COLUMNS = arrayOf(
            CallLog.Calls.NUMBER,
            CallLog.Calls.TYPE,
            CallLog.Calls.DATE,
            CallLog.Calls.DURATION,
            CallLog.Calls.NUMBER_PRESENTATION,
        )
    }
}
