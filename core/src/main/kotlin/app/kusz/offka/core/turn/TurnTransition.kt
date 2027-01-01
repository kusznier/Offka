package app.kusz.offka.core.turn

import app.kusz.offka.core.answer.ArithmeticOutcome
import app.kusz.offka.core.answer.ConversionOutcome
import app.kusz.offka.core.answer.calculate
import app.kusz.offka.core.answer.convert
import app.kusz.offka.core.answer.isRounded
import app.kusz.offka.core.interpret.Command
import app.kusz.offka.core.interpret.NewMessage
import app.kusz.offka.core.interpret.Destination
import app.kusz.offka.core.interpret.NotUnderstood
import app.kusz.offka.core.interpret.almostCall
import app.kusz.offka.core.interpret.interpret
import app.kusz.offka.core.interpret.kind
import app.kusz.offka.core.options.Feature
import app.kusz.offka.core.options.LockRefusal
import app.kusz.offka.core.options.Options
import app.kusz.offka.core.options.OptionsResult
import app.kusz.offka.core.options.access
import app.kusz.offka.core.options.isOn
import app.kusz.offka.core.options.lockRefusal
import app.kusz.offka.core.options.startRefusal
import app.kusz.offka.core.port.ActionResult
import app.kusz.offka.core.port.AddingResult
import app.kusz.offka.core.port.App
import app.kusz.offka.core.port.AppName
import app.kusz.offka.core.port.BatteryReading
import app.kusz.offka.core.port.CalendarsResult
import app.kusz.offka.core.port.CallLogResult
import app.kusz.offka.core.port.ChoiceResult
import app.kusz.offka.core.port.ClockKind
import app.kusz.offka.core.port.ClockProblem
import app.kusz.offka.core.port.ClockSetting
import app.kusz.offka.core.port.ContactReference
import app.kusz.offka.core.port.ContactsResult
import app.kusz.offka.core.port.DoNotDisturbOutcome
import app.kusz.offka.core.port.EndOfSpeech
import app.kusz.offka.core.port.EventsResult
import app.kusz.offka.core.port.FocusResult
import app.kusz.offka.core.port.FocusUse
import app.kusz.offka.core.port.HeadsetResult
import app.kusz.offka.core.port.HomeResult
import app.kusz.offka.core.port.NavigationTarget
import app.kusz.offka.core.port.NewEvent
import app.kusz.offka.core.port.OpeningResult
import app.kusz.offka.core.port.PhoneNumber
import app.kusz.offka.core.port.PlaybackAction
import app.kusz.offka.core.port.PlaybackReading
import app.kusz.offka.core.port.RecognitionProgress
import app.kusz.offka.core.port.RecognitionResult
import app.kusz.offka.core.port.RememberedName
import app.kusz.offka.core.port.SendResult
import app.kusz.offka.core.port.SpeechResult
import app.kusz.offka.core.port.SoundKind
import app.kusz.offka.core.port.VolumeChange
import app.kusz.offka.core.time.Repetition
import app.kusz.offka.core.time.Said
import app.kusz.offka.core.time.dayOf
import java.time.LocalDate
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

sealed interface TurnEvent {
    class Wake(val generation: String) : TurnEvent

    /** The panel opened for a voice request shows its Session. Starts nothing and does not take the Session over. */
    data object ShowWake : TurnEvent
    /** The main screen is visible, which starts no Session. Also sent after a rotation. */
    data object Shown : TurnEvent

    /** The main screen is visible and the microphone allowed, so that a text about it missing is out of date. */
    data object MicrophoneAllowed : TurnEvent

    /**
     * The user called the Assistant: with the assistant gesture or another of Android's signals, which opened the panel
     * or came again while it was open, or with the car's Voice Button. For the panel the microphone is allowed.
     * [fromHeadset] means the button of a Bluetooth headset.
     */
    data class Assist(val screen: Screen, val fromHeadset: Boolean = false) : TurnEvent

    /** [screen] has been left, other than for a rotation. It can come late, when another Session is running. */
    data class Hidden(val screen: Screen) : TurnEvent

    /** The user asks on [screen] to be listened to, but the microphone is not allowed. */
    data class PermissionDenied(val screen: Screen, val canAskAgain: Boolean = false, val locked: Boolean = false) : TurnEvent

    /** The user asks on [screen] to be listened to. In the car also by opening OFFKA from the list of apps. */
    data class Listen(val screen: Screen) : TurnEvent

    data object Cancel : TurnEvent

    /** The app that runs the car's screen let go of OFFKA, which ends the drive. */
    data object CarDisconnected : TurnEvent
}

/** What an adapter answered, and for which Session. */
internal sealed interface AdapterEvent : TurnEvent {
    val session: SessionId

    data class FocusAnswered(override val session: SessionId, val result: FocusResult) : AdapterEvent
    data class FocusLost(override val session: SessionId) : AdapterEvent
    data class HeadsetOpened(override val session: SessionId, val result: HeadsetResult) : AdapterEvent
    data class SoundEnded(override val session: SessionId) : AdapterEvent
    data class Partial(override val session: SessionId, val text: String) : AdapterEvent {
        override fun toString() = "Partial(session=$session)"
    }
    data class RecognitionProgressed(
        override val session: SessionId,
        val progress: RecognitionProgress,
    ) : AdapterEvent
    /** The car's microphone has given sound that was really the car's. */
    data class CarHeard(override val session: SessionId) : AdapterEvent

    /** All tries of the car's microphone in one listening have failed. */
    data class CarFailed(override val session: SessionId) : AdapterEvent

    /** The car's sound broke off before anything could have been said, and its microphone is tried again. */
    data class CarBrokeOff(override val session: SessionId) : AdapterEvent
    data class PhoneHeard(override val session: SessionId, val sound: PhoneSound) : AdapterEvent

    /**
     * [needsUnlock] is whether the phone's lock now keeps apps from being opened, and [musicAvailable] whether music
     * can be asked for.
     */
    data class RecognitionEnded(
        override val session: SessionId,
        val result: RecognitionResult,
        val needsUnlock: Boolean,
        val musicAvailable: Boolean,
        val now: ZonedDateTime,
        /** The phone's lock at the end of recognition, looked at again for this Command or answer. */
        val locked: Boolean = false,
        val chatEnabled: Boolean = false,
    ) : AdapterEvent
    data class OptionsRead(
        override val session: SessionId,
        val result: OptionsResult,
        val locked: Boolean,
    ) : AdapterEvent {
        override fun toString() = "OptionsRead"
    }
    data class HomeRead(override val session: SessionId, val result: HomeResult) : AdapterEvent
    data class NavigationEnded(
        override val session: SessionId,
        val destination: Destination,
        val result: ActionResult,
    ) : AdapterEvent
    data class PlaybackEnded(
        override val session: SessionId,
        val action: PlaybackAction,
        val result: ActionResult,
    ) : AdapterEvent
    data class PlayingRead(
        override val session: SessionId,
        val artistOnly: Boolean,
        val result: PlaybackReading,
    ) : AdapterEvent {
        override fun toString() = "PlayingRead"
    }
    data class MusicEnded(override val session: SessionId, val result: ActionResult) : AdapterEvent

    /** [allowed] is whether OFFKA may place calls. */
    data class CallPrepared(
        override val session: SessionId,
        val allowed: Boolean,
        val contactsAllowed: Boolean = true,
        val names: List<RememberedName>,
    ) : AdapterEvent

