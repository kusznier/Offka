package app.kusz.offka.core.calendar

import app.kusz.offka.core.port.AddingResult
import app.kusz.offka.core.port.CalendarChoice
import app.kusz.offka.core.port.CalendarReference
import app.kusz.offka.core.port.Calendars
import app.kusz.offka.core.port.CalendarsResult
import app.kusz.offka.core.port.ChoiceResult
import app.kusz.offka.core.port.NewEvent
import app.kusz.offka.core.port.PhoneCalendar
import app.kusz.offka.core.port.SaveResult
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext

@OptIn(ExperimentalCoroutinesApi::class)
class CalendarSetupTest {
    private fun calendar(id: Long, isShown: Boolean = true, isMain: Boolean = false, acceptsEvents: Boolean = true) =
        PhoneCalendar(id, "Calendar $id", "account", "type", acceptsEvents, isMain, isShown)

    private fun selected(vararg calendars: PhoneCalendar, choice: ChoiceResult = ChoiceResult.NotChosen) =
        selectCalendar(calendars.toList(), choice)

    @Test
    fun `without a choice the only shown one or the main one is used, and never a hidden one`() {
        // As on the user's phone.
        val readOnly = calendar(1, acceptsEvents = false)
        val own = calendar(2)
        val hiddenMain = calendar(3, isShown = false, isMain = true)
        assertEquals(CalendarSelection.Selected(own), selected(readOnly, own, hiddenMain))
        val main = calendar(4, isMain = true)
        assertEquals(CalendarSelection.Selected(main), selected(own, main, hiddenMain))
        assertEquals(CalendarSelection.NotChosen, selected(own, calendar(5)))
        assertEquals(CalendarSelection.NotChosen, selected(own, main, calendar(5, isMain = true)))
        assertEquals(CalendarSelection.NotChosen, selected(hiddenMain))
        assertEquals(CalendarSelection.NoCalendar, selected(readOnly))
        assertEquals(CalendarSelection.NoCalendar, selected())
    }

    @Test
    fun `a chosen one is never replaced by another`() {
        val hidden = calendar(3, isShown = false)
        assertEquals(CalendarSelection.Selected(hidden), selected(calendar(1), hidden, choice = ChoiceResult.Chosen(calendar(3).reference)))
        assertEquals(CalendarSelection.ChosenGone, selected(calendar(1), choice = ChoiceResult.Chosen(calendar(3).reference)))
        assertEquals(
            CalendarSelection.ChosenGone,
            selected(calendar(1), calendar(3, acceptsEvents = false), choice = ChoiceResult.Chosen(calendar(3).reference)),
        )
        assertEquals(CalendarSelection.ChoiceUnreadable, selected(calendar(1), choice = ChoiceResult.Unreadable))
    }

    private val store = Store()
    private lateinit var setup: CalendarSetup
    private val state get() = setup.state.value

    private fun test(body: suspend TestScope.() -> Unit) = runTest {
        setup = CalendarSetup(backgroundScope, store, store.choice)
        body()
    }

    private fun TestScope.show() {
        setup.shown()
        runCurrent()
    }

    @Test
    fun `calendars that accept events are listed, and one is chosen`() = test {
        store.result = CalendarsResult.Read(listOf(calendar(1), calendar(2), calendar(3, acceptsEvents = false)))
        show()
        assertEquals(listOf(1L, 2L), state.calendars?.map { it.id })
        assertNull(state.used)
        assertEquals(CalendarMessage.NOT_CHOSEN, state.message)
        setup.choose(calendar(2))
        runCurrent()
        assertEquals(2, state.used)
        assertEquals(CalendarMessage.CHOSEN, state.message)

        store.saving = SaveResult.FAILED
        setup.choose(calendar(1))
        runCurrent()
        assertEquals(2, state.used)
        assertEquals(CalendarMessage.SAVE_FAILED, state.message)

        store.result = CalendarsResult.Read(listOf(calendar(1)))
        show()
        assertNull(state.used)
        assertEquals(CalendarMessage.CHOSEN_GONE, state.message)
    }

