package app.kusz.offka.core.home

import app.kusz.offka.core.port.Coordinates
import app.kusz.offka.core.port.CurrentLocation
import app.kusz.offka.core.port.HomeResult
import app.kusz.offka.core.port.HomeStore
import app.kusz.offka.core.port.LocationResult
import app.kusz.offka.core.port.SaveResult
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class HomeSetupTest {
    private val old = checkNotNull(Coordinates.of(52.1, 21.0))
    private val new = checkNotNull(Coordinates.of(50.0614, 19.9366))
    private val store = FakeStore(HomeResult.Saved(old))
    private val location = FakeLocation()
    private lateinit var setup: HomeSetup
    private val state get() = setup.state.value

    private fun test(body: suspend TestScope.() -> Unit) = runTest {
        setup = HomeSetup(backgroundScope, store, location)
        runCurrent()
        body()
    }

    private fun TestScope.run(action: HomeSetup.() -> Unit) {
        setup.action()
        runCurrent()
    }

    private fun assertKept() {
        assertEquals(HomeResult.Saved(old), store.home)
        assertEquals(HomeResult.Saved(old), state.home)
    }

    @Test
    fun `the saved home is shown`() = test {
        assertEquals("Zapisany dom: 52.100000, 21.000000", state.homeText)
        assertNull(state.statusText)
    }

    @Test
    fun `the current location is saved and confirmed with its accuracy`() = test {
        run { saveCurrentLocation() }
        assertEquals("Ustalam lokalizację…", state.statusText)
        location.answer(LocationResult.Found(new, 11.2f))
        runCurrent()
        assertEquals(HomeResult.Saved(new), store.home)
        assertEquals(HomeResult.Saved(new), state.home)
        assertEquals("Dom zapisany z dokładnością do około 12 m.", state.statusText)
    }

    @Test
    fun `each reason for no location is explained, home is kept and another try works`() = test {
        mapOf(
            LocationResult.PermissionMissing to "nie ma dostępu",
            LocationResult.ApproximateOnly to "przybliżonej",
            LocationResult.TurnedOff to "wyłączona",
            LocationResult.NoFix to "Nie udało się ustalić",
        ).forEach { (result, text) ->
            run { saveCurrentLocation() }
            location.answer(result)
            runCurrent()
            assertContains(state.statusText.orEmpty(), text)
            val permission = result == LocationResult.PermissionMissing || result == LocationResult.ApproximateOnly
            assertEquals(permission, state.needsAppSettings)
            assertKept()
        }
        run { saveCurrentLocation() }
        location.answer(LocationResult.Found(new, null))
        runCurrent()
        assertEquals(HomeResult.Saved(new), store.home)
    }

    @Test
    fun `leaving stops the search and keeps home`() = test {
        run { saveCurrentLocation() }
        run { hidden() }
        assertTrue(location.cancelled)
        assertEquals("Przerwano ustalanie lokalizacji.", state.statusText)
        assertNull(state.work)
        assertKept()
    }

    @Test
    fun `leaving otherwise changes nothing`() = test {
        run { savePasted("x") }
        val before = state
        run { hidden() }
        assertEquals(before, state)
    }

    @Test
    fun `pasted coordinates are saved, others explained and corrected`() = test {
        run { savePasted("Długa 5") }
        assertContains(state.statusText.orEmpty(), "50.0614, 19.9366")
        assertKept()
        run { savePasted("50,0614 19,9366") }
        assertEquals(HomeResult.Saved(new), store.home)
        assertEquals("Dom zapisany.", state.statusText)
    }

    @Test
    fun `a shared place is saved only once accepted`() = test {
        run { offer("Dom\ngeo:50.0614,19.9366?q=50.0614,19.9366(Dom)") }
        assertEquals("Zapisać to miejsce jako dom? 50.061400, 19.936600", state.offerText)
        assertKept()
        run { declineOffer() }
        assertNull(state.offer)
        assertKept()

        run { offer("geo:50.0614,19.9366") }
        run { acceptOffer() }
        assertNull(state.offer)
        assertEquals(HomeResult.Saved(new), store.home)
        assertEquals("Dom zapisany.", state.statusText)
    }

    @Test
    fun `a share without coordinates is explained`() = test {
        listOf(null, "https://maps.google.com/?q=Dom").forEach {
            run { offer(it) }
            assertNull(state.offer)
            assertContains(state.statusText.orEmpty(), "Pinezka mapy (geo:)")
            assertKept()
        }
    }

    @Test
    fun `a failed save keeps the earlier home and the question`() = test {
        store.result = SaveResult.FAILED
        run { offer("geo:50.0614,19.9366") }
        run { acceptOffer() }
        assertEquals("Nie udało się zapisać domu.", state.statusText)
        assertEquals(new, state.offer)
        assertKept()
    }

    @Test
    fun `closing the screen does not interrupt a save`() = runTest {
        val screen = CoroutineScope(coroutineContext + Job())
        setup = HomeSetup(screen, store, location)
        runCurrent()
        store.gate = CompletableDeferred()
        run { savePasted("50.0614, 19.9366") }
        assertEquals("Zapisuję…", state.statusText)
        screen.cancel()
        store.gate?.complete(Unit)
        runCurrent()
        assertEquals(HomeResult.Saved(new), store.home)
    }

    @Test
    fun `a slow first read does not replace a newer home`() = runTest {
        store.readGate = CompletableDeferred()
        setup = HomeSetup(backgroundScope, store, location)
        runCurrent()
        run { savePasted("50.0614, 19.9366") }
        store.readGate?.complete(Unit)
        runCurrent()
        assertEquals(HomeResult.Saved(new), state.home)
    }

    @Test
    fun `a share stops a running search and nothing is saved`() = test {
        run { saveCurrentLocation() }
        run { offer("geo:50.0614,19.9366") }
        assertTrue(location.cancelled)
        location.answer(LocationResult.Found(new, 5f))
        runCurrent()
        assertEquals(new, state.offer)
        assertNull(state.work)
        assertEquals(0, store.saves)
        assertKept()
    }

    @Test
    fun `declining is ignored during a save`() = test {
        store.gate = CompletableDeferred()
        run { offer("geo:50.0614,19.9366") }
        run { acceptOffer() }
        val saving = state
        run { declineOffer() }
        assertEquals(saving, state)
        store.gate?.complete(Unit)
        runCurrent()
        assertEquals(HomeResult.Saved(new), state.home)
    }

    @Test
    fun `a second search is ignored while one runs`() = test {
        run { saveCurrentLocation() }
        run { saveCurrentLocation() }
        assertEquals(1, location.searches)
        assertEquals(HomeWork.LOCATING, state.work)
    }

    @Test
    fun `a different place shared during a save stays offered`() = test {
        val third = checkNotNull(Coordinates.of(54.35, 18.65))
        store.gate = CompletableDeferred()
        run { offer("geo:50.0614,19.9366") }
        run { acceptOffer() }
        run { offer("geo:54.35,18.65") }
        store.gate?.complete(Unit)
        runCurrent()
        assertEquals(HomeResult.Saved(new), state.home)
        assertEquals(third, state.offer)
        assertNull(state.work)
    }

    @Test
    fun `printing the state does not reveal the places`() = test {
        run { offer("geo:50.0614,19.9366") }
        assertFalse("50" in state.toString() || "52" in state.toString())
    }

    private class FakeStore(var home: HomeResult) : HomeStore {
        var result = SaveResult.SAVED
        var gate: CompletableDeferred<Unit>? = null

        var readGate: CompletableDeferred<Unit>? = null
        var saves = 0

        /** Answers late with what was stored when the read began. */
        override suspend fun read() = home.also { readGate?.await() }

        override suspend fun save(home: Coordinates): SaveResult {
            saves++
            gate?.await()
            if (result == SaveResult.SAVED) this.home = HomeResult.Saved(home)
            return result
        }
    }

    private class FakeLocation : CurrentLocation {
        private var pending = CompletableDeferred<LocationResult>()
        var cancelled = false
        var searches = 0

        fun answer(result: LocationResult) = pending.complete(result)

        override suspend fun locate(): LocationResult {
            searches++
            pending = CompletableDeferred()
            var answered = false
            try {
                return pending.await().also { answered = true }
            } finally {
                cancelled = !answered
            }
        }
    }
}
