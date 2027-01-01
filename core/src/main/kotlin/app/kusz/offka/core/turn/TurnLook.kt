package app.kusz.offka.core.turn

import app.kusz.offka.core.port.DoNotDisturbOutcome
import app.kusz.offka.core.port.FailureReason
import app.kusz.offka.core.port.SendResult

/** What the one large shape on the phone's screens tells about a state. The text always tells it too. */
enum class TurnLook {
    /** Nothing can be said yet. */
    READY,
    LISTENING,

    /** Listening for the answer to a question of OFFKA. */
    ASKING,

    /** Recognizing, or carrying a Command out. */
    WORKING,
    SPEAKING,
    DONE,
    PROBLEM,
    ;

    /** Whether the loudness of the user's voice is shown. */
    val hears get() = this == LISTENING || this == ASKING
}

val TurnState.look: TurnLook
    get() = when (this) {
        TurnState.Idle -> TurnLook.READY
        is TurnState.PermissionMissing -> TurnLook.PROBLEM
        is TurnState.InSession -> when (phase) {
            Phase.STARTING -> TurnLook.READY
            Phase.LISTENING -> if (question != null) TurnLook.ASKING else TurnLook.LISTENING
            Phase.PROCESSING, Phase.ACTING -> TurnLook.WORKING
            Phase.SPEAKING -> TurnLook.SPEAKING
        }
        // With a note the answer could not be said aloud.
        is TurnState.Ended -> if (answer.isProblem || note != null) TurnLook.PROBLEM else TurnLook.DONE
    }

/** Whether the user did not get what was asked for, unless that was the user's own wish. */
private val Answer.isProblem: Boolean
    get() = when (this) {
        is Answer.Notification -> problem
        is Answer.Chat, Answer.ChatPrompt -> false
        Answer.ChatFailed -> true
        is Answer.PlaybackFailed -> reason != FailureReason.NOTHING_PLAYING
        is Answer.SendingEnded -> result !is SendResult.Sent && result !is SendResult.Passed && result != SendResult.DraftOpened
        is Answer.DoNotDisturb -> when (outcome) {
            DoNotDisturbOutcome.ENABLED, DoNotDisturbOutcome.DISABLED, DoNotDisturbOutcome.ALREADY_OFF -> false
            DoNotDisturbOutcome.USER_CONTROLLED, DoNotDisturbOutcome.NO_ACCESS, DoNotDisturbOutcome.FAILED -> true
        }

        is Answer.Added,
        Answer.AskToRepeat,
        Answer.SayAgain,
        is Answer.Ask,
        is Answer.Navigating,
        is Answer.NavigatingInCar,
        is Answer.PlaybackDone,
        is Answer.Playing,
        Answer.PlayingDone,
        Answer.MusicPlaying,
        Answer.NotPlaying,
        is Answer.Calling,
        Answer.NotCalling,
        Answer.NotSending,
        Answer.NotPreparing,
        Answer.NoCallBacks,
        is Answer.CallBackHidden,
        is Answer.OpeningApp,
        Answer.NotOpening,
        Answer.NotAdding,
        Answer.NotReminding,
        is Answer.Plan,
        is Answer.SettingClock,
        Answer.NotSetting,
        is Answer.Time,
        is Answer.Date,
        is Answer.Weekday,
        is Answer.Battery,
        is Answer.Capabilities,
        is Answer.Calculated,
        is Answer.VolumeAt,
        is Answer.VolumeAtLimit,
        is Answer.Flashlight,
        Answer.Cancelled,
        Answer.CancelledWhileAdding,
        Answer.CancelledWhileReminding,
        -> false

        Answer.NotUnderstood,
        is Answer.NavigationFailed,
        Answer.NeedsUnlock,
        Answer.HomeNotSaved,
        Answer.HomeUnreadable,
        is Answer.MusicFailed,
        Answer.CallBackOff,
        is Answer.FunctionOff,
        Answer.OptionsUnreadable,
        Answer.CallBackNoLog,
        Answer.CallBackUnreadable,
        is Answer.CallBackNoPhone,
        Answer.NoSuchContact,
        Answer.ContactWithoutNumber,
        is Answer.CallFailed,
        is Answer.MessageFailed,
        is Answer.OtherAppOpened,
        Answer.UnknownAppOpened,
        Answer.NoSuchApp,
        is Answer.AppNotInCar,
        is Answer.OpeningFailed,
        Answer.HourPassed,
        Answer.CannotRepeat,
        Answer.CannotRepeatSo,
        is Answer.CalendarFailed,
        Answer.TimerTooLong,
        Answer.TimerTooShort,
        Answer.ClockNotCancelled,
        Answer.AlarmTooFar,
        is Answer.ClockFailed,
        Answer.BatteryUnreadable,
        Answer.CannotDivideByZero,
        Answer.CannotConvert,
        Answer.VolumeFailed,
        is Answer.FlashlightFailed,
        Answer.CarMicrophoneSilent,
        Answer.HeadsetMicrophoneSilent,
        is Answer.Fault,
        Answer.SoundInUse,
        -> true
    }
