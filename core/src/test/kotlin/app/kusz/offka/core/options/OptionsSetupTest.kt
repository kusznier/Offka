package app.kusz.offka.core.options

import app.kusz.offka.core.port.OptionsStore
import app.kusz.offka.core.port.SaveResult
import kotlin.test.Test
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
class OptionsSetupTest {
    private val stored = Options(
        lockBehavior = LockBehavior.NO_PERSONAL,
        carBypassLock = false,
        calls = false,
        callback = true,
        calendarAndReminders = false,
        musicAndPlayback = false,
        apps = false,
        closePanelAfterGlance = false,
        soundAfterAnswer = false,
    )
    private val store = FakeStore(OptionsResult.Read(stored))
    private lateinit var setup: OptionsSetup
    private val state get() = setup.state.value

    private fun test(body: suspend TestScope.() -> Unit) = runTest {
        setup = OptionsSetup(backgroundScope, store)
        runCurrent()
        body()
    }

    private fun TestScope.run(action: OptionsSetup.() -> Unit) {
        setup.action()
        runCurrent()
    }

    @Test
    fun `the stored options are loaded when the screen opens`() = test {
        assertEquals(OptionsState(stored, loaded = true, lost = false, message = null), state)
        assertEquals(1, store.reads)
    }

    @Test
    fun `unreadable options protect personal data and the lost notice until saved`() = test {
        store.answer = OptionsResult.Unreadable
        run { shown() }
        assertEquals(Options(lockBehavior = LockBehavior.NO_PERSONAL), state.options)
        assertTrue(state.loaded)
        assertTrue(state.lost)
        assertNull(state.message)

        run { setCalls(false) }
        assertEquals(Options(lockBehavior = LockBehavior.NO_PERSONAL, calls = false), state.options)
        assertFalse(state.lost)
        assertNull(state.message)
        assertEquals(listOf(Options(lockBehavior = LockBehavior.NO_PERSONAL, calls = false)), store.saved)
        assertEquals(OptionsResult.Read(Options(lockBehavior = LockBehavior.NO_PERSONAL, calls = false)), store.answer)

        run { shown() }
        assertEquals(Options(lockBehavior = LockBehavior.NO_PERSONAL, calls = false), state.options)
        assertFalse(state.lost)
    }

    @Test
    fun `a change is shown at once and saved with all options`() = test {
        store.saveGate()
        run { setApps(true) }
        assertEquals(stored.copy(apps = true), state.options)
        assertEquals(1, store.saves)
        assertEquals(listOf(stored.copy(apps = true)), store.saved)
        store.savingDone()
        runCurrent()
        assertEquals(stored.copy(apps = true), state.options)
        assertEquals(OptionsResult.Read(stored.copy(apps = true)), store.answer)
    }

    @Test
    fun `choosing packages is independent of enabling messages`() = test {
        run { setNotificationApp("a.chat", true) }
        run { setNotificationApp("b.chat", true) }
        run { setNotificationApp("a.chat", false) }
        run { shown() }
        assertEquals(stored.copy(notificationApps = setOf("b.chat")), state.options)
        assertFalse("b.chat" in state.toString())
    }

    @Test
    fun `every option can be changed`() = test {
        val changes: List<Pair<(OptionsSetup) -> Unit, (Options) -> Options>> = listOf(
            Pair({ setup: OptionsSetup -> setup.setLockBehavior(LockBehavior.NONE) }, { it.copy(lockBehavior = LockBehavior.NONE) }),
            Pair({ setup: OptionsSetup -> setup.setCarBypassLock(true) }, { it.copy(carBypassLock = true) }),
            Pair({ setup: OptionsSetup -> setup.setCalls(true) }, { it.copy(calls = true) }),
            Pair({ setup: OptionsSetup -> setup.setCallback(false) }, { it.copy(callback = false) }),
            Pair({ setup: OptionsSetup -> setup.setCalendarAndReminders(true) }, { it.copy(calendarAndReminders = true) }),
            Pair({ setup: OptionsSetup -> setup.setMusicAndPlayback(true) }, { it.copy(musicAndPlayback = true) }),
            Pair({ setup: OptionsSetup -> setup.setApps(true) }, { it.copy(apps = true) }),
            Pair({ setup: OptionsSetup -> setup.setPanelGlance(true) }, { it.copy(closePanelAfterGlance = true) }),
            Pair({ setup: OptionsSetup -> setup.setSoundAfterAnswer(true) }, { it.copy(soundAfterAnswer = true) }),
        )
        var expected = stored
        changes.forEach { (change, transform) ->
            expected = transform(expected)
            run { change(setup) }
            assertEquals(expected, state.options)
            assertEquals(expected, store.answer.let { (it as OptionsResult.Read).options })
        }
    }

    @Test
    fun `rapid changes are saved in order and the last one wins`() = test {
        val first = store.saveGate()
        val second = store.saveGate()
        run { setCalls(true) }
        // While the first save is still going.
        run { setMusicAndPlayback(true) }
        run { setApps(true) }
        assertEquals(stored.copy(calls = true, musicAndPlayback = true, apps = true), state.options)
        assertEquals(1, store.saves)

        first.complete(Unit)
        runCurrent()
        assertEquals(stored.copy(calls = true, musicAndPlayback = true, apps = true), state.options)
        assertEquals(2, store.saves)
        assertEquals(listOf(stored.copy(calls = true), stored.copy(calls = true, musicAndPlayback = true, apps = true)), store.saved)

        second.complete(Unit)
        runCurrent()
        assertEquals(stored.copy(calls = true, musicAndPlayback = true, apps = true), state.options)
        assertEquals(OptionsResult.Read(stored.copy(calls = true, musicAndPlayback = true, apps = true)), store.answer)
        assertNull(state.message)
    }

