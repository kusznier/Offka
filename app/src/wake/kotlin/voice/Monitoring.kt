package app.kusz.offka.voice

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

import app.kusz.offka.core.port.CaptureCoordinator
import java.util.UUID
import kotlinx.coroutines.Job
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import app.kusz.offka.core.turn.*
import app.kusz.offka.core.options.WakeMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first

internal data class Status(
    val armed: Boolean = false,
    val message: String = "Wstrzymano. Uruchom nasłuch ręcznie.",
    val counters: String = "",
    /** The generation listens for “Hej, Offka” rather than recording for training. */
    val wake: Boolean = false,
    /** Sessions started by the phrase since the wake service started. Never stored. */
    val activations: Int = 0,
)

/** Main thread only. A UUID cannot be redelivered into a new process as a valid start. */
internal class Monitoring : CaptureCoordinator {
    val status = MutableStateFlow(Status())
    val scores = Scores()
    var recording by androidx.compose.runtime.mutableStateOf<TrainingCursor?>(null)
        private set
    var deleting by androidx.compose.runtime.mutableStateOf(false)
        private set

    suspend fun deleteSessions(root: java.io.File) {
        if (deleting || generation != null || worker?.isCompleted == false) return
        deleting = true
        try {
            val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { deleteContinuous(root) }.getOrDefault(false)
            }
            status.value = Status(message = if (ok) "Usunięto sesje." else "Nie udało się usunąć sesji.")
        } finally {
            deleting = false
        }
    }
    var lastStart: String? = null
        private set
    private var generation: String? = null
    private val sessions = MutableStateFlow(false)
    private var session: Boolean
        get() = sessions.value
        set(value) { sessions.value = value }

    /** The current generation is the wake service's. */
    private var wake = false

    /** The wake service's recorder, while it runs. Session work waits only for it. */
    private var pass: Job? = null
    private var failures = 0

    /** Read by the wake service. Set by Opcje. */
    val wakeModes = MutableStateFlow(WakeMode.OFF)
    var wakeMode: WakeMode
        get() = wakeModes.value
        set(value) { wakeModes.value = value }

    /** Paused by „Zatrzymaj”, which only lasts until OFFKA is opened again. */
    private var stoppedByUser = false

    /** „Zatrzymaj” or repeated failures: no start until the user resumes. Lost with the process. */
    var paused by androidx.compose.runtime.mutableStateOf(false)
        private set
    private var worker: Job? = null
    private var pending: TurnEvent.Wake? = null
    private var cancelWake: (() -> Unit)? = null
    private var released: CompletableDeferred<Unit>? = null

    suspend fun listen(
        token: String, machine: () -> TurnMachine, eligible: () -> Boolean,
        recordUntilHit: suspend (waitForClear: Boolean) -> Boolean,
    ) {
        var waitForClear = false
        while (current(token) && eligible() && recordUntilHit(waitForClear)) {
            kotlinx.coroutines.yield()
            if (!converse(token, machine(), eligible)) return
            waitForClear = true
        }
    }

    /** Called on main only after recordSpeech and detector.use have both returned. */
    private suspend fun converse(token: String, machine: TurnMachine, eligible: () -> Boolean): Boolean {
        if (!current(token) || session || !eligible()) return false
        val request = TurnEvent.Wake(token)
        pending = request
        val done = CompletableDeferred<Unit>()
        released = done
        try {
            machine.send(request)
            if (pending != null) return false
            while (withTimeoutOrNull(250) { done.await() } == null) {
                if (!current(token) || !eligible()) return false
            }
            val result = machine.state.value as? TurnState.Ended ?: return false
            if (result.answer is Answer.Fault || result.answer == Answer.SoundInUse ||
                result.answer == Answer.Cancelled || result.note != null
            ) {
                if (current(token)) stop("Sprawdź Marmalade, mikrofon i dźwięk. Uruchom ponownie.")
                return false
            }
            return current(token) && eligible()
        } finally {
            pending = null
            released = null
            cancelWake?.invoke()
            cancelWake = null
        }
    }

    /**
     * The wake service's loop: listen, hand a hit to [machine] as a Session, wait for its end and its release, then
     * listen again once the phrase has cleared. [ready] suspends while listening is not allowed, such as unplugged.
     */
    suspend fun listenWake(
        token: String, machine: () -> TurnMachine, ready: suspend () -> Unit, activated: () -> Unit,
        recordUntilHit: suspend (waitForClear: Boolean) -> Boolean,
    ) {
        var waitForClear = false
        while (currentWake(token)) {
            ready()
            if (!currentWake(token)) return
            if (session) {
                sessions.first { !it }
                waitForClear = true
                continue
            }
            val hit = try {
                coroutineScope {
                    val job = async { recordUntilHit(waitForClear) }
                    pass = job
                    job.await()
                }
            } catch (e: CancellationException) {
                // A manual Session or the charger took the recorder. Only the loop's own cancellation ends it.
                currentCoroutineContext().ensureActive()
                waitForClear = true
                continue
            } catch (_: Exception) {
                false
            } finally {
                pass = null
            }
            waitForClear = true
            if (!hit) {
                if (failed(token)) return
                delay(FAILURE_PAUSE)
                continue
            }
            when (converseWake(token, machine(), activated)) {
                true -> failures = 0
                false -> if (failed(token)) return
                null -> Unit
            }
        }
    }

    /** True if it ended well, false if it failed, null if nothing can be said, as when it was cancelled. */
    private suspend fun converseWake(token: String, machine: TurnMachine, activated: () -> Unit): Boolean? {
        val request = TurnEvent.Wake(token)
        pending = request
        val done = CompletableDeferred<Unit>()
        released = done
        try {
            machine.send(request)
            // Another Session has it. The loop waits for its end.
            if (pending != null) return null
            status.value = status.value.copy(activations = status.value.activations + 1)
            activated()
            done.await()
            val result = machine.state.value as? TurnState.Ended ?: return true
            return when {
                result.answer is Answer.Fault || result.answer == Answer.SoundInUse || result.note != null -> false
                result.answer == Answer.Cancelled -> null
                else -> true
            }
        } finally {
            pending = null
            released = null
            cancelWake?.invoke()
            cancelWake = null
        }
    }

    /** Counts one failure, and stops after [FAILURES] in a row. */
    private fun failed(token: String): Boolean {
        if (++failures < FAILURES) return !currentWake(token)
        paused = true
        stop("Trzy nieudane próby z rzędu. Sprawdź Marmalade, mikrofon i dźwięk, potem dotknij „Wznów”.")
        return true
    }

    override fun claimWake(generation: String, request: Any, cancel: () -> Unit): Boolean {
        if (!current(generation) || pending !== request || session) return false
        pending = null
        session = true
        cancelWake = cancel
        status.value = status.value.copy(armed = true, message = "Trwa sesja OFFKA.")
        return true
    }

    fun armWake(start: (String) -> Unit) {
        if (generation != null || deleting || paused || worker?.isCompleted == false) return
        val token = UUID.randomUUID().toString()
        generation = token
        wake = true
        failures = 0
        lastStart = token
        status.value = Status(true, "Trwa uruchamianie.", wake = true)
        try {
            start(token)
        } catch (_: RuntimeException) {
            stop("Android odmówił startu. Otwórz opcje ponownie.")
        }
    }

    fun currentWake(token: String) = wake && current(token)

    fun wakeStatus(token: String, message: String) {
        if (currentWake(token) && !session) status.value = status.value.copy(armed = true, message = message)
    }

    /** Ends the recorder now. The loop starts it again once [listenWake]'s ready allows. */
    fun interrupt() {
        pass?.cancel()
    }

    /** „Zatrzymaj”: the setting stays, but nothing starts until the user resumes. */
    fun pause() {
        paused = true
        stoppedByUser = true
        stop("Otwórz OFFKĘ ponownie, aby słuchać dalej.")
    }

    fun resume() {
        paused = false
        stoppedByUser = false
    }

    /** OFFKA is open again: ends a pause by „Zatrzymaj”, but not one after failures. */
    fun opened() {
        if (stoppedByUser) resume()
    }

    fun arm(start: (String) -> Unit) {
        if (generation != null || deleting) return
        if (session || worker?.isCompleted == false) return stop("Poczekaj na zakończenie sesji i spróbuj ponownie.")
        val token = UUID.randomUUID().toString()
        generation = token
        recording = TrainingCursor()
        lastStart = token
        scores.reset()
        status.value = Status(true, "Wstrzymano. Trwa uruchamianie.")
        try {
            start(token)
        } catch (_: RuntimeException) {
            stop("Android odmówił startu. Otwórz opcje i spróbuj ponownie.")
        }
    }

    fun current(token: String) = generation == token

    fun attach(token: String, job: Job): Boolean {
        if (!current(token) || worker?.isCompleted == false) return false
        worker = job
        job.start()
        return true
    }

    fun report(token: String, counters: String) {
        if (current(token)) status.value = Status(true, "Nagrywanie", counters)
    }

    fun stop(reason: String = "Uruchom nasłuch ręcznie.") {
        recording?.seal()
        recording = null
        scores.samples.consent(false)
        generation = null
        wake = false
        pass?.cancel()
        pending = null
        cancelWake?.invoke()
        cancelWake = null
        worker?.cancel()
        status.value = status.value.copy(armed = false, message = "Wstrzymano. $reason")
    }

    override fun sessionStarted() {
        cancelWake = null
        session = true
        // The wake service waits for the Session's end and listens again; only its recorder must go now.
        if (wake) return interrupt()
        if (generation != null) stop("Sesja OFFKA. Po zakończeniu uruchom ponownie.")
    }

    override suspend fun awaitRelease() {
        // The wake loop itself waits for the Session, so joining it would never end.
        if (wake) pass?.join() else if (cancelWake == null) worker?.join()
    }
    override fun sessionEnded() {
        session = false
        cancelWake = null
        released?.complete(Unit)
    }

    private companion object {
        const val FAILURES = 3
        const val FAILURE_PAUSE = 2000L
    }
}
