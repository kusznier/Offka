package app.kusz.offka.core.interpret

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MessageRulesTest {
    @Test
    fun `notification phrases accept greetings and courtesies`() {
        val summaries = listOf("Co mam w powiadomieniach?", "Jakie mam powiadomienia?", "Co przyszło?", "Sprawdź powiadomienia")
        val readings = listOf("Przeczytaj wiadomość", "Przeczytaj powiadomienie", "Przeczytaj ostatnią wiadomość")
        for (phrase in summaries + readings) {
            for (prefix in listOf("", "Hej, ", "Proszę ")) {
                assertCommand(Command.ReadNotifications(phrase in readings), prefix + phrase)
            }
        }
    }

    private fun sms(address: SpokenAddress) = Command.SendSms(address)

    private fun assertCommand(expected: Interpretation, phrase: String) = assertEquals(expected, interpret(phrase), phrase)

    @Test
    fun `a colon tells the name from the text, which gets a capital first letter and nothing else`() {
        assertCommand(sms(SpokenAddress.Split("Karoli", "Będę za 5 minut")), "Wyślij SMS do Karoli: będę za 5 minut")
        assertCommand(sms(SpokenAddress.Split("Karoli Nowak", "Będę później.")), "Napisz SMS do Karoli Nowak: będę później.")
        assertCommand(sms(SpokenAddress.Split("Karoli", "Kup mleko, proszę")), "Proszę, napisz do Karoli: kup mleko, proszę")
        assertCommand(sms(SpokenAddress.Split("Karoli", "Ok")), "Wyślij SMS-a do Karoli : ok")
    }

    @Test
    fun `without a colon the words after do are kept for the contacts to split`() {
        assertCommand(sms(SpokenAddress.Unsplit("Karoli Nowak będę później")), "Napisz do Karoli Nowak będę później")
        assertCommand(sms(SpokenAddress.Unsplit("Karoli")), "Wyślij SMS do Karoli")
        assertCommand(sms(SpokenAddress.Unsplit("Karoli")), "Napisz SMS do Karoli")
        assertCommand(sms(SpokenAddress.Unsplit("Karoli")), "Wyślij esemesa do Karoli")
    }

    @Test
    fun `wiadomość, eska and a message without a verb are understood too`() {
        assertCommand(sms(SpokenAddress.Unsplit("Karoli")), "Napisz wiadomość do Karoli")
        assertCommand(sms(SpokenAddress.Unsplit("Karoli")), "Wyślij wiadomość do Karoli")
        assertCommand(sms(SpokenAddress.Split("Karoli", "Będę później")), "Napisz wiadomość do Karoli: będę później")
        assertCommand(sms(SpokenAddress.Split("Karoli", "Będę później")), "Wiadomość do Karoli: będę później")
        assertCommand(sms(SpokenAddress.Unsplit("Karoli")), "SMS do Karoli")
        assertCommand(sms(SpokenAddress.Split("Karoli", "Będę później")), "SMS do Karoli: będę później")
        assertCommand(sms(SpokenAddress.Unsplit("Karoli")), "Eska do Karoli")
        assertCommand(sms(SpokenAddress.Unsplit("Karoli")), "Napisz mi wiadomość do Karoli")
        assertCommand(sms(SpokenAddress.Unsplit("Karoli")), "Wyślij mi SMS do Karoli")
        assertCommand(sms(SpokenAddress.Unsplit("Karoli")), "Napisz s m s do Karoli")
        assertCommand(sms(SpokenAddress.Unsplit("Mateusz Puro.")), "„Wyśli wiadomość do Mateusz Puro.”")
        assertCommand(sms(SpokenAddress.Split("Karoli", "Będę.")), "„Napisz do Karoli: będę.”")
        assertTrue(interpret("Wyśli do Karoli") !is Command.SendSms)
    }

    @Test
    fun `a colon inside a time is no end of the name`() {
        assertCommand(sms(SpokenAddress.Unsplit("Karoli będę o 17:30")), "Napisz do Karoli będę o 17:30")
        assertCommand(sms(SpokenAddress.Split("Karoli", "Będę o 17:30")), "Napisz do Karoli: będę o 17:30")
    }

    @Test
    fun `a text that sounds like another command is still a message`() {
        listOf(
            "Napisz do Karoli: zagraj coś" to "Zagraj coś",
            "Napisz do Karoli: prowadź do domu" to "Prowadź do domu",
            "Napisz do Karoli: zadzwoń do mnie" to "Zadzwoń do mnie",
            "Napisz do Karoli: pauza" to "Pauza",
        ).forEach { (phrase, text) -> assertCommand(sms(SpokenAddress.Split("Karoli", text)), phrase) }
    }

    @Test
    fun `WhatsApp in the text is only a word`() {
        assertCommand(sms(SpokenAddress.Split("Karoli", "Zainstaluj WhatsAppa")), "Napisz do Karoli: zainstaluj WhatsAppa")
        assertCommand(Command.SendWhatsApp(SpokenAddress.Split("Karoli", "Zainstaluj go")), "Napisz na WhatsAppie do Karoli: zainstaluj go")
    }

    @Test
    fun `a colon with nothing after it leaves the text missing`() {
        assertCommand(sms(SpokenAddress.Split("Karoli", null)), "Wyślij SMS do Karoli:")
    }

    @Test
    fun `on WhatsApp it is never an SMS`() {
        assertCommand(
            Command.SendWhatsApp(SpokenAddress.Unsplit("Karoli na WhatsApp"), SpokenAddress.Split("Karoli", null)),
            "Wyślij SMS do Karoli na WhatsApp",
        )
        assertCommand(
            Command.SendWhatsApp(SpokenAddress.Split("Karoli", "Będę za 5 minut")),
            "Napisz do Karoli na WhatsAppie: będę za 5 minut",
        )
        listOf(
            "Napisz na Whatsappie do Karoli", "Wyślij wiadomość na WhatsApp do Karoli",
            "Przez WhatsApp napisz do Karoli", "Napisz do na WhatsApp Karoli", "Wyślij WhatsApp do Karoli",
        ).forEach { assertCommand(Command.SendWhatsApp(SpokenAddress.Unsplit("Karoli")), it) }
    }

    @Test
    fun `what is no message command`() {
        listOf(
            "Wyślij do Karoli", "Wyślij SMS", "Napisz do", "Napisz SMS", "Wyślij", "Napisz Karoli coś",
            "SMS", "Wiadomość", "Wyślij wiadomość", "Napisz wiadomość",
        )
            .forEach { assertTrue(interpret(it) !is Command.SendSms, it) }
    }

    @Test
    fun `printing reveals nothing said`() {
        assertEquals("SendWhatsApp", Command.SendWhatsApp(SpokenAddress.Split("Karoli", "Tekst")).toString())
        assertEquals("SendSms", sms(SpokenAddress.Split("Karoli", "Tekst")).toString())
        assertEquals("Split", SpokenAddress.Split("Karoli", "Tekst").toString())
        assertEquals("Unsplit", SpokenAddress.Unsplit("Karoli tekst").toString())
        assertEquals("SendWhatsApp", Command.SendWhatsApp(SpokenAddress.Split("Karoli", "Tekst")).toString())
        assertEquals("SendSms", sms(SpokenAddress.Unsplit("Karoli")).kind)
    }

    @Test
    fun `only a clear yes sends, nie refuses, anuluj cancels and the rest is unclear`() {
        listOf(
            "Tak", "tak, wyślij", "Tak, tak", "Tak, proszę", "Tak, wyślij SMS-a", "Tak, wyślij wiadomość",
        ).forEach {
            assertEquals(SendingAnswer.SEND, sendingAnswer(it), it)
        }
        listOf("Nie", "nie, nie", "Nie wysyłaj", "Proszę, nie").forEach {
            assertEquals(SendingAnswer.REFUSE, sendingAnswer(it), it)
        }
        listOf("Anuluj", "Nie, anuluj", "Tak, anuluj", "ANULUJ!").forEach {
            assertEquals(SendingAnswer.CANCEL, sendingAnswer(it), it)
        }
        listOf("Wyślij", "Tak, ale nie teraz", "", "Proszę", "Taki", "Karola", "Tak, nie", "Może").forEach {
            assertEquals(SendingAnswer.UNCLEAR, sendingAnswer(it), it)
        }
    }

    @Test
    fun `anuluj is told from nie`() {
        assertTrue(isCancelling("Anuluj"))
        assertEquals(false, isCancelling("Nie"))
    }
}
