package app.kusz.offka.surface

import android.Manifest
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import app.kusz.offka.OffkaApplication
import app.kusz.offka.core.home.HomeText
import app.kusz.offka.core.port.Coordinates
import app.kusz.offka.core.port.CurrentLocation
import app.kusz.offka.core.port.HomeResult
import app.kusz.offka.core.port.HomeStore
import app.kusz.offka.core.port.LocationResult
import app.kusz.offka.core.port.SaveResult
import app.kusz.offka.core.turn.TurnMachine
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.awaitCancellation
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/** [HomeApplication] has no usable TurnMachine, so starting a Session would fail each test. */
@RunWith(RobolectricTestRunner::class)
@Config(application = HomeActivityTest.HomeApplication::class)
class HomeActivityTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val application = RuntimeEnvironment.getApplication() as HomeApplication
    private val place = checkNotNull(Coordinates.of(52.1, 21.0))
    private lateinit var controller: ActivityController<HomeActivity>

    private fun open(intent: Intent = Intent()) {
        controller = Robolectric.buildActivity(HomeActivity::class.java, intent).setup()
    }

    private fun share(text: CharSequence) =
        Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)

    private fun tap(text: String) {
        compose.onNodeWithText(text).performScrollTo().performClick()
        compose.waitForIdle()
    }

    @AfterTest
    fun tearDown() {
        controller.close()
    }

    @Test
    fun `other apps can share text to this screen`() {
        open()
        val intent = share("x").setPackage(application.packageName)
        val found = application.packageManager.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
        val activity = found.single().activityInfo
        assertEquals(HomeActivity::class.java.name, activity.name)
        assertTrue(activity.exported)
        assertEquals(ActivityInfo.LAUNCH_SINGLE_TASK, activity.launchMode)
    }

    @Test
    fun `a place shared to the open screen is asked about`() {
        open(share("geo:50.0614,19.9366"))
        controller.newIntent(share("geo:52.1,21.0"))
        compose.onNodeWithText("Zapisać to miejsce jako dom? 52.100000, 21.000000").assertExists()
        tap(HomeText.ACCEPT_OFFER)
        assertEquals(HomeResult.Saved(place), application.home)
    }

    @Test
    fun `a shared pin is saved after the user confirms, and not asked about again after a rotation`() {
        open(share("Dom\ngeo:52.1,21.0?q=52.1,21.0(Dom)"))
        controller.recreate()
        assertEquals(HomeResult.NotSaved, application.home)
        tap(HomeText.ACCEPT_OFFER)
        assertEquals(HomeResult.Saved(place), application.home)
        controller.recreate()
        compose.onNodeWithText(HomeText.ACCEPT_OFFER).assertDoesNotExist()
        compose.onNodeWithText("Dom zapisany.").assertExists()
    }

    @Test
    fun `a shared pin can be declined`() {
        open(share("geo:52.1,21.0"))
        tap(HomeText.DECLINE_OFFER)
        compose.onNodeWithText(HomeText.SAVE_COORDINATES).assertExists()
        assertEquals(HomeResult.NotSaved, application.home)
    }

    @Test
    fun `pasted coordinates are saved, and an empty field cannot be`() {
        open()
        compose.onNodeWithText(HomeText.SAVE_COORDINATES).assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performScrollTo().performTextInput("52,1 21,0")
        tap(HomeText.SAVE_COORDINATES)
        assertEquals(HomeResult.Saved(place), application.home)
    }

    @Test
    fun `the first use of the location asks for the precise one, and any answer leads to a result`() {
        application.location = LocationResult.ApproximateOnly
        open()
        tap(HomeText.SAVE_CURRENT_LOCATION)
        val request = shadowOf(controller.get()).lastRequestedPermission
        assertEquals(
            setOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
            request.requestedPermissions.toSet(),
        )
        controller.get().onRequestPermissionsResult(
            request.requestCode,
            request.requestedPermissions,
            IntArray(2) { PackageManager.PERMISSION_DENIED },
        )
        assertEquals(HomeResult.NotSaved, application.home)

        // The permission request itself was also a started activity.
        shadowOf(controller.get()).clearNextStartedActivities()
        tap(HomeText.OPEN_APP_SETTINGS)
        val settings = shadowOf(controller.get()).nextStartedActivity
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, settings.action)
        assertEquals("package:${application.packageName}", settings.dataString)
    }

    @Test
    fun `the search keeps the screen on and survives a rotation, but not leaving`() {
        shadowOf(application).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        application.location = null
        open()
        compose.waitForIdle()
        assertFalse(controller.get().window.decorView.keepsScreenOn())
        tap(HomeText.SAVE_CURRENT_LOCATION)
        assertTrue(controller.get().window.decorView.keepsScreenOn())
        controller.recreate()
        compose.onNodeWithText("Ustalam lokalizację…").assertExists()
        assertTrue(application.locating)
        controller.pause().stop()
        assertEquals(false, application.locating)
    }

    class HomeApplication : OffkaApplication() {
        var home: HomeResult = HomeResult.NotSaved

        /** Null searches forever. */
        var location: LocationResult? = LocationResult.NoFix
        var locating = false

        override val turnMachine: TurnMachine get() = error("The home screen never touches Sessions")

        override val homeStore = object : HomeStore {
            override suspend fun read() = home

            override suspend fun save(home: Coordinates): SaveResult {
                this@HomeApplication.home = HomeResult.Saved(home)
                return SaveResult.SAVED
            }
        }

        override val currentLocation = object : CurrentLocation {
            override suspend fun locate(): LocationResult {
                locating = true
                try {
                    return location ?: awaitCancellation()
                } finally {
                    locating = false
                }
            }
        }
    }
}
