package app.kusz.offka.core.turn

import app.kusz.offka.core.names.learn
import app.kusz.offka.core.names.remember
import app.kusz.offka.core.port.AppNames
import app.kusz.offka.core.port.AppOpener
import app.kusz.offka.core.port.Apps
import app.kusz.offka.core.port.AudioFocus
import app.kusz.offka.core.port.AudioSource
import app.kusz.offka.core.port.Battery
import app.kusz.offka.core.port.CalendarChoice
import app.kusz.offka.core.port.Calendars
import app.kusz.offka.core.port.CallLog
import app.kusz.offka.core.port.CallLogResult
import app.kusz.offka.core.port.Calls
import app.kusz.offka.core.port.ClockApp
import app.kusz.offka.core.port.ContactNames
import app.kusz.offka.core.port.Contacts
import app.kusz.offka.core.port.ContactsResult
import app.kusz.offka.core.port.DoNotDisturb
import app.kusz.offka.core.port.EndOfSpeech
import app.kusz.offka.core.port.EventLog
import app.kusz.offka.core.port.ExternalChat
import app.kusz.offka.core.port.Flashlight
import app.kusz.offka.core.port.FocusUse
import app.kusz.offka.core.port.Headset
import app.kusz.offka.core.port.HomeStore
import app.kusz.offka.core.port.LockState
import app.kusz.offka.core.port.Messages
import app.kusz.offka.core.port.Music
import app.kusz.offka.core.port.Navigation
import app.kusz.offka.core.options.startRefusal
import app.kusz.offka.core.port.OptionsStore
import app.kusz.offka.core.port.Playback
import app.kusz.offka.core.port.RecognitionProgress
import app.kusz.offka.core.port.RecognitionResult
import app.kusz.offka.core.port.SendResult
import app.kusz.offka.core.port.Speech
import app.kusz.offka.core.port.SpeechRecognition
import app.kusz.offka.core.port.SpeechResult
import app.kusz.offka.core.port.StartSignal
import app.kusz.offka.core.port.StartSound
import app.kusz.offka.core.port.Volume
import java.time.ZonedDateTime
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Runs the Sessions of the whole app, one at a time. [transition] decides; this carries the decisions out.
 * Used only on the single thread of [scope]'s dispatcher.
 */
