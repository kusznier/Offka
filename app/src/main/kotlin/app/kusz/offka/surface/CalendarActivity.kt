package app.kusz.offka.surface

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.kusz.offka.OffkaApplication
import app.kusz.offka.core.calendar.CalendarSetup

/** The "Kalendarz" screen: which calendar gets new events. Never starts a Session. */
class CalendarActivity : ComponentActivity() {
    private val model: CalendarViewModel by viewModels {
        viewModelFactory { initializer { CalendarViewModel(application as OffkaApplication) } }
    }
    private val setup get() = model.setup

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val state by setup.state.collectAsStateWithLifecycle()
            CalendarScreen(state, onChoose = setup::choose, onOpenAppSettings = ::openAppSettings)
        }
    }

    override fun onStart() {
        super.onStart()
        setup.shown()
    }

    /** Keeps [setup] over a rotation, but not between openings of the screen. */
    private class CalendarViewModel(application: OffkaApplication) : ViewModel() {
        val setup = CalendarSetup(viewModelScope, application.calendars, application.calendarChoice)
    }
}
