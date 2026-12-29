package app.kusz.offka.voice

import kotlin.test.*

class BalancedScoresTest {
    private val scores = Scores()

    @Test fun timingAndSustained() {
        assertEquals(.75f, scores.requested)
        repeat(5) { scores.frame(.9f, 100.0, false, true) }
        assertNull(scores.view().active)
        repeat(14) { scores.frame(.75f, 100.0, false, true) }
        assertEquals(0f, scores.view().active!!.sustained)
        scores.frame(.8f, 100.0, true, false)
        assertEquals(220L, scores.view().time)
        repeat(49) { scores.frame(0f, 0.0, false, false) }
        assertEquals(.75f, scores.view().active!!.sustained)
        scores.frame(0f, 0.0, false, true)
        assertEquals(20L, scores.view().history.single().start)
        repeat(3000) { scores.frame(.1f, 0.0, false, true) }
        assertEquals(3000, scores.view().graph.size)
        scores.select(.5f)
        scores.reset()
        assertEquals(.5f, scores.view().threshold)
        assertTrue(scores.view().history.isEmpty())
        assertEquals(0L, scores.view().time)
    }
}
