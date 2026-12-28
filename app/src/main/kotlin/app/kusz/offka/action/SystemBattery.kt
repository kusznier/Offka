package app.kusz.offka.action

import android.content.Context
import android.os.BatteryManager
import app.kusz.offka.Log
import app.kusz.offka.core.port.Battery
import app.kusz.offka.core.port.BatteryReading
import kotlinx.coroutines.CancellationException

/** Reads the phone's battery level and whether it is charging. Never throws. */
class SystemBattery(private val context: Context) : Battery {
    override suspend fun read(): BatteryReading? {
        val reading = try {
            val manager = context.getSystemService(BatteryManager::class.java)
            if (manager == null) {
                null
            } else {
                val percent = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                if (percent !in 0..100) null else BatteryReading(percent, manager.isCharging)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        when {
            reading == null -> Log.i(TAG, "Battery unreadable")
            reading.charging -> Log.i(TAG, "Battery read, charging")
            else -> Log.i(TAG, "Battery read, not charging")
        }
        return reading
    }

    private companion object {
        const val TAG = "Battery"
    }
}
