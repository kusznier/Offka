package app.kusz.offka.surface

import android.content.Intent
import androidx.car.app.CarAppService
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.SessionInfo
import androidx.car.app.validation.HostValidator
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import app.kusz.offka.Log
import app.kusz.offka.OffkaApplication
import app.kusz.offka.core.turn.TurnEvent
import app.kusz.offka.core.turn.Screen as TurnScreen

/** OFFKA on the car's screen, opened by AARE. */
class OffkaCarAppService : CarAppService() {
    /** With no app listed, only holders of the permission for showing car apps are accepted, which AARE is. */
    override fun createHostValidator(): HostValidator = HostValidator.Builder(this).build()

    override fun onCreateSession(sessionInfo: SessionInfo): Session = CarSession()
}

/**
 * One connection to AARE, which is one drive. The library keeps one at a time. It only reports; what to do is decided
 * in the core.
 */
class CarSession : Session(), DefaultLifecycleObserver {
    private val application get() = carContext.applicationContext as OffkaApplication

    /** The Voice Button was pressed since the screen was last left. Showing the screen is then its result. */
    private var pressed = false

    init {
        lifecycle.addObserver(this)
    }

    override fun onCreateScreen(intent: Intent): Screen {
        Log.i(TAG, "The car's screen is connected")
        application.carContext = carContext
        report(intent)
        return CarScreen(carContext, application.turnMachine)
    }

    override fun onNewIntent(intent: Intent) = report(intent)

    /** Comes before [onStart], or while the screen is already shown. */
    private fun report(intent: Intent) {
        if (intent.action != Intent.ACTION_VOICE_COMMAND) return
        Log.i(TAG, "Voice Button")
        pressed = true
        application.turnMachine.send(TurnEvent.Assist(TurnScreen.CAR))
    }

    override fun onStart(owner: LifecycleOwner) {
        // Otherwise opened from AARE's list of apps.
        if (!pressed) application.turnMachine.send(TurnEvent.Listen(TurnScreen.CAR))
    }

    override fun onStop(owner: LifecycleOwner) {
        pressed = false
        application.turnMachine.send(TurnEvent.Hidden(TurnScreen.CAR))
    }

    override fun onDestroy(owner: LifecycleOwner) {
        Log.i(TAG, "The car's screen is disconnected")
        application.turnMachine.send(TurnEvent.CarDisconnected)
        application.carContext = null
    }

    private companion object {
        const val TAG = "CarSession"
    }
}