    data class CallBackPrepared(
        override val session: SessionId,
        val logAllowed: Boolean,
        val callsAllowed: Boolean,
        val names: List<RememberedName>,
    ) : AdapterEvent {
        override fun toString() = "CallBackPrepared"
    }

    /** Calling back was turned off in "Opcje" after the user had asked for it. Nothing that was read is used. */
    data class CallBackSwitchedOff(override val session: SessionId) : AdapterEvent

    data class CallBackDataRead(
        override val session: SessionId,
        val log: CallLogResult,
        val contacts: ContactsResult,
    ) : AdapterEvent {
        override fun toString() = "CallBackDataRead"
    }

    /** [needsUnlock] as in [RecognitionEnded], but after reading. */
    data class ContactsRead(
        override val session: SessionId,
        val result: ContactsResult,
        val needsUnlock: Boolean,
    ) : AdapterEvent
    data class CallPlaced(override val session: SessionId, val result: ActionResult) : AdapterEvent

    class ReadingBlocked(override val session: SessionId, val refusal: Answer) : AdapterEvent

    class NotificationsRead(
        override val session: SessionId,
        val request: TurnEffect.ReadNotifications,
        val result: app.kusz.offka.core.port.Notifications?,
        val locked: Boolean,
    ) : AdapterEvent

    class Conversations(
        override val session: SessionId,
        val command: Command.Reply,
        val options: List<app.kusz.offka.core.port.Conversation>?,
    ) : AdapterEvent

    /** [allowed] is whether OFFKA may send SMS messages, and [names] are read only if everything is allowed. */
    data class MessagePrepared(
        override val session: SessionId,
        val allowed: Boolean,
        val simChosen: Boolean,
        val contactsAllowed: Boolean,
        val names: List<RememberedName>,
        val failure: SendResult.DraftFailure? = null,
        val smsProblem: MessageProblem? = null,
    ) : AdapterEvent {
        override fun toString() = "MessagePrepared"
    }

    /** How sending the confirmed SMS ended, or [SendResult.Unknown] if Android said nothing in time. */
    data class MessageSent(override val session: SessionId, val result: SendResult) : AdapterEvent
    data class CallHasSound(override val session: SessionId) : AdapterEvent

    /**
     * [needsUnlock] as in [RecognitionEnded], but after reading. [apps] is null if unreadable, and so are [names],
     * the user's own.
     */
    data class AppsRead(
        override val session: SessionId,
        val command: Command.OpenApp,
        val needsUnlock: Boolean,
        val apps: List<App>?,
        val names: List<AppName>?,
    ) : AdapterEvent
    data class OpeningEnded(
        override val session: SessionId,
        val app: App,
        val result: OpeningResult,
    ) : AdapterEvent
    data class CalendarsRead(
        override val session: SessionId,
        val result: CalendarsResult,
        val choice: ChoiceResult,
        val now: ZonedDateTime,
    ) : AdapterEvent

    /** [answer] is what is to be said if the event was added. */
    data class AddingEnded(
        override val session: SessionId,
        val answer: Answer.Added,
        val result: AddingResult,
    ) : AdapterEvent
    data class EventsRead(
        override val session: SessionId,
        val day: LocalDate,
        val result: EventsResult,
        val now: ZonedDateTime,
    ) : AdapterEvent

    /** [problem] is what keeps the clock from being used, if anything. */
    data class ClockChecked(
        override val session: SessionId,
        val kind: ClockKind,
        val problem: ClockProblem?,
        val now: ZonedDateTime,
    ) : AdapterEvent

    /** [answer] is what is to be said if there was no [problem]. */
    data class ClockAnswered(
        override val session: SessionId,
        val kind: ClockKind,
        val answer: Answer.SettingClock,
        val problem: ClockProblem?,
    ) : AdapterEvent
    data class BatteryRead(
        override val session: SessionId,
        val reading: BatteryReading?,
    ) : AdapterEvent {
        override fun toString() = "BatteryRead"
    }
    data class VolumeAnswered(
        override val session: SessionId,
        val kind: SoundKind,
        val outcome: VolumeOutcome,
    ) : AdapterEvent {
        override fun toString() = "VolumeAnswered"
    }
    data class FlashlightSet(
        override val session: SessionId,
        val requestedOn: Boolean,
        val state: Boolean?,
    ) : AdapterEvent {
        override fun toString() = "FlashlightSet"
    }
    data class DoNotDisturbSet(
        override val session: SessionId,
        val requestedOn: Boolean,
        val outcome: DoNotDisturbOutcome,
    ) : AdapterEvent {
        override fun toString() = "DoNotDisturbSet"
    }
    data class SpeechEnded(override val session: SessionId, val result: SpeechResult) : AdapterEvent
    class ChatEnded(override val session: SessionId, val reply: app.kusz.offka.core.port.ChatReply?, val words: Int) : AdapterEvent
}

internal sealed interface TurnEffect {
    /** Reads the stored options and the lock state before a Session starts listening. */
    data class ReadOptions(val session: SessionId) : TurnEffect

    /** Remembers which player is playing, for the whole Session. */
    data object NotePlaying : TurnEffect
    data class RequestFocus(val session: SessionId, val use: FocusUse) : TurnEffect

    /** Opens the connection to the headset and waits until its microphone gives sound. */
    data class OpenHeadset(val session: SessionId) : TurnEffect

    /** Gives the headset back its quality for music. */
    data object CloseHeadset : TurnEffect

    /** While the headset's connection is open and its microphone already records. */
    data class PlaySoundInHeadset(val session: SessionId) : TurnEffect

    /**
     * If the car's microphone is [first] and gives no sound after more than one try, the Phone Microphone is next.
     * Except with the headset's, the start sound is a part of this and comes once the microphone gives sound.
     * [inCar] it also waits for the recognizer, and the phone's lock is not in the way.
     */
    data class Recognize(
        val session: SessionId,
        val first: MicrophoneChoice,
        val inCar: Boolean,
        /** The car's microphone is tried only once, because it fails in this connection. */
        val carOnce: Boolean = false,
        /** How long a pause ends what the user says: longer for a dictated text. */
        val endOfSpeech: EndOfSpeech = EndOfSpeech.USUAL,
        val playSound: Boolean = true,
    ) : TurnEffect
    data class ReadHome(val session: SessionId) : TurnEffect
    data class Navigate(
        val session: SessionId,
        val destination: Destination,
        val target: NavigationTarget,
        /** Through AARE, on the car's screen. */
        val inCar: Boolean,
    ) : TurnEffect
    data class ControlPlayback(val session: SessionId, val action: PlaybackAction) : TurnEffect
    data class ReadPlaying(val session: SessionId, val artistOnly: Boolean) : TurnEffect
    data class PlayMusic(val session: SessionId, val request: Command.PlayMusic) : TurnEffect

    /** Finds out whether calls are allowed and which names are remembered. */
    data class PrepareCall(val session: SessionId) : TurnEffect

    /** Reads the switch first, and only while it is on the permission and the remembered names. */
    data class PrepareCallBack(val session: SessionId) : TurnEffect

    /** Reads the log and the contacts side by side. */
    data class ReadCallBackData(
        val session: SessionId,
        val since: Instant,
        val remembered: ContactReference?,
    ) : TurnEffect

