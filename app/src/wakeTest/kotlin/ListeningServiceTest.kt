package app.kusz.offka.voice

import android.Manifest.permission.POST_NOTIFICATIONS
import android.Manifest.permission.RECORD_AUDIO
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import app.kusz.offka.OffkaApplication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = ListeningServiceTest.App::class)
class ListeningServiceTest {
    class App : OffkaApplication() {
        override fun onCreate() = Unit
    }

    @Test fun notificationStopCancelsOnlyItsOwnGeneration() {
        val monitor = (RuntimeEnvironment.getApplication() as App).monitoring as Monitoring
        val service = Robolectric.buildService(ListeningService::class.java).create()
        val worker = kotlinx.coroutines.Job()
        monitor.arm { token ->
            monitor.attach(token, worker)
            fun stop(id: String) = service.get().onStartCommand(Intent("stop").putExtra("generation", id), 0, 2)
            stop("old")
            assertTrue(worker.isActive)
            stop(token)
            assertTrue(worker.isCancelled)
            assertFalse(monitor.status.value.armed)
        }
        service.destroy()
    }

    @Test fun deniedPermissionsNeverPromoteOrLeaveAnArmedGeneration() {
        val app = RuntimeEnvironment.getApplication() as App
        val monitor = app.monitoring as Monitoring
        val service = Robolectric.buildService(ListeningService::class.java).create()
        val manager = app.getSystemService(NotificationManager::class.java)
        for (missing in listOf(RECORD_AUDIO, POST_NOTIFICATIONS)) {
            shadowOf(app).grantPermissions(RECORD_AUDIO, POST_NOTIFICATIONS)
            shadowOf(app).denyPermissions(missing)
            monitor.arm { token ->
                val intent = Intent().putExtra("generation", token)
                assertEquals(Service.START_NOT_STICKY, service.get().onStartCommand(intent, 0, 1))
            }
            assertFalse(monitor.status.value.armed)
            assertTrue(manager.activeNotifications.isEmpty())
        }
        service.destroy()
    }

    @Test fun stopBeforeDeliveryRejectsPendingForegroundStart() {
        val app = RuntimeEnvironment.getApplication() as App
        val monitor = app.monitoring as Monitoring
        val service = Robolectric.buildService(ListeningService::class.java).create()
        shadowOf(app).grantPermissions(RECORD_AUDIO, POST_NOTIFICATIONS)
        monitor.arm { token ->
            monitor.stop()
            service.get().onStartCommand(Intent().putExtra("generation", token), 0, 1)
        }
        assertTrue(app.getSystemService(NotificationManager::class.java).activeNotifications.isEmpty())
        assertFalse(monitor.status.value.armed)
        service.destroy()
    }
}
