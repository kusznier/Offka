package app.kusz.offka

import android.Manifest.permission.*
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import android.net.Uri
import android.provider.Settings
import app.kusz.offka.core.options.OptionsText
import app.kusz.offka.core.options.WakeMode
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.kusz.offka.core.options.OptionsSetup
import app.kusz.offka.core.options.OptionsState
import app.kusz.offka.voice.*
import kotlinx.coroutines.*

internal fun createMonitoring(): app.kusz.offka.core.port.CaptureCoordinator? = Monitoring()

internal fun OffkaApplication.permissionsGranted() = listOf(RECORD_AUDIO, POST_NOTIFICATIONS).all {
    checkSelfPermission(it) == android.content.pm.PackageManager.PERMISSION_GRANTED
}

@Composable
internal fun MonitoringOptions(app: OffkaApplication, setup: OptionsSetup, state: OptionsState) {
    if (!BALANCED) return
    val monitor = app.monitoring as? Monitoring ?: return
    val status by monitor.status.collectAsStateWithLifecycle()
    WakeOptions(app, monitor, setup, state, status)
    val waking = status.armed && status.wake
    var open by remember { mutableStateOf(status.armed && !status.wake) }
    var confirm by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // Training and listening for the phrase never run together.
    Button({ open = true }, enabled = !monitor.deleting && !waking) { Text("Trening OFFKI") }
    if (!status.armed && !open) {
        TextButton({ confirm = true }, enabled = !monitor.deleting) { Text("Usuń ciągłe nagrania treningowe") }
        if (confirm) AlertDialog(
            onDismissRequest = { confirm = false },
            text = { Text("Usunąć wszystkie ciągłe nagrania i znaczniki? Wcześniejsze próbki pozostaną.") },
            confirmButton = { TextButton({
                confirm = false
                scope.launch { monitor.deleteSessions(withContext(Dispatchers.IO) { app.noBackupFilesDir }) }
            }) { Text("Usuń") } },
            dismissButton = { TextButton({ confirm = false }) { Text("Anuluj") } },
        )
    }
    if (!open) return
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}
    Dialog({ open = false }, DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        val owner = LocalLifecycleOwner.current
        val view = LocalView.current
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val cursor = monitor.recording
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text("Trening OFFKI", style = MaterialTheme.typography.headlineMedium)
                    if (status.armed && cursor != null) {
                        val count by cursor.marked.collectAsStateWithLifecycle()
                        Text("Nasłuch aktywny · " + status.counters.substringBefore('\n').ifEmpty { "00:00" },
                            style = MaterialTheme.typography.titleMedium)
                        Text("Powiedz „Hej, Offka”. Pół sekundy po całej frazie dotknij przycisku.")
                        Button({ cursor.mark() }, Modifier.fillMaxWidth().heightIn(min = 112.dp),
                            enabled = cursor.ready.collectAsStateWithLifecycle().value) {
                            Text("Hej, Offka", style = MaterialTheme.typography.headlineSmall)
                        }
                        val summary = status.counters.substringAfter('\n', "")
                        val falseHits = summary.substringAfter("Możliwe fałszywe trafienia: ", "0").substringBefore('\n')
                        val other = summary.substringAfter("Inne dźwięki: ", "0").substringBefore('\n')
                        Text("Prawidłowe wypowiedzi: $count\nPotencjalne fałszywe alarmy: $falseHits\nPozostałe próbki: $other",
                            style = MaterialTheme.typography.bodyLarge)
                    } else {
                        Text(status.message, style = MaterialTheme.typography.titleMedium)
                        Text("Mikrofon nagra cały dźwięk przez maks. 30 minut, także w tle i przy zgaszonym ekranie. Uzyskaj zgodę wszystkich w zasięgu. Nagranie (do 58 MB) zostanie prywatnie na telefonie do usunięcia w Opcjach. Bez wysyłania.")
                    }
                }
                if (status.armed) Button({
                    monitor.stop("Zakończono trening.")
                    open = false
                }, Modifier.fillMaxWidth()) {
                    Text("Zakończ trening")
                } else Button({
                    if (owner.lifecycle.currentState == Lifecycle.State.RESUMED && view.hasWindowFocus()) {
                        if (!app.permissionsGranted()) {
                            monitor.stop("Zezwól na mikrofon i powiadomienia, następnie potwierdź ponownie.")
                            permission.launch(arrayOf(RECORD_AUDIO, POST_NOTIFICATIONS))
                        } else monitor.arm {
                            app.startForegroundService(Intent(app, ListeningService::class.java).putExtra("generation", it))
                        }
                    }
                }, Modifier.fillMaxWidth()) { Text("Wyrażam zgodę i rozpoczynam trening") }
                if (!status.armed) TextButton({ open = false }, Modifier.align(Alignment.CenterHorizontally)) {
                    Text("Zamknij")
                }
            }
        }
    }
}

