package app.kusz.offka.surface

import androidx.activity.OnBackPressedCallback
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.MessageTemplate
import androidx.car.app.model.Template
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import app.kusz.offka.R
import app.kusz.offka.core.turn.TurnEvent
import app.kusz.offka.core.turn.TurnMachine
import app.kusz.offka.core.turn.busyInCar
import app.kusz.offka.core.turn.carText
import app.kusz.offka.core.turn.closesBar
import kotlinx.coroutines.launch

/** Shows the Session as a message, the only kind of screen that AARE shows as a bar over the others. */
class CarScreen(carContext: CarContext, private val turnMachine: TurnMachine) : Screen(carContext) {
    init {
        // AARE's stop control. Not tied to this screen being visible, because a quick stop can come before that.
        carContext.onBackPressedDispatcher.addCallback(
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() = turnMachine.send(TurnEvent.Cancel)
            },
        )
        lifecycleScope.launch {
            // Each time also at once, because what changes while the screen is not visible is not sent to AARE.
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                turnMachine.state.collect {
                    invalidate()
                    if (it.closesBar) carContext.finishCarApp()
                }
            }
        }
    }

    // The replacement for the title and the icon needs a newer Car App API than OFFKA asks for.
    @Suppress("DEPRECATION")
    override fun onGetTemplate(): Template {
        val state = turnMachine.state.value
        return MessageTemplate.Builder(state.carText)
            .setTitle(carContext.getString(R.string.app_name))
            .setHeaderAction(Action.APP_ICON)
            .setLoading(state.busyInCar)
            .build()
    }
}
