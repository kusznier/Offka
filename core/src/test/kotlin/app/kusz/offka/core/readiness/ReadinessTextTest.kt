package app.kusz.offka.core.readiness

import app.kusz.offka.core.port.CheckResult
import app.kusz.offka.core.port.MissingPermission
import app.kusz.offka.core.port.ReadinessItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReadinessTextTest {
    private fun line(item: ReadinessItem, result: CheckResult?) = ReadinessState(mapOf(item to result)).lines.single()

    private fun assertLine(
        item: ReadinessItem,
        result: CheckResult,
        text: String,
        fix: ReadinessFix?,
    ) {
        val line = line(item, result)
        assertEquals(text, line.text)
        assertEquals(fix, line.fix)
    }

    @Test
    fun `WhatsApp distinguishes an optional app from the switch and contacts permission`() {
        val item = ReadinessItem.WHATSAPP
        val missing = CheckResult.OPTIONAL_APP_MISSING
        assertFalse(ReadinessState(mapOf(item to missing)).hasProblem)
        assertEquals("WhatsApp", line(item, missing).title)
        assertLine(item, missing, "Wyłączone. Brakuje aplikacji WhatsApp.", null)
        assertLine(item, CheckResult.OFF, "Wyłączone w opcjach.", ReadinessFix.OPTIONS)
        assertLine(item, CheckResult.Missing(MissingPermission.CONTACTS),
            "Wyłączone. Brakuje uprawnienia do kontaktów.", ReadinessFix.APP_SETTINGS)
        assertLine(item, CheckResult.READY, "Gotowe", null)
    }

    @Test
    fun `every problem names what stops working, the advice and the screen that fixes it`() {
        val missing = CheckResult.APP_MISSING
        val notSetUp = CheckResult.NOT_SET_UP
        assertLine(
            ReadinessItem.ASSISTANT, notSetUp,
            "Gest asystenta nie uruchamia OFFKA. Wybierz OFFKA jako asystenta cyfrowego.",
            ReadinessFix.ASSISTANT_SETTINGS,
        )
        assertLine(
            ReadinessItem.MICROPHONE, notSetUp,
            "OFFKA nie słyszy poleceń. Zezwól na mikrofon w ustawieniach aplikacji.",
            ReadinessFix.APP_SETTINGS,
        )
        assertLine(
            ReadinessItem.HEADSET, notSetUp,
            "OFFKA nie słyszy przez słuchawki Bluetooth. " +
                "Zezwól na urządzenia w pobliżu w ustawieniach aplikacji.",
            ReadinessFix.APP_SETTINGS,
        )
        assertLine(
            ReadinessItem.HEADSET, CheckResult.OTHER_APP_USED,
            "Przycisk słuchawek uruchamia inną aplikację. Naciśnij go i wybierz OFFKA, Zawsze.",
            null,
        )
        assertLine(
            ReadinessItem.RECOGNITION, missing,
            "OFFKA nie rozpoznaje mowy. Zainstaluj lub włącz Marmalade STT.",
            null,
        )
        assertLine(
            ReadinessItem.RECOGNITION, notSetUp,
            "OFFKA nie rozpoznaje polskiej mowy. " +
                "W Marmalade STT, na karcie Silniki, pobierz silnik z językiem polskim.",
            ReadinessFix.MARMALADE,
        )
        assertLine(
            ReadinessItem.VOICE, notSetUp,
            "Odpowiedzi są tylko na ekranie. Wybierz silnik mowy z polskim głosem.",
            ReadinessFix.SPEECH_SETTINGS,
        )
        assertLine(
            ReadinessItem.PLAYBACK, notSetUp,
            "Czytanie powiadomień, odpowiadanie na wiadomości, sterowanie odtwarzaniem, pytanie „co gra” i tryb Nie przeszkadzać nie działają. " +
                "Zezwól OFFKA na dostęp do powiadomień.",
            ReadinessFix.NOTIFICATION_ACCESS,
        )
        assertLine(
            ReadinessItem.HOME, notSetUp,
            "„Prowadź do domu” nie działa. Zapisz dom na ekranie Dom.",
            ReadinessFix.HOME,
        )
        assertLine(
            ReadinessItem.CALLS, notSetUp,
            "Dzwonienie do kontaktów nie działa. Zezwól na kontakty i telefon w ustawieniach aplikacji.",
            ReadinessFix.APP_SETTINGS,
        )
        assertLine(
            ReadinessItem.CALENDAR, notSetUp,
            "Dodawanie i czytanie wydarzeń nie działa. Zezwól na kalendarz w ustawieniach aplikacji.",
            ReadinessFix.APP_SETTINGS,
        )
        assertLine(
            ReadinessItem.CLOCK, notSetUp,
            "Ustawianie minutników i budzików nie działa. Zezwól OFFKA na wyświetlanie nad innymi aplikacjami: " +
                "znajdź OFFKA na liście, która się otworzy.",
            ReadinessFix.DISPLAY_OVER_APPS,
        )
        assertLine(
            ReadinessItem.CLOCK, missing,
            "Ustawianie minutników i budzików nie działa. Zainstaluj lub włącz aplikację zegara.",
            null,
        )
        assertLine(
            ReadinessItem.VELA, missing,
            "Nawigacja z telefonu nie działa. Zainstaluj lub włącz Velę.",
            null,
        )
        assertLine(
            ReadinessItem.ARCHIVETUNE, missing,
            "Muzyka na życzenie nie działa. Zainstaluj ArchiveTune.",
            null,
        )
        assertLine(
            ReadinessItem.AARE, missing,
            "OFFKA nie działa w samochodzie. Zainstaluj lub włącz AARE.",
            null,
        )
        assertLine(
            ReadinessItem.AARE, notSetUp,
            "Przycisk głosowy nie uruchamia OFFKA, a nawigacja w samochodzie nie działa. " +
                "Wybierz OFFKA w ustawieniu AARE „Asystent głosowy”.",
            ReadinessFix.AARE,
        )
        assertEquals(
            "Sprawdź w samochodzie: AARE używa ostatnio otwartej nawigacji. Otwórz raz Velę z listy aplikacji AARE.",
            ReadinessText.CHECK_YOURSELF,
        )
    }

    @Test
    fun `a ready item says only that`() {
        (ReadinessItem.entries - ReadinessItem.RECOGNITION).forEach {
            assertLine(it, CheckResult.READY, "Gotowe", null)
            assertNull(line(it, CheckResult.READY).advice)
        }
    }

    @Test
    fun `ready Marmalade is still ready, with the advice and the button to Marmalade`() {
        assertLine(ReadinessItem.RECOGNITION, CheckResult.READY, "Gotowe", ReadinessFix.MARMALADE)
        assertEquals(ReadinessText.MARMALADE_ADVICE, line(ReadinessItem.RECOGNITION, CheckResult.READY).advice)
        assertFalse(ReadinessState(mapOf(ReadinessItem.RECOGNITION to CheckResult.READY)).hasProblem)
    }

    @Test
    fun `the Marmalade advice names the engines, Polish, the setting and where to look`() {
        listOf(
            "W Marmalade STT, na karcie Silniki, wybierz Cohere Transcribe 2 Nano lub Canary 1B v2",
            "język polski",
            "najpierw go pobierz",
            "Keep the engine loaded after use",
        ).forEach { assertTrue(it in ReadinessText.MARMALADE_ADVICE, it) }
    }

    @Test
    fun `the Marmalade advice is added whenever Marmalade is installed, without changing the item`() {
        assertLine(
            ReadinessItem.RECOGNITION, CheckResult.NOT_SET_UP,
            "OFFKA nie rozpoznaje polskiej mowy. " +
                "W Marmalade STT, na karcie Silniki, pobierz silnik z językiem polskim.",
            ReadinessFix.MARMALADE,
        )
        assertEquals(ReadinessText.MARMALADE_ADVICE, line(ReadinessItem.RECOGNITION, CheckResult.NOT_SET_UP).advice)
        assertLine(
            ReadinessItem.RECOGNITION, CheckResult.NOT_CHECKED,
            "Nie udało się sprawdzić. W Marmalade STT, na karcie Silniki, pobierz silnik z językiem polskim.",
            ReadinessFix.MARMALADE,
        )
        assertEquals(ReadinessText.MARMALADE_ADVICE, line(ReadinessItem.RECOGNITION, CheckResult.NOT_CHECKED).advice)
        assertFalse(ReadinessState(mapOf(ReadinessItem.RECOGNITION to CheckResult.NOT_CHECKED)).hasProblem)
    }

    @Test
    fun `missing Marmalade gets no advice, nor does any other item`() {
        assertNull(line(ReadinessItem.RECOGNITION, CheckResult.APP_MISSING).advice)
        assertNull(line(ReadinessItem.RECOGNITION, null).advice)
        (ReadinessItem.entries - ReadinessItem.RECOGNITION).forEach { item ->
            listOf(CheckResult.NOT_SET_UP, CheckResult.NOT_CHECKED, CheckResult.APP_MISSING, CheckResult.OFF).forEach {
                assertNull(line(item, it).advice, "$item $it")
            }
        }
    }

    @Test
    fun `turned off in options is not a problem and opens options`() {
        ReadinessItem.entries.forEach {
            assertLine(it, CheckResult.OFF, "Wyłączone w opcjach.", ReadinessFix.OPTIONS)
        }
    }

    @Test
    fun `a missing permission is named and leads to its settings`() {
        mapOf(
            MissingPermission.CONTACTS to
                ("Brakuje uprawnienia do kontaktów." to ReadinessFix.APP_SETTINGS),
            MissingPermission.PHONE to
                ("Brakuje uprawnienia do telefonu." to ReadinessFix.APP_SETTINGS),
            MissingPermission.BLUETOOTH_CONNECT to
                ("Brakuje uprawnienia do urządzeń w pobliżu." to ReadinessFix.APP_SETTINGS),
            MissingPermission.NOTIFICATIONS to
                ("Brakuje dostępu do powiadomień." to ReadinessFix.NOTIFICATION_ACCESS),
            MissingPermission.CALENDAR to
                ("Brakuje uprawnienia do kalendarza." to ReadinessFix.APP_SETTINGS),
            MissingPermission.CALL_LOG to
                ("Brakuje uprawnienia do rejestru połączeń." to ReadinessFix.APP_SETTINGS),
        ).forEach { (permission, expected) ->
            assertLine(
                ReadinessItem.CALLS,
                CheckResult.Missing(permission),
                "Wyłączone. ${expected.first}",
                expected.second,
            )
        }
    }

    @Test
    fun `calling back has no switch any more and stands with the other off items`() {
        assertLine(
            ReadinessItem.CALL_BACK, CheckResult.OFF,
            "Wyłączone w opcjach.",
            ReadinessFix.OPTIONS,
        )
        assertEquals("Oddzwanianie", line(ReadinessItem.CALL_BACK, CheckResult.OFF).title)
        assertLine(
            ReadinessItem.CALL_BACK, CheckResult.Missing(MissingPermission.CALL_LOG),
            "Wyłączone. Brakuje uprawnienia do rejestru połączeń.",
            ReadinessFix.APP_SETTINGS,
        )
        assertLine(
            ReadinessItem.CALL_BACK, CheckResult.READY, "Gotowe", null,
        )
    }

    @Test
    fun `an unchecked item gives the advice without claiming that something is wrong`() {
        assertLine(
            ReadinessItem.VOICE, CheckResult.NOT_CHECKED,
            "Nie udało się sprawdzić. Wybierz silnik mowy z polskim głosem.",
            ReadinessFix.SPEECH_SETTINGS,
        )
        assertLine(
            ReadinessItem.AARE, CheckResult.NOT_CHECKED,
            "Nie udało się sprawdzić. Wybierz OFFKA w ustawieniu AARE „Asystent głosowy”.",
            ReadinessFix.AARE,
        )
    }

    @Test
    fun `every item is listed, with the problems first`() {
        val state = ReadinessState(
            mapOf(
                ReadinessItem.ASSISTANT to CheckResult.READY,
                ReadinessItem.MICROPHONE to null,
                ReadinessItem.RECOGNITION to CheckResult.NOT_CHECKED,
                ReadinessItem.HOME to CheckResult.NOT_SET_UP,
                ReadinessItem.VELA to CheckResult.APP_MISSING,
                ReadinessItem.HEADSET to CheckResult.OTHER_APP_USED,
                ReadinessItem.CALL_BACK to CheckResult.OFF,
                ReadinessItem.CALENDAR to CheckResult.Missing(MissingPermission.CALENDAR),
                ReadinessItem.PLAYBACK to CheckResult.OFF,
                ReadinessItem.VOICE to CheckResult.READY,
            ),
        )
        assertEquals(
            listOf(
                ReadinessItem.HOME,
                ReadinessItem.VELA,
                ReadinessItem.HEADSET,
                ReadinessItem.RECOGNITION,
                ReadinessItem.MICROPHONE,
                ReadinessItem.CALL_BACK,
                ReadinessItem.CALENDAR,
                ReadinessItem.PLAYBACK,
                ReadinessItem.ASSISTANT,
                ReadinessItem.VOICE,
            ),
            state.lines.map { it.item },
        )
    }

    @Test
    fun `only what surely does not work is a problem, and not what is turned off`() {
        fun hasProblem(vararg results: CheckResult?) =
            ReadinessState(ReadinessItem.entries.zip(results).toMap()).hasProblem

        val fine = listOf(CheckResult.READY, CheckResult.OFF, CheckResult.NOT_CHECKED, null) +
            MissingPermission.entries.map { CheckResult.Missing(it) }
        assertFalse(hasProblem(*fine.toTypedArray()))
        // How the missing permission for the microphone is reported, unlike the others.
        assertTrue(ReadinessState(mapOf(ReadinessItem.MICROPHONE to CheckResult.NOT_SET_UP)).hasProblem)
        listOf(CheckResult.APP_MISSING, CheckResult.NOT_SET_UP, CheckResult.OTHER_APP_USED).forEach {
            assertTrue(hasProblem(CheckResult.READY, it, CheckResult.OFF), "$it")
        }
    }
}
