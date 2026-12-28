package app.kusz.offka.data

import android.Manifest
import android.content.ContentProviderOperation
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.OperationApplicationException
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.RemoteException
import android.provider.CalendarContract
import android.provider.CalendarContract.Attendees
import android.provider.CalendarContract.Calendars as CalendarsTable
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import android.provider.CalendarContract.Reminders
import app.kusz.offka.Log
import app.kusz.offka.core.port.AddingResult
import app.kusz.offka.core.port.CalendarEvent
import app.kusz.offka.core.port.CalendarEventTime
import app.kusz.offka.core.port.Calendars
import app.kusz.offka.core.port.CalendarsResult
import app.kusz.offka.core.port.EventRepetition
import app.kusz.offka.core.port.EventsResult
import app.kusz.offka.core.port.NewEvent
import app.kusz.offka.core.port.NewEventTime
import app.kusz.offka.core.port.PhoneCalendar
import java.time.Duration as JavaDuration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull

/** Android's calendars, of all accounts. Changes and deletes nothing. */
class SystemCalendars(private val context: Context, private val timeLimit: Duration = 5.seconds) : Calendars {
    private val resolver: ContentResolver get() = context.contentResolver

    /** Not the caller's, because a request cannot be interrupted, and the caller must not wait for its end. */
    private val requests = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val allowed
        get() = listOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
            .all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    override suspend fun read(): CalendarsResult {
        val result = if (allowed) {
            inTime { attempt("read") { readCalendars() } }?.let(CalendarsResult::Read) ?: CalendarsResult.Unreadable
        } else {
            CalendarsResult.PermissionMissing
        }
        val count = (result as? CalendarsResult.Read)?.let { ", ${it.calendars.size}" }
        Log.i(TAG, "Calendars: $result${count.orEmpty()}")
        return result
    }

    private fun readCalendars() = query(CalendarsTable.CONTENT_URI, CALENDAR_COLUMNS) {
        PhoneCalendar(
            id = getLong(0),
            name = getString(1).orEmpty(),
            account = getString(2).orEmpty(),
            accountType = getString(3).orEmpty(),
            acceptsEvents = getInt(4) >= CalendarsTable.CAL_ACCESS_CONTRIBUTOR,
            isMain = getInt(5) != 0,
            isShown = getInt(6) != 0,
        )
    }

    override suspend fun events(day: LocalDate, zone: ZoneId): EventsResult {
        val result = if (allowed) {
            inTime { attempt("read") { readEvents(day, zone) } }?.let(EventsResult::Read) ?: EventsResult.Unreadable
        } else {
            EventsResult.PermissionMissing
        }
        val count = (result as? EventsResult.Read)?.let { ", ${it.events.size}" }
        Log.i(TAG, "Events: $result${count.orEmpty()}")
        return result
    }