/** „Aktywacja głosem”: the setting, the live state and the activations since the start. Starts only while visible. */
@Composable
private fun WakeOptions(app: OffkaApplication, monitor: Monitoring, setup: OptionsSetup, state: OptionsState, status: Status) {
    val mode = state.options.wakeMode
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}
    var overlay by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    val resumed by owner.lifecycle.currentStateFlow.collectAsStateWithLifecycle()
    fun askOverlay() = context.startActivity(
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")),
    )
    LaunchedEffect(resumed == Lifecycle.State.RESUMED) {
        if (resumed == Lifecycle.State.RESUMED) monitor.opened()
    }
    LaunchedEffect(state.loaded, mode, monitor.paused, resumed == Lifecycle.State.RESUMED) {
        if (!state.loaded || resumed != Lifecycle.State.RESUMED) return@LaunchedEffect
        overlay = Settings.canDrawOverlays(context)
        monitor.wakeMode = mode
        val current = monitor.status.value
        if (mode == WakeMode.OFF) {
            if (current.armed && current.wake) monitor.stop("Wyłączono.")
        } else if (current.armed) {
            if (current.wake) monitor.interrupt()
        } else if (!monitor.paused && app.permissionsGranted()) {
            monitor.armWake(app::startWake)
        }
    }
    Text(OptionsText.WAKE, style = MaterialTheme.typography.titleMedium)
    Text("Mikrofon słucha na telefonie, bez zapisu i bez sieci. Zużywa baterię.")
    WakeMode.entries.forEach { choice ->
        Row(
            Modifier.fillMaxWidth().selectable(choice == mode, enabled = state.loaded, role = Role.RadioButton) {
                if (choice != WakeMode.OFF) {
                    monitor.resume()
                    if (!app.permissionsGranted()) permission.launch(arrayOf(RECORD_AUDIO, POST_NOTIFICATIONS))
                    else if (!overlay && mode == WakeMode.OFF) askOverlay()
                }
                setup.setWakeMode(choice)
            },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(choice == mode, onClick = null, enabled = state.loaded)
            Text(choice.label, Modifier.padding(start = 12.dp))
        }
    }
    if (mode == WakeMode.OFF) return
    val running = status.armed && status.wake
    Text(
        when {
            running -> status.message
            monitor.paused -> "Wstrzymano. " + status.message.removePrefix("Wstrzymano. ")
            !app.permissionsGranted() -> "Zezwól na mikrofon i powiadomienia."
            else -> status.message
        },
    )
    Text("Aktywacje: ${status.activations}")
    if (monitor.paused) Button({ monitor.resume() }) { Text("Wznów") }
    if (!app.permissionsGranted()) {
        TextButton({ permission.launch(arrayOf(RECORD_AUDIO, POST_NOTIFICATIONS)) }) { Text("Zezwól") }
    }
    if (!overlay) TextButton(::askOverlay) { Text("Zezwól na wyświetlanie nad innymi aplikacjami") }
}
