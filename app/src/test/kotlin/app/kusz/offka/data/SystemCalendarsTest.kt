package app.kusz.offka.data

import android.Manifest
import android.app.Application
import android.content.ContentProvider
import android.content.ContentProviderOperation
import android.content.ContentProviderResult
import android.content.ContentUris
import android.content.ContentValues
import android.content.OperationApplicationException
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.DeadObjectException
import android.provider.CalendarContract
import android.provider.CalendarContract.Calendars as CalendarsTable
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import android.provider.CalendarContract.Reminders
import app.kusz.offka.core.port.AddingResult
import app.kusz.offka.core.port.CalendarEvent
import app.kusz.offka.core.port.CalendarEventTime
import app.kusz.offka.core.port.CalendarsResult
import app.kusz.offka.core.port.EventRepetition
import app.kusz.offka.core.port.EventsResult
import app.kusz.offka.core.port.NewEvent
import app.kusz.offka.core.port.NewEventTime
import app.kusz.offka.core.port.PhoneCalendar
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.CountDownLatch
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowLog

@RunWith(RobolectricTestRunner::class)
class SystemCalendarsTest {
    private val application: Application = RuntimeEnvironment.getApplication()
    private val provider = Robolectric.buildContentProvider(FakeProvider::class.java)
        .create(CalendarContract.AUTHORITY).get()
    private val calendars = SystemCalendars(application)
    private val warsaw = ZoneId.of("Europe/Warsaw")
    private val day = LocalDate.of(2027, 1, 3)

    @AfterTest
    fun tearDown() = provider.hanging.countDown()

    private fun allow() = shadowOf(application)
        .grantPermissions(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)

    private fun calendar(id: Long, access: Int, primary: Int?, visible: Int) = mapOf(
        CalendarsTable._ID to id, CalendarsTable.CALENDAR_DISPLAY_NAME to "Name $id",
        CalendarsTable.ACCOUNT_NAME to "account", CalendarsTable.ACCOUNT_TYPE to "type",
        CalendarsTable.CALENDAR_ACCESS_LEVEL to access,
        CalendarsTable.IS_PRIMARY to primary, CalendarsTable.VISIBLE to visible,
    )

    private fun millis(text: String) = Instant.parse(text).toEpochMilli()

    private fun instance(
        title: String?, begin: String, end: String, allDay: Boolean = false, visible: Int = 1,
        attendance: Int? = null, status: Int? = null,
    ) = mapOf(
        Instances.TITLE to title, Instances.BEGIN to millis(begin), Instances.END to millis(end),
        Instances.ALL_DAY to if (allDay) 1 else 0, Instances.VISIBLE to visible,
        Instances.SELF_ATTENDEE_STATUS to attendance, Instances.STATUS to status,
    )

    @Test
    fun `calendars are read with what decides about their use`() = runBlocking {
        allow()
        // The three of the user's phone, and one that accepts events but nothing more.
        provider.rows += calendar(1, access = 200, primary = 0, visible = 1)
        provider.rows += calendar(2, access = 700, primary = null, visible = 1)
        provider.rows += calendar(3, access = 700, primary = 1, visible = 0)
        provider.rows += calendar(4, access = 500, primary = 0, visible = 1)
        assertEquals(
            listOf(
                PhoneCalendar(1, "Name 1", "account", "type", acceptsEvents = false, isMain = false, isShown = true),
                PhoneCalendar(2, "Name 2", "account", "type", acceptsEvents = true, isMain = false, isShown = true),
                PhoneCalendar(3, "Name 3", "account", "type", acceptsEvents = true, isMain = true, isShown = false),
                PhoneCalendar(4, "Name 4", "account", "type", acceptsEvents = true, isMain = false, isShown = true),
            ),
            assertIs<CalendarsResult.Read>(calendars.read()).calendars,
        )
    }

