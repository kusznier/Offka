package app.kusz.offka.action

import android.content.Context
import app.kusz.offka.core.port.CheckResult
import app.kusz.offka.core.port.ClockKind
import app.kusz.offka.core.port.ReadinessCheck

/** Whether there is a clock app for timers and alarms, and Android lets OFFKA start it. */
class ClockCheck(private val context: Context) : ReadinessCheck {
    override suspend fun check(): CheckResult = when {
        ClockKind.entries.any { context.clockFor(it) == null } -> CheckResult.APP_MISSING
        context.mayDisplayOverApps() -> CheckResult.READY
        else -> CheckResult.NOT_SET_UP
    }
}