    /** With the days around, because whole days are kept in UTC and not in [zone]. */
    private fun readEvents(day: LocalDate, zone: ZoneId): List<CalendarEvent> {
        val address = Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(address, day.minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
        ContentUris.appendId(address, day.plusDays(2).atStartOfDay(zone).toInstant().toEpochMilli())
        return query(address.build(), EVENT_COLUMNS) {
            val start = Instant.ofEpochMilli(getLong(1))
            val end = Instant.ofEpochMilli(getLong(2))
            CalendarEvent(
                name = getString(0).orEmpty(),
                time = if (getInt(3) != 0) {
                    CalendarEventTime.WholeDays(start.dayInUtc(), end.dayInUtc())
                } else {
                    CalendarEventTime.Hours(start, end)
                },
                isShown = getInt(4) != 0,
                isOff = getInt(5) == Attendees.ATTENDEE_STATUS_DECLINED ||
                    // An unknown status is 0 too, which means tentative.
                    getInt(6) == Instances.STATUS_CANCELED,
            )
        }
    }

    private fun Instant.dayInUtc(): LocalDate = atOffset(ZoneOffset.UTC).toLocalDate()

    override suspend fun add(event: NewEvent): AddingResult {
        val result = if (allowed) inTime { insertSafely(event) } ?: AddingResult.UNKNOWN else AddingResult.REFUSED
        Log.i(TAG, "New event: $result")
        return result
    }

    private fun insertSafely(event: NewEvent): AddingResult = try {
        if (attempt("added to") { insert(event) } == true) AddingResult.ADDED else AddingResult.REFUSED
    } catch (e: RemoteException) {
        // The provider died, perhaps after it had stored the event.
        failed("added to", e)
        AddingResult.UNKNOWN
    }

    /** The event and its alert in one step, so that neither is there without the other. */
    private fun insert(event: NewEvent): Boolean {
        val operations = arrayListOf(newEvent(event))
        event.alertMinutes?.let { minutes ->
            operations += ContentProviderOperation.newInsert(Reminders.CONTENT_URI)
                .withValueBackReference(Reminders.EVENT_ID, 0)
                .withValue(Reminders.MINUTES, minutes)
                .withValue(Reminders.METHOD, Reminders.METHOD_ALERT)
                .build()
        }
        val results = resolver.applyBatch(CalendarContract.AUTHORITY, operations)
        return results.size == operations.size && results.all { it.uri != null }
    }

    /** Android wants a duration for what repeats, and an end for what does not. */
    private fun newEvent(event: NewEvent): ContentProviderOperation {
        val operation = ContentProviderOperation.newInsert(Events.CONTENT_URI)
            .withValue(Events.CALENDAR_ID, event.calendar)
            .withValue(Events.TITLE, event.name)
        if (!event.isBusy) operation.withValue(Events.AVAILABILITY, Events.AVAILABILITY_FREE)
        when (val time = event.time) {
            is NewEventTime.Hours -> {
                operation
                    .withValue(Events.DTSTART, time.start.toInstant().toEpochMilli())
                    .withValue(Events.EVENT_TIMEZONE, time.start.zone.id)
                val repetition = time.repetition
                if (repetition == null) {
                    operation.withValue(Events.DTEND, time.end.toInstant().toEpochMilli())
                } else {
                    val seconds = JavaDuration.between(time.start, time.end).seconds
                    operation.withValue(Events.DURATION, "P${seconds}S").withValue(Events.RRULE, repetition.rule)
                }
            }
            is NewEventTime.WholeDay -> {
                operation
                    .withValue(Events.ALL_DAY, 1)
                    .withValue(Events.DTSTART, time.day.midnightInUtc())
                    .withValue(Events.EVENT_TIMEZONE, "UTC")
                if (time.everyYear) {
                    operation.withValue(Events.DURATION, "P1D").withValue(Events.RRULE, "FREQ=YEARLY")
                } else {
                    operation.withValue(Events.DTEND, time.day.plusDays(1).midnightInUtc())
                }
            }
        }
        return operation.build()
    }

    private val EventRepetition.rule
        get() = when (this) {
            EventRepetition.DAILY -> "FREQ=DAILY"
            EventRepetition.WEEKLY -> "FREQ=WEEKLY"
            EventRepetition.MONTHLY -> "FREQ=MONTHLY"
            EventRepetition.YEARLY -> "FREQ=YEARLY"
        }

    private fun LocalDate.midnightInUtc() = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    private suspend fun <T> inTime(access: () -> T): T? {
        val request = requests.async { access() }
        return try {
            withTimeoutOrNull(timeLimit) { request.await() }
        } finally {
            // Only keeps a request that has not begun from being made.
            request.cancel()
        }
    }

    private fun <T> query(address: Uri, columns: Array<String>, read: Cursor.() -> T): List<T> {
        val cursor = resolver.query(address, columns, null, null, null) ?: throw IllegalStateException("No answer")
        return cursor.use { buildList { while (it.moveToNext()) add(it.read()) } }
    }

    /** Null on a failure. Names only its kind: the message can hold a name. */
    private fun <T : Any> attempt(what: String, access: () -> T): T? = try {
        access()
    } catch (e: RuntimeException) {
        failed(what, e)
    } catch (e: OperationApplicationException) {
        failed(what, e)
    }

    private fun failed(what: String, failure: Exception): Nothing? {
        Log.w(TAG, "The calendar could not be $what: ${failure.javaClass.simpleName}")
        return null
    }

    private companion object {
        const val TAG = "SystemCalendars"
        val CALENDAR_COLUMNS = arrayOf(
            CalendarsTable._ID, CalendarsTable.CALENDAR_DISPLAY_NAME, CalendarsTable.ACCOUNT_NAME,
            CalendarsTable.ACCOUNT_TYPE, CalendarsTable.CALENDAR_ACCESS_LEVEL, CalendarsTable.IS_PRIMARY, CalendarsTable.VISIBLE,
        )
        val EVENT_COLUMNS = arrayOf(
            Instances.TITLE, Instances.BEGIN, Instances.END, Instances.ALL_DAY, Instances.VISIBLE,
            Instances.SELF_ATTENDEE_STATUS, Instances.STATUS,
        )
    }
}
