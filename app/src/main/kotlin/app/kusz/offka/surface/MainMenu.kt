package app.kusz.offka.surface

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.FloatingActionButtonMenu
import androidx.compose.material3.FloatingActionButtonMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleFloatingActionButton
import androidx.compose.material3.ToggleFloatingActionButtonDefaults
import androidx.compose.material3.ToggleFloatingActionButtonDefaults.animateIcon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import app.kusz.offka.R
import kotlinx.coroutines.delay

/** One way out of the main screen. */
internal class MenuEntry(
    val name: String,
    @param:DrawableRes val icon: Int,
    /** Something there needs the user's attention. */
    val problem: Boolean = false,
    val onOpen: () -> Unit,
)

/** The round button in the lower right corner, and the [entries] that spring out above it while the menu is [open]. */
@Composable
internal fun BoxScope.MainMenu(open: Boolean, onChange: (Boolean) -> Unit, entries: List<MenuEntry>) {
    BackHandler(open) { onChange(false) }
    Shade(open, onTouch = { onChange(false) })
    FloatingActionButtonMenu(
        expanded = open,
        button = { MenuButton(open, entries.any { it.problem }, onChange) },
        modifier = Modifier.align(Alignment.BottomEnd).safeDrawingPadding(),
    ) {
        entries.forEach { entry ->
            val problem = stringResource(R.string.entry_problem)
            FloatingActionButtonMenuItem(
                onClick = {
                    // Not while the menu closes, as with the second half of a double tap.
                    if (open) {
                        onChange(false)
                        entry.onOpen()
                    }
                },
                text = { Text(entry.name) },
                icon = {
                    BadgedBox(badge = { if (entry.problem) Badge() }) {
                        Icon(painterResource(entry.icon), contentDescription = null)
                    }
                },
                modifier = if (entry.problem) Modifier.semantics { stateDescription = problem } else Modifier,
            )
        }
    }
}

/** Lets the open menu stand out, and takes the touches beside it. */
@Composable
private fun Shade(open: Boolean, onTouch: () -> Unit) {
    val currentOnTouch by rememberUpdatedState(onTouch)
    val color = MaterialTheme.colorScheme.surface
    val strength = animateFloatAsState(
        if (open) SHADE else 0f,
        MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "shade",
    )
    // The second half of a double tap would press what is behind, also if the shade is gone sooner.
    var touched by remember { mutableStateOf(false) }
    val doubleTap = LocalViewConfiguration.current.doubleTapTimeoutMillis
    LaunchedEffect(touched) {
        if (touched) {
            delay(doubleTap)
            touched = false
        }
    }
    val fading by remember { derivedStateOf { strength.value > 0f } }
    val touches = Modifier.pointerInput(Unit) {
        detectTapGestures {
            touched = true
            currentOnTouch()
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .drawBehind { drawRect(color, alpha = strength.value.coerceIn(0f, 1f)) }
            .then(if (open || fading || touched) touches else Modifier),
    )
}

@Composable
private fun MenuButton(open: Boolean, problem: Boolean, onChange: (Boolean) -> Unit) {
    val name = stringResource(if (problem) R.string.menu_problem else R.string.menu)
    val state = stringResource(if (open) R.string.menu_open else R.string.menu_closed)
    val size = ToggleFloatingActionButtonDefaults.containerSizeLarge()
    Box {
        ToggleFloatingActionButton(
            checked = open,
            onCheckedChange = onChange,
            containerSize = size,
            // Round also while it is large.
            containerCornerRadius = { size(it) / 2 },
            modifier = Modifier.semantics {
                contentDescription = name
                stateDescription = state
            },
        ) {
            // Composed again only when the icon changes, and not in each frame.
            val crossed by remember { derivedStateOf { checkedProgress > 0.5f } }
            Icon(
                painterResource(if (crossed) R.drawable.ic_close else R.drawable.ic_menu),
                contentDescription = null,
                modifier = Modifier.animateIcon(
                    checkedProgress = { checkedProgress },
                    size = ToggleFloatingActionButtonDefaults.iconSizeLarge(),
                ),
            )
        }
        // On the edge of the button, which is smaller while the menu is open.
        if (problem) Badge(Modifier.align(Alignment.TopEnd).padding(if (open) 2.dp else 8.dp).size(12.dp))
    }
}

/** What is behind the open menu can still be told. */
private const val SHADE = 0.7f
