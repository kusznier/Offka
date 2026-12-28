package app.kusz.offka.surface

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.RadioButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.kusz.offka.core.calendar.CalendarState
import app.kusz.offka.core.calendar.CalendarText
import app.kusz.offka.core.calendar.description
import app.kusz.offka.core.calendar.statusText
import app.kusz.offka.core.calendar.title
import app.kusz.offka.core.port.PhoneCalendar

@Composable
fun CalendarScreen(state: CalendarState, onChoose: (PhoneCalendar) -> Unit, onOpenAppSettings: () -> Unit) {
    Page(CalendarText.TITLE) {
        Line(CalendarText.HINT)
        if (!state.allowed) {
            Line(CalendarText.NO_ACCESS)
            SideButton(CalendarText.OPEN_APP_SETTINGS, onClick = onOpenAppSettings)
        }
        state.statusText?.let { Line(it) }
        val calendars = state.calendars.orEmpty()
        if (calendars.isNotEmpty()) {
            Group(Modifier.selectableGroup(), ROWS) {
                calendars.forEach { calendar ->
                    key(calendar.id) { Item(calendar, calendar.id == state.used, onChoose) }
                }
            }
        }
    }
}

@Composable
private fun Item(calendar: PhoneCalendar, used: Boolean, onChoose: (PhoneCalendar) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = used, role = Role.RadioButton, onClick = { onChoose(calendar) })
            .heightIn(min = 48.dp)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = used, onClick = null)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ItemTitle(calendar.title)
            calendar.description.takeIf { it.isNotEmpty() }?.let { Line(it) }
        }
    }
}
