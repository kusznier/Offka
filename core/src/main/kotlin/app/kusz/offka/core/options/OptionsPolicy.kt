package app.kusz.offka.core.options

import app.kusz.offka.core.interpret.Command
import app.kusz.offka.core.interpret.NewMessage
import app.kusz.offka.core.port.SoundKind
import app.kusz.offka.core.turn.CallBackQuestion
import app.kusz.offka.core.turn.CallQuestion
import app.kusz.offka.core.turn.ClockQuestion
import app.kusz.offka.core.turn.EventQuestion
import app.kusz.offka.core.turn.MessageQuestion
import app.kusz.offka.core.turn.ReadFirst
import app.kusz.offka.core.turn.MusicQuestion
import app.kusz.offka.core.turn.Question
import app.kusz.offka.core.turn.ReminderQuestion

/** One switch on the "Opcje" screen. */
enum class Feature(val text: String) {
    CALLS(OptionsText.OFF_CALLS),
    CALLBACK(OptionsText.OFF_CALLBACK),
    CALENDAR_AND_REMINDERS(OptionsText.OFF_CALENDAR),
    MUSIC_AND_PLAYBACK(OptionsText.OFF_MUSIC),
    APPS(OptionsText.OFF_APPS),
    MESSAGES(OptionsText.OFF_MESSAGES),
}

/** What a Command needs: whether it is personal, and which switch it belongs to. */
data class CommandAccess(val personal: Boolean, val feature: Feature?)

/**
 * Decides both things for every Command at once. Adding a Command without a branch here does not compile, so it
 * cannot silently become non-personal or belong to no switch.
 */
fun Command.access(): CommandAccess = when (this) {
    is Command.Navigate -> CommandAccess(personal = false, feature = null)
    is Command.Playback -> CommandAccess(personal = false, feature = Feature.MUSIC_AND_PLAYBACK)
    is Command.PlayMusic -> CommandAccess(personal = false, feature = Feature.MUSIC_AND_PLAYBACK)
    is Command.Call -> CommandAccess(personal = true, feature = Feature.CALLS)
    is Command.CallBack -> CommandAccess(personal = true, feature = Feature.CALLBACK)
    is Command.ReadNotifications,
    is Command.Reply, is NewMessage -> CommandAccess(personal = true, feature = Feature.MESSAGES)
    is Command.OpenApp -> CommandAccess(personal = false, feature = Feature.APPS)
    is Command.SetTimer -> CommandAccess(personal = false, feature = null)
    is Command.SetAlarm -> CommandAccess(personal = false, feature = null)
    Command.CancelClock -> CommandAccess(personal = false, feature = null)
    is Command.AddEvent -> CommandAccess(personal = true, feature = Feature.CALENDAR_AND_REMINDERS)
    is Command.Remind -> CommandAccess(personal = true, feature = Feature.CALENDAR_AND_REMINDERS)
    is Command.ReadPlan -> CommandAccess(personal = true, feature = Feature.CALENDAR_AND_REMINDERS)
    Command.AskTime -> CommandAccess(personal = false, feature = null)
    Command.AskDate -> CommandAccess(personal = false, feature = null)
    is Command.AskWeekday -> CommandAccess(personal = false, feature = null)
    Command.AskBattery -> CommandAccess(personal = false, feature = null)
    Command.Help -> CommandAccess(personal = false, feature = null)
    is Command.AskPlaying -> CommandAccess(personal = false, feature = Feature.MUSIC_AND_PLAYBACK)
    is Command.Calculate -> CommandAccess(personal = false, feature = null)
    is Command.Convert -> CommandAccess(personal = false, feature = null)
    is Command.ChangeVolume -> CommandAccess(
        personal = false,
        feature = Feature.MUSIC_AND_PLAYBACK.takeIf { change.kind == SoundKind.MUSIC },
    )
    is Command.SetFlashlight -> CommandAccess(personal = false, feature = null)
    is Command.SetDoNotDisturb -> CommandAccess(personal = false, feature = null)
}

data class QuestionAccess(val personal: Boolean, val feature: Feature?)

/** Personal questions read or change contacts, calls or the calendar. */
fun Question.access(): QuestionAccess = when (this) {
    is CallQuestion -> QuestionAccess(personal = true, feature = Feature.CALLS)
    is CallBackQuestion -> QuestionAccess(personal = true, feature = Feature.CALLBACK)
    is EventQuestion -> QuestionAccess(personal = true, feature = Feature.CALENDAR_AND_REMINDERS)
    is ReminderQuestion -> QuestionAccess(personal = true, feature = Feature.CALENDAR_AND_REMINDERS)
    is ClockQuestion -> QuestionAccess(personal = false, feature = null)
    is MusicQuestion -> QuestionAccess(personal = false, feature = Feature.MUSIC_AND_PLAYBACK)
    is ReadFirst, is MessageQuestion -> QuestionAccess(personal = true, feature = Feature.MESSAGES)
    // AppQuestion lives in turn.AppTransition, so it is covered explicitly here as well.
    is app.kusz.offka.core.turn.AppQuestion -> QuestionAccess(personal = false, feature = Feature.APPS)
}

/** Whether [feature] is on. Calling back also needs calling. */
fun Options.isOn(feature: Feature): Boolean = when (feature) {
    Feature.CALLS -> calls
    Feature.CALLBACK -> callback && calls
    Feature.CALENDAR_AND_REMINDERS -> calendarAndReminders
    Feature.MUSIC_AND_PLAYBACK -> musicAndPlayback
    Feature.APPS -> apps
    Feature.MESSAGES -> messages
}

enum class LockRefusal {
    /** "Telefon jest zablokowany. Odblokuj go i powtórz polecenie." */
    LOCKED,

    /** "Nie udało się odczytać opcji. Odblokuj telefon i sprawdź ekran Opcje." */
    OPTIONS_UNREADABLE,
}

/**
 * Whether the lock refuses this action. [fromCarButton] is only the car's Voice Button, never its List or a headset.
 * Unreadable options count as "Bez danych osobistych" on a locked phone, while the rest keep their first values.
 */
fun Options.lockRefusal(
    locked: Boolean,
    fromCarButton: Boolean,
    personal: Boolean,
    optionsUnreadable: Boolean,
): LockRefusal? {
    if (!locked || (fromCarButton && carBypassLock)) return null
    if (optionsUnreadable) return if (personal) LockRefusal.OPTIONS_UNREADABLE else null
    return when (lockBehavior) {
        LockBehavior.ALL -> null
        LockBehavior.NO_PERSONAL -> if (personal) LockRefusal.LOCKED else null
        LockBehavior.NONE -> LockRefusal.LOCKED
    }
}

/** Whether the lock stops a Session before it listens. Only "Nic nie działa" does that. */
fun Options.startRefusal(
    locked: Boolean,
    fromCarButton: Boolean,
    optionsUnreadable: Boolean,
): LockRefusal? {
    if (!locked || (fromCarButton && carBypassLock) || optionsUnreadable) return null
    return if (lockBehavior == LockBehavior.NONE) LockRefusal.LOCKED else null
}
