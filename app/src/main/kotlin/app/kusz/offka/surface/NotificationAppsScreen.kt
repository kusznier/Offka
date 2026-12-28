package app.kusz.offka.surface

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Telephony
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.kusz.offka.core.names.NamesText
import app.kusz.offka.core.options.OptionsMessage
import app.kusz.offka.core.options.OptionsState
import app.kusz.offka.core.options.OptionsText
import java.text.Collator
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private class Choice(val id: String, val label: String)

private fun Context.choices(): List<Choice> {
    val known = listOfNotNull(
        Telephony.Sms.getDefaultSmsPackage(this), "com.whatsapp", "org.telegram.messenger",
        "org.thoughtcrime.securesms", "com.facebook.orca",
    )
    val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val alphabet = Collator.getInstance(Locale.forLanguageTag("pl"))
    val launchable = packageManager.queryIntentActivities(launcher, PackageManager.ResolveInfoFlags.of(0))
        .map { it.activityInfo.packageName }
    return (known + launchable).distinct()
        .mapNotNull { id ->
            try {
                val flags = PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong())
                val info = packageManager.getPackageInfo(id, flags)
                val app = info.applicationInfo ?: return@mapNotNull null
                if (id in known || app.targetSdkVersion < 33 ||
                    android.Manifest.permission.POST_NOTIFICATIONS in info.requestedPermissions.orEmpty()
                ) Choice(id, app.loadLabel(packageManager).toString()) else null
            } catch (_: PackageManager.NameNotFoundException) {
                null
            }
        }
        .sortedWith(compareBy<Choice> { known.indexOf(it.id).takeIf { rank -> rank >= 0 } ?: Int.MAX_VALUE }
            .thenBy(alphabet) { it.label })
}

@Composable
internal fun NotificationAppsScreen(state: OptionsState, change: (String, Boolean) -> Unit) {
    val context = LocalContext.current
    val apps by produceState<List<Choice>?>(null, context) {
        value = withContext(Dispatchers.IO) { context.choices() }
    }
    var search by rememberSaveable { mutableStateOf("") }
    Page(OptionsText.NOTIFICATION_APPS) {
        if (state.message == OptionsMessage.SAVE_FAILED) Line(OptionsText.SAVE_FAILED)
        val installed = apps
        if (installed == null || !state.loaded) {
            Line(NamesText.READING_APPS)
            return@Page
        }
        val selected = state.options.notificationApps
        val stale = selected - installed.map { it.id }.toSet()
        val rows = installed.map { it.id to "${it.label}\n${it.id}" } + stale.sorted().map { it to it }
        if (rows.isEmpty()) {
            Line(OptionsText.NO_NOTIFICATION_APPS)
            return@Page
        }
        OutlinedTextField(search, { search = it }, singleLine = true, label = { Text(NamesText.FILTER_LABEL) })
        val matches = rows.filter { OptionsText.matchesNotificationApp(it.second, search) }
        if (matches.isEmpty()) Line(NamesText.NO_APP_FITS)
        else Group(padding = ROWS) {
            matches.forEach { (id, label) ->
                SwitchItem(label, id in selected, state.loaded) {
                    change(id, it)
                }
            }
        }
    }
}
