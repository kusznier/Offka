package app.kusz.offka.surface

import android.Manifest
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.content.pm.SigningInfo
import androidx.car.app.AppManager
import androidx.car.app.CarAppService
import androidx.car.app.HostInfo
import androidx.car.app.Session
import androidx.car.app.SessionInfo
import androidx.car.app.model.MessageTemplate
import androidx.car.app.testing.SessionController
import androidx.car.app.testing.TestAppManager
import androidx.car.app.testing.TestCarContext
import androidx.lifecycle.Lifecycle
import app.kusz.offka.ExternalApps
import app.kusz.offka.core.interpret.Destination
import app.kusz.offka.core.port.ActionResult
import app.kusz.offka.core.port.FailureReason
import app.kusz.offka.core.port.Navigation
import app.kusz.offka.core.port.NavigationTarget
import app.kusz.offka.core.port.RecognitionResult
import app.kusz.offka.core.port.SpeechResult
import app.kusz.offka.core.turn.Answer
import app.kusz.offka.core.turn.Screen
import app.kusz.offka.core.turn.TurnEvent
import app.kusz.offka.core.turn.TurnState
import app.kusz.offka.core.turn.text
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(application = MainActivityTest.SilentApplication::class)
class OffkaCarAppServiceTest {
    private val application = RuntimeEnvironment.getApplication() as MainActivityTest.SilentApplication
    private val machine get() = application.turnMachine
    private val service = Robolectric.buildService(OffkaCarAppService::class.java).create().get()
    private lateinit var car: TestCarContext
    private lateinit var session: Session
    private lateinit var controller: SessionController

    private val state: TurnState
        get() {
            ShadowLooper.idleMainLooper()
            return machine.state.value
        }

    /** What AARE last got, after the changes so far. */
    private val template: MessageTemplate
        get() {
            ShadowLooper.idleMainLooper()
            val manager = car.getCarService(AppManager::class.java) as TestAppManager
            return assertIs<MessageTemplate>(manager.templatesReturned.last().second)
        }

    /** AARE binds OFFKA and delivers [intent], but does not show it yet. */
    private fun connect(intent: Intent = Intent(CarAppService.SERVICE_INTERFACE)) {
        car = TestCarContext.createCarContext(application)
        session = service.onCreateSession(SessionInfo.DEFAULT_SESSION_INFO)
        controller = SessionController(session, car, intent)
        moveTo(Lifecycle.State.CREATED)
    }

    private fun show() = moveTo(Lifecycle.State.RESUMED)

    private fun leave() = moveTo(Lifecycle.State.CREATED)

    private fun disconnect() {
        car.lifecycleOwner.registry.currentState = Lifecycle.State.DESTROYED
    }

    /** The controller alone would only create the screen and never show it. */
    private fun moveTo(state: Lifecycle.State) {
        car.lifecycleOwner.registry.currentState = state
        controller.moveToState(state)
    }

    private fun press() = session.onNewIntent(Intent(Intent.ACTION_VOICE_COMMAND))

    private fun stop() = car.onBackPressedDispatcher.onBackPressed()

    @Test
    fun `the first press starts one Session, which being shown does not end or repeat`() {
        connect(Intent(Intent.ACTION_VOICE_COMMAND))
        val started = assertIs<TurnState.InSession>(state)
        assertEquals(Screen.CAR, started.screen)
        show()
        assertEquals(started, state)
        assertEquals(1, application.focusRequests)
    }

    @Test
    fun `a later press starts a Session whether it comes before or after the screen is shown`() {
        connect()
        press()
        val first = assertIs<TurnState.InSession>(state)
        show()
        assertEquals(first, state)
        leave()
        assertEquals(TurnState.Idle, state)

        press()
        val second = assertIs<TurnState.InSession>(state)
        show()
        assertEquals(second, state)
        press()
        assertEquals(TurnState.Ended(Answer.Cancelled, screen = Screen.CAR), state)
        press()
        assertIs<TurnState.InSession>(state)
    }

    @Test
    fun `a press that ended a Session of the phone does not start another when the bar appears`() {
        connect()
        machine.send(TurnEvent.Listen(Screen.MAIN))
        press()
        show()
        assertEquals(TurnState.Ended(Answer.Cancelled), state)
    }

