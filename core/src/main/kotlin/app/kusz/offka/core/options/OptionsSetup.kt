package app.kusz.offka.core.options

import app.kusz.offka.core.port.OptionsStore
import app.kusz.offka.core.port.SaveResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the "Opcje" screen shows. Printing it never reveals anything said. */
data class OptionsState(
    val options: Options = Options(),
    /** False while the stored options are being read. */
    val loaded: Boolean = false,
    /** The stored options were damaged, and no option has been saved since. */
    val lost: Boolean = false,
    val message: OptionsMessage? = null,
)

enum class OptionsMessage { SAVE_FAILED }

/** The options for one opening of the screen. Used only on the single thread of [scope]'s dispatcher. */
class OptionsSetup(
    private val scope: CoroutineScope,
    private val store: OptionsStore,
) {
    private val mutableState = MutableStateFlow(OptionsState())
    val state: StateFlow<OptionsState> = mutableState.asStateFlow()

    /** The last values that were read or saved. A failed save goes back to them. */
    private var saved = Options()

    /** The latest value the user asked for, while a save is in progress. */
    private var pending: Options? = null
    private var loading: Job? = null
    private var saving: Job? = null

    init {
        load()
    }

    /** The screen is visible, perhaps again. Reloads what is stored unless a change is being saved. */
    fun shown() {
        if (saving?.isActive != true) load()
    }

    fun setLockBehavior(behavior: LockBehavior) = change { it.copy(lockBehavior = behavior) }

    fun setCarBypassLock(enabled: Boolean) = change { it.copy(carBypassLock = enabled) }

    fun setCalls(enabled: Boolean) = change { it.copy(calls = enabled) }

    fun setWakeMode(mode: WakeMode) = change { it.copy(wakeMode = mode) }

    fun setCallback(enabled: Boolean) = change { it.copy(callback = enabled) }

    fun setCalendarAndReminders(enabled: Boolean) = change { it.copy(calendarAndReminders = enabled) }

    fun setMusicAndPlayback(enabled: Boolean) = change { it.copy(musicAndPlayback = enabled) }

    fun setApps(enabled: Boolean) = change { it.copy(apps = enabled) }

    fun setMessages(enabled: Boolean) = change { it.copy(messages = enabled) }

    fun setNotificationApp(app: String, enabled: Boolean) = change {
        it.copy(notificationApps = if (enabled) it.notificationApps + app else it.notificationApps - app)
    }

    fun setPanelGlance(enabled: Boolean) = change { it.copy(closePanelAfterGlance = enabled) }

    fun setSpokenAnswers(enabled: Boolean) = change { it.copy(spokenAnswers = enabled) }

    fun setStartSound(enabled: Boolean) = change { it.copy(startSound = enabled) }

    fun setSoundAfterAnswer(enabled: Boolean) = change { it.copy(soundAfterAnswer = enabled) }

    private fun load() {
        loading?.cancel()
        loading = scope.launch {
            val result = store.read()
            // A tap or leaving the screen may have made this read out of date.
            ensureActive()
            when (result) {
                is OptionsResult.Read -> {
                    saved = result.options
                    mutableState.update {
                        it.copy(options = saved, loaded = true, lost = false, message = null)
                    }
                }
                OptionsResult.Unreadable -> {
                    saved = Options(lockBehavior = LockBehavior.NO_PERSONAL)
                    mutableState.update {
                        it.copy(options = saved, loaded = true, lost = true, message = null)
                    }
                }
            }
        }
    }

    private fun change(transform: (Options) -> Options) {
        val current = mutableState.value
        if (!current.loaded) return
        val next = transform(current.options)
        if (next == current.options && pending == null) return
        loading?.cancel()
        mutableState.update { it.copy(options = next, message = null) }
        pending = next
        if (saving?.isActive != true) saveLatest()
    }

    private fun saveLatest() {
        saving = scope.launch {
            while (true) {
                val target = pending ?: break
                pending = null
                // Closing the screen right after a tap must not lose the chosen value.
                val result = withContext(NonCancellable) { store.save(target) }
                when (result) {
                    SaveResult.SAVED -> {
                        saved = target
                        mutableState.update {
                            it.copy(options = pending ?: target, lost = false, message = null)
                        }
                    }
                    SaveResult.FAILED -> {
                        // Every value not yet saved goes back together, and no later tap is retried by itself.
                        pending = null
                        mutableState.update {
                            it.copy(options = saved, message = OptionsMessage.SAVE_FAILED)
                        }
                        break
                    }
                }
            }
        }
    }
}
