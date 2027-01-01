package app.kusz.offka.core.turn

import app.kusz.offka.core.interpret.Command
import app.kusz.offka.core.interpret.Destination
import app.kusz.offka.core.options.Feature
import app.kusz.offka.core.options.Options
import app.kusz.offka.core.port.ClockKind
import app.kusz.offka.core.port.ClockProblem
import app.kusz.offka.core.port.BatteryReading
import app.kusz.offka.core.port.DoNotDisturbOutcome
import app.kusz.offka.core.port.FailureReason
import app.kusz.offka.core.port.FocusResult
import app.kusz.offka.core.port.PlaybackAction
import app.kusz.offka.core.port.RecognitionResult
import app.kusz.offka.core.port.RecordingResult
import app.kusz.offka.core.port.SendResult
import app.kusz.offka.core.port.SoundKind
import java.math.BigDecimal
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime

/** Tells Sessions apart, so that late results of an ended one can be ignored. */
@JvmInline
value class SessionId(val value: Long)

/** Where a Session is shown. */
enum class Screen {
    MAIN,

    /** Opened by the assistant gesture, over whatever is on the screen, also the lock. */
    PANEL,

    /** The car's screen. The phone may be locked and its display off. */
    CAR,
}

/** What the Assistant is doing. Printing it never reveals what was said. */
sealed interface TurnState {
    /** The screen this belongs to, and which ends it when left. */
    val screen: Screen?

    /** Nothing has been started since the app came to the screen, which waits for the button. */
    data object Idle : TurnState {
        override val screen = null
    }

    /** Listening is impossible until the user allows the microphone. */
    data class PermissionMissing(
        override val screen: Screen,
        /** Whether Android may still show its question, as far as that is known. */
        val canAskAgain: Boolean = false,
    ) : TurnState

    data class InSession(
        val id: SessionId,
        val phase: Phase = Phase.STARTING,
        /** The latest answer. It stays while the Assistant listens again. */
        val answer: Answer? = null,
        /** The phrase [answer] is about, if there was one. */
        val heard: RecognitionResult.Recognized? = null,
        val note: SpeechNote? = null,
        /**
         * Another app was opened, which normally takes OFFKA off the screen. In the car already set when AARE is
         * called, because it can do that before it answers.
         */
        val appOpened: Boolean = false,
        /** OFFKA has left the screen because of that, and only the answer is left to say. */
        val away: Boolean = false,
        /** OFFKA has given the sound back before the end, so that a player can go on. */
        val soundReleased: Boolean = false,
        /** Asked for, and searched for once whatever played before has been stopped. */
        val awaitedMusic: Command.PlayMusic? = null,
        /** Waits for the user's answer. */
        val question: OpenQuestion? = null,
        /** The call the user asked for, from the Command until the end of the Session. */
        val call: CallRequest? = null,
        /** The request to call back, from the Command until the end of the Session. */
        val callBack: CallBackRequest? = null,
        /** The name OFFKA asks about because an app has a similar one. Remembered once that app was opened. */
        val similarAppName: SimilarAppName? = null,
        /** The event the user asks for, until Android has answered whether it is added. */
        val event: EventRequest? = null,
        /** The reminder the user asks for, until Android has answered whether it is added. */
        val reminder: ReminderRequest? = null,
        /** The timer or alarm the user asks for, until the clock has been called. */
        val clock: ClockRequest? = null,
        /** The SMS the user asks for, from the Command until the end of the Session. */
        val message: MessageRequest? = null,
        override val screen: Screen = Screen.MAIN,
        /** Started on the car's screen. It stays the car's even if the phone's main screen shows the rest of it. */
        val inCar: Boolean = screen == Screen.CAR,
        /**
         * Whether OFFKA had to use the Phone Microphone in place of the car's, which is tried again each time, or of
         * a headset's that is not allowed.
         */
        val phoneRecorded: Boolean = false,
        /** The next answer also says that the phone's sound is used, and why. */
        val phoneNotice: PhoneNotice? = null,
        /** Started with the button of a Bluetooth headset, whose microphone is then to be used. */
        val fromHeadset: Boolean = false,
        /** The headset's connection has been asked for and not closed yet. */
        val headsetOpen: Boolean = false,
        /** Android does not let OFFKA use the headset. The whole Session then uses the Phone Microphone. */
        val headsetNotAllowed: Boolean = false,
        /** The options read when this Session started. */
        val options: Options = Options(),
        /** The stored options could not be read, so their first values apply. */
        val optionsUnreadable: Boolean = false,
        val hasListened: Boolean = false,
        /** Started by the car's Voice Button, which alone may bypass the lock when that is chosen. */
        val fromCarButton: Boolean = false,
        /** Refused when it started, so the panel stays to show why nothing is heard. */
        val startRefusal: Boolean = false,
        val missingMicrophone: PermissionMissing? = null,
        /** The service owns this turn. MAIN is only its phone presentation, PANEL once the panel has attached. */
        val wake: TurnEvent.Wake? = null,
        val partial: String? = null,
        val chatId: String? = null,
        val awaitingChat: Boolean = false,
    ) : TurnState {
        override fun toString() = "InSession(id=$id, phase=$phase, screen=$screen)"
    }