    @Test
    fun `opened from the list of apps it listens, each time anew`() {
        connect()
        assertEquals(TurnState.Idle, state)
        show()
        val first = assertIs<TurnState.InSession>(state)
        leave()
        show()
        assertNotEquals(first.id, assertIs<TurnState.InSession>(state).id)
    }

    @Test
    fun `the stop control ends the Session, also before the bar is shown, and closes nothing`() {
        connect(Intent(Intent.ACTION_VOICE_COMMAND))
        stop()
        assertEquals(TurnState.Ended(Answer.Cancelled, screen = Screen.CAR), state)
        show()
        press()
        assertIs<TurnState.InSession>(state)
        stop()
        assertEquals(TurnState.Ended(Answer.Cancelled, screen = Screen.CAR), state)
        stop()
        assertFalse(car.hasCalledFinishCarApp())
    }

    /** AARE keeps the screen started meanwhile, but may pause it and tell the new size. */
    @Test
    fun `opening the bar full screen leaves the Session running`() {
        connect(Intent(Intent.ACTION_VOICE_COMMAND))
        show()
        val running = assertIs<TurnState.InSession>(state)
        moveTo(Lifecycle.State.STARTED)
        session.onCarConfigurationChanged(car.resources.configuration)
        show()
        assertEquals(running, state)
        assertEquals(1, application.focusRequests)
        assertTrue(template.isLoading)
    }

    @Test
    fun `losing the car ends the Session, even one that was never shown, and frees the car`() {
        listOf(false, true).forEach { shown ->
            connect(Intent(Intent.ACTION_VOICE_COMMAND))
            if (shown) show()
            assertIs<TurnState.InSession>(state)
            assertSame(session.carContext, application.carContext)
            disconnect()
            assertEquals(TurnState.Idle, state)
            assertNull(application.carContext)
        }
    }

    @Test
    fun `the car's screen shows the state, busy until the answer has been spoken`() {
        connect(Intent(Intent.ACTION_VOICE_COMMAND))
        show()
        assertTrue(template.isLoading)
        assertContains(template.message.toString(), "Przygotowuję")
        stop()
        assertFalse(template.isLoading)

        application.heard = RecognitionResult.Recognized("Nawiguj do Krakowa")
        press()
        assertTrue(template.isLoading)
        assertContains(template.message.toString(), ROUTE.text)
        // Leaving alone would let the answer finish.
        stop()
        leave()
        application.spoken = SpeechResult.Spoken
        press()
        show()
        assertFalse(template.isLoading)
        assertContains(template.message.toString(), ROUTE.text)
        assertContains(template.message.toString(), "Usłyszano: Nawiguj do Krakowa")
    }

    @Test
    fun `nothing is opened on the phone`() {
        application.heard = RecognitionResult.Recognized("Nawiguj do Krakowa")
        application.spoken = SpeechResult.Spoken
        connect(Intent(Intent.ACTION_VOICE_COMMAND))
        show()
        assertIs<TurnState.Ended>(state)
        assertNull(shadowOf(application).nextStartedActivity)
        assertEquals(emptyList(), car.startCarAppIntents)
    }

    @Test
    fun `the bar closes only after the answer about a route was spoken`() {
        application.heard = RecognitionResult.Recognized("Nawiguj do Krakowa")
        connect(Intent(Intent.ACTION_VOICE_COMMAND))
        show()
        assertIs<TurnState.InSession>(state)
        assertFalse(car.hasCalledFinishCarApp())
        disconnect()

        application.spoken = SpeechResult.VoiceMissing
        connect(Intent(Intent.ACTION_VOICE_COMMAND))
        show()
        assertIs<TurnState.Ended>(state)
        assertFalse(car.hasCalledFinishCarApp())
        disconnect()

        application.spoken = SpeechResult.Spoken
        connect(Intent(Intent.ACTION_VOICE_COMMAND))
        show()
        assertEquals(ROUTE, assertIs<TurnState.Ended>(state).answer)
        assertTrue(car.hasCalledFinishCarApp())
        disconnect()

        // The next connection listens again and is not closed by the old answer.
        application.spoken = null
        connect(Intent(Intent.ACTION_VOICE_COMMAND))
        show()
        assertIs<TurnState.InSession>(state)
        assertFalse(car.hasCalledFinishCarApp())
    }

