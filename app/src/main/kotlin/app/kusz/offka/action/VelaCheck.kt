package app.kusz.offka.action

import android.content.Context
import app.kusz.offka.ExternalApps
import app.kusz.offka.core.port.CheckResult
import app.kusz.offka.core.port.ReadinessCheck

/** Whether Vela is there to open routes on the phone. */
class VelaCheck(private val context: Context) : ReadinessCheck {
    override suspend fun check(): CheckResult =
        if (context.isInstalled(ExternalApps.Vela.PACKAGE)) CheckResult.READY else CheckResult.APP_MISSING
}
