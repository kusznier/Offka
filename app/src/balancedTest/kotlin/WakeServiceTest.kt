package app.kusz.offka.voice

import android.Manifest.permission.POST_NOTIFICATIONS
import android.Manifest.permission.RECORD_AUDIO
import android.content.Intent
import android.os.Looper
import app.kusz.offka.OffkaApplication
import app.kusz.offka.core.options.WakeMode
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.awaitCancellation
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = WakeServiceTest.App::class)
class WakeServiceTest {
    class App : OffkaApplication() {
        override fun onCreate() = Unit
    }

    private val app get() = RuntimeEnvironment.getApplication() as App
    private val monitor get() = app.monitoring as Monitoring
    private var passes = 0
    private var interrupted = 0

    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(5))

    private fun start(mode: WakeMode) {
        shadowOf(app).grantPermissions(RECORD_AUDIO, POST_NOTIFICATIONS)
        monitor.wakeMode = mode
        val service = Robolectric.buildService(WakeService::class.java).create().get()
        service.pass = {
            passes++
            try {
                awaitCancellation()
            } finally {
                interrupted++
            }
        }
        monitor.armWake { service.onStartCommand(Intent().putExtra("generation", it), 0, 1) }
        idle()
    }

    private fun power(connected: Boolean) {
        app.sendBroadcast(Intent(if (connected) Intent.ACTION_POWER_CONNECTED else Intent.ACTION_POWER_DISCONNECTED))
        idle()
    }

    @Test fun chargingModeWaitsUnpluggedAndUnplugInterruptsThePass() {
        start(WakeMode.CHARGING)
        assertEquals(0, passes)
        assertTrue(monitor.status.value.armed)
        power(true)
        assertEquals(1, passes)
        power(false)
        assertEquals(1, interrupted)
        assertEquals(1, passes)
        monitor.stop()
        idle()
    }

    @Test fun alwaysDoesNotWaitForChargingAndAModeChangeEndsTheWait() {
        start(WakeMode.ALWAYS)
        assertEquals(1, passes)
        monitor.stop()
        idle()
        passes = 0
        start(WakeMode.CHARGING)
        assertEquals(0, passes)
        monitor.wakeMode = WakeMode.ALWAYS
        idle()
        assertEquals(1, passes)
        monitor.stop()
        idle()
    }
}