    /** Also finds the contact that is [remembered]. */
    data class ReadContacts(
        val session: SessionId,
        val remembered: ContactReference?,
        val inCar: Boolean,
    ) : TurnEffect
    data class PlaceCall(val session: SessionId, val number: String) : TurnEffect

    /**
     * Finds out whether SMS messages can be sent, and only then whether contacts can be read and which names are
     * remembered.
     */
    data class PrepareMessage(
        val session: SessionId,
        val draft: Boolean,
        val inCar: Boolean,
        val checkBoundary: Boolean,
    ) : TurnEffect
    class ReadNotifications(
        val session: SessionId,
        val apps: Set<String>,
        val read: Boolean,
        val first: app.kusz.offka.core.port.Conversation?,
    ) : TurnEffect
    class ReadConversations(val session: SessionId, val command: Command.Reply) : TurnEffect

    /** Sends [message] once, and is never repeated. */
    data class SendMessage(val session: SessionId, val message: ConfirmedMessage) : TurnEffect

    /** Outlasts the Session. */
    data class RememberName(val name: RememberedName) : TurnEffect

    /** Waits until the call has the sound, which OFFKA holds until then. */
    data class AwaitCallSound(val session: SessionId) : TurnEffect

    /** Also the user's own names for them, and whether the phone's lock is in the way, which it is not [inCar]. */
    data class ReadApps(val session: SessionId, val command: Command.OpenApp, val inCar: Boolean) : TurnEffect

    /** Through AARE, on the car's screen, if [inCar]. */
    data class OpenApp(val session: SessionId, val app: App, val inCar: Boolean) : TurnEffect

    /** Outlasts the Session. */
    data class RememberAppName(val name: AppName) : TurnEffect

    /** Also finds out which calendar was chosen. */
    data class ReadCalendars(val session: SessionId) : TurnEffect

    /** [answer] is for when it has been added. */
    data class AddEvent(val session: SessionId, val event: NewEvent, val answer: Answer.Added) : TurnEffect
    data class ReadEvents(val session: SessionId, val day: LocalDate, val zone: ZoneId) : TurnEffect

    /** Finds out whether the clock app can be used, and sets nothing. */
    data class CheckClock(val session: SessionId, val kind: ClockKind) : TurnEffect

    /** [answer] is for when the clock has been called. */
    data class SetClock(
        val session: SessionId,
        val setting: ClockSetting,
        val answer: Answer.SettingClock,
    ) : TurnEffect
    data class ReadBattery(val session: SessionId) : TurnEffect
    class AskChat(val session: SessionId, val text: String, val id: String?, val car: Boolean, val headset: Boolean) : TurnEffect
    data class ChangeVolume(val session: SessionId, val change: VolumeChange) : TurnEffect
    data class SetFlashlight(val session: SessionId, val on: Boolean) : TurnEffect
    data class SetDoNotDisturb(val session: SessionId, val on: Boolean) : TurnEffect
    data class Speak(
        val session: SessionId,
        val answer: Answer,
        val phoneNotice: PhoneNotice?,
        val preparePhone: Boolean,
    ) : TurnEffect

    /** The notice that the phone's sound is used in the car has been said, and is not repeated during this drive. */
    data object RememberPhoneNotice : TurnEffect

    /** Stops the sound, speech, recording or action in progress, if any. */
    data object StopWork : TurnEffect
    /** Follows once a headset's connection that is being closed is gone. A new request for the sound replaces it. */
    data object ReleaseFocus : TurnEffect
}

internal enum class MicrophoneChoice { PHONE, CAR, HEADSET }

internal data class Transition(
    val state: TurnState,
    val effects: List<TurnEffect> = emptyList(),
    /** What only the log may hold about this transition, such as the kind of Command. */
    val log: String? = null,
    val redactPhrase: Boolean = false,
)

/** What outlasts a Session, as it is after the event at hand. */
internal data class Memory(
    /** Also while the panel is open over the main screen, or OFFKA is on the car's. */
    val mainVisible: Boolean = false,
    /** The user has been told during this drive that the phone's sound is used and not the car's. */
    val phoneNoticeGiven: Boolean = false,
    /** All tries of the car's microphone failed in one listening, and it has not worked since in this connection. */
    val carMicrophoneFails: Boolean = false,
)

/**
 * The whole behavior of a Session. [newSession] is used if this event starts one. [mainWasVisible] is
 * [Memory.mainVisible] before the event.
 */
internal fun transition(
    state: TurnState,
    event: TurnEvent,
    newSession: SessionId,
    memory: Memory,
    mainWasVisible: Boolean,
): Transition = when (event) {
    is TurnEvent.Wake -> if (state is TurnState.InSession) Transition(state) else Transition(
        TurnState.InSession(newSession, wake = event),
        listOf(TurnEffect.ReadOptions(newSession)),
    )
    TurnEvent.ShowWake ->
        Transition(if (state is TurnState.InSession && state.wake != null) state.copy(screen = Screen.PANEL) else state)
    TurnEvent.Shown -> when (state) {
        TurnState.Idle, is TurnState.PermissionMissing -> Transition(state)
        is TurnState.InSession -> when {
            !state.away -> Transition(state)
            // The answer is still being said in the car. Opening OFFKA on the phone does not cut it off.
            state.inCar -> Transition(state.copy(away = false, screen = Screen.MAIN))
            // Back from the opened app: the old answer is not finished.
            else -> end(state, TurnState.Idle)
        }
        // After a rotation, or below the open panel. What a closed panel leaves to nobody is Idle.
        // The car's screen can show its last answer for long, which is not for the phone opened later.
        is TurnState.Ended ->
            Transition(if (state.screen == Screen.CAR && !mainWasVisible) state.copy(carOnly = true) else state)
    }
    TurnEvent.MicrophoneAllowed -> Transition(
        when {
            state is TurnState.PermissionMissing -> TurnState.Idle
            state !is TurnState.Ended || state.answer != Answer.Fault(RecognitionResult.PermissionMissing) -> state
            state.screen == Screen.CAR -> state.copy(carOnly = true)
            else -> TurnState.Idle
        },
    )
    is TurnEvent.Assist ->
        if (state is TurnState.InSession && state.wake != null) {
            manual(state, newSession, event.screen, event.fromHeadset, event.screen == Screen.CAR && !event.fromHeadset)
        } else if (state is TurnState.InSession) {
            stop(state)
        } else {
            start(
                newSession,
                event.screen,
                fromHeadset = event.fromHeadset,
                fromCarButton = event.screen == Screen.CAR && !event.fromHeadset,
            )
        }
    is TurnEvent.Listen ->
        if (state is TurnState.InSession && state.wake != null) manual(state, newSession, event.screen)
        else if (state is TurnState.InSession) Transition(state) else start(newSession, event.screen)
    TurnEvent.Cancel -> if (state is TurnState.InSession) stop(state) else Transition(state)
    is TurnEvent.Hidden -> hide(state, event.screen, memory)
    TurnEvent.CarDisconnected -> loseCar(state, memory)
    is TurnEvent.PermissionDenied ->
        // Android's answer to the main screen below can come late, and must not take the explanation from the panel.
        if (state is TurnState.PermissionMissing && state.screen == Screen.PANEL && event.screen == Screen.MAIN) {
            Transition(state)
        } else {
            val missing = TurnState.PermissionMissing(event.screen, event.canAskAgain)
            val denied = leave(state, missing)
            if (!event.locked) denied else Transition(
                TurnState.InSession(newSession, screen = event.screen, missingMicrophone = missing),
                denied.effects + TurnEffect.ReadOptions(newSession),
            )
        }
    is AdapterEvent ->
        if (state is TurnState.InSession && state.id == event.session) {
            val next = advance(state, event, memory)
            val after = next.state
            if (after is TurnState.InSession && after.phase != Phase.LISTENING && after.partial != null) {
                next.copy(state = after.copy(partial = null))
            } else next
        } else {
            Transition(state)
        }
}

