package app.kusz.offka.action

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.os.BatteryManager
import app.kusz.offka.core.port.BatteryReading
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowLog

@RunWith(RobolectricTestRunner::class)
class SystemBatteryTest {
    private val application: Application = RuntimeEnvironment.getApplication()
    private val manager = application.getSystemService(BatteryManager::class.java)
    private val shadow = shadowOf(manager)

    @Test
    fun `battery level and charging are read from the phone`() = runBlocking {
        shadow.setIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY, 78)
        shadow.setIsCharging(false)
        assertEquals(BatteryReading(78, charging = false), SystemBattery(application).read())
        shadow.setIsCharging(true)
        assertEquals(BatteryReading(78, charging = true), SystemBattery(application).read())
    }

    @Test
    fun `a level outside 0 to 100 is unreadable`() = runBlocking {
        listOf(-1, 101, Int.MIN_VALUE, Int.MAX_VALUE).forEach { value ->
            shadow.setIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY, value)
            assertNull(SystemBattery(application).read(), "$value")
        }
    }

    @Test
    fun `a missing or failing service is unreadable`() = runBlocking {
        listOf(null, IllegalStateException("78"), Exception("78")).forEach { outcome ->
            val context = object : ContextWrapper(application) {
                override fun getSystemService(name: String): Any? {
                    if (name == Context.BATTERY_SERVICE) {
                        if (outcome != null) throw outcome
                        return null
                    }
                    return super.getSystemService(name)
                }
            }
            assertNull(SystemBattery(context).read())
        }
    }

    @Test
    fun `cancellation is not remembered as an unreadable battery`(): Unit = runBlocking {
        val context = object : ContextWrapper(application) {
            override fun getSystemService(name: String): Any? {
                if (name == Context.BATTERY_SERVICE) throw CancellationException("cancelled")
                return super.getSystemService(name)
            }
        }
        assertFailsWith<CancellationException> { SystemBattery(context).read() }
    }

    @Test
    fun `the log holds no numbers`() = runBlocking {
        shadow.setIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY, 78)
        shadow.setIsCharging(true)
        SystemBattery(application).read()
        shadow.setIsCharging(false)
        SystemBattery(application).read()
        shadow.setIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY, -1)
        SystemBattery(application).read()
        val logged = ShadowLog.getLogs().filter { it.tag == "Battery" }.map { it.msg.orEmpty() }
        assertEquals(
            listOf("Battery read, charging", "Battery read, not charging", "Battery unreadable"),
            logged,
        )
        assertFalse(logged.any { message -> message.any(Char::isDigit) })
    }
}
