package app.kusz.offka.action

import android.app.Application
import android.app.KeyguardManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import app.kusz.offka.core.port.App
import app.kusz.offka.core.port.FailureReason
import app.kusz.offka.core.port.OpeningResult
import java.util.concurrent.CountDownLatch
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowLog

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class SystemAppsTest {
    private val application: Application = RuntimeEnvironment.getApplication()
    private val spotify = App("com.spotify/com.spotify.Main", "Spotify")

    private fun install(app: App, category: String = Intent.CATEGORY_LAUNCHER) {
        val component = ComponentName.unflattenFromString(app.id)!!
        val info = ActivityInfo().apply {
            packageName = component.packageName
            name = component.className
            nonLocalizedLabel = app.name
        }
        shadowOf(application.packageManager).run {
            addOrUpdateActivity(info)
            addIntentFilterForActivity(component, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(category) })
        }
    }

    private fun read() = runBlocking { SystemApps(application).read() }

    @Test
    fun `only apps with an icon are read, under its name and without OFFKA`() {
        install(spotify)
        install(App("com.maps/com.maps.Main", " Mapy "))
        install(App("com.maps/com.maps.Second", "Mapy"))
        install(App("com.maps/com.maps.Offline", "Mapy offline"))
        install(App("com.hidden/com.hidden.Main", "Hidden"), Intent.CATEGORY_DEFAULT)
        val read = assertNotNull(read())
        assertEquals(listOf("Mapy", "Mapy offline", "Spotify"), read.map { it.name }.sorted())
        assertTrue(spotify in read)
        assertFalse(read.any { application.packageName in it.id })
    }

    @Test
    fun `an app without a name goes by its package`() {
        install(App("com.nameless/com.nameless.Main", " "))
        val apps = SystemApps(application) { " " }
        assertEquals(listOf("com.nameless"), runBlocking { apps.read() }?.map { it.name })
    }

    @Test
    fun `apps of one name from different packages both stay`() {
        install(App("com.one/com.one.Main", "Zegar"))
        install(App("com.two/com.two.Main", "Zegar"))
        assertEquals(setOf("com.one/com.one.Main", "com.two/com.two.Main"), read()?.map { it.id }?.toSet())
    }

    @Test
    fun `an app whose name cannot be loaded is left out alone`() {
        install(spotify)
        install(App("com.broken/com.broken.Main", "Broken"))
        val apps = SystemApps(application) { app ->
            check(app.packageName != "com.broken") { "Broken" }
            app.loadLabel(application.packageManager)
        }
        assertEquals(listOf(spotify), runBlocking { apps.read() })
        assertTrue(ShadowLog.getLogs().any { it.msg == "The name of an app could not be read: IllegalStateException" })
    }

    /** Virtual time does not reach the thread that hangs, and need not. */
    @Test
    fun `a package manager that hangs is given up on after 5 seconds`() = runTest {
        val hanging = CountDownLatch(1)
        val context = object : ContextWrapper(application) {
            override fun getPackageManager(): PackageManager {
                hanging.await()
                return super.getPackageManager()
            }
        }
        try {
            assertNull(SystemApps(context).read())
            assertEquals(5_000, currentTime)
        } finally {
            hanging.countDown()
        }
    }

    @Test
    fun `apps that cannot be read are reported`() {
        val context = object : ContextWrapper(application) {
            override fun getPackageManager(): PackageManager = throw IllegalStateException()
        }
        assertNull(runBlocking { SystemApps(context).read() })
    }

    @Test
    fun `an app is opened as from the list of apps, without suspending`() = runBlocking {
        val result = async(start = CoroutineStart.UNDISPATCHED) { SystemApps(application).open(spotify) }
        assertTrue(result.isCompleted)
        assertEquals(OpeningResult.Opened("Spotify"), result.await())
        val intent = assertNotNull(shadowOf(application).nextStartedActivity)
        assertEquals(Intent.ACTION_MAIN, intent.action)
        assertEquals(setOf(Intent.CATEGORY_LAUNCHER), intent.categories)
        assertEquals(spotify.id, intent.component?.flattenToString())
        assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED, intent.flags)
    }

    @Test
    fun `behind the lock nothing is opened`() = runBlocking {
        val apps = SystemApps(application)
        assertFalse(apps.needsUnlock)
        shadowOf(application.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(true)
        assertTrue(apps.needsUnlock)
        assertEquals(OpeningResult.NeedsUnlock, apps.open(spotify))
        assertNull(shadowOf(application).nextStartedActivity)
    }

    @Test
    fun `a rejected launch is reported`() = runBlocking {
        listOf(ActivityNotFoundException("Spotify"), SecurityException("Spotify")).forEach { rejection ->
            val context = object : ContextWrapper(application) {
                override fun startActivity(intent: Intent) = throw rejection
            }
            assertEquals(OpeningResult.Failed(FailureReason.REFUSED), SystemApps(context).open(spotify))
        }
    }

    @Test
    fun `the log holds counts and no names`() {
        install(spotify)
        read()
        runBlocking { SystemApps(application).open(spotify) }
        val logged = ShadowLog.getLogs().filter { it.tag == "SystemApps" }.map { it.msg }
        assertEquals(2, logged.size)
        assertTrue(logged.first().startsWith("Apps: 1 in "), logged.first())
        logged.forEach { assertFalse("spotify" in it.lowercase(), it) }
    }
}
