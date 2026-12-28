package app.kusz.offka.surface

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.kusz.offka.core.calendar.CalendarText
import app.kusz.offka.core.home.HomeText
import app.kusz.offka.core.names.NamesText
import app.kusz.offka.core.options.OptionsText
import app.kusz.offka.core.readiness.ReadinessText
import app.kusz.offka.core.turn.Answer
import app.kusz.offka.core.turn.Phase
import app.kusz.offka.core.turn.SessionId
import app.kusz.offka.core.turn.TurnAction
import app.kusz.offka.core.turn.TurnState
import app.kusz.offka.core.turn.displayText
import app.kusz.offka.core.turn.label
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The main screen as a whole, with its menu, and the panel's motion. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = PORTRAIT)
class MainMenuTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java)
    private val session = TurnState.InSession(SessionId(1), Phase.LISTENING)
    private var state by mutableStateOf<TurnState>(TurnState.Idle)
    private var problem by mutableStateOf(false)
    private var fontScale = 1f
    private lateinit var inputMode: InputModeManager
    private val loudness = MutableStateFlow(0f)
    private val opened = mutableListOf<String>()
    private val actions = mutableListOf<TurnAction>()

    @AfterTest
    fun tearDown() {
        setAnimations(true)
        controller.close()
    }

    private fun show() {
        controller.setup()
        controller.get().setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                inputMode = LocalInputModeManager.current
                ListeningScreen(
                    state, loudness, problem,
                    onAction = { actions += it },
                    onHome = { opened += HomeText.TITLE },
                    onNames = { opened += NamesText.TITLE },
                    onCalendar = { opened += CalendarText.TITLE },
                    onReadiness = { opened += ReadinessText.TITLE },
                    onOptions = { opened += OptionsText.TITLE },
                )
            }
        }
        compose.waitForIdle()
    }

    private val button get() = compose.onNodeWithContentDescription("Menu", substring = true)

    private fun assertOpen(open: Boolean) {
        button.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, if (open) "Otwarte" else "Zamknięte"))
        ENTRIES.forEach {
            assertEquals(if (open) 1 else 0, compose.onAllNodesWithText(it).fetchSemanticsNodes().size, it)
        }
    }

    @Test
    fun `the button opens and closes the menu, whose entries stand in order above it`() {
        show()
        assertOpen(false)
        button.assertHeightIsAtLeast(48.dp).performClick()
        assertOpen(true)
        val tops = ENTRIES.map { compose.onNodeWithText(it).assertIsDisplayed().getUnclippedBoundsInRoot().top }
        assertEquals(tops.sorted().distinct(), tops)
        assertTrue(tops.last() < button.getUnclippedBoundsInRoot().top)
        button.performClick()
        assertOpen(false)
        assertEquals(emptyList(), opened)
    }

    @Test
    fun `two quick touches leave the menu closed and open nothing`() {
        show()
        compose.mainClock.autoAdvance = false
        button.performTouchInput {
            down(center); up()
            advanceEventTime(80)
            down(center); up()
        }
        compose.mainClock.autoAdvance = true
        assertOpen(false)
        assertEquals(emptyList(), opened)
    }

    @Test
    fun `an entry opens its screen once and closes the menu`() {
        show()
        ENTRIES.forEach { name ->
            button.performClick()
            compose.onNodeWithText(name).assertHeightIsAtLeast(48.dp)
            compose.onNodeWithText(name).performTouchInput {
                down(center); up()
                advanceEventTime(80)
                down(center); up()
            }
            assertOpen(false)
        }
        assertEquals(ENTRIES, opened)
    }

    @Test
    fun `back and a touch beside the menu close it, and a Session goes on`() {
        state = session
        show()
        button.performClick()
        compose.waitForIdle()
        compose.runOnUiThread { controller.get().onBackPressedDispatcher.onBackPressed() }
        assertOpen(false)
        button.performClick()
        compose.onNode(isRoot()).performTouchInput { down(Offset(5f, 5f)); up() }
        assertOpen(false)
        assertEquals(emptyList(), actions)
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNodeWithText(TurnAction.CANCEL.label).performClick()
        assertEquals(listOf(TurnAction.CANCEL), actions)
    }

    @Test
    fun `a double tap beside the menu does not press the button behind it`() = assertDoubleTapOnlyCloses()

    @Test
    fun `nor with animations turned off`() {
        setAnimations(false)
        assertDoubleTapOnlyCloses()
    }

    private fun assertDoubleTapOnlyCloses() {
        state = session
        show()
        val behind = compose.onNodeWithText(TurnAction.CANCEL.label).fetchSemanticsNode().boundsInRoot
        // Left of the entries.
        val place = Offset(behind.left + 3, behind.center.y)
        button.performClick()
        assertOpen(true)
        compose.mainClock.autoAdvance = false
        fun tap() {
            compose.onNode(isRoot()).performTouchInput { down(place); up() }
            compose.waitForIdle()
        }
        tap()
        compose.mainClock.advanceTimeBy(200)
        // The first half has closed the menu.
        button.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Zamknięte"))
        tap()
        compose.mainClock.autoAdvance = true
        assertOpen(false)
        assertEquals(emptyList(), actions)
        compose.mainClock.advanceTimeBy(1_000)
        tap()
        compose.waitForIdle()
        assertEquals(listOf(TurnAction.CANCEL), actions)
    }

    @Test
    fun `behind the open menu a screen reader and a keyboard find nothing`() {
        state = session
        show()
        val cancel = compose.onNodeWithText(TurnAction.CANCEL.label)
        // Buttons take the focus only from a keyboard, and a touch would end that.
        compose.runOnUiThread { inputMode.requestInputMode(InputMode.Keyboard) }
        compose.waitForIdle()
        assertEquals(InputMode.Keyboard, inputMode.inputMode)
        cancel.requestFocus().assertIsFocused()
        button.performSemanticsAction(SemanticsActions.OnClick)
        cancel.assertDoesNotExist()
        compose.onNodeWithText(session.displayText).assertDoesNotExist()
        button.performSemanticsAction(SemanticsActions.OnClick)
        cancel.assertIsDisplayed().assertIsNotFocused()
    }

    @Test
    fun `the open menu stays when the Session ends`() {
        state = session
        show()
        button.performClick()
        state = TurnState.Ended(Answer.NotUnderstood)
        compose.waitForIdle()
        assertOpen(true)
    }

    @Test
    fun `a real problem is told at the button and at Gotowość, and nowhere else`() {
        problem = true
        show()
        compose.onNodeWithContentDescription("Menu, jest problem").performClick()
        val told = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Jest problem")
        compose.onNode(told).assert(SemanticsMatcher("Gotowość") { node ->
            node.config[SemanticsProperties.Text].any { it.text == ReadinessText.TITLE }
        })
        problem = false
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Menu").assertIsDisplayed()
        compose.onNode(told).assertDoesNotExist()
    }

    @Test
    fun `text at 200 percent keeps everything reachable`() = assertReachable()

    @Test
    @Config(qualifiers = LANDSCAPE)
    fun `turned, with text at 200 percent, everything is reachable by scrolling`() = assertReachable()

    private fun assertReachable() {
        fontScale = 2f
        state = TurnState.Ended(Answer.NotUnderstood)
        show()
        compose.onNodeWithText(state.displayText).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(TurnAction.LISTEN_AGAIN.label).performScrollTo().performClick()
        assertEquals(listOf(TurnAction.LISTEN_AGAIN), actions)
        ENTRIES.forEach { name ->
            button.performClick()
            val entry = compose.onNodeWithText(name)
            // The menu scrolls only when its entries do not fit.
            val scrolls = compose.onAllNodes(hasText(name) and hasAnyAncestor(hasScrollAction()))
            if (scrolls.fetchSemanticsNodes().isNotEmpty()) entry.performScrollTo()
            entry.assertIsDisplayed().performClick()
        }
        assertEquals(ENTRIES, opened)
    }

    @Test
    fun `the entries spring out one after another`() {
        show()
        val (early, late) = positionsAfterTouch()
        assertNotEquals(late, early)
        assertTrue(early.first() == null && early.last() != null, "$early")
    }

    @Test
    fun `with animations turned off the entries are simply there`() {
        setAnimations(false)
        show()
        val (early, late) = positionsAfterTouch()
        assertEquals(late, early)
    }

    /** A tenth of a second after the button was touched, and long after it. */
    private fun positionsAfterTouch(): Pair<List<Rect?>, List<Rect?>> {
        compose.mainClock.autoAdvance = false
        button.performClick()
        repeat(6) { compose.mainClock.advanceTimeByFrame() }
        val early = positions()
        compose.mainClock.advanceTimeBy(3_000)
        val late = positions()
        assertTrue(late.none { it == null }, "$late")
        return early to late
    }

    /** Where the entries are, and null for those that are not there. */
    private fun positions() = ENTRIES.map { name ->
        compose.onAllNodesWithText(name).fetchSemanticsNodes().singleOrNull()?.boundsInRoot
    }

    @Test
    fun `the panel rises, and with animations turned off it is simply there`() {
        listOf(true, false).forEach { on ->
            setAnimations(on)
            Robolectric.buildActivity(ComponentActivity::class.java).use { panel ->
                compose.mainClock.autoAdvance = false
                panel.setup()
                panel.get().window.setBackgroundDrawable(ColorDrawable(Color.WHITE))
                panel.get().setContent { AssistPanel(session, loudness, onAction = {}, onDismiss = {}) }
                repeat(3) { compose.mainClock.advanceTimeByFrame() }
                fun top() = compose.onNodeWithText(session.displayText).fetchSemanticsNode().positionInRoot.y
                val early = top()
                compose.mainClock.advanceTimeBy(3_000)
                if (on) assertTrue(early > top()) else assertEquals(top(), early)
                compose.mainClock.autoAdvance = true
            }
        }
    }

    @Test
    fun `a change of loudness composes nothing again`() {
        state = session
        show()
        fun changes() = Recomposer.runningRecomposers.value.sumOf { it.changeCount }
        val before = changes()
        listOf(0.2f, 1f, 0.5f, 0f).forEach {
            loudness.value = it
            compose.waitForIdle()
        }
        assertEquals(before, changes())
        // The count does notice what is composed again.
        state = TurnState.Ended(Answer.NotUnderstood)
        compose.waitForIdle()
        assertTrue(changes() > before)
    }

    private companion object {
        val ENTRIES = listOf(
            HomeText.TITLE, NamesText.TITLE, CalendarText.TITLE, ReadinessText.TITLE, OptionsText.TITLE,
        )
    }
}

private const val PORTRAIT = "w411dp-h914dp"
private const val LANDSCAPE = "w914dp-h411dp-land"
