package app.kusz.offka.core

import app.kusz.offka.core.answer.readAloud
import app.kusz.offka.core.interpret.Command
import app.kusz.offka.core.interpret.NotUnderstood
import app.kusz.offka.core.interpret.SpokenAddress
import app.kusz.offka.core.interpret.interpret
import app.kusz.offka.core.resolve.Resolution
import app.kusz.offka.core.resolve.resolveContact
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class PolishVoiceTest {
    @Test
    fun corpus() {
        val rows = checkNotNull(javaClass.getResource("/polish-voice.tsv")).readText().lines()
        for (row in rows.map { it.trimEnd('\r') }.filter(String::isNotBlank)) {
            val columns = row.split('\t')
            require(columns.size == 3) { row }
            val (kind, input, expected) = columns
            val result = interpret(input)
            when (kind) {
                "speak" -> assertEquals(expected, readAloud(input), row)
                "sms" -> assertEquals(Command.SendSms(SpokenAddress.Unsplit(expected)), result, row)
                "call" -> assertEquals(Command.Call(expected.substringBefore(' '), expected.substringAfter(' ')), result, row)
                "same" -> assertEquals(assertIs<Command>(interpret(expected), row), result, row)
                "reject" -> assertEquals(NotUnderstood, result, row)
                "whatsapp" -> assertEquals(
                    Command.SendWhatsApp(SpokenAddress.Unsplit(expected), SpokenAddress.Split(expected.substringBefore(" na "), null)),
                    result, row,
                )
                else -> error(row)
            }
        }
    }

    @Test
    fun `exact words and bounded suggestions in a thousand contacts`() {
        val karo = "Karo Testowa"
        val book = List(996) { "Kontakt$it" } + listOf("Karol", "Karolina", karo, "Żaneta")
        fun find(input: String) = resolveContact(input, book) { it }
        assertEquals(Resolution.Unique(karo), find("Karo"))
        for (input in listOf("Karoo", "Krao", "Caro")) {
            assertEquals(Resolution.Ambiguous(listOf(karo), true), find(input), input)
        }
        assertEquals(Resolution.Ambiguous(listOf("Żaneta"), true), find("Rzaneta"))
        assertEquals(Resolution.None, find("Kora"))
        assertEquals(Resolution.None, find("Kar"))
        assertEquals(Resolution.Ambiguous(listOf(karo, "Karo ABC"), false),
            resolveContact("Karo", book + "Karo ABC") { it })
    }
}
