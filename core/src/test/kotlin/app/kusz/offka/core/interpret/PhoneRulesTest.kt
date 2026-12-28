package app.kusz.offka.core.interpret

import app.kusz.offka.core.port.PlaybackAction
import app.kusz.offka.core.port.SoundKind
import app.kusz.offka.core.port.StepAmount
import app.kusz.offka.core.port.VolumeChange
import app.kusz.offka.core.port.VolumeDirection
import kotlin.test.Test
import kotlin.test.assertEquals

class PhoneRulesTest {
    private fun step(kind: SoundKind, direction: VolumeDirection, amount: StepAmount = StepAmount.NORMAL) =
        Command.ChangeVolume(VolumeChange.Step(kind, direction, amount))

    private fun assertCommand(expected: Command, phrase: String) = assertEquals(expected, interpret(phrase), phrase)

    @Test
    fun `changing the music by a step`() {
        listOf(
            "Ciszej", "ciszej.", "Ścisz muzykę", "Ściszyć muzykę?", "Przycisz trochę muzykę, proszę",
            "Możesz ściszyć muzykę?", "Czy możesz mi ściszyć muzykę?", "Zmniejsz głośność",
            "Zrób ciszej", "Daj ciszej", "Ustaw ciszej", "Muzyka ciszej", "Dźwięk ciszej",
        ).forEach { assertCommand(step(SoundKind.MUSIC, VolumeDirection.QUIETER), it) }
        listOf(
            "Głośniej", "Podgłoś muzykę", "Podgłośnij", "Zrób głośniej", "Daj głośniej", "Przygłoś",
            "Muzyka głośniej", "Dźwięk głośniej", "Zwiększ głośność",
        ).forEach { assertCommand(step(SoundKind.MUSIC, VolumeDirection.LOUDER), it) }
    }

    @Test
    fun `a large step is about three times the normal one`() {
        listOf("Dużo ciszej", "dużo ciszej", "Zrób dużo ciszej", "Dużo ciszej, proszę", "Ścisz muzykę dużo")
            .forEach { assertCommand(step(SoundKind.MUSIC, VolumeDirection.QUIETER, StepAmount.LARGE), it) }
        listOf("Dużo głośniej", "Zrób dużo głośniej", "Podgłoś dużo")
            .forEach { assertCommand(step(SoundKind.MUSIC, VolumeDirection.LOUDER, StepAmount.LARGE), it) }
    }

    @Test
    fun `OFFKA's voice changes in the same way`() {
        listOf("Mów ciszej", "mów ciszej, proszę", "Możesz mówić ciszej?", "Mówcie ciszej", "Mów mi ciszej")
            .forEach { assertCommand(step(SoundKind.ASSISTANT, VolumeDirection.QUIETER), it) }
        listOf("Mów głośniej", "Czy możesz mówić głośniej?")
            .forEach { assertCommand(step(SoundKind.ASSISTANT, VolumeDirection.LOUDER), it) }
        assertCommand(step(SoundKind.ASSISTANT, VolumeDirection.QUIETER, StepAmount.LARGE), "Mów dużo ciszej")
        assertCommand(step(SoundKind.ASSISTANT, VolumeDirection.LOUDER, StepAmount.LARGE), "Mów dużo głośniej")
    }

    @Test
    fun `muting the music`() {
        listOf("Wycisz muzykę", "Wycisz", "Wycisz dźwięk", "Czy możesz wyciszyć muzykę?", "Wycisz mi muzykę")
            .forEach { assertCommand(Command.ChangeVolume(VolumeChange.Mute), it) }
    }

    @Test
    fun `setting the volume by percent`() {
        listOf(
            "Głośność na 50 procent" to 50,
            "Ustaw głośność na 50 procent" to 50,
            "Zmien głośność na 50 procent" to 50,
            "Proszę, ustaw głośność na 50 procent" to 50,
            "Głośność 50 procent" to 50,
            "Głośność na pięćdziesiąt procent" to 50,
            "Muzyka na 50 procent" to 50,
            "Ustaw muzykę na 50 procent" to 50,
            "Dźwięk na 50%" to 50,
            "Głośność na 0 procent" to 0,
            "Głośność na 100 procent" to 100,
        ).forEach { (phrase, percent) ->
            assertCommand(Command.ChangeVolume(VolumeChange.Percent(percent)), phrase)
        }
    }

