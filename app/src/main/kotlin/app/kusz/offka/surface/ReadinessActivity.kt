package app.kusz.offka.surface

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.kusz.offka.ExternalApps
import app.kusz.offka.Log
import app.kusz.offka.OffkaApplication
import app.kusz.offka.action.PlaybackAccessService
import app.kusz.offka.core.port.ReadinessCheck
import app.kusz.offka.core.port.ReadinessItem
import app.kusz.offka.core.readiness.Readiness
import app.kusz.offka.core.readiness.ReadinessFix

/** The "Gotowość" screen: what OFFKA lacks, and the way to fix it. Never starts or ends a Session. */
class ReadinessActivity : ComponentActivity() {
    private val model: ReadinessViewModel by viewModels {
        viewModelFactory { initializer { ReadinessViewModel(application as OffkaApplication) } }
    }
    private val readiness get() = model.readiness

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val state by readiness.state.collectAsStateWithLifecycle()
            ReadinessScreen(
                state,
                canOpen = ::canOpen,
                onFix = ::open,
                onOpenLog = { startActivity(Intent(this, LogActivity::class.java)) },
            )
        }
    }

    /** Not only in onStart: a settings dialog may leave this screen visible behind it. */
    override fun onResume() {
        super.onResume()
        marmaladeOpens.value = packageManager.getLaunchIntentForPackage(ExternalApps.Marmalade.PACKAGE) != null
        readiness.shown()
    }

    override fun onStop() {
        super.onStop()
        readiness.hidden()
    }

    /**
     * Only Marmalade is asked: its item also has a button when ready, and its advice says where to look without one.
     * Asked again on each return, so an app installed meanwhile gets its button.
     */
    private val marmaladeOpens = mutableStateOf(false)

    private fun canOpen(fix: ReadinessFix) = fix != ReadinessFix.MARMALADE || marmaladeOpens.value

    private fun open(fix: ReadinessFix) = when (fix) {
        ReadinessFix.ASSISTANT_SETTINGS ->
            openScreen("Assistant settings", Intent(Settings.ACTION_VOICE_INPUT_SETTINGS))
        ReadinessFix.APP_SETTINGS -> openAppSettings()
        ReadinessFix.SPEECH_SETTINGS -> openScreen("Speech settings", Intent(ExternalApps.SPEECH_SETTINGS_ACTION))
        ReadinessFix.NOTIFICATION_ACCESS -> openScreen("Notification access", notificationAccess())
        ReadinessFix.DISPLAY_OVER_APPS -> openScreen(
            "Display over apps",
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.fromParts("package", packageName, null)),
        )
        ReadinessFix.MARMALADE -> openApp("Marmalade", ExternalApps.Marmalade.PACKAGE)
        ReadinessFix.HOME -> openScreen("Home", Intent(this, HomeActivity::class.java))
        ReadinessFix.AARE -> openApp("AARE", ExternalApps.Aare.PACKAGE)
        ReadinessFix.OPTIONS -> openScreen("Options", Intent(this, OptionsActivity::class.java))
    }

    /** The switch of OFFKA itself, not the list of all apps. */
    private fun notificationAccess() = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
        Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
        PlaybackAccessService.component(this).flattenToString(),
    )

    private fun openApp(name: String, packageName: String) =
        openScreen(name, packageManager.getLaunchIntentForPackage(packageName))

    /** Keeps the results over a rotation, but not between openings of the screen. */
    private class ReadinessViewModel(private val application: OffkaApplication) : ViewModel() {
        val readiness = Readiness(
            viewModelScope,
            application.readinessChecks.mapValues { (item, check) -> logged(item, check) },
        )

        private fun logged(item: ReadinessItem, check: ReadinessCheck) = ReadinessCheck {
            check.check().also { Log.i("Readiness", "$item: $it") }
        }
    }
}
