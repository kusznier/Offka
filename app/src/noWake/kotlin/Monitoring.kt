package app.kusz.offka

import androidx.compose.runtime.Composable
import app.kusz.offka.core.options.OptionsSetup
import app.kusz.offka.core.options.OptionsState
import app.kusz.offka.core.port.CaptureCoordinator

internal fun createMonitoring(): CaptureCoordinator? = null

@Composable
internal fun MonitoringOptions(app: OffkaApplication, setup: OptionsSetup, state: OptionsState) = Unit
