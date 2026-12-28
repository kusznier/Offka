package app.kusz.offka.action

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.provider.AlarmClock
import app.kusz.offka.core.port.CheckResult
import app.kusz.offka.core.port.ClockKind
import app.kusz.offka.core.port.ClockProblem
import app.kusz.offka.core.port.ClockSetting
import java.io.File
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalTime
import java.util.Calendar
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowLog
import org.robolectric.shadows.ShadowSettings

@RunWith(RobolectricTestRunner::class)
class SystemClockAppTest {
    private val application: Application = RuntimeEnvironment.getApplication()
    private val clock = SystemClockApp(application)
    private val timer = ClockSetting.Timer(Duration.ofMinutes(10))
    private val alarm = ClockSetting.Alarm(LocalTime.of(6, 30))
    private val actions = listOf(AlarmClock.ACTION_SET_TIMER, AlarmClock.ACTION_SET_ALARM)

    private fun install(
        name: String,
        isSystem: Boolean = false,
        isChosen: Boolean = false,
        offered: List<String> = actions,
    ) {
        val component = ComponentName(name, "$name.Clock")
        val packages = shadowOf(application.packageManager)
        packages.addOrUpdateActivity(
            ActivityInfo().apply {
                packageName = name
                this.name = component.className
                exported = true
                applicationInfo = ApplicationInfo().apply {
                    packageName = name
                    flags = if (isSystem) ApplicationInfo.FLAG_SYSTEM else 0
                }
            },
        )
        offered.forEach {
            val filter = IntentFilter(it).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                // Android then takes it before the others, as when it was chosen for good.
                priority = if (isChosen) 1 else 0
            }
            packages.addIntentFilterForActivity(component, filter)
        }
    }

    private fun allow(yes: Boolean = true) = ShadowSettings.setCanDrawOverlays(yes)

    private fun sent(setting: ClockSetting): Intent {
        assertNull(clock.set(setting))
        val intent = assertNotNull(shadowOf(application).nextStartedActivity)
        assertNull(shadowOf(application).nextStartedActivity)
        assertTrue(intent.getBooleanExtra("android.intent.extra.alarm.SKIP_UI", false))
        assertEquals("OFFKA", intent.getStringExtra("android.intent.extra.alarm.MESSAGE"))
        assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK, intent.flags)
        assertEquals("the.clock", intent.component?.packageName)
        return intent
    }

    @Test
    fun `a timer is sent in seconds, without a screen`() {
        allow()
        install("the.clock")
        val intent = sent(timer)
        assertEquals("android.intent.action.SET_TIMER", intent.action)
        assertEquals(600, intent.getIntExtra("android.intent.extra.alarm.LENGTH", 0))
        assertEquals(86400, sent(ClockSetting.Timer(Duration.ofHours(24))).getIntExtra(AlarmClock.EXTRA_LENGTH, 0))
    }

    @Test
    fun `an alarm is sent with its hour, and with days only if it repeats`() {
        allow()
        install("the.clock")
        val once = sent(alarm)
        assertEquals("android.intent.action.SET_ALARM", once.action)
        assertEquals(6, once.getIntExtra("android.intent.extra.alarm.HOUR", -1))
        assertEquals(30, once.getIntExtra("android.intent.extra.alarm.MINUTES", -1))
        assertFalse(once.hasExtra("android.intent.extra.alarm.DAYS"))
        assertEquals<List<Int>?>(
            listOf(
                Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY, Calendar.THURSDAY, Calendar.FRIDAY,
                Calendar.SATURDAY, Calendar.SUNDAY,
            ),
            sent(alarm.copy(days = DayOfWeek.entries.toSet())).getIntegerArrayListExtra(AlarmClock.EXTRA_DAYS),
        )
    }

    @Test
    fun `without the permission or a clock nothing is sent`() {
        install("the.clock")
        allow(false)
        listOf(timer, alarm).forEach {
            assertEquals(ClockProblem.NOT_ALLOWED, clock.problem(it.kind))
            assertEquals(ClockProblem.NOT_ALLOWED, clock.set(it))
        }
        allow()
        shadowOf(application.packageManager).removePackage("the.clock")
        shadowOf(application.packageManager).removeActivity(ComponentName("the.clock", "the.clock.Clock"))
        listOf(timer, alarm).forEach {
            assertEquals(ClockProblem.NO_CLOCK, clock.problem(it.kind))
            assertEquals(ClockProblem.NO_CLOCK, clock.set(it))
        }
        assertNull(shadowOf(application).nextStartedActivity)
    }

    @Test
    fun `the clock is looked up once for a call, so it cannot be gone when it is started`() {
        allow()
        install("the.clock")
        var lookups = 0
        val vanishing = object : ContextWrapper(application) {
            override fun getPackageManager() = super.getPackageManager().also {
                // Used twice for one lookup. Whoever looks again finds no clock.
                if (++lookups == 3) shadowOf(it).removeActivity(ComponentName("the.clock", "the.clock.Clock"))
            }
        }
        assertNull(SystemClockApp(vanishing).set(timer))
        assertEquals("the.clock", shadowOf(application).nextStartedActivity?.component?.packageName)
        assertEquals(2, lookups)
    }

    @Test
    fun `checking sends nothing`() {
        allow()
        install("the.clock")
        ClockKind.entries.forEach { assertNull(clock.problem(it)) }
        assertNull(shadowOf(application).nextStartedActivity)
    }

    @Test
    fun `of several clocks without a chosen one the phone's own is used`() {
        allow()
        install("another.clock")
        install("the.clock", isSystem = true)
        // As Android does it, instead of taking the first one.
        shadowOf(application.packageManager).setShouldShowActivityChooser(true)
        sent(timer)
        sent(alarm)
    }

    @Test
    fun `a clock chosen in Android is used before the phone's own`() {
        allow()
        install("the.clock", isChosen = true)
        install("another.clock", isSystem = true)
        sent(timer)
    }

    @Test
    fun `an error of Android is reported, and only its class is logged`() {
        allow()
        install("the.clock")
        listOf(SecurityException("6:30"), ActivityNotFoundException("6:30")).forEach { error ->
            val refusing = object : ContextWrapper(application) {
                override fun startActivity(intent: Intent?) = throw error
            }
            assertEquals(ClockProblem.REFUSED, SystemClockApp(refusing).set(alarm))
        }
        assertFalse(ShadowLog.getLogs().any { "6:30" in it.msg })
    }

    @Test
    fun `readiness needs a clock for both and the permission`() = runBlocking {
        val check = ClockCheck(application)
        allow()
        assertEquals(CheckResult.APP_MISSING, check.check())
        install("the.clock", offered = actions.take(1))
        assertEquals(CheckResult.APP_MISSING, check.check())
        install("the.clock", offered = actions.drop(1))
        assertEquals(CheckResult.READY, check.check())
        allow(false)
        assertEquals(CheckResult.NOT_SET_UP, check.check())
    }

    @Test
    fun `the manifest declares what the clock needs`() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        val queries = manifest.substringAfter("<queries>").substringBefore("</queries>")
        actions.forEach { assertTrue("\"$it\"" in queries, it) }
        listOf("com.android.alarm.permission.SET_ALARM", "android.permission.SYSTEM_ALERT_WINDOW").forEach {
            assertTrue("<uses-permission android:name=\"$it\" />" in manifest, it)
        }
    }
}
