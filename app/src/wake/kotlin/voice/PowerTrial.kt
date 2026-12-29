package app.kusz.offka.voice

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow

/** One opt-in, in-memory interval. Idle never schedules a timer or holds a wake lock. */
internal class PowerTrial(private val monitor: Monitoring) : BroadcastReceiver() {
    val result = MutableStateFlow("")
    private var registered = false
    private var start: String? = null
    private var interrupted = false
    private var token: String? = null
    private var armed = false

    fun prepare(context: Context) {
        if (registered) context.unregisterReceiver(this)
        val filter = IntentFilter(Intent.ACTION_SCREEN_OFF).apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        context.registerReceiver(this, filter, Context.RECEIVER_NOT_EXPORTED)
        registered = true
        start = null
        interrupted = false
        result.value = "Zgaś ekran, aby rozpocząć pomiar."
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_SCREEN_OFF -> {
                if (start != null) interrupted = true
                token = monitor.lastStart
                armed = monitor.status.value.armed
                start = snapshot(context)
            }
            Intent.ACTION_SCREEN_ON -> {
                val initial = start ?: return
                val end = snapshot(context)
                val invalid = interrupted || token != monitor.lastStart || armed != monitor.status.value.armed
                result.value = "${if (invalid) "Pomiar przerwany" else "Pomiar"}\n$initial\n$end"
                context.unregisterReceiver(this)
                registered = false
            }
            else -> interrupted = true
        }
    }

    private fun snapshot(context: Context): String {
        val battery = context.getSystemService(BatteryManager::class.java)
        val power = context.getSystemService(PowerManager::class.java)
        val charge = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
        val percent = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val status = monitor.status.value
        if (charge <= 0 || battery.isCharging || power.isInteractive != (start != null)) interrupted = true
        return "${SystemClock.elapsedRealtime()} ms · $charge µAh · $percent% · termika: ${power.currentThermalStatus} · " +
            if (status.armed) status.counters.ifEmpty { "brak danych" } else "bez nasłuchu"
    }
}