    @Test
    fun `events are read around the day, and whole days are not shifted by the time zone`() = runBlocking {
        allow()
        provider.rows += instance("Dentysta", "2027-01-03T09:00:00Z", "2027-01-03T10:00:00Z")
        provider.rows += instance("Urodziny", "2027-01-03T00:00:00Z", "2027-01-04T00:00:00Z", allDay = true)
        provider.rows += instance(null, "2027-01-03T09:00:00Z", "2027-01-03T10:00:00Z", visible = 0)
        provider.rows += instance("Nie", "2027-01-03T09:00:00Z", "2027-01-03T10:00:00Z", attendance = 2)
        provider.rows += instance("Nie", "2027-01-03T09:00:00Z", "2027-01-03T10:00:00Z", status = 2)
        val hours = CalendarEventTime.Hours(Instant.parse("2027-01-03T09:00:00Z"), Instant.parse("2027-01-03T10:00:00Z"))
        val expected = listOf(
            CalendarEvent("Dentysta", hours),
            CalendarEvent("Urodziny", CalendarEventTime.WholeDays(day, day.plusDays(1))),
            CalendarEvent("", hours, isShown = false),
            CalendarEvent("Nie", hours, isOff = true),
            CalendarEvent("Nie", hours, isOff = true),
        )
        listOf("Europe/Warsaw", "America/Los_Angeles", "Pacific/Auckland").forEach { zone ->
            val read = assertIs<EventsResult.Read>(calendars.events(day, ZoneId.of(zone)))
            assertEquals(expected, read.events, zone)
            val (from, to) = checkNotNull(provider.asked).pathSegments.takeLast(2).map { Instant.ofEpochMilli(it.toLong()) }
            assertTrue(from <= Instant.parse("2027-01-03T00:00:00Z"), zone)
            assertTrue(to >= Instant.parse("2027-01-04T00:00:00Z"), zone)
        }
        assertFalse(ShadowLog.getLogs().any { "Dentysta" in it.msg || "Urodziny" in it.msg })
    }

    private fun assertInserts(event: NewEvent, expected: Map<String, Any>, minutes: Int?) = runBlocking {
        provider.inserted.clear()
        assertEquals(AddingResult.ADDED, calendars.add(event))
        val (address, values) = provider.inserted.first()
        assertEquals(Events.CONTENT_URI, address)
        assertEquals(expected, values.keySet().associateWith { values.get(it) })
        if (minutes == null) {
            assertEquals(1, provider.inserted.size)
        } else {
            val (reminders, reminder) = provider.inserted.last()
            assertEquals(Reminders.CONTENT_URI, reminders)
            assertEquals(1L, reminder.getAsLong(Reminders.EVENT_ID))
            assertEquals(minutes, reminder.getAsInteger(Reminders.MINUTES))
            assertEquals(Reminders.METHOD_ALERT, reminder.getAsInteger(Reminders.METHOD))
        }
    }

    @Test
    fun `an event is handed over with its alert in one step`() {
        allow()
        val start = ZonedDateTime.of(2027, 1, 8, 10, 0, 0, 0, warsaw)
        val base = mapOf(Events.CALENDAR_ID to 2L, Events.TITLE to "Kino")
        assertInserts(
            NewEvent(2, "Kino", NewEventTime.Hours(start, start.plusHours(1)), 60),
            base + mapOf(
                Events.DTSTART to millis("2027-01-08T09:00:00Z"), Events.DTEND to millis("2027-01-08T10:00:00Z"),
                Events.EVENT_TIMEZONE to "Europe/Warsaw",
            ),
            minutes = 60,
        )
        val wholeDay = base + mapOf(
            Events.ALL_DAY to 1, Events.DTSTART to millis("2027-01-03T00:00:00Z"), Events.EVENT_TIMEZONE to "UTC",
        )
        assertInserts(
            NewEvent(2, "Kino", NewEventTime.WholeDay(day, everyYear = false), null),
            wholeDay + (Events.DTEND to millis("2027-01-04T00:00:00Z")),
            minutes = null,
        )
        assertInserts(
            NewEvent(2, "Kino", NewEventTime.WholeDay(day, everyYear = true), 900),
            wholeDay + mapOf(Events.DURATION to "P1D", Events.RRULE to "FREQ=YEARLY"),
            minutes = 900,
        )
        assertEquals(3, provider.batches)
        assertFalse(ShadowLog.getLogs().any { "Kino" in it.msg })
    }

    @Test
    fun `a reminder is free time with an alert at its start, and repeats with a duration`() {
        allow()
        val start = ZonedDateTime.of(2027, 1, 8, 8, 0, 0, 0, warsaw)
        fun reminder(repetition: EventRepetition?) =
            NewEvent(2, "O lekach", NewEventTime.Hours(start, start.plusMinutes(15), repetition), 0, isBusy = false)

        val base = mapOf(
            Events.CALENDAR_ID to 2L, Events.TITLE to "O lekach", Events.AVAILABILITY to Events.AVAILABILITY_FREE,
            Events.DTSTART to millis("2027-01-08T07:00:00Z"), Events.EVENT_TIMEZONE to "Europe/Warsaw",
        )
        assertInserts(reminder(null), base + (Events.DTEND to millis("2027-01-08T07:15:00Z")), minutes = 0)
        mapOf(
            EventRepetition.DAILY to "FREQ=DAILY", EventRepetition.WEEKLY to "FREQ=WEEKLY",
            EventRepetition.MONTHLY to "FREQ=MONTHLY", EventRepetition.YEARLY to "FREQ=YEARLY",
        ).forEach { (repetition, rule) ->
            assertInserts(
                reminder(repetition),
                base + mapOf(Events.DURATION to "P900S", Events.RRULE to rule),
                minutes = 0,
            )
        }
        assertEquals(5, provider.batches, "the event and its alert are one step")
        assertFalse(ShadowLog.getLogs().any { "lekach" in it.msg })
    }