    data class Ended(
        val answer: Answer,
        val heard: RecognitionResult.Recognized? = null,
        /** Set when [answer] itself was not spoken. */
        val note: SpeechNote? = null,
        override val screen: Screen = Screen.MAIN,
        /** What [answer] said about the phone's sound being used. */
        val phoneNotice: PhoneNotice? = null,
        /** Stays on the car's screen, but the phone's main screen was opened later and does not show it. */
        val carOnly: Boolean = false,
        /** Whether a display-only answer in the panel may close by itself after the glance. */
        val closePanelAfterGlance: Boolean = true,
        /** The Session was refused when it started, so the panel stays until the user closes it. */
        val startRefusal: Boolean = false,
    ) : TurnState
}

/** What the phone's main screen shows of this state. */
val TurnState.onMain: TurnState
    get() = when {
        this is TurnState.Ended && carOnly -> TurnState.Idle
        this is TurnState.PermissionMissing && screen == Screen.CAR -> TurnState.Idle
        else -> this
    }

enum class Phase {
    /** Opening the microphone, then the start sound. In the car the recognizer has to be ready before the sound. */
    STARTING,

    /**
     * What the user says is heard: from the end of the start sound on, even if the recognizer is not ready yet. In the
     * car already from its beginning, although what is said during it is left out.
     */
    LISTENING,
    PROCESSING,

    /** Carrying a Command out. */
    ACTING,
    SPEAKING,
}

/** What the Assistant tells the user. */
sealed interface Answer {
    data object ChatPrompt : Answer
    class Chat(val wording: String) : Answer
    data object ChatFailed : Answer
    /** Said only once Android has confirmed what it tells of. */
    sealed interface Added : Answer

    data object AskToRepeat : Answer

    data object NotUnderstood : Answer

    /** The user did not mean the music OFFKA asked about. Followed by listening, like [AskToRepeat]. */
    data object SayAgain : Answer

    /** Navigation was called. Whether a route was found or guidance started is unknown. */
    data class Navigating(val destination: Destination) : Answer

    /** The same in the car, where the user has to tap in the navigation app. */
    data class NavigatingInCar(val destination: Destination) : Answer

    data class NavigationFailed(val reason: FailureReason) : Answer

    /** Nothing was opened. The command is not remembered. */
    data object NeedsUnlock : Answer

    data object HomeNotSaved : Answer

    data object HomeUnreadable : Answer

    /** Shown only, so as not to talk over the music. */
    data class PlaybackDone(val action: PlaybackAction) : Answer

    data class PlaybackFailed(val reason: FailureReason) : Answer

    /** What the noted player plays. Printing it reveals neither the title nor the artist. */
    data class Playing(val title: String?, val artist: String?, val artistOnly: Boolean = false) : Answer {
        override fun toString() = "Playing"
    }

