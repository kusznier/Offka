package app.kusz.offka.surface

import android.Manifest
import android.os.Bundle
import android.os.SystemClock
import android.view.ViewConfiguration
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import app.kusz.offka.OffkaApplication
import app.kusz.offka.core.turn.Screen
import app.kusz.offka.core.turn.TurnAction
import app.kusz.offka.core.turn.TurnEvent
import app.kusz.offka.voice.ASSISTANT_VOLUME

/** What the screens that start a Session share: asking for the microphone, and the button. */
abstract class SessionActivity(private val screen: Screen) : ComponentActivity() {
    /** What to report once listening is possible. */
    protected abstract val started: TurnEvent

    protected val turnMachine get() = (application as OffkaApplication).turnMachine

    /**
     * When Android was asked for the microphone, while it has not answered. Asking twice, as after a quick double tap,
     * would give one answer too many, and that one would be delivered when the user comes back.
     */
    private var askedAt: Long? = null

    /** The microphone had been refused before that, but not for good. */
    private var refusedBefore = false

    /** The user left the screen while Android was asking. */
    private var questionLeft = false

    /** Whether Android may still show its question, as far as that is known. */
    private var canAskAgain = true

    /** When listening was last asked for here, and that had been carried out. */
    private var startedAt: Long? = null

    // Delivered only while the activity is started. Unlike the contract for one permission, this one tells a question
    // that was closed without an answer, which gives an empty map, from a refusal.
    private val permissionRequest = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        canAskAgain = canAskAfterAnswer()
        val counts = it.isNotEmpty() && !questionLeft
        askedAt = null
        questionLeft = false
        answered(counts)
    }

    /** Whether Android can show its question now. */
    protected open val canAskPermission get() = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Otherwise the volume buttons would leave OFFKA's own voice as it is.
        volumeControlStream = ASSISTANT_VOLUME
        if (savedInstanceState?.containsKey(KEY_ASKED_AT) == true) {
            askedAt = savedInstanceState.getLong(KEY_ASKED_AT)
            refusedBefore = savedInstanceState.getBoolean(KEY_REFUSED_BEFORE)
            questionLeft = savedInstanceState.getBoolean(KEY_QUESTION_LEFT)
        }
    }

    /** Android's question outlasts this object, for example when the screen is turned. */
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        askedAt?.let {
            outState.putLong(KEY_ASKED_AT, it)
            outState.putBoolean(KEY_REFUSED_BEFORE, refusedBefore)
            outState.putBoolean(KEY_QUESTION_LEFT, questionLeft)
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations && askedAt != null) questionLeft = true
    }

    /** Asks for the microphone first. If it was refused for good, Android answers so without a question. */
    protected fun start() {
        if (askedAt != null) return
        if (!microphoneAllowed() && canAskPermission) {
            askedAt = SystemClock.elapsedRealtime()
            refusedBefore = shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)
            permissionRequest.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
        } else {
            reportStart()
        }
    }

    /**
     * Android tells only that it was refused once. Otherwise it was refused for good, or the question was closed
     * without an answer, which takes a person longer than Android takes to answer by itself.
     */
    private fun canAskAfterAnswer(): Boolean {
        if (shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) return true
        val asked = askedAt ?: return true
        return !refusedBefore && SystemClock.elapsedRealtime() - asked >= ANSWER_BY_ITSELF_MILLIS
    }

    /** Android has answered. [counts] is false if nobody did, or only after leaving the screen. */
    protected open fun answered(counts: Boolean) = reportStart()

    protected open fun reportStart() {
        if (microphoneAllowed()) sendStart(started) else turnMachine.send(TurnEvent.PermissionDenied(screen, canAskAgain))
    }

    /** The button that starts a Session. */
    protected open fun listen() = sendStart(TurnEvent.Listen(screen))

    private fun sendStart(event: TurnEvent) {
        turnMachine.send(event)
        // Only now, because a second tap waits until this has been done.
        startedAt = SystemClock.uptimeMillis()
    }

    /** The button to cancel appears where the one to start was, so that a double tap would hit both. */
    private fun cancel() {
        val started = startedAt
        val doubleTap = started != null &&
            SystemClock.uptimeMillis() - started < ViewConfiguration.getDoubleTapTimeout()
        if (!doubleTap) turnMachine.send(TurnEvent.Cancel)
    }

    protected fun perform(action: TurnAction) {
        when (action) {
            TurnAction.LISTEN, TurnAction.LISTEN_AGAIN -> listen()
            TurnAction.CANCEL -> cancel()
            TurnAction.OPEN_APP_SETTINGS -> openAppSettings()
        }
    }

    private companion object {
        const val KEY_ASKED_AT = "asked_at"
        const val KEY_REFUSED_BEFORE = "refused_before"
        const val KEY_QUESTION_LEFT = "question_left"
        const val ANSWER_BY_ITSELF_MILLIS = 1_000L
    }
}