    @Test
    fun `without its alert an event is refused`() = runBlocking {
        allow()
        val address = checkNotNull(provider.address)
        provider.address = { uri, count -> if (uri == Reminders.CONTENT_URI) null else address(uri, count) }
        assertEquals(AddingResult.REFUSED, calendars.add(event))
        assertEquals(1, provider.batches, "Android undoes the whole of it")
    }

    private val event = NewEvent(2, "Kino", NewEventTime.WholeDay(day, everyYear = false), 900)

    @Test
    fun `without both permissions nothing is asked for`() = runBlocking {
        listOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR).forEach { only ->
            shadowOf(application)
                .denyPermissions(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
            shadowOf(application).grantPermissions(only)
            assertEquals(CalendarsResult.PermissionMissing, calendars.read())
            assertEquals(EventsResult.PermissionMissing, calendars.events(day, warsaw))
            assertEquals(AddingResult.REFUSED, calendars.add(event))
        }
        assertEquals(null, provider.asked)
        assertEquals(0, provider.batches)
    }

    @Test
    fun `every failure is reported, and only its kind is logged`() = runBlocking {
        allow()
        provider.failure = { throw IllegalStateException("secret") }
        assertEquals(CalendarsResult.Unreadable, calendars.read())
        assertEquals(EventsResult.Unreadable, calendars.events(day, warsaw))
        assertEquals(AddingResult.REFUSED, calendars.add(event))
        provider.failure = { throw OperationApplicationException("secret") }
        assertEquals(AddingResult.REFUSED, calendars.add(event))
        provider.failure = null
        provider.address = null
        assertEquals(AddingResult.REFUSED, calendars.add(event), "without an address nothing is confirmed")
        provider.failure = { throw DeadObjectException("secret") }
        assertEquals(AddingResult.UNKNOWN, calendars.add(event), "it may have been stored before the provider died")
        assertFalse(ShadowLog.getLogs().any { "secret" in it.msg || "secret" in it.throwable?.message.orEmpty() })
    }

    @Test
    fun `a silent provider is given up on`() = runTest {
        allow()
        provider.hangs = true
        assertEquals(CalendarsResult.Unreadable, calendars.read())
        assertEquals(EventsResult.Unreadable, calendars.events(day, warsaw))
        assertEquals(AddingResult.UNKNOWN, calendars.add(event))
    }

    class FakeProvider : ContentProvider() {
        val rows = mutableListOf<Map<String, Any?>>()
        val inserted = mutableListOf<Pair<Uri, ContentValues>>()
        var batches = 0
        var asked: Uri? = null
        var failure: (() -> Nothing)? = null
        var hangs = false
        val hanging = CountDownLatch(1)

        /** What Android returns for a new row. */
        var address: ((Uri, Int) -> Uri?)? = { uri, count -> ContentUris.withAppendedId(uri, count.toLong()) }

        override fun query(
            uri: Uri, columns: Array<String>?, selection: String?, arguments: Array<String>?, order: String?,
        ): Cursor {
            if (hangs) hanging.await()
            failure?.invoke()
            asked = uri
            val cursor = MatrixCursor(checkNotNull(columns))
            rows.forEach { row -> cursor.addRow(columns.map(row::getValue)) }
            return cursor
        }

        override fun applyBatch(operations: ArrayList<ContentProviderOperation>): Array<ContentProviderResult> {
            if (hangs) hanging.await()
            failure?.invoke()
            batches++
            return super.applyBatch(operations)
        }

        override fun insert(uri: Uri, values: ContentValues?): Uri? {
            inserted += uri to checkNotNull(values)
            return address?.invoke(uri, inserted.size)
        }

        override fun onCreate() = true

        override fun getType(uri: Uri): String? = null

        override fun delete(uri: Uri, selection: String?, arguments: Array<String>?): Int =
            error("OFFKA deletes nothing")

        override fun update(uri: Uri, values: ContentValues?, selection: String?, arguments: Array<String>?): Int =
            error("OFFKA changes nothing")
    }
}