    /** The Session ended after playing was answered; the title, artist and choice of answer are no longer kept. */
    data object PlayingDone : Answer

    /** The requested music, or whatever the player took for it, plays. Shown only, like [PlaybackDone]. */
    data object MusicPlaying : Answer

    /** The user cancelled when asked about music. */
    data object NotPlaying : Answer

    data class MusicFailed(val reason: FailureReason) : Answer

    /** A question about the Command. Like [AskToRepeat] and [SayAgain], it is followed by listening. */
    data class Ask(val question: Question) : Answer

    /** Said before the call, and shown after it was placed. */
    data class Calling(val name: String) : Answer {
        override fun toString() = "Calling"
    }

    /** The user refused, gave no clear answer, or the name could not be said. */
    data object NotCalling : Answer

    /** Calling back was not turned on in "Opcje". */
    data object CallBackOff : Answer

    /** A function was turned off in "Opcje". Printing it does not reveal which switch. */
    data class FunctionOff(val feature: Feature) : Answer {
        override fun toString() = "FunctionOff"
    }

    /** The phone is locked and the stored options could not be read. */
    data object OptionsUnreadable : Answer

    /** OFFKA may not read the log of calls. */
    data object CallBackNoLog : Answer

    /** The log of calls could not be read. */
    data object CallBackUnreadable : Answer

    /** Nothing in the last seven days can be called back. */
    data object NoCallBacks : Answer

    /** Only hidden numbers called, so there is nobody to call back. */
    data class CallBackHidden(val latest: Instant, val now: ZonedDateTime) : Answer

    /** [news] is the caller, unless the user named the person. Nobody is called without the phone permission. */
    data class CallBackNoPhone(val news: CallBackNews? = null) : Answer

    data object NoSuchContact : Answer

    data object ContactWithoutNumber : Answer

    data class CallFailed(val reason: FailureReason) : Answer

    /** Nothing was read back, and nothing sent. */
    data class MessageFailed(val problem: MessageProblem) : Answer

    /** The user refused, gave no clear answer, said nothing, or the reading could not be heard in full. */
    class Notification(val wording: String, val apps: Set<String> = emptySet(), val problem: Boolean = false) : Answer
    data object NotSending : Answer

    /** Android has been given the SMS. Printing it reveals the kind of [result] and the number of parts only. */
    data class SendingEnded(val result: SendResult) : Answer {
        override fun toString() = "SendingEnded"
    }

    /** A draft was declined or the reading was incomplete. */
    data object NotPreparing : Answer

    /** Said while the app appears, on the phone or on the car's screen. */
    data class OpeningApp(val name: String) : Answer {
        override fun toString() = "OpeningApp"
    }

    /** AARE opened the app called [name], which is not the one that was meant. */
    data class OtherAppOpened(val name: String) : Answer {
        override fun toString() = "OtherAppOpened"
    }

    /** AARE opened something, but did not say what. */
    data object UnknownAppOpened : Answer

    /** The user refused, or gave no clear answer. */
    data object NotOpening : Answer

    data object NoSuchApp : Answer

    /** The phone has the app called [name], but AARE does not offer it. */
    data class AppNotInCar(val name: String) : Answer {
        override fun toString() = "AppNotInCar"
    }

    data class OpeningFailed(val reason: FailureReason) : Answer

    /** Android has confirmed it. */
    data class EventAdded(val event: AddedEvent) : Added

    /** The user refused, or gave no clear answer. */
    data object NotAdding : Answer

    data object HourPassed : Answer

    /** Nothing is added, not even once. */
    data object CannotRepeat : Answer

    /** Android has confirmed the event and its alert. */
    data class ReminderSet(val news: ReminderNews) : Added

    /** The user refused, or gave no clear answer. */
    data object NotReminding : Answer

    /** The reminder was to come again in a way that OFFKA does not have. Nothing is added, not even once. */
    data object CannotRepeatSo : Answer

    data class CalendarFailed(val problem: CalendarProblem) : Answer

    /** What is in the calendar on one day. */
    data class Plan(val plan: DayPlan) : Answer