private fun manual(
    state: TurnState.InSession, id: SessionId, screen: Screen,
    headset: Boolean = false, carButton: Boolean = false,
): Transition {
    // Keep an already playing phone cue. A different route needs its own options and focus.
    if (!headset && screen != Screen.CAR && state.question == null && state.answer == null &&
        state.phase in listOf(Phase.STARTING, Phase.LISTENING)
    ) return Transition(state.copy(screen = screen, wake = null))
    val replacement = start(id, screen, headset, carButton)
    return replacement.copy(effects = end(state, TurnState.Idle).effects + replacement.effects)
}

/** Reads the options before anything is noted, spoken or recorded. */
private fun start(
    id: SessionId,
    screen: Screen,
    fromHeadset: Boolean = false,
    fromCarButton: Boolean = false,
) = Transition(
    TurnState.InSession(
        id,
        screen = screen,
        fromHeadset = fromHeadset,
        fromCarButton = fromCarButton,
    ),
    listOf(TurnEffect.ReadOptions(id)),
)

/** Uses the first values when the options cannot be read, and lets the first car bypass apply to the car's button. */
private fun optionsRead(
    state: TurnState.InSession,
    event: AdapterEvent.OptionsRead,
): Transition {
    val options = when (val result = event.result) {
        is OptionsResult.Read -> result.options
        OptionsResult.Unreadable -> Options()
    }
    val unreadable = event.result == OptionsResult.Unreadable
    val loaded = state.copy(options = options, optionsUnreadable = unreadable)
    val refusal = options.startRefusal(
        locked = event.locked,
        fromCarButton = loaded.fromCarButton,
        optionsUnreadable = unreadable,
    )
    if (refusal != null) return say(loaded.copy(startRefusal = true), refusal.answer())
    loaded.missingMicrophone?.let { return Transition(it) }
    val effects = buildList {
        // The player is noted only for the music switch, and not in a Session that the lock keeps from listening.
        if (options.musicAndPlayback) add(TurnEffect.NotePlaying)
        add(TurnEffect.RequestFocus(loaded.id, FocusUse.LISTENING))
    }
    return Transition(loaded.copy(phase = Phase.STARTING), effects)
}

internal fun LockRefusal.answer(): Answer = when (this) {
    LockRefusal.LOCKED -> Answer.NeedsUnlock
    LockRefusal.OPTIONS_UNREADABLE -> Answer.OptionsUnreadable
}

private fun hide(state: TurnState, screen: Screen, memory: Memory): Transition = when {
    state is TurnState.InSession && state.wake != null -> Transition(state)
    state.screen != screen -> Transition(state)
    screen != Screen.MAIN && memory.mainVisible -> handToMain(state)
    // Leaving because the other app opened is not a cancel: the answer is still to be said.
    state is TurnState.InSession && state.appOpened -> Transition(state.copy(away = true))
    else -> leave(state, TurnState.Idle)
}

/** Unlike leaving the car's screen, this also ends a Session of the car whose answer is still to be said. */
private fun loseCar(state: TurnState, memory: Memory): Transition = when {
    state !is TurnState.InSession || !state.inCar -> hide(state, Screen.CAR, memory)
    memory.mainVisible -> stop(state.copy(screen = Screen.MAIN))
    else -> leave(state, TurnState.Idle)
}

/** The panel or the car's screen has gone, and the visible main screen shows what is left. It starts nothing. */
private fun handToMain(left: TurnState): Transition = when (val state = left.onMain) {
    TurnState.Idle -> Transition(state)
    is TurnState.PermissionMissing -> Transition(state.copy(screen = Screen.MAIN))
    is TurnState.InSession -> state.copy(screen = Screen.MAIN).let {
        // The opened app is about to cover the main screen too, or it is in the car and the answer is still to be said.
        if (it.appOpened) Transition(it) else stop(it)
    }
    is TurnState.Ended -> Transition(state.copy(screen = Screen.MAIN))
}

private fun leave(state: TurnState, next: TurnState) =
    if (state is TurnState.InSession) end(state, next) else Transition(next)

/** The sound is given back only once the headset's connection is gone, so that music finds the headset ready. */
private fun end(state: TurnState.InSession, next: TurnState) = Transition(
    next,
    listOfNotNull(
        TurnEffect.StopWork,
        TurnEffect.CloseHeadset.takeIf { state.headsetOpen },
        TurnEffect.ReleaseFocus,
    ),
)

/** Closes the headset's connection, if it is open, before whatever [next] does. */
private fun closingHeadset(
    state: TurnState.InSession,
    next: (TurnState.InSession) -> Transition,
): Transition = if (state.headsetOpen) {
    next(state.copy(headsetOpen = false)).let { it.copy(effects = listOf(TurnEffect.CloseHeadset) + it.effects) }
} else {
    next(state)
}

/**
 * Ends the Session without another word. A call that has been placed goes on, and an added event, a reminder, a
 * timer and an alarm stay, so none of them must look cancelled. An event or a reminder that Android has been given may
 * stay too.
 */
private fun stop(state: TurnState.InSession): Transition {
    val answer = state.answer
    return when {
        answer != null && (state.call?.placed == true || state.callBack?.placed == true || answer.isLasting) ->
            finish(state, answer, state.heard)
        // Sending is not undone, and its result is not known.
        state.message?.draft == true -> finish(state, Answer.NotPreparing)
        state.message?.sending == true -> finish(state, Answer.SendingEnded(
            if (state.message.conversation == null) SendResult.Unknown else SendResult.ReplyUnknown,
        ), state.heard)
        state.event?.handedOver == true -> finish(state, Answer.CancelledWhileAdding)
        state.reminder?.handedOver == true -> finish(state, Answer.CancelledWhileReminding)
        else -> finish(state, Answer.Cancelled)
    }
}

/** Ends the Session with [answer] on the screen, or in Idle if it is away, because nobody would see it. */
internal fun finish(
    state: TurnState.InSession,
    answer: Answer,
    heard: RecognitionResult.Recognized? = null,
    note: SpeechNote? = null,
    phoneNotice: PhoneNotice? = null,
) = end(
    state,
    if (state.away) {
        TurnState.Idle
    } else {
        TurnState.Ended(
            state.messageAnswer(answer).withheldAfterSession(),
            heard.takeIf { state.message == null },
            note,
            state.screen,
            phoneNotice,
            closePanelAfterGlance = state.options.closePanelAfterGlance,
            startRefusal = state.startRefusal && answer == state.answer,
        )
    },
)

/** What is playing is said during the Session and not kept afterwards. */
private fun Answer.withheldAfterSession(): Answer = if (this is Answer.Playing) Answer.PlayingDone else this

