package app.kusz.offka.surface

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Looper
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.content.FileProvider
import app.kusz.offka.Log
import app.kusz.offka.OffkaApplication
import app.kusz.offka.core.log.LogText
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
class LogActivityTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val application = RuntimeEnvironment.getApplication() as OffkaApplication
    private val controller = Robolectric.buildActivity(LogActivity::class.java)

    /** FileProvider remembers the directories of the test before, which had others. */
    @BeforeTest
    fun setUp() {
        val directories = ReflectionHelpers.getStaticField<MutableMap<*, *>>(FileProvider::class.java, "sCache")
        directories.clear()
    }

    @AfterTest
    fun tearDown() {
        controller.close()
    }

    private fun open() {
        controller.setup()
        waitFor(LogText.TITLE)
    }

    private fun waitFor(text: String) = compose.waitUntil(5_000) {
        compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    }

    private fun top(text: String) =
        compose.onNodeWithText(text, substring = true).fetchSemanticsNode().positionInRoot.y

    @Test
    fun `the newest entry comes first, and new ones are there on return`() {
        Log.i("Test", "older")
        Log.w("Test", "newer")
        open()
        waitFor("W Test: newer")
        assertTrue(top("W Test: newer") < top("I Test: older"))

        controller.pause().stop()
        Log.i("Test", "newest")
        controller.start().resume()
        waitFor("I Test: newest")
        assertTrue(top("I Test: newest") < top("W Test: newer"))
    }

    @Test
    fun `the log is shared as a text file that the chosen app may read, and not with OFFKA`() {
        Log.i("Test", "an entry")
        open()
        waitFor("an entry")
        compose.onNodeWithText(LogText.SHARE).performClick()
        val opened = awaitChooser()
        assertEquals(Intent.ACTION_CHOOSER, opened.action)
        val excluded = opened.getParcelableArrayExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, ComponentName::class.java)
        assertEquals(listOf(ComponentName(application, HomeActivity::class.java)), excluded?.toList())

        val send = assertNotNull(opened.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java))
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals("text/plain", send.type)
        assertNotEquals(0, send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val address = assertNotNull(send.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java))
        assertEquals("content", address.scheme)
        assertEquals(address, send.clipData?.getItemAt(0)?.uri)
        val shared = application.contentResolver.openInputStream(address)!!.use { it.reader().readText() }
        assertTrue("I Test: an entry\n" in shared, shared)
    }

    /** Lets the file, which is written on another thread, be offered. */
    private fun awaitChooser(): Intent {
        var chooser: Intent? = null
        compose.waitUntil(5_000) {
            shadowOf(Looper.getMainLooper()).idle()
            // Asked for more than once.
            chooser = chooser ?: shadowOf(controller.get() as Activity).nextStartedActivity
            chooser != null
        }
        return assertNotNull(chooser)
    }

    /** Where the copy for sharing goes. Something in its place makes that impossible. */
    private val shared = File(application.cacheDir, "log")

    @Test
    fun `a sharing that fails is told and opens nothing, until the next action`() {
        shared.deleteRecursively()
        shared.writeText("in the way")
        Log.i("Test", "an entry")
        open()
        waitFor("an entry")
        compose.onNodeWithText(LogText.SHARE).performClick()
        waitFor(LogText.NOT_SHARED)
        assertNull(shadowOf(controller.get() as Activity).nextStartedActivity)

        shared.delete()
        compose.onNodeWithText(LogText.SHARE).performClick()
        awaitChooser()
        compose.onNodeWithText(LogText.NOT_SHARED).assertDoesNotExist()
    }

    @Test
    fun `a sharing goes on when the screen is turned`() {
        Log.i("Test", "an entry")
        open()
        waitFor("an entry")
        // The log's thread is busy until the screen has been turned.
        val turned = CountDownLatch(1)
        Log.later("Test") { "turned: ${turned.await(10, TimeUnit.SECONDS)}" }
        compose.onNodeWithText(LogText.SHARE).performClick()
        controller.recreate()
        turned.countDown()
        assertEquals(Intent.ACTION_CHOOSER, awaitChooser().action)
        assertNull(shadowOf(controller.get() as Activity).nextStartedActivity, "only once")
    }

    @Test
    fun `a log that cannot be read is not shown as an empty one`() {
        Log.i("Test", "an entry")
        runBlocking { application.logFile.read() }
        val directory = File(application.noBackupFilesDir, "log")
        directory.setReadable(false)
        try {
            open()
            waitFor(LogText.NOT_READ)
            compose.onNodeWithText(LogText.EMPTY).assertDoesNotExist()
            compose.onNodeWithText(LogText.SHARE).assertIsNotEnabled()
        } finally {
            directory.setReadable(true)
        }
    }

    @Test
    fun `clearing asks once and leaves an empty log`() {
        Log.i("Test", "an entry")
        open()
        waitFor("an entry")
        compose.onNodeWithText(LogText.CLEAR).performClick()
        compose.onNodeWithText("Usunąć dziennik?").assertExists()
        compose.onNodeWithText(LogText.CLEAR_NO).performClick()
        compose.onNodeWithText("Usunąć dziennik?").assertDoesNotExist()
        assertTrue(runBlocking { application.logFile.read() }!!.isNotEmpty())

        compose.onNodeWithText(LogText.CLEAR).performClick()
        compose.onNodeWithText(LogText.CLEAR_YES).performClick()
        waitFor(LogText.EMPTY)
        compose.onNodeWithText(LogText.SHARE).assertIsNotEnabled()
        assertEquals(emptyList(), runBlocking { application.logFile.read() })
    }

    @Test
    fun `neither the screen nor the file is open to other apps, and the log is in no backup`() {
        val flags = PackageManager.PackageInfoFlags.of(
            (PackageManager.GET_ACTIVITIES or PackageManager.GET_PROVIDERS).toLong(),
        )
        val info = application.packageManager.getPackageInfo(application.packageName, flags)
        assertFalse(checkNotNull(info.activities).single { it.name == LogActivity::class.java.name }.exported)
        assertFalse(checkNotNull(info.providers).single { it.authority == "${application.packageName}.log" }.exported)
        Log.i("Test", "an entry")
        runBlocking { application.logFile.read() }
        assertTrue(application.noBackupFilesDir.resolve("log").list().orEmpty().isNotEmpty())
    }
}