class TurnMachine(
    private val scope: CoroutineScope,
    private val audioFocus: AudioFocus,
    private val startSound: StartSound,
    private val recognition: SpeechRecognition,
    microphone: AudioSource,
    carMicrophone: AudioSource,
    private val headset: Headset,
    private val speech: Speech,
    private val homeStore: HomeStore,
    private val navigation: Navigation,
    private val carNavigation: Navigation,
    private val playback: Playback,
    private val music: Music,
    private val contacts: Contacts,
    private val contactNames: ContactNames,
    private val calls: Calls,
    private val callLog: CallLog,
    private val optionsStore: OptionsStore,
    private val lockState: LockState,
    private val apps: Apps,
    private val appNames: AppNames,
    private val appOpener: AppOpener,
    private val carAppOpener: AppOpener,
    private val calendars: Calendars,
    private val calendarChoice: CalendarChoice,
    private val clockApp: ClockApp,
    private val battery: Battery,
    private val volume: Volume,
    private val flashlight: Flashlight,
    private val doNotDisturb: DoNotDisturb,
    private val messages: Messages,
    /** The time on the phone, in its time zone. */
    private val now: () -> ZonedDateTime,
    private val eventLog: EventLog = EventLog {},
    private val clock: TimeSource = TimeSource.Monotonic,
    /** For debugging only, when set: the recognized words or why there were none, which the main log never holds. */
    private val phraseLog: ((String) -> Unit)? = null,
    private val capture: app.kusz.offka.core.port.CaptureCoordinator? = null,
    private val chat: ExternalChat = ExternalChat.Disabled,
) {
    fun chatDisabled() {
        val session = mutableState.value as? TurnState.InSession ?: return
        if (session.awaitingChat || session.answer is Answer.Chat || session.answer == Answer.ChatPrompt) {
            send(TurnEvent.Cancel)
        } else if (session.chatId != null) {
            mutableState.value = session.copy(chatId = null)
        }
    }
    private val mutableState = MutableStateFlow<TurnState>(TurnState.Idle)
    val state: StateFlow<TurnState> = mutableState.asStateFlow()

    private val voiceLevel = VoiceLevel()

    /** How loud the user is, from 0 to 1. Always 0 while OFFKA does not listen. */
    val loudness: StateFlow<Float> get() = voiceLevel.level

    private val microphone = voiceLevel.of(microphone)
    private val carMicrophone = voiceLevel.of(carMicrophone)

    private val events = ArrayDeque<TurnEvent>()
    private var processing = false
    private var lastSession = 0L

    private var memory = Memory()

    // Preparation and the two parallel reads belong to the same single active Session.
    private lateinit var callbackDeadline: TimeMark
    private var initialSave = optionsStore.latestSave
    private var callbackGeneration = 0L

    /** When the user, or OFFKA after an answer, asked for the listening at hand. Only for the log. */
    private var listeningAsked: TimeMark = clock.markNow()

    /** The sound, speech, recording or action started last. It may already be cancelled but still letting go. */
    private var work: Job? = null
    private var prepared: SoundFirstMicrophone.Prepared? = null

    /** Gives the sound back once the headset can play music. Until then OFFKA still holds it. */
    private var releasing: Job? = null

    /** Processed before this returns, unless called while another event is being processed. */
    fun send(event: TurnEvent) {
        events += event
        if (processing) return
        processing = true
        try {
            while (events.isNotEmpty()) process(events.removeFirst())
        } finally {
            processing = false
        }
    }

    private fun process(event: TurnEvent) {
        val came = clock.markNow()
        val before = mutableState.value
        if (event is TurnEvent.Wake) {
            if (before is TurnState.InSession) return
            if (capture?.claimWake(event.generation, event) {
                    if ((mutableState.value as? TurnState.InSession)?.wake === event) send(TurnEvent.Cancel)
                } != true
            ) return
        }
        val mainWasVisible = memory.mainVisible
        when (event) {
            TurnEvent.Shown, TurnEvent.PermissionDenied(Screen.MAIN) -> memory = memory.copy(mainVisible = true)
            TurnEvent.Hidden(Screen.MAIN) -> memory = memory.copy(mainVisible = false)
            TurnEvent.CarDisconnected ->
                memory = memory.copy(phoneNoticeGiven = false, carMicrophoneFails = false)
            is AdapterEvent.CarHeard ->
                if (event.isFor(before)) memory = memory.copy(carMicrophoneFails = false)
            is AdapterEvent.CarFailed ->
                if (event.isFor(before)) memory = memory.copy(carMicrophoneFails = true)
            else -> Unit
        }
        val saved = optionsStore.latestSave
        val current = if (before is TurnState.InSession && saved != null && saved !== initialSave) {
            // Phone audio choices apply from the next Session, unlike live access restrictions.
            val currentOptions = saved.copy(
                spokenAnswers = before.options.spokenAnswers,
                startSound = before.options.startSound,
            )
            before.copy(options = currentOptions, optionsUnreadable = false)
        } else before
        val input = when {
            event is TurnEvent.PermissionDenied -> event.copy(locked = lockState.isLocked())
            event is AdapterEvent.ChatEnded && current is TurnState.InSession -> {
                if (!event.isFor(current) || !current.awaitingChat || current.phase != Phase.ACTING) return
                current.chatBlock(lockState.isLocked())?.let { AdapterEvent.ReadingBlocked(current.id, it) } ?: event
            }
            else -> event
        }
        val proposed = transition(current, input, SessionId(++lastSession), memory, mainWasVisible)
        val session = proposed.state as? TurnState.InSession
        val startsListening = proposed.effects.any {
            it is TurnEffect.Recognize || it is TurnEffect.OpenHeadset ||
                (it is TurnEffect.RequestFocus && it.use == FocusUse.LISTENING)
        }
        val blocked = when {
            session?.phase != Phase.SPEAKING -> null
            session.answer.isChat -> session.chatBlock(lockState.isLocked())
            else -> session.notificationBlock(lockState::isLocked)
        }
        val next = if (session != null && blocked != null) {
            say(session.copy(question = null, chatId = null, partial = null), blocked)
                .copy(redactPhrase = proposed.redactPhrase)
        } else if (session?.message?.draft == true && session.answer !is Answer.SendingEnded &&
            !session.message.sending && lockState.isLocked()
        ) {
            val refusal = say(
                session.copy(message = null, question = null),
                Answer.SendingEnded(SendResult.DraftFailure.LOCKED),
            )
            refusal.copy(effects = listOf(TurnEffect.StopWork) + refusal.effects, log = proposed.log, redactPhrase = proposed.redactPhrase)
        } else if (startsListening && session != null &&
            session.options.startRefusal(lockState.isLocked(), session.fromCarButton, session.optionsUnreadable) != null
        ) {
            say(session.copy(startRefusal = true), Answer.NeedsUnlock)
        } else proposed
        if (next.state is TurnState.InSession && next.state.wake == null &&
            (before !is TurnState.InSession || before.wake != null)
        ) {
            capture?.sessionStarted()
        }
        mutableState.value = next.state
        voiceLevel.listen(next.state.look.hears)
        note(event, came, before, next)
        next.effects.forEach(::execute)
        if (capture != null && before is TurnState.InSession && next.state !is TurnState.InSession) {
            val last = work
            val release = releasing
            val epoch = ++cleanup
            scope.launch {
                last?.join()
                release?.join()
                headset.awaitClosed()
                if (epoch == cleanup && mutableState.value !is TurnState.InSession) capture.sessionEnded()
            }
        }
    }

    private var cleanup = 0L

    /** False for late news, which may be about a drive that is over. */
    private fun AdapterEvent.isFor(state: TurnState) = state is TurnState.InSession && state.id == session

    /** Only kinds, never what was said or who was named. The recognized words go to [phraseLog] alone. */
    private fun note(event: TurnEvent, came: TimeMark, before: TurnState, next: Transition) {
        val heard = (event as? AdapterEvent.RecognitionEnded)?.result
        if (heard != null && event.isFor(before) && (before as? TurnState.InSession)?.message?.draft != true &&
            (before as? TurnState.InSession)?.question?.question !is ReadFirst &&
            !next.redactPhrase
        ) {
            phraseLog?.invoke(
                when (heard) {
                    is RecognitionResult.Recognized -> heard.text
                    else -> "(${heard::class.simpleName})"
                },
            )
        }
        val after = next.state
        val commandLog = next.log
        if (commandLog != null) eventLog.note(commandLog)
        val running = before as? TurnState.InSession
        if (after !is TurnState.InSession) {
            val end = if (after is TurnState.Ended) after.answer.kind else after::class.simpleName
            if (running != null) eventLog.note("Session ended: $end")
            return
        }
        val isNew = running?.id != after.id
        if (isNew) eventLog.note("Session ${after.id.value} started: ${event.kind}")
        val enters = isNew || running.phase != after.phase
        if (enters && after.phase == Phase.STARTING) listeningAsked = came
        if (enters && after.phase == Phase.SPEAKING) eventLog.note("Answer: ${after.answer?.kind}")
    }

    private fun callbackTimeout(session: SessionId) =
        AdapterEvent.CallBackDataRead(session, CallLogResult.Unreadable, ContactsResult.Unreadable)

    private fun execute(effect: TurnEffect) {
        when (effect) {
            // Not part of the work: reading the options touches neither the sound nor the microphone, and nothing
            // that a previous Session still holds should put off the decision whether to listen at all.
            is TurnEffect.ReadOptions -> {
                initialSave = optionsStore.latestSave
                callbackGeneration = optionsStore.callbackGeneration
                scope.launch {
                    send(AdapterEvent.OptionsRead(effect.session, optionsStore.read(), lockState.isLocked()))
                }
            }
            // While the last Session still keeps the player paused, the one it noted is the right one.
            TurnEffect.NotePlaying -> if (releasing?.isActive != true) playback.notePlaying()
            is TurnEffect.RequestFocus -> {
                // Keeps the sound, so that the release cannot come in the middle of this Session.
                releasing?.cancel()
                val result = audioFocus.request(effect.use) { send(AdapterEvent.FocusLost(effect.session)) }
                if (effect.use == FocusUse.LISTENING) {
                    val duration = listeningAsked.elapsedNow().inWholeMilliseconds
                    eventLog.note("Focus ${result.kind} $duration ms after listening was asked for")
                }
                send(AdapterEvent.FocusAnswered(effect.session, result))
            }
            TurnEffect.ReleaseFocus -> {
                discardPrepared()
                releaseFocus()
            }
            TurnEffect.StopWork -> {
                prepared?.job?.cancel()
                work?.cancel()
                discardPrepared()
            }
            is TurnEffect.OpenHeadset -> startWork {
                AdapterEvent.HeadsetOpened(effect.session, headset.open())
            }
            TurnEffect.CloseHeadset -> headset.close()
            is TurnEffect.PlaySoundInHeadset -> startWork {
                startSound.play(inHeadset = true)
                AdapterEvent.SoundEnded(effect.session)
            }
            is TurnEffect.Recognize -> startWork {
                val onPartial = { text: String -> send(AdapterEvent.Partial(effect.session, text)) }
                val onProgress = { progress: RecognitionProgress ->
                    send(AdapterEvent.RecognitionProgressed(effect.session, progress))
                }
                // The recognizer may be ready while the start sound is still played. Its end is told instead.
                val onLaterProgress = { progress: RecognitionProgress ->
                    if (progress != RecognitionProgress.LISTENING) onProgress(progress)
                }
                val result = if (effect.inCar) {
                    recognizeInCar(effect, onPartial, onProgress)
                } else {
                    val source = when (effect.first) {
                        // The car's is only for Sessions in the car.
                        MicrophoneChoice.PHONE, MicrophoneChoice.CAR -> {
                            headsetGone()
                            prepared?.takeIf { it.job.isActive }
                                ?: soundFirst(effect.session, effect.playSound)
                        }
                        MicrophoneChoice.HEADSET -> voiceLevel.of(headset.microphone)
                    }
                    try {
                        recognition.recognize(
                            source, endOfSpeech = effect.endOfSpeech, onPartial = onPartial, onProgress = onLaterProgress,
                        )
                    } finally {
                        closePrepared()
                    }
                }
                AdapterEvent.RecognitionEnded(
                    effect.session,
                    result,
                    opener(effect.inCar).needsUnlock,
                    music.available,
                    now(),
                    chatEnabled = chat.enabled,
                    locked = lockState.isLocked(),
                )
            }
            is TurnEffect.ReadHome -> startWork {
                AdapterEvent.HomeRead(effect.session, homeStore.read())
            }
            is TurnEffect.Navigate -> startWork {
                val route = if (effect.inCar) carNavigation else navigation
                AdapterEvent.NavigationEnded(effect.session, effect.destination, route.navigate(effect.target))
            }
            is TurnEffect.ControlPlayback -> startWork {
                headsetGone()
                AdapterEvent.PlaybackEnded(effect.session, effect.action, playback.control(effect.action))
            }
            is TurnEffect.ReadPlaying -> startWork {
                AdapterEvent.PlayingRead(effect.session, effect.artistOnly, playback.nowPlaying())
            }
            is TurnEffect.PlayMusic -> startWork {
                headsetGone()
                AdapterEvent.MusicEnded(effect.session, music.play(effect.request.name))
            }
            is TurnEffect.PrepareCall -> startWork {
                val contactsAllowed = calls.contactsAllowed
                val allowed = calls.allowed
                val names = if (contactsAllowed && allowed) contactNames.read().orEmpty() else emptyList()
                AdapterEvent.CallPrepared(effect.session, allowed, contactsAllowed, names)
            }
            is TurnEffect.PrepareCallBack -> startWork {
                callbackDeadline = clock.markNow() + CALLBACK_LIMIT
                val named = (mutableState.value as? TurnState.InSession)?.callBack?.command?.name != null
                withTimeoutOrNull(CALLBACK_LIMIT) {
                    val allowed = callLog.allowed
                    val names = if (allowed && named) contactNames.read().orEmpty() else emptyList()
                    AdapterEvent.CallBackPrepared(effect.session, allowed, allowed && calls.allowed, names)
                } ?: callbackTimeout(effect.session)
            }
            is TurnEffect.ReadContacts -> startWork {
                val read = contacts.read(listOfNotNull(effect.remembered))
                // Only now, as with the apps.
                AdapterEvent.ContactsRead(effect.session, read, opener(effect.inCar).needsUnlock)
            }
            is TurnEffect.ReadCallBackData -> startWork {
                val generation = callbackGeneration
                val left = -callbackDeadline.elapsedNow()
                // Side by side and each with its own limit, so that what is slow does not lose what the other has read.
                coroutineScope {
                    val read = async { withTimeoutOrNull(left) { contacts.read(listOfNotNull(effect.remembered)) } }
                    var skipped = false
                    val log = withTimeoutOrNull(left) {
                        callLog.readIfEnabled(effect.since) { optionsStore.callbackGeneration == generation }
                            .also { skipped = it == null }
                    }
                    if (skipped || optionsStore.callbackGeneration != generation) {
                        read.cancel()
                        AdapterEvent.CallBackSwitchedOff(effect.session)
                    } else {
                        val named = (mutableState.value as? TurnState.InSession)?.callBack?.command?.name != null
                        val people = read.await()
                        when {
                            optionsStore.callbackGeneration != generation ->
                                AdapterEvent.CallBackSwitchedOff(effect.session)
                            // A name is of no use without the contacts, and reading them again would take too long.
                            people == null && named -> callbackTimeout(effect.session)
                            else -> AdapterEvent.CallBackDataRead(
                                effect.session,
                                log ?: CallLogResult.Unreadable,
                                people ?: ContactsResult.Unreadable,
                            )
                        }
                    }
                }
            }
            is TurnEffect.ReadNotifications -> startWork {
                AdapterEvent.NotificationsRead(effect.session, effect, messages.notifications(effect.apps), lockState.isLocked())
            }
            is TurnEffect.ReadConversations -> startWork {
                AdapterEvent.Conversations(effect.session, effect.command, messages.conversations())
            }
            is TurnEffect.PrepareMessage -> startWork {
                // Nothing else is looked at without the permission, and no names are read without all of them.
                val failure = if (effect.draft) messages.draftProblem(effect.inCar) else null
                val allowed = if (effect.draft) {
                    failure == null || (effect.checkBoundary && failure != SendResult.DraftFailure.LOCKED)
                } else messages.allowed
                val simChosen = allowed && (effect.draft || messages.simChosen)
                val contactsAllowed = allowed && simChosen && calls.contactsAllowed
                val names = if (contactsAllowed) contactNames.read().orEmpty() else emptyList()
                // A trailing app name may be part of an SMS. Keep the SMS checks for that case only.
                val smsProblem = when {
                    !effect.checkBoundary || !contactsAllowed -> null
                    !messages.allowed -> MessageProblem.NO_PERMISSION
                    !messages.simChosen -> MessageProblem.NO_SIM
                    else -> null
                }
                AdapterEvent.MessagePrepared(effect.session, allowed, simChosen, contactsAllowed, names, failure, smsProblem)
            }
            is TurnEffect.SendMessage -> startWork {
                if (effect.message.draft) {
                    val result = if (lockState.isLocked()) SendResult.DraftFailure.LOCKED else messages.send(effect.message)
                    eventLog.note("Draft ${result.kind}")
                    return@startWork AdapterEvent.MessageSent(effect.session, result)
                }
                val began = clock.markNow()
                val reply = effect.message.conversation != null
                val result = withTimeoutOrNull(Messages.SEND_TIMEOUT_SECONDS.seconds) { messages.send(effect.message) }
                    ?: if (reply) SendResult.ReplyUnknown else SendResult.Unknown
                // The kind, the parts and the time only: never who it was for or what it said.
                val parts = (result as? SendResult.Sent)?.let { ", ${it.parts} parts" }.orEmpty()
                if (reply) {
                    eventLog.note("Reply ${result.kind} after ${began.elapsedNow().inWholeMilliseconds} ms")
                } else {
                    eventLog.note("SMS ${result.kind}$parts after ${began.elapsedNow().inWholeMilliseconds} ms")
                }
                AdapterEvent.MessageSent(effect.session, result)
            }
            is TurnEffect.PlaceCall -> startWork {
                AdapterEvent.CallPlaced(effect.session, calls.place(effect.number))
            }
            // Not part of the work, so that the end of the Session does not stop it.
            is TurnEffect.RememberName -> scope.launch { contactNames.update { it.remember(effect.name) } }
            is TurnEffect.AwaitCallSound -> startWork {
                calls.awaitSound()
                AdapterEvent.CallHasSound(effect.session)
            }
            is TurnEffect.ReadApps -> startWork {
                val (names, read) = coroutineScope {
                    // Side by side, so that their time limits do not add up.
                    val names = async { appNames.read() }
                    val read = async { apps.read() }
                    names.await() to read.await()
                }
                // Only now, because the phone may have been locked in the meantime.
                AdapterEvent.AppsRead(effect.session, effect.command, opener(effect.inCar).needsUnlock, read, names)
            }
            // As with the names of contacts.
            is TurnEffect.RememberAppName -> scope.launch { appNames.update { it.learn(effect.name) } }
            is TurnEffect.OpenApp -> startWork {
                AdapterEvent.OpeningEnded(effect.session, effect.app, opener(effect.inCar).open(effect.app))
            }
            is TurnEffect.ReadCalendars -> startWork {
                val choice = calendarChoice.read()
                AdapterEvent.CalendarsRead(effect.session, calendars.read(), choice, now())
            }
            is TurnEffect.AddEvent -> startWork {
                AdapterEvent.AddingEnded(effect.session, effect.answer, calendars.add(effect.event))
            }
            is TurnEffect.ReadEvents -> startWork {
                AdapterEvent.EventsRead(effect.session, effect.day, calendars.events(effect.day, effect.zone), now())
            }
            is TurnEffect.CheckClock -> startWork {
                AdapterEvent.ClockChecked(effect.session, effect.kind, clockApp.problem(effect.kind), now())
            }
            is TurnEffect.SetClock -> startWork {
                val problem = clockApp.set(effect.setting)
                AdapterEvent.ClockAnswered(effect.session, effect.setting.kind, effect.answer, problem)
            }
            is TurnEffect.AskChat -> startWork {
                val words = chat.words.takeIf { it in setOf(20, 40, 80) } ?: 40
                var refusal: Answer? = null
                val reply = try {
                    withTimeoutOrNull(20.seconds) {
                        if (effect.car) startSound.playInCar() else startSound.play(effect.headset)
                        ensureActive()
                        val session = mutableState.value as? TurnState.InSession ?: return@withTimeoutOrNull null
                        if (session.id != effect.session || !session.awaitingChat) return@withTimeoutOrNull null
                        val saved = optionsStore.latestSave?.takeUnless { it === initialSave }
                        val current = saved?.let { session.copy(options = it, optionsUnreadable = false) } ?: session
                        refusal = current.chatBlock(lockState.isLocked())
                        if (refusal == null && chat.enabled) chat.ask(effect.text, effect.id, words) else null
                    }
                } catch (_: Exception) {
                    null
                }
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                refusal?.let { AdapterEvent.ReadingBlocked(effect.session, it) }
                    ?: AdapterEvent.ChatEnded(effect.session, reply.takeIf { chat.enabled }, words)
            }
            is TurnEffect.ReadBattery -> startWork {
                AdapterEvent.BatteryRead(effect.session, battery.read())
            }
            is TurnEffect.ChangeVolume -> startWork {
                headsetGone()
                AdapterEvent.VolumeAnswered(effect.session, effect.change.kind, volume.change(effect.change))
            }
            is TurnEffect.SetFlashlight -> startWork {
                AdapterEvent.FlashlightSet(effect.session, effect.on, flashlight.set(effect.on))
            }
            is TurnEffect.SetDoNotDisturb -> startWork {
                AdapterEvent.DoNotDisturbSet(effect.session, effect.on, doNotDisturb.set(effect.on))
            }
            is TurnEffect.Speak -> startWork {
                closePrepared()
                // While the connection for calls is open, the answer might not be heard in the headset.
                headsetGone()
                if (effect.preparePhone) {
                    prepared = soundFirst(effect.session).Prepared(scope)
                }
                // Preparing the audio route can take time. Recheck before handing personal text to speech.
                val session = mutableState.value as? TurnState.InSession
                if (session != null && session.id == effect.session) {
                    val saved = optionsStore.latestSave?.takeUnless { it === initialSave }
                    val current = if (saved == null) session else session.copy(options = saved, optionsUnreadable = false)
                    val refusal = if (effect.answer.isChat) current.chatBlock(lockState.isLocked())
                        else current.notificationBlock(lockState::isLocked)
                    refusal?.let {
                        closePrepared()
                        return@startWork AdapterEvent.ReadingBlocked(effect.session, it)
                    }
                }
                val result = speech.speak(effect.answer.spokenText(effect.phoneNotice))
                if (result != SpeechResult.Spoken) closePrepared() else prepared?.let { recording ->
                    val ended = recording.started.elapsedNow()
                    val saved = optionsStore.latestSave?.takeUnless { it === initialSave }
                    val enabled = session?.options?.startSound != false &&
                        (saved ?: session?.options)?.soundAfterAnswer != false
                    recording.listen(enabled, ended)
                }
                AdapterEvent.SpeechEnded(effect.session, result)
            }
            TurnEffect.RememberPhoneNotice -> memory = memory.copy(phoneNoticeGiven = true)
        }
    }

    /** Listens again if the car's sound breaks off too early, as long as [CarFirstMicrophone] has tries left. */
    private suspend fun recognizeInCar(
        effect: TurnEffect.Recognize,
        onPartial: (String) -> Unit,
        onProgress: (RecognitionProgress) -> Unit,
    ): RecognitionResult {
        headsetGone()
        // Comes from the recording thread.
        fun report(event: AdapterEvent) {
            scope.launch { send(event) }
        }
        val source = CarFirstMicrophone(
            carMicrophone,
            microphone,
            firstTries = when {
                effect.first != MicrophoneChoice.CAR -> 0
                effect.carOnce -> 1
                else -> CarFirstMicrophone.MOST_TRIES
            },
            eventLog = eventLog,
            clock = clock,
            onCarSound = { report(AdapterEvent.CarHeard(effect.session)) },
            onCarFailed = { report(AdapterEvent.CarFailed(effect.session)) },
            onPhoneSound = { report(AdapterEvent.PhoneHeard(effect.session, it)) },
        )
        while (true) {
            val result = listenInCar(source, effect.endOfSpeech, onPartial, onProgress)
            if (result != RecognitionResult.MicrophoneUnavailable || !source.carBrokeOff) return result
            send(AdapterEvent.CarBrokeOff(effect.session))
        }
    }

    /** The way to the car's speakers is opened first and kept open until the start sound has ended. */
    private suspend fun listenInCar(
        source: AudioSource,
        endOfSpeech: EndOfSpeech,
        onPartial: (String) -> Unit,
        onProgress: (RecognitionProgress) -> Unit,
    ): RecognitionResult {
        // Ends only after the way has been let go.
        return coroutineScope {
            val open = CompletableDeferred<Unit>()
            val way = launch {
                startSound.keepCarOpen { open.complete(Unit) }
                // Not possible, which must not keep OFFKA from listening.
                open.complete(Unit)
            }
            val startSignal = object : StartSignal {
                override suspend fun awaitReady() = open.await()

                override suspend fun give() {
                    try {
                        startSound.playInCar()
                    } finally {
                        way.cancel()
                    }
                }
            }
            try {
                val limit = if (endOfSpeech == EndOfSpeech.DICTATION) CAR_DICTATION_LIMIT else CAR_COMMAND_LIMIT
                recognition.recognize(source, startSignal, limit, endOfSpeech, onPartial, onProgress)
            } finally {
                way.cancel()
            }
        }
    }

    private fun opener(inCar: Boolean) = if (inCar) carAppOpener else appOpener

    /** The Phone Microphone, with the start sound as soon as it gives sound. */
    private fun soundFirst(session: SessionId, enabled: Boolean = true) = SoundFirstMicrophone(
        microphone,
        eventLog = eventLog,
        clock = clock,
        // From the recording thread to this machine's.
        onSound = { scope.launch { send(AdapterEvent.PhoneHeard(session, PhoneSound.RECORDED)) } },
        onSoundEnded = {
            val listening = AdapterEvent.RecognitionProgressed(session, RecognitionProgress.LISTENING)
            scope.launch { send(listening) }
        },
        playSound = { if (enabled) startSound.play(inHeadset = false) },
    )

    private suspend fun closePrepared() {
        val recording = prepared ?: return
        prepared = null
        recording.job.cancel()
        withContext(NonCancellable) { recording.job.join() }
    }

    private fun discardPrepared() {
        val recording = prepared ?: return
        prepared = null
        recording.job.cancel()
        val previous = work
        work = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            withContext(NonCancellable) {
                previous?.join()
                recording.job.join()
            }
        }
    }

    /** At once, unless a headset's connection is still being closed. The Session does not wait for it. */
    private fun releaseFocus() {
        if (releasing?.isActive == true) return
        releasing = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            headset.awaitClosed()
            audioFocus.release()
        }
    }

    /** Waits until sound is heard and recorded as without the headset's connection, and a due release is done. */
    private suspend fun headsetGone() {
        releasing?.join()
        headset.awaitClosed()
    }

    private fun startWork(block: suspend () -> AdapterEvent) {
        val previous = work
        // Undispatched, so that the wait below begins even if this is cancelled right away.
        work = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            // Cancelled work may still be releasing the microphone or silencing speech. This waits for it even if
            // cancelled itself, so that the next work in turn waits for the real holder too.
            withContext(NonCancellable) { previous?.join() }
            capture?.awaitRelease()
            ensureActive()
            send(block())
        }
    }

    internal companion object {
        private val CALLBACK_LIMIT = 5.seconds

        /** For a command or an answer. In the noise of a car the recognizer may never notice the end of speech. */
        val CAR_COMMAND_LIMIT = 12.seconds

        /** For a dictated text, which is longer and has longer pauses. */
        val CAR_DICTATION_LIMIT = 30.seconds
    }
}