/**
 * Another app has the sound now. Once an app was opened, a player was asked to go on or something was added or
 * set, this must not look as if that had been cancelled. A refusal by the lock at the start stays on the screen too.
 */
private fun soundTaken(state: TurnState.InSession): Transition {
    val answer = state.answer
    val done = state.appOpened || state.soundReleased || state.startRefusal || answer?.isLasting == true
    return if (done && answer != null) {
        finish(state, answer, state.heard, SpeechNote.SPEECH_FAILED)
    } else {
        stop(state)
    }
}

private fun listen(state: TurnState.InSession) = Transition(
    state.copy(phase = Phase.STARTING),
    listOf(TurnEffect.RequestFocus(state.id, FocusUse.LISTENING)),
)

private fun TurnState.InSession.messageAnswer(answer: Answer) =
    if (answer == Answer.NotSending && message?.draft == true) Answer.NotPreparing else answer

internal fun say(state: TurnState.InSession, answer: Answer, heard: RecognitionResult.Recognized? = null) = Transition(
    state.copy(phase = Phase.SPEAKING, answer = state.messageAnswer(answer), heard = heard),
    listOf(TurnEffect.RequestFocus(state.id, FocusUse.SPEAKING)),
)

private fun advance(state: TurnState.InSession, event: AdapterEvent, memory: Memory): Transition = when (event) {
    is AdapterEvent.OptionsRead -> optionsRead(state, event)
    is AdapterEvent.FocusAnswered -> when (event.result) {
        FocusResult.Granted -> {
            val answer = state.answer
            val music = state.awaitedMusic
            when {
                // The others have lost the sound for good, so none of them goes on after the release.
                music != null -> Transition(
                    state.copy(awaitedMusic = null, soundReleased = true),
                    listOf(TurnEffect.ReleaseFocus, TurnEffect.PlayMusic(state.id, music)),
                )
                state.phase == Phase.SPEAKING && answer != null && state.onPhone && !state.options.spokenAnswers ->
                    advance(state, AdapterEvent.SpeechEnded(state.id, SpeechResult.Spoken), memory)
                state.phase == Phase.SPEAKING && answer != null ->
                    Transition(state, listOf(TurnEffect.Speak(state.id, answer, state.phoneNotice, state.phoneReply)))
                state.usesHeadset ->
                    Transition(state.copy(headsetOpen = true), listOf(TurnEffect.OpenHeadset(state.id)))
                else -> recognize(state, memory)
            }
        }
        // Later in a Session the focus was already held, so a refusal means that another app has taken it.
        FocusResult.Refused -> {
            val atStart = state.phase == Phase.STARTING && state.answer == null
            if (atStart) finish(state, Answer.SoundInUse) else soundTaken(state)
        }
    }
    is AdapterEvent.FocusLost -> if (state.call?.placed == true || state.callBack?.placed == true) {
        // The call has taken it, which is what OFFKA was waiting for.
        stop(state)
    } else {
        // AARE has been called and its result is not known yet, or this is late news about sound already given back.
        // An answer asks for the sound again.
        if (state.phase == Phase.ACTING && (state.appOpened || state.soundReleased)) {
            Transition(state)
        } else {
            soundTaken(state)
        }
    }
    is AdapterEvent.HeadsetOpened -> {
        // The adapter leaves nothing open unless its microphone works.
        val closed = state.copy(headsetOpen = false)
        when (event.result) {
            HeadsetResult.Open -> Transition(state, listOf(TurnEffect.PlaySoundInHeadset(state.id)))
            HeadsetResult.NotAllowed -> recognize(closed.copy(headsetNotAllowed = true), memory)
            HeadsetResult.MicrophoneNotAllowed ->
                end(closed, TurnState.PermissionMissing(state.screen, canAskAgain = true))
            HeadsetResult.Stopped -> finish(closed, Answer.Cancelled)
            HeadsetResult.Unavailable -> say(closed, Answer.HeadsetMicrophoneSilent)
        }
    }
    // Whether or not it could be heard. The headset's microphone runs, and what is said now waits for the recognizer.
    is AdapterEvent.SoundEnded -> recognize(state.copy(phase = Phase.LISTENING), memory)
    // A notice that has not been said yet is no longer true.
    is AdapterEvent.CarHeard -> Transition(state.copy(phoneNotice = null))
    is AdapterEvent.CarFailed -> Transition(state)
    is AdapterEvent.CarBrokeOff -> Transition(state.copy(phase = Phase.STARTING))
    is AdapterEvent.PhoneHeard -> Transition(
        when {
            state.inCar -> state.copy(
                phoneRecorded = event.sound == PhoneSound.RECORDED,
                phoneNotice = PhoneNotice.CAR.takeIf { !memory.phoneNoticeGiven },
            )
            // Told once in each Session, because the user expects the headset each time.
            state.headsetNotAllowed && !state.phoneRecorded ->
                state.copy(phoneRecorded = true, phoneNotice = PhoneNotice.HEADSET_NOT_ALLOWED)
            else -> state
        },
    )
    is AdapterEvent.Partial -> Transition(
        if (state.phase == Phase.LISTENING && event.text.isNotBlank()) state.copy(partial = event.text) else state,
    )
    is AdapterEvent.RecognitionProgressed -> when (event.progress) {
        // On the phone this can come late, when the recording has already ended.
        RecognitionProgress.LISTENING ->
            Transition(if (state.phase == Phase.STARTING) state.copy(phase = Phase.LISTENING) else state)
        // Nothing more is recorded. Closing the headset now gives it time to be ready for the answer, and lets its
        // button send a signal again.
        RecognitionProgress.PROCESSING ->
            closingHeadset(state.copy(phase = Phase.PROCESSING)) { Transition(it) }
    }
    is AdapterEvent.RecognitionEnded -> closingHeadset(state) { recognitionEnded(it, event) }
    is AdapterEvent.HomeRead -> when (val result = event.result) {
        is HomeResult.Saved -> navigate(state, Destination.Home, NavigationTarget.Point(result.home))
        HomeResult.NotSaved -> say(state, Answer.HomeNotSaved, state.heard)
        HomeResult.Unreadable -> say(state, Answer.HomeUnreadable, state.heard)
    }
    is AdapterEvent.NavigationEnded -> when (val result = event.result) {
        ActionResult.Started -> say(
            state.copy(appOpened = true),
            if (state.inCar) Answer.NavigatingInCar(event.destination) else Answer.Navigating(event.destination),
            state.heard,
        )
        ActionResult.NeedsUnlock -> say(state, Answer.NeedsUnlock, state.heard)
        is ActionResult.Failed -> say(state, Answer.NavigationFailed(result.reason), state.heard)
    }
    is AdapterEvent.PlaybackEnded -> when (val result = event.result) {
        // The notice about the phone's sound is only shown too, and so is still to be said another time.
        ActionResult.Started ->
            finish(state, Answer.PlaybackDone(event.action), state.heard, phoneNotice = state.phoneNotice)
                .let { if (event.action == PlaybackAction.PAUSE) stoppingOthers(state.id, it) else it }
        ActionResult.NeedsUnlock -> say(state, Answer.NeedsUnlock, state.heard)
        is ActionResult.Failed -> say(state, Answer.PlaybackFailed(result.reason), state.heard)
    }
    is AdapterEvent.PlayingRead -> when (val reading = event.result) {
        is PlaybackReading.Playing ->
            say(state, Answer.Playing(reading.title, reading.artist, event.artistOnly), state.heard)
        is PlaybackReading.Failed -> say(state, Answer.PlaybackFailed(reading.reason), state.heard)
    }
    is AdapterEvent.MusicEnded -> when (val result = event.result) {
        ActionResult.Started ->
            finish(state, Answer.MusicPlaying, state.heard, phoneNotice = state.phoneNotice)
        ActionResult.NeedsUnlock -> say(state, Answer.NeedsUnlock, state.heard)
        is ActionResult.Failed -> say(state, Answer.MusicFailed(result.reason), state.heard)
    }
    is AdapterEvent.CallPrepared -> prepareCall(state, event)
    is AdapterEvent.ContactsRead ->
        if (state.message != null) searchRecipient(state, event) else searchContacts(state, event)
    is AdapterEvent.MessagePrepared -> prepareMessage(state, event)
    is AdapterEvent.ReadingBlocked ->
        say(state.copy(question = null, chatId = null, awaitingChat = false, partial = null), event.refusal)
    is AdapterEvent.NotificationsRead -> notificationsRead(state, event)
    is AdapterEvent.Conversations -> requestReply(state, event)
    is AdapterEvent.MessageSent -> messageSent(state, event.result)
    is AdapterEvent.CallBackPrepared -> callBackPrepared(state, event)
    is AdapterEvent.CallBackSwitchedOff -> callBackSwitchedOff(state)
    is AdapterEvent.CallBackDataRead -> callBackDataRead(state, event)
    is AdapterEvent.CallPlaced ->
        if (state.callBack != null) callBackPlaced(state, event.result) else callPlaced(state, event.result)
    is AdapterEvent.CallHasSound -> stop(state)
    is AdapterEvent.AppsRead -> searchApps(state, event)
    is AdapterEvent.OpeningEnded -> appOpened(state, event)
    is AdapterEvent.CalendarsRead -> prepareEvent(state, event)
    is AdapterEvent.AddingEnded -> eventAdded(state, event)
    is AdapterEvent.EventsRead -> tellPlan(state, event)
    is AdapterEvent.ClockChecked -> prepareClock(state, event)
    is AdapterEvent.ClockAnswered -> clockSet(state, event)
    is AdapterEvent.BatteryRead -> when (val reading = event.reading) {
        null -> say(state, Answer.BatteryUnreadable, state.heard)
        else -> say(state, Answer.Battery(reading), state.heard)
    }
    is AdapterEvent.VolumeAnswered -> when (val outcome = event.outcome) {
        VolumeOutcome.Failed -> say(state, Answer.VolumeFailed, state.heard)
        is VolumeOutcome.Reached -> when (outcome.limit) {
            VolumeLimit.LOUDEST -> say(state, Answer.VolumeAtLimit(event.kind, loud = true), state.heard)
            VolumeLimit.QUIETEST -> say(state, Answer.VolumeAtLimit(event.kind, loud = false), state.heard)
            null -> say(state, Answer.VolumeAt(event.kind, outcome.percent), state.heard)
        }
    }
    is AdapterEvent.FlashlightSet ->
        if (event.state == null || event.state != event.requestedOn) {
            say(state, Answer.FlashlightFailed(event.requestedOn), state.heard)
        } else {
            say(state, Answer.Flashlight(event.state), state.heard)
        }
    is AdapterEvent.DoNotDisturbSet ->
        say(state, Answer.DoNotDisturb(event.requestedOn, event.outcome), state.heard)
    is AdapterEvent.ChatEnded ->
        if (state.awaitingChat && state.phase == Phase.ACTING) chatAnswered(state, event.reply, event.words)
        else Transition(state)
    is AdapterEvent.SpeechEnded -> {
        val note = when (event.result) {
            SpeechResult.Spoken -> null
            SpeechResult.VoiceMissing -> SpeechNote.VOICE_MISSING
            SpeechResult.Failed -> SpeechNote.SPEECH_FAILED
        }
        val noticeSaid = state.phoneNotice != null && note == null
        val next = when (val answer = state.answer) {
            null, Answer.AskToRepeat, Answer.SayAgain, is Answer.Ask, Answer.ChatPrompt, is Answer.Chat -> {
                val reading = answer is Answer.Ask && answer.question is MessageQuestion.ConfirmSending
                if (answer != null && answer.isChat && note != null) {
                    finish(state, answer, note = note)
                } else if (reading && note != null) {
                    // Nothing is sent after a reading that could not be heard in full.
                    finish(state, Answer.NotSending, state.heard, note, state.phoneNotice)
                } else {
                    listen(
                        state.copy(
                            note = note ?: state.note,
                            phoneNotice = state.phoneNotice.takeIf { !noticeSaid },
                            message = state.message?.copy(readInFull = reading),
                        ),
                    )
                }
            }
            // Announce the name before calling, on screen only when requested.
            is Answer.Calling ->
                if (note == null) {
                    placeCall(state.copy(phoneNotice = null))
                } else {
                    finish(state, Answer.NotCalling, state.heard, note, state.phoneNotice)
                }
            else -> finish(state, answer, state.heard, note, state.phoneNotice)
        }
        if (noticeSaid && state.phoneNotice == PhoneNotice.CAR) {
            next.copy(effects = next.effects + TurnEffect.RememberPhoneNotice)
        } else {
            next
        }
    }
}

