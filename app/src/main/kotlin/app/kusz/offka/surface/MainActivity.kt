package app.kusz.offka.surface

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.kusz.offka.OffkaApplication
import app.kusz.offka.core.readiness.Readiness
import app.kusz.offka.core.readiness.hasProblem
import app.kusz.offka.core.turn.Screen
import app.kusz.offka.core.turn.TurnEvent
import app.kusz.offka.core.turn.TurnState
import app.kusz.offka.core.turn.onMain
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Starts a Session only at its button, and shows how it goes, also one started elsewhere. */
class MainActivity : SessionActivity(Screen.MAIN) {
    override val started get() = TurnEvent.Listen(Screen.MAIN)

    private val model: MainViewModel by viewModels {
        viewModelFactory { initializer { MainViewModel(application as OffkaApplication) } }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.RESUMED) { checkReadiness() } }
        enableEdgeToEdge()
        setContent {
            val state by turnMachine.state.collectAsStateWithLifecycle()
            val readiness by model.readiness.state.collectAsStateWithLifecycle()
            ListeningScreen(
                state.onMain,
                loudness = turnMachine.loudness,
                problem = readiness.hasProblem,
                onAction = ::perform,
                onHome = ::openHome,
                onNames = ::openNames,
                onCalendar = ::openCalendar,
                onReadiness = ::openReadiness,
                onOptions = ::openOptions,
            )
        }
    }

    /** Not beside a Session, whose listening the questions to other apps could slow down. */
    private suspend fun checkReadiness() {
        try {
            turnMachine.state.map { it is TurnState.InSession }.distinctUntilChanged().collect { inSession ->
                if (inSession) model.readiness.hidden() else model.readiness.shown()
            }
        } finally {
            model.readiness.hidden()
        }
    }

    override fun onStart() {
        super.onStart()
        turnMachine.send(TurnEvent.Shown)
        reportMicrophone()
    }

    /** In split screen the microphone can be allowed while this screen stays visible. */
    override fun onTopResumedActivityChanged(isTopResumedActivity: Boolean) {
        super.onTopResumedActivityChanged(isTopResumedActivity)
        if (isTopResumedActivity) reportMicrophone()
    }

    private fun reportMicrophone() {
        if (microphoneAllowed()) turnMachine.send(TurnEvent.MicrophoneAllowed)
    }

    override fun listen() = start()

    /** What was not answered, or only after the user had left, starts nothing and is no refusal either. */
    override fun answered(counts: Boolean) {
        if (counts) reportStart()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) turnMachine.send(TurnEvent.Hidden(Screen.MAIN))
    }

    /** Leaving this screen ends the Session. */
    private fun openHome() = startActivity(Intent(this, HomeActivity::class.java))

    /** Leaving this screen ends the Session. */
    private fun openNames() = startActivity(Intent(this, NamesActivity::class.java))

    /** Leaving this screen ends the Session. */
    private fun openCalendar() = startActivity(Intent(this, CalendarActivity::class.java))

    /** Leaving this screen ends the Session, but not one in the car. */
    private fun openReadiness() = startActivity(Intent(this, ReadinessActivity::class.java))

    /** Leaving this screen ends the Session, but not one in the car. */
    private fun openOptions() = startActivity(Intent(this, OptionsActivity::class.java))

    /** Keeps over a rotation what the dot on the menu tells. */
    private class MainViewModel(application: OffkaApplication) : ViewModel() {
        val readiness = Readiness(viewModelScope, application.readinessChecks)
    }
}