    /** The clock app was called. Said as "Ustawiam", because the clock tells nobody what it did. */
    data class SettingClock(val news: ClockNews) : Answer

    /** The user refused, or gave no clear answer. */
    data object NotSetting : Answer

    data object TimerTooLong : Answer

    data object TimerTooShort : Answer

    /** OFFKA turns off and removes no timers and alarms. */
    data object ClockNotCancelled : Answer

    /** The day that was said is not the one on which the hour comes next. */
    data object AlarmTooFar : Answer

    data class ClockFailed(val kind: ClockKind, val problem: ClockProblem) : Answer

    /** Quick answers from the phone alone. Printing them reveals no numbers. */
    data class Time(val hour: Int, val minute: Int) : Answer {
        override fun toString() = "Time"
    }

    data class Date(val date: LocalDate) : Answer {
        override fun toString() = "Date"
    }

    data class Weekday(val day: DayOfWeek) : Answer {
        override fun toString() = "Weekday"
    }

    data class Battery(val reading: BatteryReading) : Answer {
        override fun toString() = "Battery"
    }

    data object BatteryUnreadable : Answer

    /** The kinds of Commands that are on in the Opcje, in the order they are said. */
    data class Capabilities(val kinds: List<Capability>) : Answer

    data class Calculated(val value: BigDecimal, val rounded: Boolean) : Answer {
        override fun toString() = "Calculated"
    }

    data object CannotDivideByZero : Answer

    data object CannotConvert : Answer

    /** The stream's state, read back from the phone after the change. */
    data class VolumeAt(val kind: SoundKind, val percent: Int) : Answer {
        override fun toString() = "VolumeAt"
    }

    data class VolumeAtLimit(val kind: SoundKind, val loud: Boolean) : Answer {
        override fun toString() = "VolumeAtLimit"
    }

    data object VolumeFailed : Answer

    data class Flashlight(val on: Boolean) : Answer {
        override fun toString() = "Flashlight"
    }

    data class FlashlightFailed(val on: Boolean) : Answer {
        override fun toString() = "FlashlightFailed"
    }

    data class DoNotDisturb(val on: Boolean, val outcome: DoNotDisturbOutcome) : Answer {
        override fun toString() = "DoNotDisturb"
    }

    /** Nothing gave sound in the car, although it was tried several times. */
    data object CarMicrophoneSilent : Answer

    /** The headset's microphone gave no sound. The phone's never takes its place. */
    data object HeadsetMicrophoneSilent : Answer

    data class Fault(val reason: RecognitionResult) : Answer

    /** Shown only: there is no sound to say it with. */
    data object SoundInUse : Answer

    /** Shown only: nothing more is said after a cancel. */
    data object Cancelled : Answer

    /** The same, but Android had been given an event and has not answered yet. */
    data object CancelledWhileAdding : Answer

    /** The same with a reminder. */
    data object CancelledWhileReminding : Answer
}

// Kinds alone, for the log, written out so that nothing said, named or added later can get into it.

internal val TurnEvent.kind: String
    get() = when (this) {
        is TurnEvent.Wake -> "voice request"
        TurnEvent.ShowWake -> "panel shown for a voice request"
        TurnEvent.Shown -> "main screen shown"
        TurnEvent.MicrophoneAllowed -> "microphone allowed"
        is TurnEvent.Assist -> "called on ${screen.kind}" + if (fromHeadset) " by a headset" else ""
        is TurnEvent.Hidden -> "${screen.kind} left"
        is TurnEvent.PermissionDenied -> "no permission on ${screen.kind}"
        is TurnEvent.Listen -> "asked to listen on ${screen.kind}"
        TurnEvent.Cancel -> "cancel"
        TurnEvent.CarDisconnected -> "car disconnected"
        is AdapterEvent -> "an adapter's answer"
    }

private val Screen.kind: String
    get() = when (this) {
        Screen.MAIN -> "the main screen"
        Screen.PANEL -> "the panel"
        Screen.CAR -> "the car's screen"
    }

