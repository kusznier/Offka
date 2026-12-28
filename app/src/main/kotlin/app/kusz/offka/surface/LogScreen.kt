package app.kusz.offka.surface

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.kusz.offka.core.log.LogText

/** What the log is, as far as the screen knows. */
sealed interface LogContent {
    data object Loading : LogContent

    /** The newest first. */
    data class Entries(val entries: List<String>) : LogContent

    data object Unreadable : LogContent
}

@Composable
fun LogScreen(content: LogContent, shareFailed: Boolean, onShare: () -> Unit, onClear: () -> Unit) {
    var asksToClear by rememberSaveable { mutableStateOf(false) }
    val entries = (content as? LogContent.Entries)?.entries.orEmpty()
    OffkaTheme {
        Surface(Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.safeDrawingPadding(),
                contentPadding = PaddingValues(24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item { PageTitle(LogText.TITLE) }
                item { Line(LogText.HINT) }
                item {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        SideButton(LogText.SHARE, enabled = entries.isNotEmpty(), onClick = onShare)
                        SideButton(
                            LogText.CLEAR,
                            enabled = entries.isNotEmpty() || content == LogContent.Unreadable,
                            onClick = { asksToClear = true },
                        )
                    }
                }
                if (shareFailed) item { Line(LogText.NOT_SHARED) }
                when (content) {
                    LogContent.Loading -> Unit
                    LogContent.Unreadable -> item { Line(LogText.NOT_READ) }
                    is LogContent.Entries -> if (entries.isEmpty()) item { Line(LogText.EMPTY) }
                }
                items(entries) { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        }
        if (asksToClear) {
            AlertDialog(
                onDismissRequest = { asksToClear = false },
                text = { Text(LogText.CLEAR_QUESTION) },
                confirmButton = {
                    TextButton(
                        onClick = {
                            asksToClear = false
                            onClear()
                        },
                    ) { Text(LogText.CLEAR_YES) }
                },
                dismissButton = { TextButton(onClick = { asksToClear = false }) { Text(LogText.CLEAR_NO) } },
            )
        }
    }
}
