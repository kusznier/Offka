package app.kusz.offka

import androidx.compose.runtime.Composable
import app.kusz.offka.core.port.ExternalChat

internal fun chatIntegration(app: OffkaApplication): ExternalChat = ExternalChat.Disabled

@Composable
internal fun ChatOptions(app: OffkaApplication) = Unit
