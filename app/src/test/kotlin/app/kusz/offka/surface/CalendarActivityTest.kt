package app.kusz.offka.surface

import android.content.pm.PackageManager
import android.provider.Settings
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import app.kusz.offka.OffkaApplication
import app.kusz.offka.core.calendar.CalendarText
import app.kusz.offka.core.port.PhoneCalendar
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** [CalendarApplication] has no usable TurnMachine, so starting a Session would fail each test. */
@RunWith(RobolectricTestRunner::class)
@Config(application = CalendarActivityTest.CalendarApplication::class)
class CalendarActivityTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val application = RuntimeEnvironment.getApplication() as CalendarApplication
    private val controller = Robolectric.buildActivity(CalendarActivity::class.java)

    @AfterTest
    fun tearDown() {
        controller.close()
    }

    private fun open() {
        controller.setup()
        compose.waitForIdle()
    }

    @Test
    fun `other apps cannot open this screen`() {
        val flags = PackageManager.PackageInfoFlags.of(PackageManager.GET_ACTIVITIES.toLong())
        val activities = application.packageManager.getPackageInfo(application.packageName, flags).activities
        assertFalse(checkNotNull(activities).single { it.name == CalendarActivity::class.java.name }.exported)
    }

    @Test
    fun `calendars that accept events are listed, and one can be chosen`() {
        open()
        compose.onNodeWithText("Święta").assertDoesNotExist()
        compose.onNodeWithText("Kalendarz bez nazwy").assertExists()
        // The only shown one is used without a choice.
        compose.onNodeWithText("Praca").assertIsSelected()
        compose.onNodeWithText("W telefonie").assertIsNotSelected()
        compose.onNodeWithText("W telefonie").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(3, application.calendars.chosen?.id)
        compose.onNodeWithText("W telefonie").assertIsSelected()
        compose.onNodeWithText("Praca").assertIsNotSelected()
        compose.onNodeWithText("Kalendarz wybrany.").assertExists()
    }

    @Test
    fun `without the permission the settings are offered`() {
        application.calendars.allowed = false
        open()
        compose.onNodeWithText(CalendarText.OPEN_APP_SETTINGS).performScrollTo().performClick()
        assertEquals(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            shadowOf(controller.get()).nextStartedActivity.action,
        )
    }

    @Test
    fun `the permission given in Android's settings shows the calendars on return`() {
        application.calendars.allowed = false
        open()
        compose.onNodeWithText("Praca").assertDoesNotExist()
        controller.pause().stop()
        application.calendars.allowed = true
        controller.start().resume()
        compose.waitForIdle()
        compose.onNodeWithText("Praca").assertIsSelected()
        compose.onNodeWithText(CalendarText.NO_ACCESS).assertDoesNotExist()
    }

    class CalendarApplication : OffkaApplication() {
        override val turnMachine: TurnMachine get() = error("The screen of calendars never touches Sessions")

        override val calendars = FakeCalendars(
            listOf(
                PhoneCalendar(1, "Święta", "DAVx5", "type", acceptsEvents = false, isMain = false, isShown = true),
                PhoneCalendar(2, "Praca", "DAVx5", "type", acceptsEvents = true, isMain = false, isShown = true),
                PhoneCalendar(3, "W telefonie", "Telefon", "LOCAL", acceptsEvents = true, isMain = true, isShown = false),
                PhoneCalendar(4, "", "Telefon", "LOCAL", acceptsEvents = true, isMain = false, isShown = false),
            ),
        )
        override val calendarChoice get() = calendars.choice
    }
}
