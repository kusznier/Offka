package app.kusz.offka.surface

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import app.kusz.offka.core.log.LogText
import app.kusz.offka.core.readiness.ReadinessFix
import app.kusz.offka.core.readiness.ReadinessLine
import app.kusz.offka.core.readiness.ReadinessState
import app.kusz.offka.core.readiness.ReadinessText
import app.kusz.offka.core.readiness.lines

@Composable
fun ReadinessScreen(
    state: ReadinessState,
    /** Whether the screen of a fix exists. Without it no button is shown, and the text says where to look. */
    canOpen: (ReadinessFix) -> Boolean,
    onFix: (ReadinessFix) -> Unit,
    onOpenLog: () -> Unit,
) {
    Page(ReadinessText.TITLE) {
        state.lines.forEach { line -> key(line.item) { Item(line, onFix, canOpen) } }
        Line(ReadinessText.CHECK_YOURSELF)
        SideButton(LogText.TITLE, onClick = onOpenLog)
    }
}

@Composable
private fun Item(line: ReadinessLine, onFix: (ReadinessFix) -> Unit, canOpen: (ReadinessFix) -> Boolean) {
    Group {
        ItemTitle(line.title)
        Line(line.text)
        line.advice?.let { Line(it) }
        line.fix?.takeIf(canOpen)?.let { fix -> SideButton(fix.label) { onFix(fix) } }
    }
}
