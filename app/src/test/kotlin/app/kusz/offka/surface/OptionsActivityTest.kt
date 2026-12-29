package app.kusz.offka.surface

import android.content.pm.PackageManager
import android.content.pm.PackageInfo
import android.content.pm.ApplicationInfo
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performTextReplacement
import app.kusz.offka.core.names.NamesText
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowTelephony
import kotlin.test.assertTrue
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.kusz.offka.FakeOptionsStore
import app.kusz.offka.OffkaApplication
import app.kusz.offka.core.options.LockBehavior
import app.kusz.offka.core.options.Options
import app.kusz.offka.core.options.OptionsText
import app.kusz.offka.core.port.SaveResult
import app.kusz.offka.core.turn.TurnMachine
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** [OptionsApplication] has no usable TurnMachine, so starting a Session would fail each test. */
@RunWith(RobolectricTestRunner::class)
@Config(application = OptionsActivityTest.OptionsApplication::class)
class OptionsActivityTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val application = RuntimeEnvironment.getApplication() as OptionsApplication
    private val controller = Robolectric.buildActivity(OptionsActivity::class.java)

    @AfterTest
    fun tearDown() {
        controller.close()
    }

    private fun open() {
        controller.setup()
        compose.waitForIdle()
    }

    private fun tap(text: String) {
        compose.onNodeWithText(text).performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun install(id: String, label: String) {
        shadowOf(application.packageManager).installPackage(PackageInfo().apply {
            packageName = id
            applicationInfo = ApplicationInfo().apply {
                packageName = id
                nonLocalizedLabel = label
            }
        })
    }

    private fun picker() {
        open()
        tap(OptionsText.NOTIFICATION_APPS)
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText(NamesText.FILTER_LABEL).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun `picker orders installed messengers without launchers and filters Polish names before saving`() {
        install("local.sms", "Żółć")
        install("org.telegram.messenger", "Telegram")
        install("com.whatsapp", "WhatsApp")
        ShadowTelephony.ShadowSms.setDefaultSmsPackage("local.sms")
        picker()
        val sms = "Żółć\nlocal.sms"
        val whatsapp = "WhatsApp\ncom.whatsapp"
        fun top(label: String) = compose.onNodeWithText(label).fetchSemanticsNode().positionInRoot.y
        assertTrue(top(sms) < top(whatsapp))
        assertTrue(top(whatsapp) < top("Telegram\norg.telegram.messenger"))
        val filter = compose.onNodeWithText(NamesText.FILTER_LABEL)
        filter.performTextReplacement("no.such.package")
        compose.onNodeWithText(NamesText.NO_APP_FITS).assertExists()
        filter.performTextReplacement("  ZOLc ")
        compose.onNodeWithText(whatsapp).assertDoesNotExist()
        compose.onNodeWithText(sms).assertIsOff()
        tap(sms)
        compose.onNodeWithText(sms).assertIsOn()
        assertEquals(Options(notificationApps = setOf("local.sms")), application.optionsStore.options)
        compose.runOnUiThread { controller.get().onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText(OptionsText.TITLE).assertExists()
    }

    @Test
    fun `stale selection can be removed and a failed save restores it`() {
        val store = application.optionsStore
        store.options = Options(notificationApps = setOf("gone.chat"))
        store.saving = SaveResult.FAILED
        picker()
        tap("gone.chat")
        compose.onNodeWithText(OptionsText.SAVE_FAILED).assertExists()
        compose.onNodeWithText("gone.chat").assertIsOn()
        store.saving = SaveResult.SAVED
        tap("gone.chat")
        compose.onNodeWithText("gone.chat").assertDoesNotExist()
        assertEquals(emptySet(), store.options.notificationApps)
    }

    @Test
    fun `other apps cannot open this screen`() {
        val flags = PackageManager.PackageInfoFlags.of(PackageManager.GET_ACTIVITIES.toLong())
        val activities = application.packageManager.getPackageInfo(application.packageName, flags).activities
        assertFalse(checkNotNull(activities).single { it.name == OptionsActivity::class.java.name }.exported)
    }

    @Test
    fun `the first values are shown, and each choice is saved at once`() {
        open()
        compose.onNodeWithText(OptionsText.TITLE).assertExists()
        compose.onNodeWithText(OptionsText.LOCK_SECTION).assertExists()
        LockBehavior.entries.forEach {
            compose.onNodeWithText(it.label).performScrollTo().assertExists()
        }
        compose.onNodeWithText(LockBehavior.ALL.label).performScrollTo().assertIsSelected()
        compose.onNodeWithText(OptionsText.CAR_BYPASS).performScrollTo().assertIsOn()
        compose.onNodeWithText(OptionsText.CALLS).performScrollTo().assertIsOn()
        compose.onNodeWithText(OptionsText.CALLBACK).performScrollTo().assertIsOff()
        compose.onNodeWithText(OptionsText.CALENDAR).performScrollTo().assertIsOn()
        compose.onNodeWithText(OptionsText.MUSIC).performScrollTo().assertIsOn()
        compose.onNodeWithText(OptionsText.APPS).performScrollTo().assertIsOn()
        compose.onNodeWithText(OptionsText.MESSAGES).performScrollTo().assertIsOff()
        compose.onNodeWithText(OptionsText.PANEL_GLANCE).performScrollTo().assertIsOn()
        compose.onNodeWithText("Odpowiedzi").performScrollTo().assertExists()
        compose.onNodeWithText("Mów").performScrollTo().assertIsSelected()
        compose.onNodeWithText("Dźwięk startowy").performScrollTo().assertIsOn()
        compose.onNodeWithText("Dźwięk startowy po odpowiedzi").performScrollTo().assertIsOn()
        assertEquals(Options(), application.optionsStore.options)

        tap("Tylko na ekranie")
        compose.onNodeWithText("Tylko na ekranie").assertIsSelected()
        assertEquals(false, application.optionsStore.options.spokenAnswers)
        tap("Mów")
        assertEquals(true, application.optionsStore.options.spokenAnswers)

        tap(LockBehavior.NO_PERSONAL.label)
        assertEquals(LockBehavior.NO_PERSONAL, application.optionsStore.options.lockBehavior)
        compose.onNodeWithText(LockBehavior.NO_PERSONAL.label).performScrollTo().assertIsSelected()

        listOf(
            OptionsText.CAR_BYPASS to { o: Options -> o.carBypassLock },
            OptionsText.CALLBACK to { o: Options -> o.callback },
            OptionsText.CALENDAR to { o: Options -> o.calendarAndReminders },
            OptionsText.MUSIC to { o: Options -> o.musicAndPlayback },
            OptionsText.APPS to { o: Options -> o.apps },
            OptionsText.MESSAGES to { o: Options -> o.messages },
            OptionsText.CALLS to { o: Options -> o.calls },
            OptionsText.PANEL_GLANCE to { o: Options -> o.closePanelAfterGlance },
            OptionsText.START_SOUND to { o: Options -> o.startSound },
            OptionsText.SOUND_AFTER_ANSWER to { o: Options -> o.soundAfterAnswer },
        ).forEach { (label, was) ->
            val before = was(application.optionsStore.options)
            tap(label)
            assertEquals(!before, was(application.optionsStore.options), label)
            assertEquals(application.optionsStore.options, application.optionsStore.writes.last())
        }
    }

    @Test
    fun `unreadable options show the lost notice until one is saved`() {
        application.optionsStore.unreadable = true
        open()
        compose.onNodeWithText(OptionsText.LOST).performScrollTo().assertExists()
        compose.onNodeWithText(OptionsText.CALLS).performScrollTo().assertIsOn()
        compose.onNodeWithText(LockBehavior.NO_PERSONAL.label).performScrollTo().assertIsSelected()

        tap(OptionsText.CALLS)
        assertEquals(Options(lockBehavior = LockBehavior.NO_PERSONAL, calls = false), application.optionsStore.options)
        compose.onNodeWithText(OptionsText.LOST).assertDoesNotExist()
        compose.onNodeWithText(OptionsText.CALLS).performScrollTo().assertIsOff()
    }

    @Test
    fun `a failed save goes back with a message, and the next change can save`() {
        application.optionsStore.saving = SaveResult.FAILED
        open()
        tap(OptionsText.CALLS)
        compose.onNodeWithText(OptionsText.SAVE_FAILED).performScrollTo().assertExists()
        compose.onNodeWithText(OptionsText.CALLS).performScrollTo().assertIsOn()
        assertEquals(Options(), application.optionsStore.options)
        assertEquals(listOf(Options(calls = false)), application.optionsStore.writes)

        application.optionsStore.saving = SaveResult.SAVED
        tap(OptionsText.CALLS)
        compose.onNodeWithText(OptionsText.SAVE_FAILED).assertDoesNotExist()
        compose.onNodeWithText(OptionsText.CALLS).performScrollTo().assertIsOff()
        assertEquals(Options(calls = false), application.optionsStore.options)
    }

    class OptionsApplication : OffkaApplication() {
        override val optionsStore = FakeOptionsStore()

        override val turnMachine: TurnMachine get() = error("The options screen never touches Sessions")
    }
}
