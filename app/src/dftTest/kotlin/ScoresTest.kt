package app.kusz.wakeprobe

import app.kusz.offka.voice.*
import kotlin.test.*

class ScoresTest {
    private val scores = Scores()
    private val values = ArrayDeque<Float>()
    private val stream = Stream({ values.removeFirst() }, DEFAULT_THRESHOLD, 7)
    private fun applyThreshold(value: Float = DEFAULT_THRESHOLD) {
        scores.select(value)
        stream.configure(scores.requested, scores)
        scores.reset()
    }

    private fun feed(n: Int, score: Float, amplitude: Short = 100) {
        repeat(n) { values.addLast(score) }
        stream.feed(ShortArray(320 * n) { amplitude }, 320 * n)
    }

    @Test fun chunkPeakAndPauses() {
        applyThreshold()
        values.addAll(listOf(.1f, 1f, .5f, .2f, .1f))
        stream.feed(ShortArray(1600) { 50 }, 1600)
        feed(24, 0f, 0)
        assertEquals(1f, scores.view().active!!.peak)
        feed(1, 0f, 0)
        feed(7, .125f)
        feed(25, 0f, 0)
        val history = scores.view().history
        assertEquals(listOf("poniżej progu", "za krótko"), history.map { it.reason })
        assertEquals(.125f, history.first().sustained)
    }

    @Test fun sliderResetsPartialDecisionAndRearmsAfter25() {
        applyThreshold()
        feed(6, 1f)
        applyThreshold(.5f)
        feed(6, .5f)
        assertEquals(0, stream.hits)
        feed(1, .6f)
        assertEquals(1, stream.hits)
        feed(25, .3f, 0)
        feed(7, .9f)
        assertEquals("brak ponownej gotowości", scores.view().active!!.reason)
        feed(24, 0f, 0)
        assertFalse(scores.view().armed)
        feed(1, 0f, 0)
        feed(7, .5f)
        assertEquals(2, stream.hits)
        assertEquals(.5f, scores.view().history.last().sustained)
        applyThreshold()
        assertTrue(scores.view().history.isEmpty())
        assertTrue(scores.view().graph.isEmpty())
        assertFailsWith<IllegalArgumentException> { scores.select(.3f) }
    }

    @Test fun quietNoiseAndBounds() {
        repeat(1501) { scores.frame(0f, 4.0, false, true) }
        assertTrue(scores.view().history.isEmpty())
        repeat(30) {
            repeat(5) { scores.frame(.2f, 50.0, false, true) }
            repeat(25) { scores.frame(0f, 0.0, false, true) }
        }
        assertEquals(20, scores.view().history.size)
        assertEquals(1500, scores.view().graph.size)
        assertEquals(.2f, scores.view().graph[600])
        repeat(1500) { scores.frame(.1f, 500.0, false, true) }
        assertNull(scores.view().active)
        assertTrue(scores.view().graph.all { it == .1f })
    }
}
