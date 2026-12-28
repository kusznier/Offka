package app.kusz.offka.surface

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.text.style.TextAlign
import app.kusz.offka.core.home.HomeState
import app.kusz.offka.core.home.HomeText
import app.kusz.offka.core.home.homeText
import app.kusz.offka.core.home.needsAppSettings
import app.kusz.offka.core.home.offerText
import app.kusz.offka.core.home.statusText

@Composable
fun HomeScreen(
    state: HomeState,
    onSaveCurrentLocation: () -> Unit,
    onSavePasted: (String) -> Unit,
    onAcceptOffer: () -> Unit,
    onDeclineOffer: () -> Unit,
    onOpenAppSettings: () -> Unit,
) {
    // Outside the branch below, so that a shared place does not clear what was typed.
    var pasted by rememberSaveable { mutableStateOf("") }
    val idle = state.work == null
    // The display timeout would stop the activity, and with it the search for the location.
    Page(HomeText.TITLE, if (idle) Modifier else Modifier.keepScreenOn(), centered = true) {
        state.homeText?.let { Line(it, TextAlign.Center) }
        state.statusText?.let { Line(it, TextAlign.Center) }
        if (state.needsAppSettings) {
            SideButton(HomeText.OPEN_APP_SETTINGS, onClick = onOpenAppSettings)
        }
        val offer = state.offerText
        if (offer != null) {
            Line(offer, TextAlign.Center)
            MainButton(HomeText.ACCEPT_OFFER, idle, onAcceptOffer)
            SideButton(HomeText.DECLINE_OFFER, enabled = idle, onClick = onDeclineOffer)
        } else {
            MainButton(HomeText.SAVE_CURRENT_LOCATION, idle, onSaveCurrentLocation)
            OutlinedTextField(
                value = pasted,
                onValueChange = { pasted = it },
                label = { Text(HomeText.COORDINATES_LABEL) },
                modifier = Modifier.fillMaxWidth(),
            )
            MainButton(HomeText.SAVE_COORDINATES, idle && pasted.isNotBlank()) { onSavePasted(pasted) }
            Line(HomeText.SHARE_HINT, TextAlign.Center)
        }
    }
}
