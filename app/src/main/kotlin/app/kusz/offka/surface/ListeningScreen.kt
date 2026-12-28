package app.kusz.offka.surface

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtMost
import androidx.compose.ui.unit.dp
import app.kusz.offka.R
import app.kusz.offka.core.calendar.CalendarText
import app.kusz.offka.core.home.HomeText
import app.kusz.offka.core.names.NamesText
import app.kusz.offka.core.options.OptionsText
import app.kusz.offka.core.readiness.ReadinessText
import app.kusz.offka.core.turn.TurnAction
import app.kusz.offka.core.turn.TurnState
import app.kusz.offka.core.turn.actions
import app.kusz.offka.core.turn.details
import app.kusz.offka.core.turn.displayText
import app.kusz.offka.core.turn.label
import app.kusz.offka.core.turn.look
import kotlinx.coroutines.flow.StateFlow

@Composable
fun ListeningScreen(
    state: TurnState,
    loudness: StateFlow<Float>,
    /** The "Gotowość" screen has something to fix. */
    problem: Boolean,
    onAction: (TurnAction) -> Unit,
    onHome: () -> Unit,
    onNames: () -> Unit,
    onCalendar: () -> Unit,
    onReadiness: () -> Unit,
    onOptions: () -> Unit,
) {
    var menuOpen by rememberSaveable { mutableStateOf(false) }
    OffkaTheme {
        Surface(Modifier.fillMaxSize().keepScreenOnDuring(state)) {
            BoxWithConstraints(propagateMinConstraints = true) {
                val shapeSize = (maxHeight * SHAPE_PART).coerceAtMost(LARGEST_SHAPE)
                Column(
                    modifier = Modifier
                        // Behind the open menu neither a screen reader nor a keyboard gets to the content.
                        .then(if (menuOpen) Modifier.clearAndSetSemantics {} else Modifier)
                        .safeDrawingPadding()
                        .verticalScroll(rememberScrollState())
                        .padding(start = 24.dp, top = 24.dp, end = 24.dp, bottom = MENU_BUTTON_SPACE)
                        .focusProperties { if (menuOpen) canFocus = false },
                    verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    TurnContent(state, loudness, shapeSize, onAction)
                }
                Box {
                    MainMenu(
                        open = menuOpen,
                        onChange = { menuOpen = it },
                        entries = listOf(
                            MenuEntry(HomeText.TITLE, R.drawable.ic_home, onOpen = onHome),
                            MenuEntry(NamesText.TITLE, R.drawable.ic_names, onOpen = onNames),
                            MenuEntry(CalendarText.TITLE, R.drawable.ic_calendar, onOpen = onCalendar),
                            MenuEntry(ReadinessText.TITLE, R.drawable.ic_readiness, problem, onReadiness),
                            MenuEntry(OptionsText.TITLE, R.drawable.ic_options, onOpen = onOptions),
                        ),
                    )
                }
            }
        }
    }
}

/** The shape, the texts and the buttons of [state], to be placed in a column. */
@Composable
internal fun TurnContent(
    state: TurnState,
    loudness: StateFlow<Float>,
    shapeSize: Dp,
    onAction: (TurnAction) -> Unit,
) {
    StateShape(state.look, loudness, shapeSize)
    MainText(state.displayText)
    state.details.forEach { line ->
        Line(line, TextAlign.Center)
    }
    state.actions.forEach { action ->
        ActionButton(action.label) { onAction(action) }
    }
}

/** Larger than other buttons, because it is what the screen is for. */
@Composable
private fun ActionButton(text: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        shapes = ButtonDefaults.shapes(),
        modifier = Modifier.heightIn(min = 64.dp),
        contentPadding = PaddingValues(horizontal = 32.dp, vertical = 12.dp),
    ) {
        Text(text, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun MainText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.headlineMediumEmphasized,
        textAlign = TextAlign.Center,
    )
}

/** The display timeout would stop the activity, and with it the Session. */
internal fun Modifier.keepScreenOnDuring(state: TurnState): Modifier =
    if (state is TurnState.InSession) keepScreenOn() else this

/** The part of the screen's height that the shape may take, so that the texts are seen without scrolling. */
private const val SHAPE_PART = 0.35f
private val LARGEST_SHAPE = 240.dp

/** What is said and the buttons can be scrolled out from behind the button of the menu. */
private val MENU_BUTTON_SPACE = 128.dp
