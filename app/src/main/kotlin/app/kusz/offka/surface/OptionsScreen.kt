package app.kusz.offka.surface

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.kusz.offka.core.options.LockBehavior
import app.kusz.offka.core.options.OptionsMessage
import app.kusz.offka.core.options.OptionsState
import app.kusz.offka.core.options.OptionsText

@Composable
fun OptionsScreen(
    state: OptionsState,
    onLockBehavior: (LockBehavior) -> Unit,
    onCarBypassLock: (Boolean) -> Unit,
    onCalls: (Boolean) -> Unit,
    onCallback: (Boolean) -> Unit,
    onCalendarAndReminders: (Boolean) -> Unit,
    onMusicAndPlayback: (Boolean) -> Unit,
    onApps: (Boolean) -> Unit,
    onMessages: (Boolean) -> Unit,
    onPanelGlance: (Boolean) -> Unit,
    onSpokenAnswers: (Boolean) -> Unit,
    onStartSound: (Boolean) -> Unit,
    onSoundAfterAnswer: (Boolean) -> Unit,
    onNotificationApps: () -> Unit = {},
    diagnostics: @Composable () -> Unit = {},
) {
    Page(OptionsText.TITLE) {
        // Above the choices, so that they are seen without scrolling.
        if (state.lost) Line(OptionsText.LOST)
        if (state.message == OptionsMessage.SAVE_FAILED) Line(OptionsText.SAVE_FAILED)
        Heading(OptionsText.LOCK_SECTION)
        Group(Modifier.selectableGroup(), ROWS) {
            LockBehavior.entries.forEach { behavior ->
                RadioItem(behavior.label, state.options.lockBehavior == behavior, state.loaded) { onLockBehavior(behavior) }
            }
        }
        Group(padding = ROWS) {
            SwitchItem(OptionsText.CAR_BYPASS, state.options.carBypassLock, state.loaded, onCarBypassLock)
        }
        Heading(OptionsText.FUNCTIONS_SECTION)
        diagnostics()
        Group(padding = ROWS) {
            SwitchItem(OptionsText.CALLS, state.options.calls, state.loaded, onCalls)
            SwitchItem(OptionsText.CALLBACK, state.options.callback, state.loaded, onCallback)
            SwitchItem(
                OptionsText.CALENDAR,
                state.options.calendarAndReminders,
                state.loaded,
                onCalendarAndReminders,
            )
            SwitchItem(
                OptionsText.MUSIC,
                state.options.musicAndPlayback,
                state.loaded,
                onMusicAndPlayback,
            )
            SwitchItem(OptionsText.APPS, state.options.apps, state.loaded, onApps)
            SwitchItem(OptionsText.MESSAGES, state.options.messages, state.loaded, onMessages)
            SideButton(OptionsText.NOTIFICATION_APPS, Modifier.padding(horizontal = 20.dp), state.loaded, onNotificationApps)
            SwitchItem(OptionsText.PANEL_GLANCE, state.options.closePanelAfterGlance, state.loaded, onPanelGlance)
        }
        Heading(OptionsText.ANSWERS)
        Group(Modifier.selectableGroup(), ROWS) {
            RadioItem(OptionsText.SPEAK, state.options.spokenAnswers, state.loaded) { onSpokenAnswers(true) }
            RadioItem(OptionsText.SCREEN_ONLY, !state.options.spokenAnswers, state.loaded) { onSpokenAnswers(false) }
        }
        Group(padding = ROWS) {
            SwitchItem(OptionsText.START_SOUND, state.options.startSound, state.loaded, onStartSound)
            SwitchItem(OptionsText.SOUND_AFTER_ANSWER, state.options.soundAfterAnswer, state.loaded, onSoundAfterAnswer)
        }
    }
}

@Composable
private fun RadioItem(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onSelect)
            .heightIn(min = 48.dp)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled)
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
internal fun SwitchItem(title: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = 48.dp)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}
