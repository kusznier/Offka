// The only file that uses this, so that a change of the library touches nothing else.
@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package app.kusz.offka.surface

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.toPath
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.Dp
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import app.kusz.offka.core.turn.TurnLook
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * One shape that shows [look], and while listening how loud the user is. It never leaves its place of [size]. Screen
 * readers do not see it, because the text beside it tells the same.
 *
 * [loudness] is read only for drawing, so its changes compose nothing again.
 */
@Composable
internal fun StateShape(look: TurnLook, loudness: StateFlow<Float>, size: Dp) {
    val motion = MaterialTheme.motionScheme
    val moves = LocalMoves.current
    val color by animateColorAsState(look.color(MaterialTheme.colorScheme), motion.defaultEffectsSpec(), label = "color")
    val rest by animateFloatAsState(look.rest, motion.defaultSpatialSpec(), label = "size")
    val swing by animateFloatAsState(look.swing, motion.defaultSpatialSpec(), label = "swing")
    val figure = remember { Figure() }
    val level = remember { Animatable(0f) }
    val sway = remember { Animatable(0f) }

    LaunchedEffect(look, moves) {
        val spec = motion.slowSpatialSpec<Float>()
        figure.become(look.polygon, spec)
        if (look == TurnLook.WORKING && moves) {
            while (true) {
                // Tells Compose that this has no end.
                withInfiniteAnimationFrameNanos {}
                WORKING_POLYGONS.forEach { figure.become(it, spec) }
            }
        }
    }
    LaunchedEffect(look.hears, moves, loudness) {
        if (look.hears && moves) {
            // Without cancelling the last motion first: the next one takes over its velocity and then ends it.
            loudness.collect { launch { level.animateTo(it, motion.fastSpatialSpec()) } }
        } else {
            level.animateTo(0f, motion.fastSpatialSpec())
        }
    }
    LaunchedEffect(look.swing > 0, moves) {
        if (look.swing > 0 && moves) {
            sway.animateTo(1f, infiniteRepeatable(tween(SWAY_MILLIS), RepeatMode.Reverse))
        } else {
            sway.animateTo(0f, motion.defaultSpatialSpec())
        }
    }

    Spacer(
        Modifier.size(size).drawBehind {
            val swaying = rest + swing * sway.value
            val scale = swaying + (1 - swaying) * level.value
            figure.draw(this, scale.coerceIn(0f, 1f), color)
        },
    )
}

/** Turns from one polygon into the next, and always ends a turn it has begun, so that nothing jumps. */
private class Figure {
    private class Turn(val to: RoundedPolygon, val morph: Morph) {
        val progress = Animatable(0f)
    }

    /** Null for the circle that the shape begins with. */
    private var turn by mutableStateOf<Turn?>(null)
    private val path = Path()

    /** The polygons are computed on another thread, because the panel must not hold up the start of listening. */
    suspend fun become(polygon: () -> RoundedPolygon, spec: FiniteAnimationSpec<Float>) {
        turn?.progress?.animateTo(1f, spec)
        val from = turn?.to
        val next = withContext(Dispatchers.Default) {
            val to = polygon()
            if (to === (from ?: MaterialShapes.Circle)) null else Turn(to, Morph(from ?: MaterialShapes.Circle, to))
        } ?: return
        turn = next
        next.progress.animateTo(1f, spec)
    }

    fun draw(scope: DrawScope, scale: Float, color: Color) = with(scope) {
        val current = turn
        if (current == null) {
            drawCircle(color, radius = size.minDimension / 2 * scale)
            return@with
        }
        // A spring goes a little too far, where the shape could leave its place.
        current.morph.toPath(current.progress.value.coerceIn(0f, 1f), path)
        withTransform({
            scale(size.width * scale, size.height * scale, center)
            // The path is one pixel wide and high, and is brought to the middle first.
            translate(center.x - 0.5f, center.y - 0.5f)
        }) { drawPath(path, color) }
    }
}

/** The part of its place that the shape takes when it does not move. */
private val TurnLook.rest: Float
    get() = when (this) {
        TurnLook.READY -> 0.4f
        TurnLook.LISTENING, TurnLook.ASKING -> 0.55f
        TurnLook.WORKING -> 0.75f
        TurnLook.SPEAKING -> 0.7f
        TurnLook.DONE, TurnLook.PROBLEM -> 0.7f
    }

/** How much larger the shape becomes and back again by itself. */
private val TurnLook.swing: Float
    get() = when (this) {
        TurnLook.LISTENING, TurnLook.ASKING -> 0.04f
        TurnLook.SPEAKING -> 0.2f
        TurnLook.READY, TurnLook.WORKING, TurnLook.DONE, TurnLook.PROBLEM -> 0f
    }

private fun TurnLook.color(colors: ColorScheme): Color = when (this) {
    TurnLook.READY -> colors.secondary
    TurnLook.ASKING -> colors.tertiary
    TurnLook.PROBLEM -> colors.error
    TurnLook.LISTENING, TurnLook.WORKING, TurnLook.SPEAKING, TurnLook.DONE -> colors.primary
}

/** Functions, because the library computes a polygon when it is first asked for. */
private val TurnLook.polygon: () -> RoundedPolygon
    get() = when (this) {
        TurnLook.READY, TurnLook.DONE -> ({ MaterialShapes.Circle })
        TurnLook.LISTENING, TurnLook.ASKING -> ({ MaterialShapes.Cookie9Sided })
        TurnLook.WORKING -> WORKING_POLYGONS.last()
        TurnLook.SPEAKING -> ({ MaterialShapes.Flower })
        TurnLook.PROBLEM -> ({ MaterialShapes.Cookie4Sided })
    }

private val WORKING_POLYGONS: List<() -> RoundedPolygon> = listOf(
    { MaterialShapes.Pentagon },
    { MaterialShapes.Sunny },
    { MaterialShapes.Oval },
    { MaterialShapes.SoftBurst },
)

private const val SWAY_MILLIS = 700
