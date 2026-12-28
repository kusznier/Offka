package app.kusz.offka.surface

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.kusz.offka.core.names.AppChoice
import app.kusz.offka.core.names.NamesState
import app.kusz.offka.core.names.NamesText
import app.kusz.offka.core.names.Replacement
import app.kusz.offka.core.names.appText
import app.kusz.offka.core.names.contactText
import app.kusz.offka.core.names.emptyText
import app.kusz.offka.core.names.labels
import app.kusz.offka.core.names.removeLabel
import app.kusz.offka.core.names.statusText
import app.kusz.offka.core.names.text
import app.kusz.offka.core.names.title
import app.kusz.offka.core.port.App
import app.kusz.offka.core.port.AppName
import app.kusz.offka.core.port.RememberedName

@Composable
fun NamesScreen(
    state: NamesState,
    onChooseContact: (String) -> Unit,
    onRemove: (RememberedName) -> Unit,
    onChooseApp: (String) -> Unit,
    onAppChosen: (App) -> Unit,
    onReplace: () -> Unit,
    onDismiss: () -> Unit,
    onRemoveApp: (AppName) -> Unit,
    onOpenAppSettings: () -> Unit,
) {
    var typed by rememberSaveable { mutableStateOf("") }
    // The typed name stays until it has been given to a contact or an app. Each addition clears it once, not again
    // after a rotation, when the next name may already be there.
    var cleared by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(state.additions) {
        if (state.additions > cleared) typed = ""
        cleared = state.additions
    }
    Page(NamesText.TITLE) {
        Line(NamesText.HINT)
        OutlinedTextField(
            value = typed,
            onValueChange = { typed = it },
            label = { Text(NamesText.NAME_LABEL) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        MainButton(NamesText.CHOOSE_APP, enabled = typed.isNotBlank()) { onChooseApp(typed) }
        if (state.contactsAllowed) {
            MainButton(NamesText.CHOOSE_CONTACT, enabled = typed.isNotBlank()) { onChooseContact(typed) }
        } else {
            Line(NamesText.NO_CONTACTS_ACCESS)
            SideButton(NamesText.OPEN_APP_SETTINGS, onClick = onOpenAppSettings)
        }
        state.statusText?.let { Line(it) }
        state.emptyText?.let { Line(it) }
        if (!state.names.isNullOrEmpty()) Heading(NamesText.CONTACTS)
        state.names.orEmpty().forEach { name ->
            key(name.remembered) {
                val remembered = name.remembered
                Item(remembered.title, name.contactText, remembered.removeLabel) { onRemove(remembered) }
            }
        }
        if (!state.appNames.isNullOrEmpty()) Heading(NamesText.APPS)
        state.appNames.orEmpty().forEach { name ->
            key(name.named) {
                Item(name.named.name, name.appText, name.named.removeLabel) { onRemoveApp(name.named) }
            }
        }
        state.appChoice?.let { AppList(it, onAppChosen, onDismiss) }
        state.replacement?.let { ReplacementQuestion(it, onReplace, onDismiss) }
    }
}

@Composable
private fun Item(name: String, meaning: String, removeLabel: String, onRemove: () -> Unit) {
    Group {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                ItemTitle(name)
                Line(meaning)
            }
            SideButton(
                NamesText.REMOVE,
                modifier = Modifier.semantics { contentDescription = removeLabel },
                onClick = onRemove,
            )
        }
    }
}

@Composable
private fun AppList(choice: AppChoice, onChosen: (App) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text(NamesText.CANCEL) } },
        title = { Text(choice.title) },
        text = {
            if (choice.apps == null) {
                Line(NamesText.READING_APPS)
            } else {
                var filter by rememberSaveable { mutableStateOf("") }
                val labels = remember(choice, filter) { choice.labels(filter) }
                // The field scrolls with the apps. Beside large text it could leave them no room.
                LazyColumn {
                    item {
                        OutlinedTextField(
                            value = filter,
                            onValueChange = { filter = it },
                            label = { Text(NamesText.FILTER_LABEL) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                        )
                    }
                    if (labels.isEmpty()) item { Line(NamesText.NO_APP_FITS) }
                    items(labels, key = { (app, _) -> app.id }) { (app, label) ->
                        Text(
                            label,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(role = Role.Button) { onChosen(app) }
                                .heightIn(min = 48.dp)
                                .padding(vertical = 12.dp),
                        )
                    }
                }
            }
        },
    )
}

@Composable
private fun ReplacementQuestion(replacement: Replacement, onReplace: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onReplace) { Text(NamesText.REPLACE) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(NamesText.CANCEL) } },
        text = { Text(replacement.text, Modifier.verticalScroll(rememberScrollState())) },
    )
}
