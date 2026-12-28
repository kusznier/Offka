package app.kusz.offka.action

import android.app.Application
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.os.Bundle
import android.os.DeadObjectException
import app.kusz.offka.FakeOptionsStore
import app.kusz.offka.core.port.CheckResult
import app.kusz.offka.core.port.ReadinessCheck
import app.kusz.offka.surface.AppsCheck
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
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowLog

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ActionChecksTest {
    private val application: Application = RuntimeEnvironment.getApplication()
    private val options = FakeOptionsStore()
    private val hanging = CountDownLatch(1)

    @AfterTest
    fun tearDown() = hanging.countDown()

    private fun install(name: String, isEnabled: Boolean = true) {
        val info = PackageInfo().apply {
            packageName = name
            applicationInfo = ApplicationInfo().apply {
                packageName = name
                enabled = isEnabled
            }
        }
        shadowOf(application.packageManager).installPackage(info)
    }

    private fun installAare(reply: () -> Bundle?): AareNavigationTest.FakeAare {
        install("net.prototux.aare")
        return Robolectric.buildContentProvider(AareNavigationTest.FakeAare::class.java)
            .create("net.prototux.aare.car").get().also { it.reply = reply }
    }

    private fun result(check: ReadinessCheck) = runBlocking { check.check() }

    @Test
    fun `a missing or disabled app is missing`() {
        mapOf(
            "app.vela" to VelaCheck(application),
            "moe.rukamori.archivetune" to ArchiveTuneCheck(application, options),
            "net.prototux.aare" to AareCheck(application),
        ).forEach { (name, check) ->
            assertEquals(CheckResult.APP_MISSING, result(check))
            install(name, isEnabled = false)
            assertEquals(CheckResult.APP_MISSING, result(check))
        }
    }

    @Test
    fun `an installed Vela or ArchiveTune is ready`() {
        install("app.vela")
        assertEquals(CheckResult.READY, result(VelaCheck(application)))
        install("moe.rukamori.archivetune")
        assertEquals(CheckResult.READY, result(ArchiveTuneCheck(application, options)))
    }

    @Test
    fun `with music turned off ArchiveTune is off, installed or not`() {
        options.options = options.options.copy(musicAndPlayback = false)
        assertEquals(CheckResult.OFF, result(ArchiveTuneCheck(application, options)))
        install("moe.rukamori.archivetune")
        assertEquals(CheckResult.OFF, result(ArchiveTuneCheck(application, options)))
    }

    @Test
    fun `the item for opening apps follows its switch`() {
        assertEquals(CheckResult.READY, result(AppsCheck(options)))
        options.options = options.options.copy(apps = false)
        assertEquals(CheckResult.OFF, result(AppsCheck(options)))
    }

    @Test
    fun `AARE is only asked for its tools, and any answer means OFFKA is its assistant`() {
        val aare = installAare { Bundle() }
        assertEquals(CheckResult.READY, result(AareCheck(application)))
        assertEquals("tools null", aare.command)
        assertNull(aare.arguments)
        assertFalse(aare.onMainThread)
        assertNull(shadowOf(application).nextStartedActivity)
    }

    @Test
    fun `an AARE that refuses OFFKA has another assistant`() {
        installAare { throw SecurityException() }
        assertEquals(CheckResult.NOT_SET_UP, result(AareCheck(application)))
    }

    @Test
    fun `an AARE that fails is not checked`() {
        install("net.prototux.aare")
        assertEquals(CheckResult.NOT_CHECKED, result(AareCheck(application)), "without its provider")
        listOf(
            { null },
            { throw DeadObjectException("secret") },
            { throw IllegalStateException("secret") },
        ).forEach { reply ->
            installAare(reply)
            assertEquals(CheckResult.NOT_CHECKED, result(AareCheck(application)))
        }
        val logged = ShadowLog.getLogs().filter { it.tag == "AareCheck" }
        assertTrue(logged.isNotEmpty())
        logged.forEach { assertFalse("secret" in it.msg + it.throwable) }
    }

    @Test
    fun `a silent AARE is given up on after 5 seconds`() = runTest {
        installAare { null.also { hanging.await() } }
        assertEquals(CheckResult.NOT_CHECKED, AareCheck(application).check())
        assertEquals(5_000, currentTime)
    }
}
