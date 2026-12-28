package app.kusz.offka.surface

import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import app.kusz.offka.core.turn.TurnLook
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** Endless motion stands still in tests as long as Compose moves the clock by itself. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StateShapeTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java)
    private var look by mutableStateOf(TurnLook.READY)
    private val loudness = MutableStateFlow(0f)
    private lateinit var colors: ColorScheme

    @AfterTest
    fun tearDown() {
        setAnimations(true)
        controller.close()
    }

    private fun show() {
        controller.setup()
        controller.get().setContent {
            OffkaTheme {
                colors = MaterialTheme.colorScheme
                Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.White), Alignment.Center) {
                    StateShape(look, loudness, SIZE.dp)
                }
            }
        }
        compose.waitForIdle()
    }

    /** How wide and high the drawn shape is. */
    private data class Drawn(val width: Int, val height: Int, val color: Int)

    private fun drawn(): Drawn {
        compose.waitForIdle()
        val bitmap = controller.get().draw()
        val x = (0 until bitmap.width).filter { x -> (0 until bitmap.height).any { bitmap.getPixel(x, it) != Color.WHITE } }
        val y = (0 until bitmap.height).filter { y -> (0 until bitmap.width).any { bitmap.getPixel(it, y) != Color.WHITE } }
        val color = bitmap.getPixel(bitmap.width / 2, bitmap.height / 2)
        return Drawn(x.last() - x.first() + 1, y.last() - y.first() + 1, color)
    }

    /** The polygons come from another thread. */
    private fun assertColor(expected: Int) = compose.waitUntil(5_000) { drawn().color == expected }

    private fun assertWidth(expected: Int) = compose.waitUntil(5_000) { abs(drawn().width - expected) <= 3 }

    @Test
    fun `each look has the color for it`() {
        show()
        mapOf(
            TurnLook.READY to colors.secondary,
            TurnLook.LISTENING to colors.primary,
            TurnLook.ASKING to colors.tertiary,
            TurnLook.WORKING to colors.primary,
            TurnLook.SPEAKING to colors.primary,
            TurnLook.DONE to colors.primary,
            TurnLook.PROBLEM to colors.error,
        ).also { assertEquals(TurnLook.entries.toSet(), it.keys) }.forEach { (shown, color) ->
            look = shown
            assertColor(color.toArgb())
        }
    }

    @Test
    fun `it is small at first, and grows with the voice up to its place and back`() {
        show()
        val small = drawn().width
        look = TurnLook.LISTENING
        compose.waitUntil(5_000) { drawn().width > small }
        val silent = drawn().width
        loudness.value = 0.5f
        val voice = drawn().width
        loudness.value = 1f
        val shout = drawn()
        assertTrue(silent < voice && voice < shout.width, "$small $silent $voice $shout")
        assertTrue(shout.width in SIZE - 6..SIZE && shout.height <= SIZE, "$shout")
        loudness.value = 0f
        assertWidth(silent)
    }

    @Test
    fun `the loudness is not shown while nothing is listened for`() {
        show()
        (TurnLook.entries - TurnLook.LISTENING - TurnLook.ASKING).forEach {
            look = it
            loudness.value = 0f
            val before = settled()
            loudness.value = 1f
            assertEquals(before, settled(), "$it")
        }
    }

    @Test
    fun `with animations turned off it changes at once and does not follow the voice`() {
        setAnimations(false)
        show()
        look = TurnLook.LISTENING
        val silent = settled()
        loudness.value = 1f
        assertEquals(silent, settled())
        look = TurnLook.PROBLEM
        assertEquals(colors.error.toArgb(), drawn().color)
    }

    /** Once the polygons have come from the other thread and nothing has changed for a while. */
    private fun settled(): Drawn {
        var last = drawn()
        var same = 0
        while (same < 5) {
            Thread.sleep(10)
            val now = drawn()
            same = if (now == last) same + 1 else 0
            last = now
        }
        return last
    }

    /** With the clock stopped, so that endless motion runs. The pause lets the polygons come from the other thread. */
    private fun step(frames: Int = 1) = repeat(frames) {
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
        Thread.sleep(5)
    }

    private fun showStepped(first: TurnLook) {
        look = first
        compose.mainClock.autoAdvance = false
        show()
        step(150)
    }

    private fun assertMoves(expected: Boolean) = listOf(TurnLook.WORKING, TurnLook.SPEAKING).forEach {
        look = it
        step(150)
        val before = controller.get().draw()
        val moved = (1..4).any {
            step(10)
            !controller.get().draw().sameAs(before)
        }
        assertEquals(expected, moved, "$it")
    }

    @Test
    fun `it goes on moving while OFFKA works and speaks`() {
        showStepped(TurnLook.READY)
        assertMoves(true)
    }

    @Test
    fun `with animations turned off it never goes on moving`() {
        setAnimations(false)
        showStepped(TurnLook.READY)
        assertMoves(false)
    }

    @Test
    fun `it comes to rest without a jump when speaking ends`() {
        showStepped(TurnLook.SPEAKING)
        // Where it is largest, which is where a jump would be too.
        val largest = List(100) { step(); drawn().width }.max()
        while (drawn().width < largest - 2) step()
        look = TurnLook.DONE
        val widths = listOf(drawn().width) + List(60) { step(); drawn().width }
        val jumps = widths.zipWithNext { a, b -> abs(a - b) }
        assertTrue(widths.first() - widths.last() > 25 && jumps.max() <= 15, "$widths")
    }

    private companion object {
        /** In dp, which are pixels here. */
        const val SIZE = 200
    }
}
