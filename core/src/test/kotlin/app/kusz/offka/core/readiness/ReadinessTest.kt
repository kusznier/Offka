package app.kusz.offka.core.readiness

import app.kusz.offka.core.port.CheckResult
import app.kusz.offka.core.port.Coordinates
import app.kusz.offka.core.port.HomeResult
import app.kusz.offka.core.port.HomeStore
import app.kusz.offka.core.port.ReadinessCheck
import app.kusz.offka.core.port.ReadinessItem
import app.kusz.offka.core.port.SaveResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext

@OptIn(ExperimentalCoroutinesApi::class)
class ReadinessTest {
    private val voice = FakeCheck()
    private val aare = FakeCheck()
    private lateinit var readiness: Readiness
    private val results get() = readiness.state.value.results

    private fun test(body: suspend TestScope.() -> Unit) = runTest {
        readiness = Readiness(backgroundScope, mapOf(ReadinessItem.VOICE to voice, ReadinessItem.AARE to aare))
        body()
    }

    private fun TestScope.show() {
        readiness.shown()
        runCurrent()
    }

    private fun TestScope.answer(check: FakeCheck, call: Int, result: CheckResult) {
        check.calls[call].complete(result)
        runCurrent()
    }

    @Test
    fun `nothing is checked before the screen is shown`() = test {
        runCurrent()
        assertTrue(voice.calls.isEmpty())
        assertEquals(setOf(ReadinessItem.VOICE, ReadinessItem.AARE), results.keys)
        assertTrue(readiness.state.value.lines.all { it.text == "Sprawdzam…" && it.fix == null })
    }

    @Test
    fun `an item without an answer does not hold up the others`() = test {
        show()
        answer(aare, 0, CheckResult.READY)
        assertEquals(CheckResult.READY, results[ReadinessItem.AARE])
        assertNull(results[ReadinessItem.VOICE])
    }

    @Test
    fun `showing the screen again checks again and keeps the earlier results until then`() = test {
        show()
        answer(voice, 0, CheckResult.NOT_SET_UP)
        answer(aare, 0, CheckResult.READY)
        readiness.hidden()
        show()
        assertEquals(CheckResult.NOT_SET_UP, results[ReadinessItem.VOICE])
        assertEquals(CheckResult.READY, results[ReadinessItem.AARE])
        answer(voice, 1, CheckResult.READY)
        assertEquals(CheckResult.READY, results[ReadinessItem.VOICE])
    }

    @Test
    fun `an outdated result is dropped, even from a check that ends later`() = test {
        show()
        show()
        answer(voice, 1, CheckResult.READY)
        answer(voice, 0, CheckResult.NOT_SET_UP)
        assertEquals(CheckResult.READY, results[ReadinessItem.VOICE])
    }

    @Test
    fun `nothing changes once the screen is hidden`() = test {
        show()
        readiness.hidden()
        answer(voice, 0, CheckResult.READY)
        assertNull(results[ReadinessItem.VOICE])
    }

    @Test
    fun `refresh does nothing while the screen is hidden`() = test {
        readiness.refresh()
        runCurrent()
        assertTrue(voice.calls.isEmpty())
        assertTrue(aare.calls.isEmpty())
        show()
        answer(voice, 0, CheckResult.READY)
        readiness.hidden()
        readiness.refresh()
        readiness.refresh()
        runCurrent()
        assertEquals(1, voice.calls.size)
        assertEquals(1, aare.calls.size)
        assertEquals(CheckResult.READY, results[ReadinessItem.VOICE])
    }

    @Test
    fun `refresh checks again after the screen is shown or resumed`() = test {
        readiness.refresh()
        runCurrent()
        assertTrue(voice.calls.isEmpty())
        show()
        answer(voice, 0, CheckResult.NOT_SET_UP)
        readiness.refresh()
        runCurrent()
        assertEquals(2, voice.calls.size)
        answer(voice, 1, CheckResult.READY)
        assertEquals(CheckResult.READY, results[ReadinessItem.VOICE])

        readiness.hidden()
        readiness.refresh()
        runCurrent()
        assertEquals(2, voice.calls.size)
        show()
        assertEquals(3, voice.calls.size)
        answer(voice, 2, CheckResult.NOT_SET_UP)
        assertEquals(CheckResult.NOT_SET_UP, results[ReadinessItem.VOICE])
    }

    @Test
    fun `home is ready only when it can be read`() = runTest {
        val home = HomeResult.Saved(checkNotNull(Coordinates.of(52.1, 21.0)))
        mapOf(
            home to CheckResult.READY,
            HomeResult.NotSaved to CheckResult.NOT_SET_UP,
            HomeResult.Unreadable to CheckResult.NOT_SET_UP,
        ).forEach { (stored, result) -> assertEquals(result, homeCheck(Store(stored)).check()) }
    }

    /** Answers when told to, and like a slow app does not notice a cancel. */
    private class FakeCheck : ReadinessCheck {
        val calls = mutableListOf<CompletableDeferred<CheckResult>>()

        override suspend fun check(): CheckResult {
            val call = CompletableDeferred<CheckResult>().also { calls += it }
            return withContext(NonCancellable) { call.await() }
        }
    }

    private class Store(private val home: HomeResult) : HomeStore {
        override suspend fun read() = home

        override suspend fun save(home: Coordinates): SaveResult = error("A check changes nothing")
    }
}
