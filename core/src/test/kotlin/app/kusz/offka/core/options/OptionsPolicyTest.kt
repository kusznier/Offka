package app.kusz.offka.core.options

import app.kusz.offka.core.answer.Conversion
import app.kusz.offka.core.answer.MeasureUnit
import app.kusz.offka.core.answer.Sum
import app.kusz.offka.core.answer.SumOperator
import app.kusz.offka.core.interpret.Command
import app.kusz.offka.core.interpret.Destination
import app.kusz.offka.core.interpret.SpokenAddress
import app.kusz.offka.core.port.CallLogKind
import app.kusz.offka.core.port.Conversation
import app.kusz.offka.core.port.PlaybackAction
import app.kusz.offka.core.port.SoundKind
import app.kusz.offka.core.port.VolumeChange
import app.kusz.offka.core.port.VolumeDirection
import app.kusz.offka.core.time.Said
import app.kusz.offka.core.time.SpokenAlarm
import app.kusz.offka.core.time.SpokenDay
import app.kusz.offka.core.time.SpokenReminderTime
import app.kusz.offka.core.time.SpokenTime
import app.kusz.offka.core.turn.AppQuestion
import app.kusz.offka.core.turn.CallBackNews
import app.kusz.offka.core.turn.CallBackQuestion
import app.kusz.offka.core.turn.CallQuestion
import app.kusz.offka.core.turn.ClockQuestion
import app.kusz.offka.core.turn.EventQuestion
import app.kusz.offka.core.turn.MusicQuestion
import app.kusz.offka.core.turn.MessageQuestion
import app.kusz.offka.core.turn.ReadFirst
import app.kusz.offka.core.turn.Question
import app.kusz.offka.core.turn.ReminderQuestion
import java.math.BigDecimal
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OptionsPolicyTest {
    private fun commandCases(): List<Pair<Command, CommandAccess>> = listOf(
        Command.Navigate(Destination.Home) to CommandAccess(personal = false, feature = null),
        Command.Playback(PlaybackAction.PAUSE) to CommandAccess(false, Feature.MUSIC_AND_PLAYBACK),
        Command.PlayMusic("Kult") to CommandAccess(false, Feature.MUSIC_AND_PLAYBACK),
        Command.Call("do", "Karoli") to CommandAccess(true, Feature.CALLS),
        Command.CallBack() to CommandAccess(true, Feature.CALLBACK),
        Command.SendSms(SpokenAddress.Unsplit("Karoli")) to CommandAccess(true, Feature.MESSAGES),
        Command.ReadNotifications(false) to CommandAccess(true, Feature.MESSAGES),
        Command.Reply(SpokenAddress.Unsplit("Karoli"), false) to CommandAccess(true, Feature.MESSAGES),
        Command.SendWhatsApp(SpokenAddress.Unsplit("Karoli")) to CommandAccess(true, Feature.MESSAGES),
        Command.OpenApp("Spotify") to CommandAccess(false, Feature.APPS),
        Command.SetTimer(Said.Clear(Duration.ofMinutes(5))) to CommandAccess(false, null),
        Command.SetAlarm(SpokenAlarm()) to CommandAccess(false, null),
        Command.CancelClock to CommandAccess(false, null),
        Command.AddEvent("Dentysta", SpokenTime()) to CommandAccess(true, Feature.CALENDAR_AND_REMINDERS),
        Command.Remind("Leki", SpokenReminderTime()) to CommandAccess(true, Feature.CALENDAR_AND_REMINDERS),
        Command.ReadPlan(emptyList()) to CommandAccess(true, Feature.CALENDAR_AND_REMINDERS),
        Command.AskTime to CommandAccess(false, null),
        Command.AskDate to CommandAccess(false, null),
        Command.AskWeekday(SpokenDay.FromToday(0)) to CommandAccess(false, null),
        Command.AskBattery to CommandAccess(false, null),
        Command.Help to CommandAccess(false, null),
        Command.AskPlaying() to CommandAccess(false, Feature.MUSIC_AND_PLAYBACK),
        Command.Calculate(Sum(BigDecimal.ONE, SumOperator.PLUS, BigDecimal.ONE)) to CommandAccess(false, null),
        Command.Convert(Conversion(BigDecimal.ONE, MeasureUnit.METER, MeasureUnit.KILOMETER)) to
            CommandAccess(false, null),
        Command.ChangeVolume(VolumeChange.Step(SoundKind.MUSIC, VolumeDirection.QUIETER)) to
            CommandAccess(false, Feature.MUSIC_AND_PLAYBACK),
        Command.ChangeVolume(VolumeChange.Step(SoundKind.ASSISTANT, VolumeDirection.QUIETER)) to
            CommandAccess(false, null),
        Command.SetFlashlight(true) to CommandAccess(false, null),
        Command.SetDoNotDisturb(true) to CommandAccess(false, null),
    )

    @Test
    fun `every Command has its personal and feature decision, and none can be forgotten`() {
        val cases = commandCases()
        cases.forEach { (command, expected) ->
            assertEquals(expected, command.access(), command::class.simpleName)
        }
        val nested = Command::class.java.declaredClasses
            .filter { Command::class.java.isAssignableFrom(it) && !it.isSynthetic }
            .toSet()
        assertEquals(nested, cases.map { it.first::class.java }.toSet())
    }

    @Test
    fun `every Question says whether it is personal and which feature it needs`() {
        val now = ZonedDateTime.of(2026, 12, 27, 15, 0, 0, 0, ZoneId.of("Europe/Warsaw"))
        val news = CallBackNews(CallLogKind.MISSED, 1, Instant.EPOCH, now, "Karola")
        val cases: List<Pair<Question, QuestionAccess>> = listOf(
            CallQuestion.WhichContact(emptyList()) to QuestionAccess(true, Feature.CALLS),
            CallBackQuestion.Confirm(news) to QuestionAccess(true, Feature.CALLBACK),
            AppQuestion.WhichApp(emptyList()) to QuestionAccess(false, Feature.APPS),
            EventQuestion.WhatName to QuestionAccess(true, Feature.CALENDAR_AND_REMINDERS),
            ReminderQuestion.WhatAbout to QuestionAccess(true, Feature.CALENDAR_AND_REMINDERS),
            ClockQuestion.HowLong to QuestionAccess(false, null),
            MusicQuestion.IsItMusic("Kult") to QuestionAccess(false, Feature.MUSIC_AND_PLAYBACK),
            MessageQuestion.Text to QuestionAccess(true, Feature.MESSAGES),
            ReadFirst(Conversation("key", "Jan", "SMS", false, 1), "Czytać?", setOf("sms")) to
                QuestionAccess(true, Feature.MESSAGES),
        )
        cases.forEach { (question, expected) ->
            assertEquals(expected, question.access(), question::class.simpleName)
        }
        val kinds = Question::class.java.permittedSubclasses.toSet()
        assertEquals(kinds, cases.map { (question, _) -> kinds.single { it.isInstance(question) } }.toSet())
    }

    @Test
    fun `the screen has the chosen labels and first values`() {
        assertEquals(Options(), Options(
            lockBehavior = LockBehavior.ALL,
            carBypassLock = true,
            calls = true,
            callback = false,
            calendarAndReminders = true,
            musicAndPlayback = true,
            apps = true,
            messages = false,
            closePanelAfterGlance = true,
        ))
        assertEquals(
            listOf("Wszystko działa", "Bez danych osobistych", "Nic nie działa"),
            LockBehavior.entries.map { it.label },
        )
        assertEquals("Opcje", OptionsText.TITLE)
        assertEquals("Na zablokowanym telefonie", OptionsText.LOCK_SECTION)
        assertEquals("W samochodzie działa mimo blokady", OptionsText.CAR_BYPASS)
        assertEquals("Funkcje", OptionsText.FUNCTIONS_SECTION)
        assertEquals("Dzwonienie", OptionsText.CALLS)
        assertEquals("Oddzwanianie", OptionsText.CALLBACK)
        assertEquals("Kalendarz i przypomnienia", OptionsText.CALENDAR)
        assertEquals("Muzyka i odtwarzanie", OptionsText.MUSIC)
        assertEquals("Otwieranie aplikacji", OptionsText.APPS)
        assertEquals("Wiadomości", OptionsText.MESSAGES)
        assertEquals("Panel po krótkiej odpowiedzi", OptionsText.PANEL_GLANCE)
        assertEquals("Nie udało się zapisać.", OptionsText.SAVE_FAILED)
        assertEquals("Dzwonienie jest wyłączone w opcjach OFFKA.", Feature.CALLS.text)
        assertEquals("Oddzwanianie jest wyłączone w opcjach OFFKA.", Feature.CALLBACK.text)
        assertEquals("Kalendarz i przypomnienia są wyłączone w opcjach OFFKA.", Feature.CALENDAR_AND_REMINDERS.text)
        assertEquals("Muzyka i odtwarzanie są wyłączone w opcjach OFFKA.", Feature.MUSIC_AND_PLAYBACK.text)
        assertEquals("Otwieranie aplikacji jest wyłączone w opcjach OFFKA.", Feature.APPS.text)
        assertEquals("Wiadomości są wyłączone. Włącz je na ekranie Gotowość.", Feature.MESSAGES.text)
        assertEquals(
            "Nie udało się odczytać opcji. Odblokuj telefon i sprawdź ekran Opcje.",
            OptionsText.UNREADABLE_REFUSAL,
        )
        assertEquals("Options", Options().toString())
    }

    @Test
    fun `every feature switch works on its own and calling back needs calling`() {
        val defaults = Options()
        assertEquals(true, defaults.isOn(Feature.CALLS))
        assertEquals(false, defaults.isOn(Feature.CALLBACK))
        assertEquals(true, defaults.isOn(Feature.CALENDAR_AND_REMINDERS))
        assertEquals(true, defaults.isOn(Feature.MUSIC_AND_PLAYBACK))
        assertEquals(true, defaults.isOn(Feature.APPS))
        assertEquals(false, defaults.isOn(Feature.MESSAGES))
        assertEquals(true, Options(messages = true).isOn(Feature.MESSAGES))

        assertEquals(true, Options(callback = true).isOn(Feature.CALLBACK))
        assertEquals(false, Options(callback = true, calls = false).isOn(Feature.CALLBACK))
        assertEquals(false, Options(callback = false, calls = true).isOn(Feature.CALLBACK))

        mapOf(
            Feature.CALLS to Options(calls = false, messages = true),
            Feature.CALENDAR_AND_REMINDERS to Options(calendarAndReminders = false, messages = true),
            Feature.MUSIC_AND_PLAYBACK to Options(musicAndPlayback = false, messages = true),
            Feature.APPS to Options(apps = false, messages = true),
            Feature.MESSAGES to Options(messages = false),
        ).forEach { (feature, options) ->
            assertFalse(options.isOn(feature), feature.name)
            Feature.entries.filter { it != feature && it != Feature.CALLBACK }.forEach { other ->
                assertTrue(options.isOn(other), "${feature.name} changed ${other.name}")
            }
        }
    }

    @Test
    fun `a locked phone follows the chosen lock level, car button and car bypass`() {
        LockBehavior.entries.forEach { behavior ->
            listOf(false, true).forEach { locked ->
                listOf(false, true).forEach { fromCarButton ->
                    listOf(false, true).forEach { carBypass ->
                        listOf(false, true).forEach { personal ->
                            val options = Options(lockBehavior = behavior, carBypassLock = carBypass)
                            val expected = when {
                                !locked -> null
                                fromCarButton && carBypass -> null
                                behavior == LockBehavior.NONE -> LockRefusal.LOCKED
                                behavior == LockBehavior.NO_PERSONAL && personal -> LockRefusal.LOCKED
                                else -> null
                            }
                            assertEquals(
                                expected,
                                options.lockRefusal(locked, fromCarButton, personal, optionsUnreadable = false),
                                "$behavior locked=$locked car=$fromCarButton bypass=$carBypass personal=$personal",
                            )
                        }
                    }
                }
            }
        }
    }

    @Test
    fun `only the locked car button with bypass and Nic nie dziala starts without listening`() {
        LockBehavior.entries.forEach { behavior ->
            listOf(false, true).forEach { locked ->
                listOf(false, true).forEach { fromCarButton ->
                    listOf(false, true).forEach { carBypass ->
                        val options = Options(lockBehavior = behavior, carBypassLock = carBypass)
                        val expected = if (
                            locked && behavior == LockBehavior.NONE && !(fromCarButton && carBypass)
                        ) LockRefusal.LOCKED else null
                        assertEquals(
                            expected,
                            options.startRefusal(locked, fromCarButton, optionsUnreadable = false),
                            "$behavior locked=$locked car=$fromCarButton bypass=$carBypass",
                        )
                        assertNull(options.startRefusal(locked, fromCarButton, optionsUnreadable = true))
                    }
                }
            }
        }
    }

    @Test
    fun `unreadable options act as no personal data while locked, and keep the first values otherwise`() {
        LockBehavior.entries.forEach { behavior ->
            val options = Options(lockBehavior = behavior, carBypassLock = true)
            listOf(false, true).forEach { personal ->
                assertEquals(
                    if (personal) LockRefusal.OPTIONS_UNREADABLE else null,
                    options.lockRefusal(locked = true, fromCarButton = false, personal, optionsUnreadable = true),
                )
                assertNull(options.lockRefusal(locked = false, fromCarButton = false, personal, optionsUnreadable = true))
                assertNull(options.lockRefusal(locked = true, fromCarButton = true, personal, optionsUnreadable = true))
            }
            assertNull(options.startRefusal(locked = true, fromCarButton = false, optionsUnreadable = true))
        }
        val unreadable = Options(lockBehavior = LockBehavior.NONE, musicAndPlayback = false)
        assertEquals(Options(), unreadable.copy(lockBehavior = LockBehavior.ALL, musicAndPlayback = true))
    }
}