    @Test
    fun `the bar stays after a failure`() {
        application.heard = RecognitionResult.Recognized("Nawiguj do Krakowa")
        application.spoken = SpeechResult.Spoken
        application.fakeCarNavigation = object : Navigation {
            override suspend fun navigate(target: NavigationTarget) = ActionResult.Failed(FailureReason.CAR_REFUSED)
        }
        connect(Intent(Intent.ACTION_VOICE_COMMAND))
        show()
        assertIs<TurnState.Ended>(state)
        assertFalse(car.hasCalledFinishCarApp())
    }

    private fun installHost(name: String, uid: Int, permissionFlags: Int?) {
        val signing = Shadow.newInstanceOf(SigningInfo::class.java)
        shadowOf(signing).setSignatures(arrayOf(Signature("abcd")))
        shadowOf(application.packageManager).installPackage(
            PackageInfo().apply {
                packageName = name
                applicationInfo = ApplicationInfo().apply {
                    packageName = name
                    this.uid = uid
                }
                signingInfo = signing
                requestedPermissions = permissionFlags?.let { arrayOf("android.car.permission.TEMPLATE_RENDERER") }
                requestedPermissionsFlags = permissionFlags?.let { intArrayOf(it) }
            },
        )
    }

    @Test
    fun `only a host with the permission for car apps is accepted`() {
        installHost(ExternalApps.Aare.PACKAGE, 10_101, PackageInfo.REQUESTED_PERMISSION_GRANTED)
        installHost("app.denied", 10_102, 0)
        installHost("com.google.android.projection.gearhead", 10_103, null)
        val validator = service.createHostValidator()
        assertTrue(validator.isValidHost(HostInfo(ExternalApps.Aare.PACKAGE, 10_101)))
        assertFalse(validator.isValidHost(HostInfo("app.denied", 10_102)))
        assertFalse(validator.isValidHost(HostInfo("com.google.android.projection.gearhead", 10_103)))
        assertFalse(validator.isValidHost(HostInfo("app.unknown", 10_104)))
    }

    @Test
    fun `the manifest offers the car app to AARE and declares only the needed permissions`() {
        val manager = application.packageManager
        val found = manager.queryIntentServices(
            Intent(CarAppService.SERVICE_INTERFACE),
            PackageManager.ResolveInfoFlags.of(PackageManager.GET_RESOLVED_FILTER.toLong()),
        ).single()
        assertEquals(OffkaCarAppService::class.java.name, found.serviceInfo.name)
        assertTrue(found.serviceInfo.exported)
        assertFalse(found.filter.hasCategory(CarAppService.CATEGORY_NAVIGATION_APP))

        val info = manager.getPackageInfo(
            application.packageName,
            PackageManager.PackageInfoFlags.of(
                (PackageManager.GET_PERMISSIONS or PackageManager.GET_META_DATA).toLong(),
            ),
        )
        assertEquals(5, info.applicationInfo?.metaData?.getInt("androidx.car.app.minCarApiLevel"))
        assertEquals(
            setOf(
                Manifest.permission.RECORD_AUDIO,
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION,
                Manifest.permission.READ_CONTACTS,
                Manifest.permission.CALL_PHONE,
                Manifest.permission.READ_CALL_LOG,
                Manifest.permission.SEND_SMS,
                Manifest.permission.READ_CALENDAR,
                Manifest.permission.WRITE_CALENDAR,
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.SET_ALARM,
                Manifest.permission.SYSTEM_ALERT_WINDOW,
                "${application.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
            ) + if (app.kusz.offka.createMonitoring() == null) emptySet() else setOf(
                Manifest.permission.POST_NOTIFICATIONS,
                Manifest.permission.FOREGROUND_SERVICE,
                Manifest.permission.FOREGROUND_SERVICE_MICROPHONE,
                Manifest.permission.WAKE_LOCK,
            ),
            info.requestedPermissions?.toSet(),
        )
    }

    private companion object {
        val ROUTE = Answer.NavigatingInCar(Destination.Place("do", "Krakowa"))
    }
}
