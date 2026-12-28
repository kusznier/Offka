package app.kusz.offka.core.answer

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AppPronunciationsTest {
    @Test
    fun `popular app names are said in Polish`() {
        assertEquals("Mesendżer", readAloud("Messenger"))
        assertEquals("Fejsbuk", readAloud("Facebook"))
        assertEquals("Makdonalds", readAloud("McDonald's"))
        assertEquals("Gugl Meps", readAloud("Google Maps"))
        assertEquals("Netfliks", readAloud("Netflix"))
        assertEquals("Spotifaj", readAloud("Spotify"))
        assertEquals("Jutub", readAloud("YouTube"))
        assertEquals("Tik Tok", readAloud("TikTok"))
        assertEquals("Łatsap", readAloud("WhatsApp"))
        assertEquals("Otwieram: Gugl Meps.", readAloud("Otwieram: Google Maps."))
        assertEquals("w Łatsapie", readAloud("w WhatsApp"))
        assertEquals("w Łatsapie", readAloud("w WhatsAppie"))
    }

    @Test
    fun `longer names win and lower-case words stay`() {
        assertEquals("Uber Its", readAloud("Uber Eats"))
        assertEquals("Gugl Meps", readAloud("Google Maps"))
        assertEquals("Nie mam aplikacji Akszyn.", readAloud("Nie mam aplikacji Action."))
        assertEquals("Wysłano action do shopa.", readAloud("Wysłano action do shopa."))
    }

    @Test
    fun `every dictionary entry is read as its Polish spelling`() {
        for ((name, spoken) in APP_PRONUNCIATIONS) {
            assertEquals(spoken, readAloud(name), name)
            assertTrue(spoken.isNotBlank(), name)
        }
    }
}