    @Test
    fun `a new calendar with the ID of the chosen one is not taken for it`() {
        val chosen = ChoiceResult.Chosen(calendar(1).reference)
        listOf(
            calendar(1).copy(name = "Other"), calendar(1).copy(account = "other"),
            calendar(1).copy(accountType = "other"), calendar(2),
        ).forEach { assertEquals(CalendarSelection.ChosenGone, selected(it, choice = chosen)) }
        val changed = calendar(1, isShown = false, isMain = true)
        assertEquals(CalendarSelection.Selected(changed), selected(changed, choice = chosen))
        listOf("Calendar", "account").forEach { assertFalse(it in chosen.calendar.mark) }
    }

    @Test
    fun `an unreadable choice is not told as none`() = test {
        store.result = CalendarsResult.Read(listOf(calendar(1)))
        store.unreadable = true
        show()
        assertNull(state.used)
        assertEquals("Nie udało się odczytać wybranego kalendarza. Wybierz go jeszcze raz.", state.statusText)
    }

    @Test
    fun `a choice is saved even if the screen is closed right after it`() = runTest {
        val screen = CoroutineScope(StandardTestDispatcher(testScheduler) + Job())
        store.result = CalendarsResult.Read(listOf(calendar(1), calendar(2)))
        store.slowSaving = CompletableDeferred()
        CalendarSetup(screen, store, store.choice).choose(calendar(2))
        runCurrent()
        screen.cancel()
        store.slowSaving.complete(Unit)
        runCurrent()
        assertEquals(ChoiceResult.Chosen(calendar(2).reference), store.choice.read())
    }

    @Test
    fun `an outdated list does not replace a newer one`() = test {
        val first = CompletableDeferred<CalendarsResult>()
        val second = CompletableDeferred<CalendarsResult>()
        store.slowReads += listOf(first, second)
        show()
        show()
        second.complete(CalendarsResult.Read(listOf(calendar(2))))
        runCurrent()
        first.complete(CalendarsResult.Read(listOf(calendar(1))))
        runCurrent()
        assertEquals(listOf(2L), state.calendars?.map { it.id })
    }

    @Test
    fun `the one used without a choice, and every problem, is shown`() = test {
        store.result = CalendarsResult.Read(listOf(calendar(1), calendar(2, isShown = false)))
        show()
        assertEquals(1, state.used)
        assertEquals("Nic nie wybrano, więc OFFKA używa zaznaczonego kalendarza.", state.statusText)
        store.result = CalendarsResult.Read(emptyList())
        show()
        assertEquals("Nie ma kalendarza, do którego można dodać wydarzenie.", state.statusText)
        store.result = CalendarsResult.Unreadable
        show()
        assertEquals("Nie udało się odczytać kalendarzy.", state.statusText)
        store.result = CalendarsResult.PermissionMissing
        show()
        assertEquals(CalendarState(allowed = false), state)
    }

    @Test
    fun `a calendar is described by its account and whether it is hidden`() {
        assertEquals("account", calendar(1).description)
        assertEquals("account, ukryty w aplikacji kalendarza", calendar(1, isShown = false).description)
        assertEquals("", calendar(1).copy(account = "Calendar 1").description)
        assertEquals("Calendar 1", calendar(1).title)
        assertEquals("Kalendarz bez nazwy", calendar(1).copy(name = " ").title)
    }

    private class Store : Calendars {
        var result: CalendarsResult = CalendarsResult.Unreadable
        var saving = SaveResult.SAVED
        var unreadable = false
        var slowSaving = CompletableDeferred(Unit)

        /** Each of these answers one reading, and like a slow provider does not notice a cancel. */
        val slowReads = ArrayDeque<CompletableDeferred<CalendarsResult>>()
        private var chosen: CalendarReference? = null

        val choice = object : CalendarChoice {
            override suspend fun read() = when {
                unreadable -> ChoiceResult.Unreadable
                else -> chosen?.let(ChoiceResult::Chosen) ?: ChoiceResult.NotChosen
            }

            override suspend fun save(calendar: CalendarReference): SaveResult {
                slowSaving.await()
                if (saving == SaveResult.SAVED) chosen = calendar
                return saving
            }
        }

        override suspend fun read(): CalendarsResult =
            slowReads.removeFirstOrNull()?.let { withContext(NonCancellable) { it.await() } } ?: result

        override suspend fun events(day: LocalDate, zone: ZoneId) = error("The screen reads no events")

        override suspend fun add(event: NewEvent): AddingResult = error("The screen adds no events")
    }
}