    @Test
    fun `a failed save goes back with a message, and the next change tries again`() = test {
        store.saveResult = SaveResult.FAILED
        run { setCalls(true) }
        assertEquals(stored, state.options)
        assertEquals(OptionsMessage.SAVE_FAILED, state.message)
        assertFalse(state.lost)
        // A failed save is not retried by itself.
        runCurrent()
        assertEquals(1, store.saves)

        store.saveResult = SaveResult.SAVED
        run { setApps(true) }
        assertEquals(stored.copy(apps = true), state.options)
        assertNull(state.message)
        assertEquals(2, store.saves)
    }

    @Test
    fun `if a save fails every value not yet saved goes back together`() = test {
        store.saveResult = SaveResult.FAILED
        store.saveGate()
        run { setCalls(true) }
        run { setApps(true) }
        assertEquals(stored.copy(calls = true, apps = true), state.options)
        store.savingDone()
        runCurrent()
        assertEquals(stored, state.options)
        assertEquals(OptionsMessage.SAVE_FAILED, state.message)
        assertEquals(1, store.saves)
    }

    @Test
    fun `a failed save of damaged options keeps the lost notice`() = test {
        store.answer = OptionsResult.Unreadable
        run { shown() }
        store.saveResult = SaveResult.FAILED
        run { setMusicAndPlayback(false) }
        assertEquals(Options(lockBehavior = LockBehavior.NO_PERSONAL), state.options)
        assertTrue(state.lost)
        assertEquals(OptionsMessage.SAVE_FAILED, state.message)
    }

    @Test
    fun `reopening reloads stored options unless a save is running`() = test {
        val gate = store.saveGate()
        run { setCalls(true) }
        store.answer = OptionsResult.Read(Options(apps = false))
        val reads = store.reads
        run { shown() }
        assertEquals(reads, store.reads)
        assertEquals(stored.copy(calls = true), state.options)
        gate.complete(Unit)
        runCurrent()

        store.answer = OptionsResult.Read(Options(apps = false))
        run { shown() }
        assertEquals(Options(apps = false), state.options)
    }

    @Test
    fun `a change before the options load is ignored`() = test {
        val newStore = FakeStore(OptionsResult.Read(stored))
        val read = CompletableDeferred<Unit>()
        newStore.readGates += read
        val late = OptionsSetup(backgroundScope, newStore)
        runCurrent()
        assertFalse(late.state.value.loaded)
        late.setCalls(true)
        runCurrent()
        assertEquals(0, newStore.saves)
        assertFalse(late.state.value.loaded)
        read.complete(Unit)
        runCurrent()
        assertEquals(stored, late.state.value.options)
        assertTrue(late.state.value.loaded)
    }

    @Test
    fun `closing the screen does not interrupt a save`() = runTest {
        val screen = CoroutineScope(coroutineContext + Job())
        val newStore = FakeStore(OptionsResult.Read(stored))
        val gate = CompletableDeferred<Unit>()
        newStore.saveGates += gate
        val closing = OptionsSetup(screen, newStore)
        runCurrent()
        closing.setCalls(true)
        runCurrent()
        screen.cancel()
        gate.complete(Unit)
        runCurrent()
        assertEquals(listOf(stored.copy(calls = true)), newStore.saved)
    }

    @Test
    fun `an unreadable store returns the first values`() = runTest {
        val unreadable = FakeStore(OptionsResult.Unreadable)
        assertEquals(Options(), unreadable.readOrFirst())
        val readable = FakeStore(OptionsResult.Read(stored))
        assertEquals(stored, readable.readOrFirst())
    }

    private class FakeStore(var answer: OptionsResult) : OptionsStore {
        var reads = 0
        var saves = 0
        var saveResult = SaveResult.SAVED
        val saved = mutableListOf<Options>()
        val readGates = ArrayDeque<CompletableDeferred<Unit>>()
        val saveGates = ArrayDeque<CompletableDeferred<Unit>>()
        private var activeSaveGate: CompletableDeferred<Unit>? = null

        override suspend fun read(): OptionsResult {
            reads++
            readGates.removeFirstOrNull()?.await()
            return answer
        }

        override suspend fun save(options: Options): SaveResult {
            saves++
            saved += options
            val gate = saveGates.removeFirstOrNull()
            activeSaveGate = gate
            gate?.await()
            activeSaveGate = null
            if (saveResult == SaveResult.SAVED) answer = OptionsResult.Read(options)
            return saveResult
        }

        fun saveGate(): CompletableDeferred<Unit> =
            CompletableDeferred<Unit>().also { saveGates += it }

        /** Completes the save that is waiting, if any. */
        fun savingDone() {
            (activeSaveGate ?: saveGates.firstOrNull())?.complete(Unit)
        }
    }
}
