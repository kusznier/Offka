package app.kusz.offka.surface

import android.Manifest
import android.app.Activity
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import app.kusz.offka.core.log.LogText
import app.kusz.offka.core.turn.Answer
import app.kusz.offka.core.turn.Phase
import app.kusz.offka.core.turn.Screen
import app.kusz.offka.core.turn.SessionId
import app.kusz.offka.core.turn.TurnAction
import app.kusz.offka.core.turn.TurnEvent
import app.kusz.offka.core.turn.TurnState
import app.kusz.offka.core.turn.displayText
import app.kusz.offka.core.turn.label
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/** What the screens really draw: the shape and the phone's colors, and text at 200 percent. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = MainActivityTest.SilentApplication::class, qualifiers = "w411dp-h914dp")
class LookTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val application = RuntimeEnvironment.getApplication() as MainActivityTest.SilentApplication
    private val controller = Robolectric.buildActivity(ComponentActivity::class.java)
    private val session = TurnState.InSession(SessionId(1), Phase.LISTENING)
    private var state by mutableStateOf<TurnState>(session)
    private val loudness = MutableStateFlow(0f)
    private val actions = mutableListOf<TurnAction>()

    @AfterTest
    fun tearDown() {
        RuntimeEnvironment.setFontScale(1f)
        controller.close()
    }

    private fun show(content: @Composable () -> Unit) {
        controller.setup()
        controller.get().setContent(content = content)
        compose.waitForIdle()
    }

    private val colors get() = dynamicLightColorScheme(controller.get())

    private fun Activity.pixels(color: androidx.compose.ui.graphics.Color): Int {
        compose.waitForIdle()
        return draw().count(color.toArgb())
    }

    /** The button has the shape's color too, but does not change. */
    private fun assertFollows(activity: Activity, speak: (loud: Boolean) -> Unit) {
        speak(false)
        // The polygon comes from another thread.
        var silent = -1
        compose.waitUntil(5_000) {
            Thread.sleep(50)
            val now = activity.pixels(colors.primary)
            (now == silent).also { silent = now }
        }
        speak(true)
        val loud = activity.pixels(colors.primary)
        assertTrue(silent > 0 && loud > silent * 1.2, "$silent $loud")
    }

    private fun assertShows() {
        assertFollows(controller.get()) { loudness.value = if (it) 1f else 0f }
        assertEquals(0, controller.get().pixels(colors.error))
        state = TurnState.Ended(Answer.NotUnderstood, screen = Screen.PANEL)
        compose.waitUntil(5_000) { controller.get().pixels(colors.error) > 500 }
    }

    @Test
    fun `the main screen draws the loudness and the look of its state`() {
        show { ListeningScreen(state, loudness, problem = false, {}, {}, {}, {}, {}, {}) }
        assertShows()
    }

    @Test
    fun `the panel draws the loudness and the look of its state`() {
        show { AssistPanel(state, loudness, {}, {}) }
        assertShows()
    }

    @Test
    fun `the main screen follows the Session's own microphone`() {
        controller.setup()
        assertFollowsMicrophone(MainActivity::class.java) {
            application.turnMachine.send(TurnEvent.Listen(Screen.MAIN))
        }
    }

    @Test
    fun `the panel of the gesture follows the Session's own microphone`() {
        controller.setup()
        assertFollowsMicrophone(AssistActivity::class.java) {}
    }

    private fun assertFollowsMicrophone(screen: Class<out ComponentActivity>, listen: () -> Unit) {
        shadowOf(application).grantPermissions(Manifest.permission.RECORD_AUDIO)
        val sounds = Channel<ByteArray>(Channel.UNLIMITED)
        application.sounds = sounds
        Robolectric.buildActivity(screen).use { opened ->
            opened.setup()
            listen()
            fun give(sound: ByteArray) {
                sounds.trySend(sound)
                ShadowLooper.idleMainLooper()
            }
            // The first sound starts the start sound, which ends at once.
            give(QUIET)
            assertEquals(Phase.LISTENING, assertIs<TurnState.InSession>(application.turnMachine.state.value).phase)
            assertFollows(opened.get()) { give(if (it) SHOUT else QUIET) }
        }
    }

    private fun assertThemeIs(expected: (Activity) -> ColorScheme, fixed: ColorScheme) {
        lateinit var used: ColorScheme
        show { OffkaTheme { used = MaterialTheme.colorScheme } }
        fun ColorScheme.roles() = listOf(primary, onPrimary, tertiary, error, surface, onSurface, surfaceContainer)
        assertEquals(expected(controller.get()).roles(), used.roles())
        // Not the library's own.
        assertNotEquals(fixed.roles(), used.roles())
    }

    @Test
    fun `the colors are the phone's light ones`() = assertThemeIs(::dynamicLightColorScheme, lightColorScheme())

    @Test
    @Config(qualifiers = "+night")
    fun `at night the colors are the phone's dark ones`() =
        assertThemeIs(::dynamicDarkColorScheme, darkColorScheme())

    /** As in Android's settings, so that it reaches dialogs too. */
    private fun enlargeText() = RuntimeEnvironment.setFontScale(2f)

    @Test
    @Config(qualifiers = "w320dp-h480dp")
    fun `both buttons of the log are whole with text at 200 percent`() {
        enlargeText()
        val pressed = mutableListOf<String>()
        show { LogScreen(LogContent.Entries(listOf("wpis")), false, { pressed += "share" }, { pressed += "clear" }) }
        val list = compose.onNode(hasScrollToNodeAction())
        val width = compose.onNode(isRoot()).fetchSemanticsNode().size.width
        listOf(LogText.SHARE, LogText.CLEAR).forEach { name ->
            list.performScrollToNode(hasText(name))
            val button = compose.onNodeWithText(name)
            val node = button.assertIsDisplayed().fetchSemanticsNode()
            // Not cut off and not squeezed into a narrow column.
            assertEquals(node.size.width.toFloat(), node.boundsInRoot.width, name)
            assertTrue(node.boundsInRoot.right <= width && node.size.width > node.size.height, "$name ${node.size}")
        }
        compose.onNodeWithText(LogText.SHARE).performClick()
        compose.onNodeWithText(LogText.CLEAR).performClick()
        compose.onNodeWithText(LogText.CLEAR_QUESTION).assertIsDisplayed()
        compose.onNodeWithText(LogText.CLEAR_YES).assertIsDisplayed().performClick()
        assertEquals(listOf("share", "clear"), pressed)
    }

    @Test
    @Config(qualifiers = SMALL_LANDSCAPE)
    fun `below a long answer the button of the panel can be reached with text at 200 percent`() {
        enlargeText()
        state = TurnState.Ended(Answer.OtherAppOpened("Bardzo długa nazwa ".repeat(12).trim()), screen = Screen.PANEL)
        show { AssistPanel(state, loudness, { actions += it }, {}) }
        compose.onNodeWithText(state.displayText).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(TurnAction.LISTEN_AGAIN.label).performScrollTo().assertIsDisplayed().performClick()
        assertEquals(listOf(TurnAction.LISTEN_AGAIN), actions)
    }

    private companion object {
        const val SMALL_LANDSCAPE = "w640dp-h360dp-land"
        val SHOUT = ByteArray(640) { if (it % 4 < 2) 0x7F else 0x80.toByte() }

        /** Not zeros, which would mean that the microphone does not run. */
        val QUIET = ByteArray(640) { if (it % 2 == 0) 1 else 0 }
    }
}
