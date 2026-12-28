package app.kusz.offka.action

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.provider.AlarmClock
import android.provider.Settings
import app.kusz.offka.Log
import app.kusz.offka.core.port.ClockApp
import app.kusz.offka.core.port.ClockKind
import app.kusz.offka.core.port.ClockProblem
import app.kusz.offka.core.port.ClockSetting
import java.time.DayOfWeek
import java.util.Calendar

/** The clock app of the phone, called through Android's intents for clocks. Main thread only. */
class SystemClockApp(private val context: Context) : ClockApp {
    override fun problem(kind: ClockKind): ClockProblem? = problem(context.clockFor(kind))

    private fun problem(clock: ComponentName?): ClockProblem? = when {
        // Android would keep the clock from starting and tell nobody.
        !context.mayDisplayOverApps() -> ClockProblem.NOT_ALLOWED
        clock == null -> ClockProblem.NO_CLOCK
        else -> null
    }

    override fun set(setting: ClockSetting): ClockProblem? {
        val clock = context.clockFor(setting.kind)
        val problem = problem(clock) ?: call(setting, clock)
        Log.i(TAG, "${setting.kind}: ${problem ?: "the clock was called"}")
        return problem
    }

    private fun call(setting: ClockSetting, clock: ComponentName?): ClockProblem? = try {
        context.startActivity(intent(setting).setComponent(checkNotNull(clock)))
        null
    } catch (e: RuntimeException) {
        Log.w(TAG, "The clock could not be called: ${e.javaClass.simpleName}")
        ClockProblem.REFUSED
    }

    private fun intent(setting: ClockSetting): Intent {
        val intent = Intent(setting.kind.action)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            // Without a label the clock would turn on an alarm of the user's own for the same time.
            .putExtra(AlarmClock.EXTRA_MESSAGE, LABEL)
        when (setting) {
            is ClockSetting.Timer -> intent.putExtra(AlarmClock.EXTRA_LENGTH, setting.length.seconds.toInt())
            is ClockSetting.Alarm -> {
                intent.putExtra(AlarmClock.EXTRA_HOUR, setting.time.hour)
                intent.putExtra(AlarmClock.EXTRA_MINUTES, setting.time.minute)
                if (setting.days.isNotEmpty()) {
                    val days = setting.days.sorted().map { it.inCalendar }
                    intent.putIntegerArrayListExtra(AlarmClock.EXTRA_DAYS, ArrayList(days))
                }
            }
        }
        return intent
    }

    private companion object {
        const val TAG = "SystemClockApp"

        /** Shown by the clock when it rings. */
        const val LABEL = "OFFKA"
    }
}

/** OFFKA draws nothing over other apps. It needs the permission only to start the clock without a window. */
internal fun Context.mayDisplayOverApps(): Boolean = Settings.canDrawOverlays(this)

/**
 * The clock that Android uses. Of several without a chosen one it is the phone's own, because Android would ask which.
 * Null if there is none. The manifest's `<queries>` must name both actions.
 */
internal fun Context.clockFor(kind: ClockKind): ComponentName? {
    val intent = Intent(kind.action)
    val flags = PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong())
    val clocks = packageManager.queryIntentActivities(intent, flags).map { it.activityInfo }
    val chosen = packageManager.resolveActivity(intent, flags)?.activityInfo
    val clock = clocks.find { it.packageName == chosen?.packageName && it.name == chosen?.name }
        ?: clocks.find { it.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0 }
        ?: clocks.firstOrNull()
    return clock?.let { ComponentName(it.packageName, it.name) }
}

private val ClockKind.action
    get() = when (this) {
        ClockKind.TIMER -> AlarmClock.ACTION_SET_TIMER
        ClockKind.ALARM -> AlarmClock.ACTION_SET_ALARM
    }

private val DayOfWeek.inCalendar
    get() = when (this) {
        DayOfWeek.MONDAY -> Calendar.MONDAY
        DayOfWeek.TUESDAY -> Calendar.TUESDAY
        DayOfWeek.WEDNESDAY -> Calendar.WEDNESDAY
        DayOfWeek.THURSDAY -> Calendar.THURSDAY
        DayOfWeek.FRIDAY -> Calendar.FRIDAY
        DayOfWeek.SATURDAY -> Calendar.SATURDAY
        DayOfWeek.SUNDAY -> Calendar.SUNDAY
    }
