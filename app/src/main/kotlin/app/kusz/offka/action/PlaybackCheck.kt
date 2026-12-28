package app.kusz.offka.action

import android.app.NotificationManager
import android.content.Context
import app.kusz.offka.core.options.readOrFirst
import app.kusz.offka.core.port.CheckResult
import app.kusz.offka.core.port.MissingPermission
import app.kusz.offka.core.port.OptionsStore
import app.kusz.offka.core.port.ReadinessCheck

/** Whether Android lets OFFKA control players and read what they play. */
class PlaybackCheck(private val context: Context, private val optionsStore: OptionsStore) : ReadinessCheck {
    override suspend fun check(): CheckResult = when {
        // Do Not Disturb needs the same access and has no switch, so missing access is named even with music off.
        !context.notificationAccessGranted() -> CheckResult.Missing(MissingPermission.NOTIFICATIONS)
        optionsStore.readOrFirst().musicAndPlayback -> CheckResult.READY
        else -> CheckResult.OFF
    }
}

internal fun Context.notificationAccessGranted(): Boolean =
    getSystemService(NotificationManager::class.java)
        .isNotificationListenerAccessGranted(PlaybackAccessService.component(this))
