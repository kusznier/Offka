package app.kusz.offka.surface

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import app.kusz.offka.core.turn.STARTING_TEXT
import app.kusz.offka.core.turn.TurnAction
import app.kusz.offka.core.turn.TurnState
import app.kusz.offka.core.turn.look
import kotlinx.coroutines.flow.StateFlow

/** A panel at the bottom. The rest of the screen shows what is behind it, and a tap there is [onDismiss]. */
@Composable
fun AssistPanel(
    state: TurnState,
    loudness: StateFlow<Float>,
    onAction: (TurnAction) -> Unit,
    onDismiss: () -> Unit,
) {
    val dismiss by rememberUpdatedState(onDismiss)
    OffkaTheme {
        val color = MaterialTheme.colorScheme.surfaceContainer
        val risen = risen()
        Box(Modifier.fillMaxSize().keepScreenOnDuring(state)) {
            // Beside the panel and not around it, so that taps on the panel do not get here.
            Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { dismiss() } })
            Box(
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxHeight(MAX_HEIGHT),
                contentAlignment = Alignment.BottomCenter,
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            translationY = size.height * RISE * (1 - risen.value)
                            alpha = risen.value.coerceIn(0f, 1f)
                        }
                        // The spring lifts the panel a little too far, and nothing must show below it.
                        .drawBehind { drawRect(color, Offset(0f, size.height), Size(size.width, size.height * RISE)) },
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                    color = color,
                    shadowElevation = 8.dp,
                ) {
                    Column(
                        modifier = Modifier
                            .animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec())
                            .windowInsetsPadding(
                                WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
                            )
                            .verticalScroll(rememberScrollState())
                            .padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        // Android may still be asking for the microphone. There is nothing to press yet.
                        if (state == TurnState.Idle) {
                            StateShape(state.look, loudness, SHAPE)
                            MainText(STARTING_TEXT)
                        } else {
                            TurnContent(state, loudness, SHAPE, onAction)
                        }
                    }
                }
            }
        }
    }
}

/** Goes from 0 to 1 while the panel springs up, which it does once and not again when the screen is turned. */
@Composable
private fun risen(): Animatable<Float, *> {
    var shown by rememberSaveable { mutableStateOf(false) }
    val moves = LocalMoves.current
    val risen = remember { Animatable(if (shown || !moves) 1f else 0f) }
    val spec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    LaunchedEffect(Unit) {
        shown = true
        risen.animateTo(1f, spec)
    }
    return risen
}

/** The part of its height that the panel springs up. */
private const val RISE = 0.3f

private val SHAPE = 96.dp

/** The part of the screen that long texts may take before they scroll. */
private const val MAX_HEIGHT = 0.75f