private val TurnState.InSession.onPhone: Boolean
    get() = !inCar && !fromHeadset

private val TurnState.InSession.phoneReply: Boolean
    get() = hasListened && onPhone && microphoneFor(this) == MicrophoneChoice.PHONE &&
        (answer is Answer.Ask || answer == Answer.AskToRepeat || answer == Answer.SayAgain)

private fun recognize(state: TurnState.InSession, memory: Memory): Transition {
    val first = microphoneFor(state)
    return Transition(
        state.copy(hasListened = true, phoneRecorded = first != MicrophoneChoice.CAR && state.phoneRecorded),
        listOf(
            TurnEffect.Recognize(
                state.id,
                first,
                state.inCar,
                carOnce = memory.carMicrophoneFails,
                playSound = !state.onPhone || (state.options.startSound &&
                    (!(state.phoneReply || state.answer.isChat) || state.options.soundAfterAnswer)),
                endOfSpeech = if (state.openQuestion == MessageQuestion.Text || state.openQuestion is MessageQuestion.ReplyText) {
                    EndOfSpeech.DICTATION
                } else {
                    EndOfSpeech.USUAL
                },
            ),
        ),
    )
}

/** The headset's button started the Session, and nothing but its own microphone is to be used. */
private val TurnState.InSession.usesHeadset get() = fromHeadset && !headsetNotAllowed

/** The car's is tried each time. */
private fun microphoneFor(state: TurnState.InSession) = when {
    state.screen == Screen.CAR -> MicrophoneChoice.CAR
    state.usesHeadset -> MicrophoneChoice.HEADSET
    else -> MicrophoneChoice.PHONE
}

