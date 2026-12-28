package app.kusz.offka.surface

import android.Manifest
import android.app.Activity
import android.app.Application
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Looper
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.kusz.offka.OffkaApplication
import app.kusz.offka.FakeOptionsStore
import app.kusz.offka.core.log.LogText
import app.kusz.offka.core.options.Options
import app.kusz.offka.core.port.CheckResult
import app.kusz.offka.core.port.MissingPermission
import app.kusz.offka.core.port.ReadinessCheck
import app.kusz.offka.core.port.ReadinessItem
import app.kusz.offka.core.readiness.ReadinessFix
import app.kusz.offka.core.readiness.ReadinessText
import app.kusz.offka.core.turn.TurnMachine
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog

/** [ReadinessApplication] has no usable TurnMachine, so starting or ending a Session would fail each test. */
@RunWith(RobolectricTestRunner::class)
@Config(application = ReadinessActivityTest.ReadinessApplication::class)
class ReadinessActivityTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val application = RuntimeEnvironment.getApplication() as ReadinessApplication
    private val controller = Robolectric.buildActivity(ReadinessActivity::class.java)

    @AfterTest
    fun tearDown() {
        controller.close()
    }

    private fun open() {
        controller.setup()
        compose.waitForIdle()
    }

    private fun tap(fix: ReadinessFix) {
        // Several items lead to the app's settings.
        compose.onAllNodesWithText(fix.label).onFirst().performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun nextOpened(): Intent? = shadowOf(controller.get()).nextStartedActivity

    private fun installLauncher(packageName: String) {
        val component = ComponentName(packageName, "$packageName.Main")
        val packages = shadowOf(application.packageManager)
        packages.addActivityIfNotPresent(component)
        val filter = IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) }
        packages.addIntentFilterForActivity(component, filter)
    }

    @Test
    fun `the log is opened from here`() {
        open()
        compose.onNodeWithText(LogText.TITLE).performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(LogActivity::class.java.name, nextOpened()?.component?.className)
    }

    @Test
    fun `other apps cannot open this screen`() {
        val flags = PackageManager.PackageInfoFlags.of(PackageManager.GET_ACTIVITIES.toLong())
        val activities = application.packageManager.getPackageInfo(application.packageName, flags).activities
        assertFalse(checkNotNull(activities).single { it.name == ReadinessActivity::class.java.name }.exported)
    }

    @Test
    fun `a problem fixed elsewhere is gone on return, and the unchecked item is always named`() {
        application.results[ReadinessItem.HOME] = CheckResult.NOT_SET_UP
        open()
        compose.onNodeWithText("„Prowadź do domu” nie działa. Zapisz dom na ekranie Dom.").assertExists()
        compose.onNodeWithText(ReadinessText.CHECK_YOURSELF).assertExists()

        controller.pause().stop()
        application.results[ReadinessItem.HOME] = CheckResult.READY
        controller.start().resume()
        compose.waitForIdle()
        compose.onAllNodesWithText("Gotowe").assertCountEquals(ReadinessItem.entries.size)
        compose.onNodeWithText(ReadinessText.CHECK_YOURSELF).assertExists()
    }

    @Test
    fun `a problem fixed in a window over this screen is gone when that closes`() {
        application.results[ReadinessItem.HOME] = CheckResult.NOT_SET_UP
        open()
        controller.pause()
        application.results[ReadinessItem.HOME] = CheckResult.READY
        controller.resume()
        compose.waitForIdle()
        compose.onAllNodesWithText("Gotowe").assertCountEquals(ReadinessItem.entries.size)
    }

    @Test
    fun `a rotation keeps the results until the new ones arrive`() {
        application.results[ReadinessItem.VELA] = CheckResult.APP_MISSING
        open()
        application.results.remove(ReadinessItem.VELA)
        controller.recreate()
        compose.waitForIdle()
        assertEquals(1, application.waiting)
        compose.onNodeWithText("Nawigacja z telefonu nie działa. Zainstaluj lub włącz Velę.").assertExists()
    }

    @Test
    fun `an app that never answers leaves the others shown, and is not asked after leaving`() {
        application.results.remove(ReadinessItem.AARE)
        open()
        compose.onNodeWithText("Sprawdzam…").assertExists()
        compose.onAllNodesWithText("Gotowe").assertCountEquals(ReadinessItem.entries.size - 1)
        assertEquals(1, application.waiting)
        controller.pause().stop()
        assertEquals(0, application.waiting)
    }

    @Test
    fun `each button opens the screen that fixes the problem`() {
        installLauncher("app.marmalade.stt")
        installLauncher("net.prototux.aare")
        ReadinessItem.entries.forEach { application.results[it] = CheckResult.NOT_SET_UP }
        open()
        mapOf(
            ReadinessFix.ASSISTANT_SETTINGS to "android.settings.VOICE_INPUT_SETTINGS",
            ReadinessFix.APP_SETTINGS to "android.settings.APPLICATION_DETAILS_SETTINGS",
            ReadinessFix.SPEECH_SETTINGS to "com.android.settings.TTS_SETTINGS",
            ReadinessFix.NOTIFICATION_ACCESS to "android.settings.NOTIFICATION_LISTENER_DETAIL_SETTINGS",
            ReadinessFix.DISPLAY_OVER_APPS to "android.settings.action.MANAGE_OVERLAY_PERMISSION",
        ).forEach { (fix, action) ->
            tap(fix)
            assertEquals(action, nextOpened()?.action)
        }
        mapOf(
            ReadinessFix.MARMALADE to "app.marmalade.stt.Main",
            ReadinessFix.AARE to "net.prototux.aare.Main",
            ReadinessFix.HOME to HomeActivity::class.java.name,
        ).forEach { (fix, screen) ->
            tap(fix)
            assertEquals(screen, assertNotNull(nextOpened()).component?.className)
        }
    }

    @Test
    fun `ready Marmalade gives the advice and opens Marmalade`() {
        installLauncher("app.marmalade.stt")
        open()
        compose.onAllNodesWithText("Gotowe").assertCountEquals(ReadinessItem.entries.size)
        compose.onNodeWithText(ReadinessText.MARMALADE_ADVICE).assertExists()
        tap(ReadinessFix.MARMALADE)
        assertEquals("app.marmalade.stt.Main", assertNotNull(nextOpened()).component?.className)
    }

    @Test
    fun `ready Marmalade without a screen to open gives the advice and no button`() {
        open()
        compose.onAllNodesWithText("Gotowe").assertCountEquals(ReadinessItem.entries.size)
        compose.onNodeWithText(ReadinessText.MARMALADE_ADVICE).assertExists()
        compose.onAllNodesWithText(ReadinessFix.MARMALADE.label).assertCountEquals(0)
    }

    @Test
    fun `Marmalade without a Polish engine keeps its problem and button, with the advice added`() {
        installLauncher("app.marmalade.stt")
        application.results[ReadinessItem.RECOGNITION] = CheckResult.NOT_SET_UP
        open()
        compose.onNodeWithText(
            "OFFKA nie rozpoznaje polskiej mowy. " +
                "W Marmalade STT, na karcie Silniki, pobierz silnik z językiem polskim.",
        ).assertExists()
        compose.onNodeWithText(ReadinessText.MARMALADE_ADVICE).assertExists()
        compose.onNodeWithText(ReadinessFix.MARMALADE.label).assertExists()
    }

    @Test
    fun `Marmalade without a screen to open has no button in any state`() {
        application.results[ReadinessItem.RECOGNITION] = CheckResult.NOT_SET_UP
        open()
        compose.onNodeWithText(ReadinessText.MARMALADE_ADVICE).assertExists()
        compose.onAllNodesWithText(ReadinessFix.MARMALADE.label).assertCountEquals(0)
        controller.pause()
        application.results[ReadinessItem.RECOGNITION] = CheckResult.NOT_CHECKED
        controller.resume()
        compose.waitForIdle()
        compose.onNodeWithText("Nie udało się sprawdzić.", substring = true).assertExists()
        compose.onNodeWithText(ReadinessText.MARMALADE_ADVICE).assertExists()
        compose.onAllNodesWithText(ReadinessFix.MARMALADE.label).assertCountEquals(0)
    }

    @Test
    fun `unchecked Marmalade with a screen to open has the button`() {
        installLauncher("app.marmalade.stt")
        application.results[ReadinessItem.RECOGNITION] = CheckResult.NOT_CHECKED
        open()
        compose.onNodeWithText(ReadinessFix.MARMALADE.label).assertExists()
    }

    @Test
    fun `Marmalade installed while away gets its button on return`() {
        application.results[ReadinessItem.RECOGNITION] = CheckResult.APP_MISSING
        open()
        compose.onAllNodesWithText(ReadinessFix.MARMALADE.label).assertCountEquals(0)
        listOf(CheckResult.NOT_SET_UP, CheckResult.READY).forEach { result ->
            controller.pause().stop()
            installLauncher("app.marmalade.stt")
            application.results[ReadinessItem.RECOGNITION] = result
            controller.start().resume()
            compose.waitForIdle()
            tap(ReadinessFix.MARMALADE)
            assertEquals("app.marmalade.stt.Main", assertNotNull(nextOpened()).component?.className, "$result")
        }
    }

    @Test
    fun `a screen to open found on return redraws the button, also when the result stays the same`() {
        open()
        compose.onAllNodesWithText(ReadinessFix.MARMALADE.label).assertCountEquals(0)
        controller.pause()
        installLauncher("app.marmalade.stt")
        controller.resume()
        compose.waitForIdle()
        compose.onNodeWithText(ReadinessFix.MARMALADE.label).assertExists()
    }

    @Test
    fun `unchecked Marmalade gives the advice`() {
        application.results[ReadinessItem.RECOGNITION] = CheckResult.NOT_CHECKED
        open()
        compose.onNodeWithText(
            "Nie udało się sprawdzić. W Marmalade STT, na karcie Silniki, pobierz silnik z językiem polskim.",
        ).assertExists()
        compose.onNodeWithText(ReadinessText.MARMALADE_ADVICE).assertExists()
    }

    @Test
    fun `missing Marmalade gets no advice`() {
        application.results[ReadinessItem.RECOGNITION] = CheckResult.APP_MISSING
        open()
        compose.onNodeWithText("OFFKA nie rozpoznaje mowy. Zainstaluj lub włącz Marmalade STT.").assertExists()
        compose.onAllNodesWithText(ReadinessText.MARMALADE_ADVICE).assertCountEquals(0)
    }

    @Test
    fun `an off item opens options`() {
        application.results[ReadinessItem.CALL_BACK] = CheckResult.OFF
        open()
        tap(ReadinessFix.OPTIONS)
        assertEquals(OptionsActivity::class.java.name, nextOpened()?.component?.className)
    }

    @Test
    fun `the button for notification access names the service that Android lists`() {
        application.results[ReadinessItem.PLAYBACK] = CheckResult.NOT_SET_UP
        open()
        tap(ReadinessFix.NOTIFICATION_ACCESS)
        assertEquals(
            "${application.packageName}/app.kusz.offka.action.PlaybackAccessService",
            nextOpened()?.getStringExtra("android.provider.extra.NOTIFICATION_LISTENER_COMPONENT_NAME"),
        )
    }

    @Test
    fun `the button for timers and alarms names OFFKA`() {
        application.results[ReadinessItem.CLOCK] = CheckResult.NOT_SET_UP
        open()
        tap(ReadinessFix.DISPLAY_OVER_APPS)
        assertEquals("package:${application.packageName}", nextOpened()?.dataString)
    }

    @Test
    fun `a screen that does not exist changes nothing and is logged`() {
        application.results[ReadinessItem.AARE] = CheckResult.NOT_SET_UP
        application.results[ReadinessItem.VOICE] = CheckResult.NOT_SET_UP
        open()
        shadowOf(application).checkActivities(true)
        tap(ReadinessFix.AARE)
        tap(ReadinessFix.SPEECH_SETTINGS)
        assertNull(nextOpened())
        val logged = ShadowLog.getLogs().map { it.msg }
        assertTrue("AARE: not available" in logged)
        assertTrue("Speech settings: not available" in logged)
    }

    @Test
    fun `a screen that refuses other apps changes nothing and is logged`() {
        Robolectric.buildActivity(RefusingActivity::class.java).get().openScreen("Speech settings", Intent())
        assertTrue(ShadowLog.getLogs().any { it.msg == "Speech settings: not open to other apps" })
    }

    @Test
    fun `the assistant role and the microphone permission are read`() = runBlocking {
        val context: Application = application
        assertEquals(CheckResult.NOT_SET_UP, AssistantCheck(context).check())
        assertEquals(CheckResult.NOT_SET_UP, MicrophoneCheck(context).check())
        shadowOf(context.getSystemService(RoleManager::class.java)).addHeldRole(RoleManager.ROLE_ASSISTANT)
        shadowOf(context).grantPermissions(Manifest.permission.RECORD_AUDIO)
        assertEquals(CheckResult.READY, AssistantCheck(context).check())
        assertEquals(CheckResult.READY, MicrophoneCheck(context).check())
    }

    @Test
    fun `calling needs both permissions`() = runBlocking {
        val context: Application = application
        val check = CallsCheck(context, application.optionsStore)
        assertEquals(CheckResult.Missing(MissingPermission.CONTACTS), check.check())
        shadowOf(context).grantPermissions(Manifest.permission.READ_CONTACTS)
        assertEquals(CheckResult.Missing(MissingPermission.PHONE), check.check())
        shadowOf(context).grantPermissions(Manifest.permission.CALL_PHONE)
        assertEquals(CheckResult.READY, check.check())
        shadowOf(context).denyPermissions(Manifest.permission.READ_CONTACTS)
        assertEquals(CheckResult.Missing(MissingPermission.CONTACTS), check.check())
        application.optionsStore.options = Options(calls = false)
        assertEquals(CheckResult.OFF, check.check())
    }

    @Test
    fun `calling back is off until switched on, then needs the log and phone permissions`() = runBlocking {
        val context: Application = application
        val check = CallBackCheck(context, application.optionsStore)
        application.optionsStore.options = Options(callback = false)
        assertEquals(CheckResult.OFF, check.check())
        application.optionsStore.options = Options(callback = true, calls = true)
        shadowOf(context).grantPermissions(Manifest.permission.READ_CALL_LOG)
        assertEquals(CheckResult.Missing(MissingPermission.PHONE), check.check())
        shadowOf(context).grantPermissions(Manifest.permission.CALL_PHONE)
        assertEquals(CheckResult.READY, check.check())
        shadowOf(context).denyPermissions(Manifest.permission.READ_CALL_LOG)
        assertEquals(CheckResult.Missing(MissingPermission.CALL_LOG), check.check())
        // Calling off also turns calling back off.
        shadowOf(context).grantPermissions(Manifest.permission.READ_CALL_LOG)
        application.optionsStore.options = Options(callback = true, calls = false)
        assertEquals(CheckResult.OFF, check.check())
        // Turned off again, the missing permission is no problem.
        application.optionsStore.options = Options(callback = false, calls = true)
        shadowOf(context).denyPermissions(Manifest.permission.READ_CALL_LOG)
        assertEquals(CheckResult.OFF, check.check())
    }

    @Test
    fun `messages are off until switched on, also with the permission given by Android`() = runBlocking {
        val context: Application = application
        val check = MessagesCheck(context, application.optionsStore)
        shadowOf(context).grantPermissions(Manifest.permission.SEND_SMS, Manifest.permission.READ_CONTACTS)
        application.optionsStore.options = Options()
        assertEquals(CheckResult.OFF, check.check())
        application.optionsStore.options = Options(messages = true)
        assertEquals(CheckResult.READY, check.check())
        // The recipient is found in the contacts.
        shadowOf(context).denyPermissions(Manifest.permission.READ_CONTACTS)
        assertEquals(CheckResult.Missing(MissingPermission.CONTACTS), check.check())
        shadowOf(context).denyPermissions(Manifest.permission.SEND_SMS)
        assertEquals(CheckResult.Missing(MissingPermission.SEND_SMS), check.check())
        application.optionsStore.options = Options(messages = false)
        assertEquals(CheckResult.OFF, check.check())
    }

    @Test
    fun `messages switched off open options`() {
        application.results[ReadinessItem.MESSAGES] = CheckResult.OFF
        open()
        compose.onNodeWithText("Wiadomości").assertExists()
        compose.onNodeWithText("Wyłączone w opcjach.").assertExists()
        compose.onNodeWithText("Otwórz Opcje").assertExists()
    }

    @Test
    fun `calling back has no switch on this screen any more and off items open options`() {
        application.results[ReadinessItem.CALL_BACK] = CheckResult.OFF
        open()
        compose.onNodeWithText("Oddzwanianie").assertExists()
        compose.onNodeWithText("Wyłączone w opcjach.").assertExists()
        compose.onNodeWithText("Otwórz Opcje").assertExists()
        compose.onAllNodesWithText("Włącz").assertCountEquals(0)
        compose.onAllNodesWithText("Wyłącz").assertCountEquals(0)
    }

    @Test
    fun `the calendar needs both permissions`() = runBlocking {
        val context: Application = application
        val check = CalendarCheck(context, application.optionsStore)
        assertEquals(CheckResult.Missing(MissingPermission.CALENDAR), check.check())
        shadowOf(context).grantPermissions(Manifest.permission.READ_CALENDAR)
        assertEquals(CheckResult.Missing(MissingPermission.CALENDAR), check.check())
        shadowOf(context).grantPermissions(Manifest.permission.WRITE_CALENDAR)
        assertEquals(CheckResult.READY, check.check())
        application.optionsStore.options = Options(calendarAndReminders = false)
        assertEquals(CheckResult.OFF, check.check())
    }

    private fun offerOtherApp(action: String) {
        val component = ComponentName("other.app", "other.app.Main")
        val packages = shadowOf(application.packageManager)
        packages.addActivityIfNotPresent(component)
        val filter = IntentFilter(action).apply {
            addCategory(Intent.CATEGORY_DEFAULT)
            // Android then takes it before OFFKA, as when it was chosen for good.
            priority = 1
        }
        packages.addIntentFilterForActivity(component, filter)
    }

    private val headsetSignals = listOf(
        "android.intent.action.VOICE_COMMAND",
        "android.speech.action.VOICE_SEARCH_HANDS_FREE",
        "android.speech.action.WEB_SEARCH",
    )

    @Test
    fun `a headset needs the permission, once its button starts OFFKA`() = runBlocking {
        val context: Application = application
        assertEquals(CheckResult.Missing(MissingPermission.BLUETOOTH_CONNECT), HeadsetCheck(context).check())
        shadowOf(context).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        assertEquals(CheckResult.READY, HeadsetCheck(context).check())
    }

    @Test
    fun `another app used for any one signal of headsets is reported, also without the permission`() = runBlocking {
        val other = ComponentName("other.app", "other.app.Main")
        headsetSignals.forEach { signal ->
            offerOtherApp(signal)
            shadowOf(application as Application).denyPermissions(Manifest.permission.BLUETOOTH_CONNECT)
            assertEquals(CheckResult.OTHER_APP_USED, HeadsetCheck(application).check(), signal)
            shadowOf(application as Application).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)
            assertEquals(CheckResult.OTHER_APP_USED, HeadsetCheck(application).check(), signal)
            shadowOf(application.packageManager).removeActivity(other)
            assertEquals(CheckResult.READY, HeadsetCheck(application).check(), signal)
        }
    }

    @Test
    fun `another app used only for a long press on power or back does not matter`() = runBlocking {
        offerOtherApp("android.intent.action.VOICE_ASSIST")
        shadowOf(application as Application).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        assertEquals(CheckResult.READY, HeadsetCheck(application).check())
    }

    @Test
    fun `every signal of headsets is also visible to the check`() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        val queries = manifest.substringAfter("<queries>").substringBefore("</queries>")
        headsetSignals.forEach { assertTrue("\"$it\"" in queries, it) }
    }

    class RefusingActivity : Activity() {
        override fun startActivity(intent: Intent?) = throw SecurityException()
    }

    class ReadinessApplication : OffkaApplication() {
        /** An item without a result never answers. */
        val results: MutableMap<ReadinessItem, CheckResult> =
            ReadinessItem.entries.associateWith<ReadinessItem, CheckResult> { CheckResult.READY }.toMutableMap()
        var waiting = 0
        var checksStarted = 0
        override val optionsStore = FakeOptionsStore()

        override val turnMachine: TurnMachine get() = error("The readiness screen never touches Sessions")

        override val readinessChecks = ReadinessItem.entries.associateWith { item ->
            ReadinessCheck {
                checksStarted++
                results[item] ?: try {
                    waiting++
                    awaitCancellation()
                } finally {
                    waiting--
                }
            }
        }
    }
}