    @Test
    fun `unclear or other audio volume commands are not understood`() {
        listOf(
            "Ścisz dzwonek", "Głośniej alarm", "Wycisz połączenie", "Głośniej powiadomienie", "Podgłoś ring",
            "Głośność na 50 procent dzwonka", "Głośność na 101 procent", "Głośność na -5 procent",
            "Głośność na - 5 procent", "Głośność na -pięć procent", "Głośność na –5 procent",
            "Głośność na — 5 procent", "Głośność na − 5 procent", "Głośność na −pięć procent",
            "Ciszej i głośniej", "Mów ciszej muzykę", "Ustaw głośność", "Głośność na 50 procent muzyki",
        ).forEach { assertEquals(NotUnderstood, interpret(it), it) }
    }

    @Test
    fun `turning the flashlight on and off`() {
        listOf(
            "Włącz latarkę", "włącz latarkę, proszę", "Hej, włącz latarkę", "Czy możesz włączyć latarkę?",
            "Uruchom latarkę", "Włącz latarki",
        ).forEach { assertCommand(Command.SetFlashlight(true), it) }
        listOf(
            "Wyłącz latarkę", "wyłącz latarkę, proszę", "Możesz zgasić latarkę?", "Zgaś latarkę", "Wyłącz latarkę!"
        ).forEach { assertCommand(Command.SetFlashlight(false), it) }
        listOf("Włącz latarkę i radio", "Latarkę włącz", "Wyłącz światło i latarkę")
            .forEach { assertEquals(NotUnderstood, interpret(it), it) }
    }

    @Test
    fun `turning Do Not Disturb on and off`() {
        listOf(
            "Włącz nie przeszkadzać", "włącz tryb nie przeszkadzać", "Włącz nie przeszkadzać tryb",
            "Włącz nieprzeszkadzać", "Włącz tryb nieprzeszkadzać", "Możesz włączyć nie przeszkadzać?",
            "Proszę, włącz nie przeszkadzać",
        ).forEach { assertCommand(Command.SetDoNotDisturb(true), it) }
        listOf(
            "Wyłącz nie przeszkadzać", "Wyłącz tryb nie przeszkadzać", "Wyłącz nieprzeszkadzać",
            "Usuń tryb nie przeszkadzać", "Skasuj nie przeszkadzać", "Odwołaj tryb nie przeszkadzać",
            "Anuluj tryb nie przeszkadzać", "Zdejmij tryb nie przeszkadzać",
            "Możesz usunąć tryb nie przeszkadzać?", "Możesz skasować nie przeszkadzać?",
            "Możesz odwołać tryb nie przeszkadzać?", "Możesz anulować nie przeszkadzać?",
            "Możesz zdjąć tryb nie przeszkadzać?",
        ).forEach { assertCommand(Command.SetDoNotDisturb(false), it) }
        listOf(
            "Włącz nie przeszkadzać na godzinę", "Włącz nie przeszkadzać na 10 minut",
            "Włącz nieprzeszkadzać na godzinę", "Włącz nieprzeszkadzać na 10 minut",
            "Włącz tryb nieprzeszkadzać na 10 minut",
        )
            .forEach { assertEquals(NotUnderstood, interpret(it), it) }
    }

    @Test
    fun `phone controls do not change the commands of earlier Stories`() {
        assertCommand(Command.SetFlashlight(true), "Włącz latarkę")
        assertCommand(Command.OpenApp("Latarnik"), "Włącz Latarnik")
        assertCommand(Command.OpenApp("Latarka"), "Włącz aplikację Latarka")
        assertCommand(Command.Playback(PlaybackAction.RESUME), "Włącz muzykę")
    }
}