internal val RecordingResult.kind: String
    get() = when (this) {
        RecordingResult.SinkClosed -> "no more wanted"
        RecordingResult.Stopped -> "closed"
        RecordingResult.PermissionMissing -> "not allowed"
        RecordingResult.Unavailable -> "unavailable"
    }

internal val FocusResult.kind: String
    get() = when (this) {
        FocusResult.Granted -> "granted"
        FocusResult.Refused -> "refused"
    }

internal val Answer.kind: String
    get() = when (this) {
        is Answer.Ask -> "Ask ${question::class.simpleName}"
        is Answer.Fault -> "Fault ${reason::class.simpleName}"
        is Answer.FunctionOff -> "FunctionOff"
        is Answer.SendingEnded -> "SendingEnded ${result.kind}"
        Answer.PlayingDone -> "Playing"
        else -> this::class.simpleName.orEmpty()
    }

/** Why the phone's sound is used and not that of the car or of the headset. */
enum class PhoneNotice {
    /** The car gave no sound. */
    CAR,

    /** The permission for nearby devices is missing. */
    HEADSET_NOT_ALLOWED,
}

/** Why an answer is only on the screen. */
enum class SpeechNote { VOICE_MISSING, SPEECH_FAILED }

/** What the user can do next. */
enum class TurnAction { LISTEN, LISTEN_AGAIN, CANCEL, OPEN_APP_SETTINGS }

/** The buttons for this state. */
val TurnState.actions: List<TurnAction>
    get() = when (this) {
        TurnState.Idle -> listOf(TurnAction.LISTEN)
        // In the panel the gesture asks again.
        is TurnState.PermissionMissing -> listOfNotNull(
            TurnAction.LISTEN.takeIf { canAskAgain && screen == Screen.MAIN },
            TurnAction.OPEN_APP_SETTINGS,
        )
        is TurnState.InSession -> listOf(TurnAction.CANCEL)
        is TurnState.Ended -> listOf(TurnAction.LISTEN_AGAIN)
    }

/** Whether the panel, once it has reported the gesture, still has something to do or to show. */
val TurnState.keepsPanel: Boolean
    get() = screen == Screen.PANEL && when (this) {
        TurnState.Idle -> false
        is TurnState.PermissionMissing -> true
        is TurnState.InSession -> !away
        // Anything else has been said, or is only the end of a cancelled Session.
        is TurnState.Ended -> note != null || startRefusal || answer == Answer.SoundInUse || answer.leavesToMusic ||
            answer == Answer.CancelledWhileAdding || answer == Answer.CancelledWhileReminding
    }

/**
 * Whether something was added, set or sent that stays, so that an interruption must not look like a cancel. An SMS
 * may have been sent whatever the result.
 */
internal val Answer.isLasting
    get() = this is Answer.Added || this is Answer.SettingClock || this is Answer.VolumeAt ||
        this is Answer.VolumeAtLimit || this is Answer.Flashlight || this is Answer.DoNotDisturb ||
        this is Answer.SendingEnded

/** Whether this is not said aloud, so as not to talk over the music. */
private val Answer.leavesToMusic get() = this is Answer.PlaybackDone || this == Answer.MusicPlaying

/** Whether what the panel still shows needs only a glance, so that it can close by itself. */
val TurnState.needsOnlyGlance: Boolean
    get() = screen == Screen.PANEL && this is TurnState.Ended && answer.leavesToMusic && closePanelAfterGlance

/**
 * Whether AARE's bar is to be closed, because it covers the button the user was just told to tap. Not before the answer
 * has been spoken: closing also ends the connection to AARE, and with it the right to play sound.
 */
val TurnState.closesBar: Boolean
    get() = this is TurnState.Ended && screen == Screen.CAR && answer is Answer.NavigatingInCar && note == null

/**
 * Whether the car's screen must show that OFFKA is busy. The bar of AARE otherwise closes after a few seconds, which
 * ends the Session, unless the car app has its microphone open.
 */
val TurnState.busyInCar: Boolean
    get() = this is TurnState.InSession && (phase != Phase.LISTENING || phoneRecorded)