private fun recognitionEnded(
    state: TurnState.InSession,
    event: AdapterEvent.RecognitionEnded,
): Transition = when (val result = event.result) {
    is RecognitionResult.Recognized -> {
        val open = state.question
        val call = state.call
        val callBack = state.callBack
        val request = state.event
        val reminder = state.reminder
        val clock = state.clock
        val message = state.message
        val question = open?.question
        val refusal = question?.let { openQuestion ->
            state.options.lockRefusal(
                locked = event.locked,
                fromCarButton = state.fromCarButton,
                personal = openQuestion.access().personal,
                optionsUnreadable = state.optionsUnreadable,
            )?.answer()
        }
        val disabled = question?.access()?.feature?.takeUnless { state.options.isOn(it) }
        when {
            event.locked && message?.draft == true ->
                say(state.copy(message = null, question = null), Answer.SendingEnded(SendResult.DraftFailure.LOCKED))
            disabled != null && refusal == null -> say(state, Answer.FunctionOff(disabled), result)
            open != null && question != null && refusal != null -> say(state, refusal, result)
            question is CallQuestion && call != null ->
                answerCallQuestion(state, call, open, question, result, event.needsUnlock)
            question is CallBackQuestion && callBack != null ->
                answerCallBackQuestion(state, callBack, open, result)
            question is AppQuestion -> answerAppQuestion(state, open, question, result, event.needsUnlock)
            question is EventQuestion && request != null ->
                answerEventQuestion(state, request, open, question, result, event.now)
            question is ReminderQuestion && reminder != null ->
                answerReminderQuestion(state, reminder, open, question, result, event.now)
            question is ClockQuestion && clock != null ->
                answerClockQuestion(state, clock, open, question, result, event.now)
            question is MusicQuestion -> answerMusicQuestion(state, open, question, result, event)
            question is ReadFirst -> answerReadFirst(state, open, question, result, event.locked)
            question is MessageQuestion && message != null ->
                answerMessageQuestion(state, message, open, question, result)
            else -> chatRequest(state, result, event.chatEnabled, event.locked) ?: when (val meaning = interpret(result.text)) {
                is Command -> carryOut(state, meaning, result, event).copy(
                    redactPhrase = meaning is Command.SendWhatsApp || meaning is Command.ReadNotifications,
                )
                NotUnderstood -> almostCall(result.text)?.let { guessCall(state, it, result, event) }
                    ?: notACommand(state, result, event.musicAvailable && state.options.musicAndPlayback)
            }
        }
    }
    RecognitionResult.NothingHeard -> {
        val open = state.question
        if (state.answer is Answer.Chat || state.answer == Answer.ChatPrompt) {
            finish(state, state.answer.takeIf { it is Answer.Chat } ?: Answer.Cancelled)
        } else if (open == null) {
            notUnderstood(state, null)
        } else {
            val question = open.question
            val refusal = state.options.lockRefusal(
                locked = event.locked,
                fromCarButton = state.fromCarButton,
                personal = question.access().personal,
                optionsUnreadable = state.optionsUnreadable,
            )?.answer()
            val disabled = question.access().feature?.takeUnless { state.options.isOn(it) }
            when {
                refusal != null -> say(state, refusal)
                disabled != null -> say(state, Answer.FunctionOff(disabled))
                // The question names installed apps, so it is not repeated on a phone that has been locked since.
                question is AppQuestion && event.needsUnlock -> say(state, Answer.NeedsUnlock)
                // Nor is one that names contacts, if the call is only a guess.
                question is CallQuestion && state.call?.guess != null && event.needsUnlock ->
                    say(state, Answer.NeedsUnlock)
                question is ReminderQuestion.ConfirmReminder -> confirmAgain(state, open, question, null, event.now)
                question is ClockQuestion.ConfirmSetting -> confirmAgain(state, open, question, null, event.now)
                // Silence sends nothing, and is not asked about again.
                question is ReadFirst -> say(state, notReading)
                question is MessageQuestion.ConfirmSending -> say(state, Answer.NotSending)
                else -> askAgain(state, open, null)
            }
        }
    }
    RecognitionResult.Stopped -> finish(state, Answer.Cancelled)
    // The car's screen has no button for the settings, and nobody should have to read it.
    RecognitionResult.PermissionMissing ->
        if (state.screen == Screen.CAR) {
            say(state, Answer.Fault(result))
        } else {
            end(state, TurnState.PermissionMissing(state.screen, canAskAgain = true))
        }
    RecognitionResult.MicrophoneUnavailable ->
        // Neither the car's nor the phone's gave sound, so the notice that the phone's is used would be wrong. If the
        // phone's had taken over and then failed, the car's is not to blame.
        when {
            state.inCar && !state.phoneRecorded -> say(state.copy(phoneNotice = null), Answer.CarMicrophoneSilent)
            state.usesHeadset -> say(state, Answer.HeadsetMicrophoneSilent)
            // Nor does the phone listen.
            state.headsetNotAllowed -> say(state.copy(phoneNotice = null), Answer.Fault(result))
            else -> say(state, Answer.Fault(result))
        }
    RecognitionResult.RecognizerMissing,
    RecognitionResult.PolishMissing,
    RecognitionResult.Failed,
    -> say(state, Answer.Fault(result))
}

/**
 * Looks for a contact for [command], which [heard] only almost is. Null if the phone is locked, because the question
 * that follows would tell anyone who is among the contacts. [refusesMusic] as in [CallGuess].
 */
internal fun guessCall(
    state: TurnState.InSession,
    command: Command.Call,
    heard: RecognitionResult.Recognized,
    event: AdapterEvent.RecognitionEnded,
    refusesMusic: Boolean? = null,
): Transition? {
    val refusal = state.options.lockRefusal(
        locked = event.locked,
        fromCarButton = state.fromCarButton,
        personal = command.access().personal,
        optionsUnreadable = state.optionsUnreadable,
    )?.answer()
    if (refusal != null) {
        return say(state.copy(question = null), refusal, heard).copy(log = "Command: Call")
    }
    if (event.needsUnlock) return null
    // As without the permissions: a phrase that is only almost a call is then what it would be otherwise.
    if (!state.options.isOn(Feature.CALLS)) return null
    val guess = CallGuess(heard, event.musicAvailable && state.options.musicAndPlayback, refusesMusic)
    // The phrase, an earlier answer and a question about music stay as they are until it is clear that this is a call.
    return Transition(
        state.copy(
            phase = Phase.ACTING,
            call = CallRequest(command, cutOff = heard.cutOff, guess = guess),
        ),
        listOf(TurnEffect.PrepareCall(state.id)),
    )
}

/** No rule understands [heard], and it is no call either. */
internal fun notACommand(
    state: TurnState.InSession,
    heard: RecognitionResult.Recognized,
    musicAvailable: Boolean,
): Transition = askAboutMusic(state, heard, musicAvailable) ?: notUnderstood(state, heard)

