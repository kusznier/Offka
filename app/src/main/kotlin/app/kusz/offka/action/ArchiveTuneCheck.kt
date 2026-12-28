package app.kusz.offka.action

import android.content.Context
import app.kusz.offka.ExternalApps
import app.kusz.offka.core.options.readOrFirst
import app.kusz.offka.core.port.CheckResult
import app.kusz.offka.core.port.OptionsStore
import app.kusz.offka.core.port.ReadinessCheck

/** Whether ArchiveTune is there to play requested music. */
class ArchiveTuneCheck(private val context: Context, private val optionsStore: OptionsStore) : ReadinessCheck {
    override suspend fun check(): CheckResult {
        if (!optionsStore.readOrFirst().musicAndPlayback) return CheckResult.OFF
        return if (context.isInstalled(ExternalApps.ArchiveTune.PACKAGE)) CheckResult.READY else CheckResult.APP_MISSING
    }
}
