package app.kusz.offka.surface

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

// What the screens opened from the menu have in common.

/** A whole screen that scrolls, with its [title] on top. */
@Composable
internal fun Page(
    title: String,
    modifier: Modifier = Modifier,
    centered: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    OffkaTheme {
        Surface(modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .safeDrawingPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(
                    24.dp,
                    if (centered) Alignment.CenterVertically else Alignment.Top,
                ),
                horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
            ) {
                PageTitle(title)
                content()
            }
        }
    }
}

@Composable
internal fun PageTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.headlineLargeEmphasized,
        modifier = Modifier.semantics { heading() },
    )
}

@Composable
internal fun Heading(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleLargeEmphasized,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.semantics { heading() },
    )
}

/** The name of one item in a [Group]. */
@Composable
internal fun ItemTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMediumEmphasized)
}

@Composable
internal fun Line(text: String, textAlign: TextAlign? = null) {
    Text(text, style = MaterialTheme.typography.bodyLarge, textAlign = textAlign)
}

/** What belongs together, on a round area of its own. */
@Composable
internal fun Group(
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(20.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(Modifier.padding(padding), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

/** For rows that can be touched over the whole width of a [Group]. */
internal val ROWS = PaddingValues(vertical = 8.dp)

/** A button that changes its shape under the finger. */
@Composable
internal fun MainButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick = onClick, shapes = ButtonDefaults.shapes(), enabled = enabled) {
        Text(text, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun SideButton(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    OutlinedButton(onClick = onClick, shapes = ButtonDefaults.shapes(), modifier = modifier, enabled = enabled) {
        Text(text, textAlign = TextAlign.Center)
    }
}