internal fun carryOut(
    state: TurnState.InSession,
    command: Command,
    heard: RecognitionResult.Recognized,
    event: AdapterEvent.RecognitionEnded,
): Transition {
    // An earlier request to repeat has been answered.
    val acting = state.copy(phase = Phase.ACTING, answer = null, heard = heard)
    if (command is Command.SendWhatsApp && event.locked) {
        return say(state, Answer.SendingEnded(SendResult.DraftFailure.LOCKED)).copy(log = "Command: SendWhatsApp")
    }
    val access = command.access()
    val refusal = state.options.lockRefusal(
        locked = event.locked,
        fromCarButton = state.fromCarButton,
        personal = access.personal,
        optionsUnreadable = state.optionsUnreadable,
    )?.answer()
    if (refusal != null) return say(acting, refusal, heard.takeUnless { command is NewMessage }).copy(log = "Command: ${command.kind}")
    // Calling back and opening an app have their own order of checks below.
    if (command !is Command.CallBack && command !is Command.OpenApp) {
        val feature = access.feature
        if (feature != null && !state.options.isOn(feature)) {
            return say(acting, Answer.FunctionOff(feature), heard.takeUnless { command is NewMessage }).copy(log = "Command: ${command.kind}")
        }
    }
    val next = when (command) {
        is Command.Navigate -> when (val destination = command.destination) {
            Destination.Home -> Transition(acting, listOf(TurnEffect.ReadHome(state.id)))
            is Destination.Place -> navigate(acting, destination, NavigationTarget.Search(destination.name))
        }
        is Command.Playback -> controlPlayback(acting, command.action)
        is Command.AskPlaying -> Transition(acting, listOf(TurnEffect.ReadPlaying(state.id, command.artistOnly)))
        // The search itself follows once the others have been stopped. Otherwise what played before could go on, and
        // be taken for the requested music.
        is Command.PlayMusic -> Transition(
            acting.copy(awaitedMusic = command),
            listOf(TurnEffect.RequestFocus(state.id, FocusUse.STOPPING_OTHERS)),
        )
        is Command.Call ->
            Transition(acting.copy(call = CallRequest(command, heard.cutOff)), listOf(TurnEffect.PrepareCall(state.id)))
        is Command.CallBack -> when {
            !state.options.calls -> say(acting, Answer.FunctionOff(Feature.CALLS), heard)
            !state.options.callback && command.name == null -> say(acting, Answer.CallBackOff, heard)
            // Story 2.12: with a name, a switch turned off still makes an ordinary call.
            !state.options.callback -> Transition(
                acting.copy(
                    call = CallRequest(Command.Call("do", command.name ?: ""), cutOff = heard.cutOff),
                ),
                listOf(TurnEffect.PrepareCall(state.id)),
            )
            else -> Transition(
                acting.copy(callBack = CallBackRequest(command, event.now)),
                listOf(TurnEffect.PrepareCallBack(state.id)),
            )
        }
        is Command.ReadNotifications -> queryNotifications(acting, command.read, event.locked)
        is Command.Reply -> Transition(acting, listOf(TurnEffect.ReadConversations(state.id, command)))
        is NewMessage -> requestMessage(acting, command, heard)
        is Command.OpenApp -> when {
            !state.options.apps -> say(acting, Answer.FunctionOff(Feature.APPS), heard)
            event.needsUnlock -> say(acting, Answer.NeedsUnlock, heard)
            else -> Transition(acting, listOf(TurnEffect.ReadApps(state.id, command, state.inCar)))
        }
        is Command.AddEvent ->
            if (command.time.repetition == Repetition.OTHER) {
                say(acting, Answer.CannotRepeat, heard)
            } else {
                Transition(
                    acting.copy(event = requested(command, event.now, heard.cutOff)),
                    listOf(TurnEffect.ReadCalendars(state.id)),
                )
            }
        is Command.Remind ->
            if (command.time.cannotRepeat()) {
                say(acting, Answer.CannotRepeatSo, heard)
            } else {
                Transition(
                    acting.copy(reminder = requested(command, event.now, heard.cutOff)),
                    listOf(TurnEffect.ReadCalendars(state.id)),
                )
            }
        is Command.SetTimer -> Transition(
            acting.copy(clock = ClockRequest.Timer(command.length, heard.cutOff)),
            listOf(TurnEffect.CheckClock(state.id, ClockKind.TIMER)),
        )
        is Command.SetAlarm -> Transition(
            acting.copy(clock = requested(command.alarm, event.now, heard.cutOff)),
            listOf(TurnEffect.CheckClock(state.id, ClockKind.ALARM)),
        )
        Command.CancelClock -> say(acting, Answer.ClockNotCancelled, heard)
        is Command.ReadPlan -> readPlan(acting, command, event.now) ?: notUnderstood(state, heard)
        Command.AskTime -> say(acting, Answer.Time(event.now.hour, event.now.minute), heard)
        Command.AskDate -> say(acting, Answer.Date(event.now.toLocalDate()), heard)
        is Command.AskWeekday -> when (val day = dayOf(listOf(command.day), event.now.toLocalDate())) {
            is Said.Clear -> say(acting, Answer.Weekday(day.value.dayOfWeek), heard)
            else -> notUnderstood(state, heard)
        }
        Command.Help -> say(acting, Answer.Capabilities(capabilities(state.options)), heard)
        Command.AskBattery -> Transition(acting, listOf(TurnEffect.ReadBattery(state.id)))
        is Command.Calculate -> when (val result = calculate(command.sum)) {
            ArithmeticOutcome.DivideByZero -> say(acting, Answer.CannotDivideByZero, heard)
            is ArithmeticOutcome.Value ->
                say(acting, Answer.Calculated(result.value, isRounded(result.value)), heard)
        }
        is Command.Convert -> when (val result = convert(command.conversion)) {
            ConversionOutcome.Incompatible -> say(acting, Answer.CannotConvert, heard)
            is ConversionOutcome.Value ->
                say(acting, Answer.Calculated(result.value, isRounded(result.value)), heard)
        }
        is Command.ChangeVolume -> Transition(acting, listOf(TurnEffect.ChangeVolume(state.id, command.change)))
        is Command.SetFlashlight -> Transition(acting, listOf(TurnEffect.SetFlashlight(state.id, command.on)))
        is Command.SetDoNotDisturb -> Transition(acting, listOf(TurnEffect.SetDoNotDisturb(state.id, command.on)))
    }
    return next.copy(log = "Command: ${command.kind}")
}

/**
 * Being told to pause is not enough for a player that OFFKA already keeps paused: ArchiveTune still goes on once it
 * gets the sound back. Losing the sound for good is what it takes to stay paused.
 */
private fun stoppingOthers(id: SessionId, end: Transition) =
    end.copy(effects = listOf(TurnEffect.RequestFocus(id, FocusUse.STOPPING_OTHERS)) + end.effects)

/** Music cannot go on while OFFKA holds the sound, and a player taking it would look like an interruption. */
private fun controlPlayback(state: TurnState.InSession, action: PlaybackAction): Transition {
    val control = TurnEffect.ControlPlayback(state.id, action)
    return if (action == PlaybackAction.RESUME) {
        Transition(state.copy(soundReleased = true), listOf(TurnEffect.ReleaseFocus, control))
    } else {
        Transition(state, listOf(control))
    }
}

private fun navigate(state: TurnState.InSession, destination: Destination, target: NavigationTarget) =
    Transition(
        if (state.inCar) state.copy(appOpened = true) else state,
        listOf(TurnEffect.Navigate(state.id, destination, target, state.inCar)),
    )

/**
 * Asks to repeat, but only once in a Session. An earlier answer was that request, or a question about music with what
 * followed from it, after which nothing more is asked.
 */
private fun notUnderstood(state: TurnState.InSession, heard: RecognitionResult.Recognized?) =
    say(state, if (state.answer == null) Answer.AskToRepeat else Answer.NotUnderstood, heard)
