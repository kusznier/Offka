package app.kusz.offka.action

import android.app.Application
import android.app.KeyguardManager
import android.content.ActivityNotFoundException
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import app.kusz.offka.ExternalApps
import app.kusz.offka.core.port.ActionResult
import app.kusz.offka.core.port.Coordinates
import app.kusz.offka.core.port.FailureReason
import app.kusz.offka.core.port.NavigationTarget
import java.io.File
import java.util.Properties
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.w3c.dom.Element

@RunWith(RobolectricTestRunner::class)
class VelaNavigationTest {
    private val application: Application = RuntimeEnvironment.getApplication()
    private val home = NavigationTarget.Point(checkNotNull(Coordinates.of(50.0614, 21.0)))

    private fun installVela(enabled: Boolean = true) {
        val info = PackageInfo().apply {
            packageName = "app.vela"
            applicationInfo = ApplicationInfo().also {
                it.packageName = "app.vela"
                it.enabled = enabled
            }
        }
        shadowOf(application.packageManager).installPackage(info)
    }

    @Test
    fun `routes are opened in Vela by coordinates or by words`() = runTest {
        installVela()
        mapOf(
            home to "google.navigation:q=50.061400,21.000000",
            NavigationTarget.Search("Krakowa") to "google.navigation:q=Krakowa",
            NavigationTarget.Search("ul. Długą 5 & 7") to "google.navigation:q=ul.%20D%C5%82ug%C4%85%205%20%26%207",
        ).forEach { (target, uri) ->
            assertEquals(ActionResult.Started, VelaNavigation(application).navigate(target))
            val intent = assertNotNull(shadowOf(application).nextStartedActivity)
            assertEquals(Intent.ACTION_VIEW, intent.action)
            assertEquals(uri, intent.dataString)
            assertEquals("app.vela", intent.`package`)
            assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK, intent.flags)
        }
    }

    @Test
    fun `the launch does not suspend`() = runTest {
        installVela()
        val result = async(start = CoroutineStart.UNDISPATCHED) { VelaNavigation(application).navigate(home) }
        assertTrue(result.isCompleted)
    }

    /** Android does not expose `<queries>`, so this reads the merged manifest the tests run with. */
    @Test
    fun `the manifest makes the other apps visible`() {
        val config = Properties().apply {
            VelaNavigationTest::class.java.classLoader!!.getResourceAsStream("com/android/tools/test_config.properties").use(::load)
        }
        val manifest = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File(config.getProperty("android_merged_manifest")))
        val queries = manifest.getElementsByTagName("queries").item(0) as Element
        val packages = queries.getElementsByTagName("package")
        val names = (0 until packages.length).map { (packages.item(it) as Element).getAttribute("android:name") }
        assertContains(names, ExternalApps.WhatsApp.PACKAGE)
        assertContains(names, ExternalApps.Vela.PACKAGE)
        assertContains(names, ExternalApps.Marmalade.PACKAGE)
        assertContains(names, ExternalApps.ArchiveTune.PACKAGE)
        assertContains(names, ExternalApps.Aare.PACKAGE)
        // Every app with an icon.
        val actions = queries.getElementsByTagName("action")
        val launcher = (0 until actions.length).map { actions.item(it) as Element }
            .single { it.getAttribute("android:name") == Intent.ACTION_MAIN }.parentNode as Element
        val category = launcher.getElementsByTagName("category").item(0) as Element
        assertEquals(Intent.CATEGORY_LAUNCHER, category.getAttribute("android:name"))
        val permissions = manifest.getElementsByTagName("uses-permission")
        assertFalse((0 until permissions.length).any {
            (permissions.item(it) as Element).getAttribute("android:name").endsWith("QUERY_ALL_PACKAGES")
        })
    }

    @Test
    fun `a missing or disabled Vela is reported and nothing is opened`() = runTest {
        val missing = ActionResult.Failed(FailureReason.APP_MISSING)
        assertEquals(missing, VelaNavigation(application).navigate(home))
        installVela(enabled = false)
        assertEquals(missing, VelaNavigation(application).navigate(home))
        assertNull(shadowOf(application).nextStartedActivity)
    }

    @Test
    fun `behind the lock nothing is opened, and a missing Vela is still named`() = runTest {
        shadowOf(application.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(true)
        assertEquals(ActionResult.Failed(FailureReason.APP_MISSING), VelaNavigation(application).navigate(home))
        installVela()
        assertEquals(ActionResult.NeedsUnlock, VelaNavigation(application).navigate(home))
        assertNull(shadowOf(application).nextStartedActivity)
    }

    @Test
    fun `a rejected launch is reported`() = runTest {
        installVela()
        listOf(ActivityNotFoundException(), SecurityException()).forEach { rejection ->
            val context = object : ContextWrapper(application) {
                override fun startActivity(intent: Intent) = throw rejection
            }
            assertEquals(ActionResult.Failed(FailureReason.REFUSED), VelaNavigation(context).navigate(home))
        }
    }
}
