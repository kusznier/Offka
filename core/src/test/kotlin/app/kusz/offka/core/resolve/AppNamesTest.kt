package app.kusz.offka.core.resolve

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AppNamesTest {
    private fun find(spoken: String, vararg names: String) = resolveApp(spoken, names.toList()) { it }

    private fun certain(vararg names: String) = Resolution.Ambiguous(names.toList(), similar = false)
    private fun similar(vararg names: String) = Resolution.Ambiguous(names.toList(), similar = true)

    @Test
    fun `a name written together is found when said apart, and the other way round`() {
        mapOf(
            ("Archive Tune" to "ArchiveTune"),
            ("archivetune" to "Archive Tune"),
            ("Archive Tune" to "Archive Tune"),
            ("You Tube Music" to "YouTube Music"),
            ("You Tube" to "YouTube Music"),
            ("audio book shelf" to "Audiobookshelf"),
            ("K9 Mail" to "K-9 Mail"),
            ("fdroid" to "F-Droid"),
            // More than one group.
            ("You Tube Re Vanced" to "YouTube ReVanced"),
            ("YouTube ReVanced" to "You Tube Re Vanced"),
            // Words after the ones that can be joined still count.
            ("You Tube jeden dwa trzy cztery" to "YouTube jeden dwa trzy cztery"),
        ).forEach { (spoken, name) ->
            assertEquals(Resolution.Unique(name), find(spoken, "Kalendarz", name, "Zegar"), "$spoken, $name")
        }
    }

    @Test
    fun `Polish names can be inflected`() {
        val names = arrayOf("Galeria", "Poczta", "Kalkulator", "Wiadomości", "Muzyka", "Tłumacz")
        mapOf(
            "Galerię" to "Galeria", "pocztę" to "Poczta", "Kalkulator" to "Kalkulator", "wiadomosci" to "Wiadomości",
            "Muzykę" to "Muzyka", "Tłumacza" to "Tłumacz",
        ).forEach { (spoken, name) -> assertEquals(Resolution.Unique(name), find(spoken, *names), spoken) }
    }

    @Test
    fun `the whole name wins at once over one of which it is a part`() {
        assertEquals(Resolution.Unique("Mapy"), find("Mapy", "Mapy offline", "Mapy", "Mapy turystyczne"))
        // Also inflected.
        assertEquals(Resolution.Unique("Poczta"), find("pocztę", "Poczta służbowa", "Poczta"))
        assertEquals(Resolution.Unique("Archive Tune"), find("ArchiveTune", "Archive Tune Beta", "Archive Tune"))
        assertEquals(certain("Mapy offline", "Mapy turystyczne"), find("Mapy", "Mapy offline", "Mapy turystyczne"))
        assertEquals(certain("Zegar", "Zegar"), find("Zegar", "Zegar", "Zegar", "Zegar światowy"))
    }

    @Test
    fun `a similar name is never certain`() {
        assertEquals(similar("Audiobookshelf"), find("Audiobuk szelf", "Spotify", "Audiobookshelf"))
        assertEquals(similar("Spotify"), find("Spotifaj", "Spotify", "Signal"))
        assertEquals(similar("Netflix"), find("Netfliksa", "Netflix", "Spotify"))
    }

    @Test
    fun `near misses fit nothing`() {
        listOf("Netfliksa", "Vela Vela", "Vel", "", "...", "Audio").forEach {
            assertEquals(Resolution.None, find(it, "Audiobookshelf", "Vela", "Spotify", "⭐"), it)
        }
    }

    @Test
    fun `a name written down as it sounds is similar`() {
        val names = arrayOf(
            "Audiobookshelf", "YouTube", "Facebook", "Messenger", "WhatsApp", "Spotify", "Skype", "Viber", "Google Maps",
            "Zoom", "Chrome", "Jellyfin", "Vela", "Netflix", "Kalendarz", "Zegar", "Mapy", "Wiadomości", "Aparat", "Signal",
            "GitHub", "ArchiveTune", "Twitch", "K-9 Mail", "Zdjęcia",
        )
        mapOf(
            "odiobuk szelf" to "Audiobookshelf",
            "Odio buk szelf" to "Audiobookshelf",
            "audio book self" to "Audiobookshelf",
            "audiobuk self" to "Audiobookshelf",
            "jutub" to "YouTube",
            "ju tjub" to "YouTube",
            "fejsbuk" to "Facebook",
            "fejs buka" to "Facebook",
            "mesendżer" to "Messenger",
            "łotsap" to "WhatsApp",
            "wats ap" to "WhatsApp",
            "skajp" to "Skype",
            "wajber" to "Viber",
            "gugl maps" to "Google Maps",
            "zum" to "Zoom",
            "krom" to "Chrome",
            "dżelifin" to "Jellyfin",
            "Wela" to "Vela",
            "arkajw tiun" to "ArchiveTune",
            "tłicz" to "Twitch",
        ).forEach { (spoken, name) -> assertEquals(similar(name), find(spoken, *names), spoken) }
        // Neither these nor an app that is there under its own name.
        listOf("lodówka", "bank", "Allegro", "Teams", "pogoda", "Tidal", "Olx", "Firefox", "Notatki", "mObywatel").forEach {
            assertEquals(Resolution.None, find(it, *names), it)
        }
        names.forEach { assertEquals(Resolution.Unique(it), find(it, *names), it) }
    }

    @Test
    fun `a better match by sound takes the place of a weaker one by letters`() {
        assertEquals(Resolution.Unique("Fejsbuk"), find("fejsbuk", "Facebook", "Fejsbuk"))
        // One letter away, but the other sounds the same.
        assertEquals(similar("Facebook"), find("fejsbuk", "Facebook", "Fejsbok"))
        // No better by sound, so the letters decide.
        assertEquals(similar("Fejsbok"), find("fejsbo", "Facebook", "Fejsbok"))
        assertEquals(similar("Fejsbud"), find("fejsbut", "Facebook", "Fejsbud"))
        assertEquals(similar("Netflix"), find("Netflis", "Netflix", "Netfilms"))
        assertEquals(similar("YouTube", "YouTube Music"), find("jutub", "YouTube", "YouTube Music", "Zegar"))
    }

    @Test
    fun `the name with mi is compared by letters before any is compared by sound`() {
        fun find(spoken: String, vararg names: String) = resolveApp(spoken, names.toList(), "mi $spoken") { it }
        // "Slak" sounds like Slack, but "mi slak" is only a letter away from the other.
        assertEquals(similar("Mislaki"), find("slak", "Slack", "Mislaki"))
        assertEquals(similar("Slack"), find("slak", "Slack", "Zegar"))
        assertEquals(Resolution.Unique("Mi Home"), find("Home", "Google Home", "Mi Home"))
        // Only with "mi".
        assertEquals(similar("Miface"), find("fejs", "Miface", "Zegar"))
        assertEquals(similar("Mi Drive"), find("drajw", "Mi Drive", "Zegar"))
    }

    /** Each rule has a word that comes out differently without it. */
    @Test
    fun `Polish spelling is reduced to sounds`() {
        mapOf(
            "skype" to "skipe", "szelf" to "Self", "czat" to "Cat", "dzira" to "Dira", "olx" to "olks",
            "audio" to "odio", "houm" to "hom", "tiun" to "tun", "jutjub" to "jutub", "skaip" to "skajp",
            "meil" to "mejl", "messenger" to "mesenger", "2002" to "2002",
        ).forEach { (word, sound) -> assertEquals(sound, polishSound(word), word) }
    }

    /** As above. */
    @Test
    fun `English spelling is written as a Pole hears it`() {
        mapOf(
            "whatsapp" to "lotsapp", "twitter" to "tlitter", "vela" to "wela", "notion" to "noszyn", "twitch" to "tlicz",
            "chrom" to "krom", "photos" to "fotos", "threema" to "trima", "slack" to "slak", "quizlet" to "klizlet",
            "cisco" to "sisko", "canva" to "kanwa", "chat" to "czat", "shazam" to "szazam", "jira" to "dzira",
            "gemini" to "dzemini", "youtub" to "jutub", "yahoo" to "jahu", "zoom" to "zum", "feedly" to "fidly",
            "steam" to "stim", "gmail" to "gmejl", "paypal" to "pejpal", "nightscout" to "najtskout", "shopify" to "szopifaj",
            "game" to "gejm", "facebook" to "fejsbuk", "viber" to "wajber", "drive" to "drajw", "skype" to "skajp",
            "files" to "fajls", "archivetune" to "arczajwtun", "google" to "gugl",
            // Unlike "a" in "game".
            "kalendarz" to "kalendarz", "galeria" to "galeria",
        ).forEach { (word, written) -> assertEquals(written, polishSpelling(word, w = "l"), word) }
        assertEquals("twitter", polishSpelling("twitter", w = "w"))
    }

    @Test
    fun `short names have to sound the same, and longer ones may be one or two sounds away`() {
        // By the number of sounds, with as many wrong ones as may be, and then one more.
        mapOf(
            "Skype" to ("skajp" to "skajb"),
            "Viber" to ("wajbel" to "waszbel"),
            "ArchiveTune" to ("arkajwtun" to "arkajwtum"),
            "Clockmaster" to ("klogmasder" to "glogmasder"),
            "Audiobookshelf" to ("odiopuk szelt" to "otiopuk szelt"),
        ).forEach { (name, spoken) ->
            assertEquals(similar(name), find(spoken.first, name, "Zegar"), spoken.first)
            assertEquals(Resolution.None, find(spoken.second, name, "Zegar"), spoken.second)
        }
        listOf("kron", "zun", "wel", "czap", "slag", "szum", "stin", "ols").forEach {
            assertEquals(Resolution.None, find(it, "Chrome", "Zoom", "Vela", "Chat", "Slack", "Steam", "Olx"), it)
        }
    }

    /** The search runs on the main thread. Counted and not timed, which would depend on the computer. */
    @Test
    fun `the search by letters and by sound is quick`() {
        assertEquals(16, spellings(List(12) { "slowo$it" }).size)
        fun count(spoken: String, names: List<String>): Int {
            var count = 0
            resolveApp(spoken, names, "mi $spoken", { count++ }) { it }
            return count
        }
        val usual = List(119) { "Długa${'a' + it % 26} Nazwa${'a' + it % 23} Shop$it" } + "Audiobookshelf"
        val long = List(300) { "Bardzo Długa${'a' + it % 26} Nazwa${'a' + it % 23} Aplikacji$it do testów" }
        listOf(
            Triple("odiobuk szelf", usual, 30_000),
            Triple("dłuka nasfa szop", usual, 50_000),
            Triple("a b c d e f g h", usual, 0),
            Triple("bardzo długa nazwa której nie ma wśród aplikacji na tym telefonie", long, 0),
            Triple("bardzo długi nazwy aplikacje testu", long, 1_000_000),
        ).forEach { (spoken, names, most) ->
            val count = count(spoken, names)
            assertTrue(count <= most, "$spoken: $count")
        }
    }
}
