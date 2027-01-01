package app.kusz.offka.surface

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.kusz.offka.OffkaApplication
import app.kusz.offka.MonitoringOptions
import app.kusz.offka.ChatOptions
import app.kusz.offka.core.options.OptionsSetup

/** The "Opcje" screen: lock behavior, functions and the panel glance. Never starts a Session. */
class OptionsActivity : ComponentActivity() {
    private val model: OptionsViewModel by viewModels {
        viewModelFactory { initializer { OptionsViewModel(application as OffkaApplication) } }
    }
    private val setup get() = model.setup

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val state by setup.state.collectAsStateWithLifecycle()
            var picking by rememberSaveable { mutableStateOf(false) }
            BackHandler(picking) { picking = false }
            if (picking) NotificationAppsScreen(state, setup::setNotificationApp)
            else OptionsScreen(
                state,
                diagnostics = {
                    MonitoringOptions(application as OffkaApplication, setup, state)
                    ChatOptions(application as OffkaApplication)
                },
                onNotificationApps = { picking = true },
                onLockBehavior = setup::setLockBehavior,
                onCarBypassLock = setup::setCarBypassLock,
                onCalls = setup::setCalls,
                onCallback = setup::setCallback,
                onCalendarAndReminders = setup::setCalendarAndReminders,
                onMusicAndPlayback = setup::setMusicAndPlayback,
                onApps = setup::setApps,
                onMessages = setup::setMessages,
                onPanelGlance = setup::setPanelGlance,
                onSpokenAnswers = setup::setSpokenAnswers,
                onStartSound = setup::setStartSound,
                onSoundAfterAnswer = setup::setSoundAfterAnswer,
            )
        }
    }

    override fun onStart() {
        super.onStart()
        setup.shown()
    }

    /** Keeps [setup] over a rotation, but not between openings of the screen. */
    private class OptionsViewModel(application: OffkaApplication) : ViewModel() {
        val setup = OptionsSetup(viewModelScope, application.optionsStore)
    }
}
