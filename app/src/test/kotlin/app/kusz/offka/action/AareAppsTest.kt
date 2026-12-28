package app.kusz.offka.action

import android.app.Application
import android.app.KeyguardManager
import android.os.Bundle
import app.kusz.offka.core.port.App
import app.kusz.offka.core.port.FailureReason
import app.kusz.offka.core.port.OpeningResult
import java.util.concurrent.CountDownLatch
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowLog

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class AareAppsTest {
    private val application: Application = RuntimeEnvironment.getApplication()
    private val hanging = CountDownLatch(1)

    @AfterTest
    fun tearDown() = hanging.countDown()

    private fun installAare(reply: () -> Bundle?): AareNavigationTest.FakeAare =
        Robolectric.buildContentProvider(AareNavigationTest.FakeAare::class.java).create("net.prototux.aare.car").get()
            .also { it.reply = reply }

    private fun result(json: String) = Bundle().apply { putString("result", json) }

    private fun open(name: String) = runBlocking { AareApps(application).open(App("app/.Main", name)) }

    private fun failed(reason: FailureReason) = OpeningResult.Failed(reason)

    @Test
    fun `AARE gets the full name, also behind the lock, and nothing opens on the phone`() {
        shadowOf(application.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(true)
        val aare = installAare { result("""{"ok": true, "result": "Mapy \"offline\" is on the car screen"}""") }
        assertFalse(AareApps(application).needsUnlock)
        assertEquals(OpeningResult.Opened("Mapy \"offline\""), open("Mapy \"offline\""))
        assertEquals("run car_open", aare.command)
        val arguments = JSONObject(aare.arguments!!)
        assertEquals(listOf("what"), arguments.keys().asSequence().toList())
        assertEquals("Mapy \"offline\"", arguments.get("what"))
        assertNull(shadowOf(application).nextStartedActivity)
    }

    @Test
    fun `another opened app is reported by its name`() {
        installAare { result("""{"ok": true, "result": "Mapy is on the car screen"}""") }
        assertEquals(OpeningResult.Opened("Mapy"), open("Mapy offline"))
    }

    @Test
    fun `an app that AARE does not offer is told apart from other refusals`() {
        installAare { result("""{"ok": false, "error": "no app called \"Vela\" in the car; apps: Mapy, CoMaps"}""") }
        assertEquals(failed(FailureReason.NOT_IN_CAR), open("Vela"))
        val replies = listOf(
            result("""{"ok": false, "error": "the car isn't connected"}"""),
            result("""{"ok": false}"""),
            result("not JSON"),
            null,
        )
        replies.forEach { reply ->
            installAare { reply }
            assertEquals(failed(FailureReason.CAR_REFUSED), open("Vela"))
        }
        installAare { throw SecurityException() }
        assertEquals(failed(FailureReason.NOT_CAR_ASSISTANT), open("Vela"))
    }

    @Test
    fun `a yes that names no app is no refusal`() {
        listOf(
            """{"ok": true}""",
            """{"ok": true, "result": "home"}""",
            """{"ok": true, "result": " is on the car screen"}""",
        ).forEach { json ->
            installAare { result(json) }
            assertEquals(OpeningResult.OpenedUnknown, open("Vela"), json)
        }
    }

    @Test
    fun `an app named like one of AARE's own screens does not open that screen`() {
        val aare = installAare { result("""{"ok": true, "result": "home"}""") }
        listOf("Home", "Dashboard", "map", "Apps", "App list", "Launcher").forEach { assertEquals(failed(FailureReason.NOT_IN_CAR), open(it), it) }
        assertNull(aare.command)
    }

    @Test
    fun `a silent AARE is given up on after 5 seconds`() = runTest {
        installAare { null.also { hanging.await() } }
        assertEquals(failed(FailureReason.CAR_SILENT), AareApps(application).open(App("app/.Main", "Vela")))
        assertEquals(5_000, currentTime)
    }

    @Test
    fun `the log holds no names`() {
        listOf(
            """{"ok": true, "result": "Vela is on the car screen"}""",
            """{"ok": false, "error": "no app called \"Vela\" in the car; apps: Vela"}""",
            "Vela",
        ).forEach { json ->
            installAare { result(json) }
            open("Vela")
        }
        val logged = ShadowLog.getLogs().filter { it.tag == "AareApps" || it.tag == "AareTools" }
        assertTrue(logged.size >= 3)
        logged.forEach { assertFalse("Vela" in it.msg + it.throwable, it.msg) }
    }
}
