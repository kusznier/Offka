package app.kusz.offka.surface

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.provider.Settings
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import app.kusz.offka.OffkaApplication
import app.kusz.offka.core.names.NamesText
import app.kusz.offka.core.port.App
import app.kusz.offka.core.port.AppName
import app.kusz.offka.core.port.Contact
import app.kusz.offka.core.port.ContactReference
import app.kusz.offka.core.port.RememberedName
import app.kusz.offka.core.turn.TurnMachine
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlinx.coroutines.CompletableDeferred
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** [NamesApplication] has no usable TurnMachine, so starting a Session would fail each test. */
@RunWith(RobolectricTestRunner::class)
@Config(application = NamesActivityTest.NamesApplication::class)
class NamesActivityTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val application = RuntimeEnvironment.getApplication() as NamesApplication
    private val controller = Robolectric.buildActivity(NamesActivity::class.java)
    private val karoli = RememberedName("do", "Karoli", KAROLA.reference)

    @AfterTest
    fun tearDown() {
        RuntimeEnvironment.setFontScale(1f)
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

    private fun type(name: String) {
        compose.onNode(hasSetTextAction()).performScrollTo().performTextInput(name)
        compose.waitForIdle()
    }

    private fun choose(address: String?) {
        val request = shadowOf(controller.get()).nextStartedActivityForResult
        assertEquals(Intent.ACTION_PICK, request.intent.action)
        assertEquals(ContactsContract.Contacts.CONTENT_TYPE, request.intent.type)
        val answer = address?.let { Intent().setData(Uri.parse(it)) }
        val result = if (answer == null) Activity.RESULT_CANCELED else Activity.RESULT_OK
        shadowOf(controller.get()).receiveResult(request.intent, result, answer)
        compose.waitForIdle()
    }

    @Test
    fun `other apps cannot open this screen`() {
        val flags = PackageManager.PackageInfoFlags.of(PackageManager.GET_ACTIVITIES.toLong())
        val activities = application.packageManager.getPackageInfo(application.packageName, flags).activities
        assertFalse(checkNotNull(activities).single { it.name == NamesActivity::class.java.name }.exported)
    }

    @Test
    fun `a remembered name is shown with its contact and can be removed`() {
        application.contactNames.names = listOf(karoli)
        open()
        compose.onNodeWithText("do Karoli").assertExists()
        compose.onNodeWithText("Karola Nowak").assertExists()
        compose.onNodeWithContentDescription("Usuń: do Karoli").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("do Karoli").assertDoesNotExist()
        assertEquals(emptyList(), application.contactNames.names)
    }

    @Test
    fun `a typed name is given to the contact chosen from Android's list`() {
        open()
        compose.onNodeWithText(NamesText.CHOOSE_CONTACT).assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performScrollTo().performTextInput("Karo")
        tap(NamesText.CHOOSE_CONTACT)
        choose("content://contacts/1")
        assertEquals(listOf(RememberedName(null, "Karo", KAROLA.reference)), application.contactNames.names)
        compose.onNodeWithText("Karola Nowak").assertExists()
        compose.onNodeWithText(NamesText.CHOOSE_CONTACT).assertIsNotEnabled()
        controller.recreate()
        compose.waitForIdle()
        compose.onNodeWithText("Karo").assertExists()
    }

    @Test
    fun `the name is given even if Android recreated the screen behind its list`() {
        open()
        type("Karo")
        tap(NamesText.CHOOSE_CONTACT)
        val request = shadowOf(controller.get()).nextStartedActivityForResult
        controller.recreate()
        val answer = Intent().setData(Uri.parse("content://contacts/1"))
        controller.get().activityResultRegistry.dispatchResult(request.requestCode, Activity.RESULT_OK, answer)
        compose.waitForIdle()
        assertEquals(listOf(RememberedName(null, "Karo", KAROLA.reference)), application.contactNames.names)
    }

    @Test
    fun `the next typed name outlasts a rotation after an addition`() {
        open()
        type("Karo")
        tap(NamesText.CHOOSE_CONTACT)
        choose("content://contacts/1")
        type("Szefowa")
        controller.recreate()
        compose.waitForIdle()
        compose.onNodeWithText("Szefowa").assertExists()
    }

    @Test
    fun `a phone without a list of contacts is explained`() {
        open()
        shadowOf(application).checkActivities(true)
        type("Karo")
        tap(NamesText.CHOOSE_CONTACT)
        compose.onNodeWithText("W telefonie nie ma listy kontaktów, z której można wybrać.").assertExists()
        assertEquals(emptyList(), application.contactNames.names)
    }

    @Test
    fun `leaving Android's list without a choice changes nothing and keeps the typed name`() {
        open()
        compose.onNode(hasSetTextAction()).performScrollTo().performTextInput("Karo")
        tap(NamesText.CHOOSE_CONTACT)
        choose(null)
        assertEquals(emptyList(), application.contactNames.names)
        compose.onNodeWithText("Karo").assertExists()
    }

    @Test
    fun `a name learned while the screen was away is shown on return`() {
        open()
        controller.pause().stop()
        application.contactNames.names = listOf(karoli)
        controller.start().resume()
        compose.waitForIdle()
        compose.onNodeWithText("do Karoli").assertExists()
    }

    @Test
    fun `without access to contacts the settings are offered instead of adding`() {
        application.contacts.allowed = false
        open()
        compose.onNodeWithText(NamesText.CHOOSE_CONTACT).assertDoesNotExist()
        tap(NamesText.OPEN_APP_SETTINGS)
        assertEquals(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            shadowOf(controller.get()).nextStartedActivity.action,
        )
    }

    private fun nameApp(name: String, app: String) {
        type(name)
        tap(NamesText.CHOOSE_APP)
        tap(app)
    }

    @Test
    fun `a typed name is given to an app from the list, also without access to contacts, and removed`() {
        application.contacts.allowed = false
        open()
        compose.onNodeWithText(NamesText.CHOOSE_APP).assertIsNotEnabled()
        nameApp("audiobooki", "Audiobookshelf")
        assertEquals(listOf(AppName("audiobooki", SHELF.id)), application.appNames.names)
        compose.onNodeWithText("audiobooki").assertExists()
        compose.onNodeWithText("Audiobookshelf").assertExists()
        compose.onNodeWithText(NamesText.CHOOSE_APP).assertIsNotEnabled()
        compose.onNodeWithContentDescription("Usuń nazwę aplikacji: audiobooki").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(emptyList(), application.appNames.names)
    }

    @Test
    fun `a name that another app has is given only after a yes`() {
        val old = AppName("audiobooki", SPOTIFY.id)
        application.appNames.names = listOf(old)
        open()
        nameApp("Audiobooki", "Audiobookshelf")
        compose.onNodeWithText("ma już aplikacja Spotify", substring = true).assertExists()
        compose.onNodeWithText(NamesText.CANCEL).performClick()
        compose.waitForIdle()
        assertEquals(listOf(old), application.appNames.names)
        // The typed name is still there.
        tap(NamesText.CHOOSE_APP)
        tap("Audiobookshelf")
        // Outlasts a rotation.
        controller.recreate()
        compose.waitForIdle()
        compose.onNodeWithText(NamesText.REPLACE).performClick()
        compose.waitForIdle()
        assertEquals(listOf(AppName("Audiobooki", SHELF.id)), application.appNames.names)
    }

    /** On the usual small screen of Robolectric, because on others it never lets a dialog with a field get idle. */
    @Test
    fun `on a small screen with text at 200 percent the last app of the list can be reached and chosen`() {
        RuntimeEnvironment.setFontScale(2f)
        open()
        type("muzyka")
        tap(NamesText.CHOOSE_APP)
        compose.onNodeWithText(SPOTIFY.name).assertDoesNotExist()
        compose.onNode(hasScrollToNodeAction() and hasAnyAncestor(isDialog()))
            .performScrollToNode(hasText(SPOTIFY.name))
        // The text really is large: a row with usual text is 48 dp high.
        compose.onNodeWithText(SPOTIFY.name).assertIsDisplayed().assertHeightIsAtLeast(60.dp).performClick()
        compose.waitForIdle()
        assertEquals(listOf(AppName("muzyka", SPOTIFY.id)), application.appNames.names)
    }

    @Test
    fun `a long list is filtered by name, and closing it saves nothing and keeps the typed name`() {
        open()
        type("audiobooki")
        application.appNames.reading = CompletableDeferred()
        tap(NamesText.CHOOSE_APP)
        compose.onNodeWithText("Wybierz aplikację dla nazwy „audiobooki”").assertExists()
        compose.onNodeWithText(NamesText.READING_APPS).assertExists()
        application.appNames.reading.complete(Unit)
        compose.waitForIdle()
        compose.onNodeWithText(NamesText.READING_APPS).assertDoesNotExist()
        // Only what is seen is drawn.
        compose.onNodeWithText("Audiobookshelf").assertExists()
        compose.onNodeWithText("Spotify").assertDoesNotExist()
        val filter = compose.onNode(hasSetTextAction() and hasText(NamesText.FILTER_LABEL))
        filter.performTextInput("spot")
        compose.waitForIdle()
        compose.onNodeWithText("Spotify").assertExists()
        compose.onNodeWithText("Audiobookshelf").assertDoesNotExist()
        filter.performTextInput("xyz")
        compose.waitForIdle()
        compose.onNodeWithText(NamesText.NO_APP_FITS).assertExists()
        compose.onNodeWithText(NamesText.CANCEL).performClick()
        compose.waitForIdle()
        compose.onNodeWithText(NamesText.FILTER_LABEL).assertDoesNotExist()
        assertEquals(emptyList(), application.appNames.names)
        compose.onNodeWithText("audiobooki").assertExists()
    }

    class NamesApplication : OffkaApplication() {
        override val turnMachine: TurnMachine get() = error("The screen of names never touches Sessions")

        override val contacts = FakeContacts(listOf(KAROLA))
        override val contactNames get() = contacts
        override val appNames = FakeAppNames(listOf(SHELF, SPOTIFY) + OTHERS)
        override val apps get() = appNames.installed
    }

    private companion object {
        val SHELF = App("org.shelf/.Main", "Audiobookshelf")
        val SPOTIFY = App("com.spotify/.Main", "Spotify")
        val OTHERS = List(100) { App("org.other$it/.Main", "Program $it") }
        val KAROLA = Contact(ContactReference(1, "key"), "Karola Nowak", emptyList())
    }
}
