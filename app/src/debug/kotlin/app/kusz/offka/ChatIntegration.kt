package app.kusz.offka

import android.content.Context
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.*

internal val Context.chatPrefs get() = getSharedPreferences("operit", Context.MODE_PRIVATE)
internal val lengths = listOf(20, 40, 80)

internal fun chatIntegration(app: OffkaApplication) = OperitChat(app)

@Composable
internal fun ChatOptions(app: OffkaApplication) {
    val chat = remember { chatIntegration(app) }
    var enabled by remember { mutableStateOf(chat.enabled) }
    var words by remember { mutableIntStateOf(chat.words) }
    Text("Zapytaj czata (Operit)")
    Text("Po słowach „Zapytaj czata” tekst pytania trafi do Operit. Może być przetwarzany w chmurze i zapisany w historii Operit. Przerwanie nie cofa wysyłki.")
    Switch(enabled, {
        app.chatPrefs.edit().putBoolean("enabled", it).apply()
        enabled = it
        if (!it) app.turnMachine.chatDisabled()
    })
    Row {
        lengths.forEach { limit ->
            FilterChip(words == limit, {
                app.chatPrefs.edit().putInt("words", limit).apply()
                words = limit
            }, { Text("$limit słów") })
        }
    }
}
