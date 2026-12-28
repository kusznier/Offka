package app.kusz.offka.action

import android.app.Application
import android.app.KeyguardManager
import android.content.ContentProvider
import android.content.ContentValues
import android.net.Uri
import android.os.Bundle
import android.os.DeadObjectException
import android.os.Looper
import app.kusz.offka.core.port.ActionResult
import app.kusz.offka.core.port.Coordinates
import app.kusz.offka.core.port.FailureReason
import app.kusz.offka.core.port.NavigationTarget
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowLog

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class AareNavigationTest {
    private val application: Application = RuntimeEnvironment.getApplication()
    private val home = NavigationTarget.Point(checkNotNull(Coordinates.of(50.0614, 21.0)))
    private val place = NavigationTarget.Search("Krakowa")
    private val hanging = CountDownLatch(1)

    @AfterTest
    fun tearDown() = hanging.countDown()

    private fun installAare(reply: () -> Bundle?): FakeAare =
        Robolectric.buildContentProvider(FakeAare::class.java).create("net.prototux.aare.car").get()
            .also { it.reply = reply }

    private fun result(json: String) = Bundle().apply { putString("result", json) }

    private fun navigate(target: NavigationTarget = place) =
        runBlocking { AareNavigation(application).navigate(target) }

    private fun failed(reason: FailureReason) = ActionResult.Failed(reason)

    @Test
    fun `AARE gets bare coordinates or the words, also behind the lock, and nothing opens on the phone`() {
        shadowOf(application.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(true)
        val aare = installAare { result("""{"ok": true, "message": "x"}""") }
        mapOf(
            home to "50.061400,21.000000",
            place to "Krakowa",
            NavigationTarget.Search("""ul. "Długą" 5 & 7""") to """ul. "Długą" 5 & 7""",
        ).forEach { (target, destination) ->
            assertEquals(ActionResult.Started, navigate(target))
            assertEquals("run car_navigate", aare.command)
            val arguments = JSONObject(aare.arguments!!)
            assertEquals(listOf("destination"), arguments.keys().asSequence().toList())
            assertEquals(destination, arguments.get("destination"))
        }
        assertFalse(aare.onMainThread)
        assertNull(shadowOf(application).nextStartedActivity)
    }

    @Test
    fun `anything but a clear yes is a refusal`() {
        val replies = listOf(
            result("""{"ok": false, "error": "x"}"""),
            result("{}"),
            result("""{"ok": "true"}"""),
            result("[]"),
            result("not JSON"),
            Bundle(),
            null,
        )
        replies.forEach { reply ->
            installAare { reply }
            assertEquals(failed(FailureReason.CAR_REFUSED), navigate())
        }
        installAare { throw IllegalStateException() }
        assertEquals(failed(FailureReason.CAR_REFUSED), navigate())
    }

    @Test
    fun `a missing AARE is a refusal`() {
        assertEquals(failed(FailureReason.CAR_REFUSED), navigate())
    }

    @Test
    fun `an AARE that dies during the call is a refusal`() {
        installAare { throw DeadObjectException() }
        assertEquals(failed(FailureReason.CAR_REFUSED), navigate())
        assertTrue(ShadowLog.getLogs().any { it.msg == "AARE could not be used: DeadObjectException" })
    }

    @Test
    fun `not being AARE's assistant is told apart`() {
        installAare { throw SecurityException() }
        assertEquals(failed(FailureReason.NOT_CAR_ASSISTANT), navigate())
    }

    @Test
    fun `a silent AARE is given up on after 5 seconds`() = runTest {
        installAare { null.also { hanging.await() } }
        assertEquals(failed(FailureReason.CAR_SILENT), AareNavigation(application).navigate(place))
        assertEquals(5_000, currentTime)
    }

    @Test
    fun `a silent AARE neither blocks the caller nor delays a cancel`() = runBlocking {
        val called = CountDownLatch(1)
        installAare {
            called.countDown()
            hanging.await()
            null
        }
        val navigation = async(start = CoroutineStart.UNDISPATCHED) { AareNavigation(application).navigate(place) }
        // Reached only because the call does not hold this thread.
        assertTrue(called.await(5, TimeUnit.SECONDS))
        assertTrue(navigation.isActive)
        navigation.cancel()
        withTimeout(1_000) { navigation.join() }
    }

    @Test
    fun `the log holds neither the destination nor AARE's reply`() {
        listOf("""{"ok": true, "message": "secret"}""", "secret").forEach { json ->
            installAare { result(json) }
            navigate()
            navigate(home)
        }
        listOf(
            IllegalStateException("Krakowa secret"),
            SecurityException("Krakowa secret"),
            DeadObjectException("Krakowa secret"),
        ).forEach { failure ->
            installAare { throw failure }
            navigate()
        }
        val logged = ShadowLog.getLogs().filter { it.tag == "AareNavigation" || it.tag == "AareTools" }
        assertEquals(setOf("AareNavigation", "AareTools"), logged.map { it.tag }.toSet())
        logged.forEach { entry ->
            val text = entry.msg + entry.throwable
            listOf("Krakowa", "50.06", "secret").forEach { assertFalse(it in text, text) }
        }
    }

    class FakeAare : ContentProvider() {
        var reply: () -> Bundle? = { null }
        var command: String? = null
        var arguments: String? = null
        var onMainThread = false

        override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
            command = "$method $arg"
            arguments = extras?.getString("args")
            onMainThread = Looper.myLooper() == Looper.getMainLooper()
            return reply()
        }

        override fun onCreate() = true

        override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?) = null

        override fun getType(uri: Uri) = null

        override fun insert(uri: Uri, values: ContentValues?) = null

        override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0

        override fun update(uri: Uri, values: ContentValues?, s: String?, a: Array<String>?) = 0
    }
}
