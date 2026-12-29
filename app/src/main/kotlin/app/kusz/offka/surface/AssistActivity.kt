package app.kusz.offka.surface

import android.content.Intent
import android.os.Bundle
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import app.kusz.offka.OffkaApplication
import app.kusz.offka.core.turn.Screen
import app.kusz.offka.core.turn.TurnEvent
import app.kusz.offka.core.turn.keepsPanel
import app.kusz.offka.core.turn.needsOnlyGlance
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

/**
 * The panel opened by the assistant gesture or another of Android's signals, also over the lock screen. Each
 * opening is one signal, here called a gesture whichever it is.
 */
class AssistActivity : SessionActivity(Screen.PANEL) {
    /** The action of the latest signal. */
    private var signal: String? = null

    override val started
        get() = TurnEvent.Assist(Screen.PANEL, fromHeadset = signal == AssistSignal.BLUETOOTH_BUTTON)

    private var gestureTaken = false

    /** The gesture has been reported, so from now on the state decides when the panel closes. */
    private var gestureReported = false
    private var closing: Job? = null
    private var leavingReported = false

    /** Android asks behind the lock screen, where the question cannot be seen. */
    override val canAskPermission get() = !(application as OffkaApplication).lockState.isLocked()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        signal = if (savedInstanceState == null) intent.action else savedInstanceState.getString(KEY_SIGNAL)
        gestureTaken = savedInstanceState?.getBoolean(KEY_GESTURE_TAKEN) ?: false
        gestureReported = savedInstanceState?.getBoolean(KEY_GESTURE_REPORTED) ?: false
        onBackPressedDispatcher.addCallback(this) { dismiss() }
        enableEdgeToEdge()
        setContent {
            // While the panel is closing, it keeps showing what it showed last.
            val states = remember { turnMachine.state.filter { it.keepsPanel } }
            val state by states.collectAsStateWithLifecycle(remember { turnMachine.state.value })
            AssistPanel(state, turnMachine.loudness, onAction = ::perform, onDismiss = ::touchedOutside)
        }
    }

    override fun onStart() {
        super.onStart()
        if (!gestureTaken) {
            gestureTaken = true
            if (intent.getBooleanExtra(EXTRA_ATTACH, false)) attach() else start()
        } else if (gestureReported) {
            closeWhenDone()
        }
    }

    /** The gesture was made again. While Android is still asking for the microphone, there is nothing to do. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (!gestureReported || leavingReported) return
        if (intent.getBooleanExtra(EXTRA_ATTACH, false)) return attach()
        signal = intent.action
        gestureReported = false
        start()
    }

    /** Leaves nothing that could come back over the lock screen. */
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) finish()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_SIGNAL, signal)
        outState.putBoolean(KEY_GESTURE_TAKEN, gestureTaken)
        outState.putBoolean(KEY_GESTURE_REPORTED, gestureReported)
    }

    override fun reportStart() {
        super.reportStart()
        gestureReported = true
        closeWhenDone()
    }

    /** Reports leaving at once and only here: [onStop] can come when another Session is already running. */
    override fun finish() {
        if (!leavingReported) {
            leavingReported = true
            turnMachine.send(TurnEvent.Hidden(Screen.PANEL))
        }
        super.finish()
    }

    /** Opened for a Session that a voice request has started: shows it, and never starts another (AD-15). */
    private fun attach() {
        turnMachine.send(TurnEvent.ShowWake)
        gestureReported = true
        closeWhenDone()
    }

    private fun closeWhenDone() {
        if (closing != null) return
        closing = lifecycleScope.launch {
            // Whatever changes the state in the meantime, such as the gesture made again, starts the wait anew.
            turnMachine.state.collectLatest { state ->
                if (state.needsOnlyGlance) {
                    delay(GLANCE)
                } else if (state.keepsPanel) {
                    return@collectLatest
                }
                finish()
            }
        }
    }

    /** The gesture needs the phone in the hand. After the other signals the touch may be that of a pocket. */
    private fun touchedOutside() {
        if (signal !in AssistSignal.OPEN_TO_ALL) dismiss()
    }

    /** Ends the Session even if Vela has just been called, when leaving alone would let the answer finish. */
    private fun dismiss() {
        turnMachine.send(TurnEvent.Cancel)
        finish()
    }

    internal companion object {
        /** Set by the wake service: a Session is already running. */
        const val EXTRA_ATTACH = "attach"

        private const val KEY_SIGNAL = "signal"
        private const val KEY_GESTURE_TAKEN = "gesture_taken"
        private const val KEY_GESTURE_REPORTED = "gesture_reported"

        /** Long enough to read one word. */
        private val GLANCE = 2.seconds
    }
}
