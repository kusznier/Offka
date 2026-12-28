package app.kusz.offka.action

import kotlin.test.Test
import kotlin.test.assertEquals

/** The parts OFFKA makes itself when Android does not divide a long text without the phone-state permission. */
class DivideTextTest {
    @Test
    fun `a short text is one part`() {
        assertEquals(listOf("Będę za 5 minut"), divideText("Będę za 5 minut"))
        assertEquals(listOf("a".repeat(160)), divideText("a".repeat(160)))
        assertEquals(listOf("ą".repeat(70)), divideText("ą".repeat(70)))
    }

    @Test
    fun `a Polish letter makes parts of 67`() {
        val text = "Hej mordo co słychać jak się masz? ".repeat(6)
        val parts = divideText(text)
        assertEquals(text, parts.joinToString(""))
        assertEquals(List(parts.size - 1) { 67 }, parts.dropLast(1).map { it.length })
        assertEquals(4, parts.size)
    }

    @Test
    fun `without Polish letters parts have 153 and the extension counts twice`() {
        val parts = divideText("a".repeat(161))
        assertEquals(listOf(153, 8), parts.map { it.length })
        assertEquals(listOf(152, 8), divideText("€" + "a".repeat(159)).map { it.length })
    }

    @Test
    fun `a pair of surrogates stays together`() {
        val text = "ą".repeat(66) + "😀" + "bbbb"
        val parts = divideText(text)
        assertEquals(listOf(66, 6), parts.map { it.length })
        assertEquals(text, parts.joinToString(""))
    }
}
