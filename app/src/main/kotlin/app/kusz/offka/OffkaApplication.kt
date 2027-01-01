package app.kusz.offka

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.os.SystemClock
import androidx.car.app.CarContext
import app.kusz.offka.action.AareApps
import app.kusz.offka.action.AareCheck
import app.kusz.offka.action.AareNavigation
import app.kusz.offka.action.ArchiveTuneCheck
import app.kusz.offka.action.ArchiveTuneMusic
import app.kusz.offka.action.ClockCheck
import app.kusz.offka.action.PlaybackCheck
import app.kusz.offka.action.SystemApps
import app.kusz.offka.action.SystemBattery
import app.kusz.offka.action.SystemCalls
import app.kusz.offka.action.SystemClockApp
import app.kusz.offka.action.SystemCurrentLocation
import app.kusz.offka.action.SystemDoNotDisturb
import app.kusz.offka.action.SystemFlashlight
import app.kusz.offka.action.SystemMessages
import app.kusz.offka.action.SystemPlayback
import app.kusz.offka.action.SystemVolume
import app.kusz.offka.action.VelaCheck
import app.kusz.offka.action.VelaNavigation
import app.kusz.offka.core.port.AppNames
import app.kusz.offka.core.port.Apps
import app.kusz.offka.core.port.AudioSource
import app.kusz.offka.core.port.Battery
import app.kusz.offka.core.port.CalendarChoice
import app.kusz.offka.core.port.Calendars
import app.kusz.offka.core.port.CallLog
import app.kusz.offka.core.port.ContactNames
import app.kusz.offka.core.port.Contacts
import app.kusz.offka.core.port.CurrentLocation
import app.kusz.offka.core.port.DoNotDisturb
import app.kusz.offka.core.port.DoNotDisturbOwnership
import app.kusz.offka.core.port.Flashlight
import app.kusz.offka.core.port.Headset
import app.kusz.offka.core.port.HomeStore
import app.kusz.offka.core.port.LockState
import app.kusz.offka.core.port.Navigation
import app.kusz.offka.core.port.OptionsStore
import app.kusz.offka.core.port.ReadinessCheck
import app.kusz.offka.core.port.ReadinessItem
import app.kusz.offka.core.port.StartSound
import app.kusz.offka.core.port.Volume
import app.kusz.offka.core.readiness.homeCheck
import app.kusz.offka.core.turn.TurnMachine
import app.kusz.offka.data.DataStoreAppNames
import app.kusz.offka.data.DataStoreCalendarChoice
import app.kusz.offka.data.DataStoreContactNames
import app.kusz.offka.data.DataStoreDoNotDisturbOwnership
import app.kusz.offka.data.DataStoreHomeStore
import app.kusz.offka.data.DataStoreOptions
import app.kusz.offka.data.AndroidLockState
import app.kusz.offka.data.LogFile
import app.kusz.offka.data.SystemCalendars
import app.kusz.offka.data.SystemCallLog
import app.kusz.offka.data.SystemContacts
import app.kusz.offka.data.openSettings
import app.kusz.offka.surface.AssistantCheck
import app.kusz.offka.surface.AppsCheck
import app.kusz.offka.surface.CallBackCheck
import app.kusz.offka.surface.CalendarCheck
import app.kusz.offka.surface.CallsCheck
import app.kusz.offka.surface.HeadsetCheck
import app.kusz.offka.surface.MessagesCheck
import app.kusz.offka.surface.WhatsAppCheck
import app.kusz.offka.surface.MicrophoneCheck
import app.kusz.offka.voice.CarMicrophone
import app.kusz.offka.voice.MarmaladeCheck
import app.kusz.offka.voice.MarmaladeConnector
import app.kusz.offka.voice.MarmaladeSpeechRecognition
import app.kusz.offka.voice.PhoneMicrophone
import app.kusz.offka.voice.PolishVoiceCheck
import app.kusz.offka.voice.SystemAudioFocus
import app.kusz.offka.voice.SystemHeadset
import app.kusz.offka.voice.SystemSpeech
import app.kusz.offka.voice.ToneStartSound
import app.kusz.offka.voice.headsetAudio
import app.kusz.offka.voice.isAssistantInBluetooth
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Holds the one [TurnMachine] and the one store of settings, which every surface shares. Open only for tests. */
open class OffkaApplication : Application() {
    /** What [Log] writes to on the phone. */
    val logFile: LogFile by lazy { LogFile.of(this) }

    /** Whether what was heard may be written to the log, which only debug builds allow. */
    internal val debugLogging: Boolean
        get() = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

    private val settings by lazy { openSettings(this) }

    open val homeStore: HomeStore by lazy { DataStoreHomeStore(settings) }

    open val contactNames: ContactNames by lazy { DataStoreContactNames(settings) }

    open val appNames: AppNames by lazy { DataStoreAppNames(settings) }

    open val contacts: Contacts by lazy { SystemContacts(this) }

    open val callLog: CallLog by lazy { SystemCallLog(this) }

    open val optionsStore: OptionsStore by lazy { DataStoreOptions(settings) }

    open val lockState: LockState by lazy { AndroidLockState(this) }

    open val calendars: Calendars by lazy { SystemCalendars(this) }

    open val calendarChoice: CalendarChoice by lazy { DataStoreCalendarChoice(settings) }

    open val currentLocation: CurrentLocation by lazy { SystemCurrentLocation(this) }

    open val battery: Battery by lazy { SystemBattery(this) }

    open val volume: Volume by lazy { SystemVolume(this) }

    open val flashlight: Flashlight by lazy { SystemFlashlight(this) }

    open val doNotDisturbOwnership: DoNotDisturbOwnership by lazy { DataStoreDoNotDisturbOwnership(settings) }

    open val doNotDisturb: DoNotDisturb by lazy { SystemDoNotDisturb(this, doNotDisturbOwnership) }

    override fun onCreate() {
        super.onCreate()
        Log.keepIn(logFile)
        // Android may start the process only when the user asks for OFFKA, which then takes longer.
        val duration = SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()
        Log.i("Offka", "Started $duration ms after its process")
        noteVersions()
        noteLastExit()
        val handler = Thread.getDefaultUncaughtExceptionHandler()
        if (handler !is Log.Uncaught) Thread.setDefaultUncaughtExceptionHandler(Log.Uncaught(handler))
    }

    /** The connection to the car while there is one. Set by the car's surface and read on any thread. */
    @Volatile
    var carContext: CarContext? = null

    val startSound: StartSound by lazy { ToneStartSound(::headsetAudio, ::isAssistantInBluetooth) }

    val phoneMicrophone: AudioSource by lazy { PhoneMicrophone(this) }
    internal val monitoring: app.kusz.offka.core.port.CaptureCoordinator? by lazy { createMonitoring() }

    val carMicrophone: AudioSource by lazy { CarMicrophone(this, { carContext }) }

    val headset: Headset by lazy { SystemHeadset(this) }

    val phoneNavigation: Navigation by lazy { VelaNavigation(this) }

    val carNavigation: Navigation by lazy { AareNavigation(this) }

    private val phoneApps by lazy { SystemApps(this) }

    open val apps: Apps get() = phoneApps

    open val readinessChecks: Map<ReadinessItem, ReadinessCheck> by lazy {
        mapOf(
            ReadinessItem.ASSISTANT to AssistantCheck(this),
            ReadinessItem.MICROPHONE to MicrophoneCheck(this),
            ReadinessItem.HEADSET to HeadsetCheck(this),
            ReadinessItem.RECOGNITION to MarmaladeCheck(this),
            ReadinessItem.VOICE to PolishVoiceCheck(this),
            ReadinessItem.PLAYBACK to PlaybackCheck(this, optionsStore),
            ReadinessItem.HOME to homeCheck(homeStore),
            ReadinessItem.CALLS to CallsCheck(this, optionsStore),
            ReadinessItem.CALL_BACK to CallBackCheck(this, optionsStore),
            ReadinessItem.CALENDAR to CalendarCheck(this, optionsStore),
            ReadinessItem.APPS to AppsCheck(optionsStore),
            ReadinessItem.MESSAGES to MessagesCheck(this, optionsStore),
            ReadinessItem.WHATSAPP to WhatsAppCheck(this, optionsStore),
            ReadinessItem.CLOCK to ClockCheck(this),
            ReadinessItem.VELA to VelaCheck(this),
            ReadinessItem.ARCHIVETUNE to ArchiveTuneCheck(this, optionsStore),
            ReadinessItem.AARE to AareCheck(this),
        )
    }

    /** Used on the main thread. */
    open val turnMachine: TurnMachine by lazy {
        TurnMachine(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
            audioFocus = SystemAudioFocus(this),
            startSound = startSound,
            recognition = MarmaladeSpeechRecognition(MarmaladeConnector(this), noteMemory = ::noteFreeMemory),
            microphone = phoneMicrophone,
            carMicrophone = carMicrophone,
            headset = headset,
            speech = SystemSpeech(this),
            homeStore = homeStore,
            navigation = phoneNavigation,
            carNavigation = carNavigation,
            playback = SystemPlayback(this),
            music = ArchiveTuneMusic(this),
            contacts = contacts,
            contactNames = contactNames,
            calls = SystemCalls(this),
            callLog = callLog,
            optionsStore = optionsStore,
            lockState = lockState,
            apps = apps,
            appNames = appNames,
            appOpener = phoneApps,
            carAppOpener = AareApps(this),
            calendars = calendars,
            calendarChoice = calendarChoice,
            clockApp = SystemClockApp(this),
            battery = battery,
            volume = volume,
            flashlight = flashlight,
            doNotDisturb = doNotDisturb,
            messages = SystemMessages(this),
            now = ZonedDateTime::now,
            eventLog = { Log.i("Session", it) },
            // Only in debug builds: release logs never hold what was said.
            capture = monitoring,
            chat = chatIntegration(this),
            phraseLog = { if (debugLogging && monitoring == null) Log.i("Heard", it) },
        )
    }
}

internal fun Context.noteVersions() = Log.later("Offka") {
    val versions = mapOf(
        "OFFKA" to packageName,
        "Marmalade" to ExternalApps.Marmalade.PACKAGE,
        "AARE" to ExternalApps.Aare.PACKAGE,
    ).map { (app, id) -> "$app ${versionOf(id) ?: "missing"}" }
    "Versions: ${versions.joinToString()}, Android ${Build.VERSION.RELEASE} (${Build.VERSION.INCREMENTAL})"
}

private fun Context.versionOf(id: String): String? = try {
    packageManager.getPackageInfo(id, PackageManager.PackageInfoFlags.of(0)).versionName
} catch (_: PackageManager.NameNotFoundException) {
    null
}

/** Android ends OFFKA when memory is short, which OFFKA itself does not notice. */
internal fun Context.noteLastExit() = Log.later("Offka") {
    val last = getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(null, 0, 1).firstOrNull()
    if (last == null) {
        "Last end: unknown"
    } else {
        // Not the description, which can hold anything.
        "Last end: ${exitReason(last.reason)} at ${Instant.ofEpochMilli(last.timestamp).atZone(ZoneId.systemDefault())}"
    }
}

private fun exitReason(reason: Int): String = when (reason) {
    ApplicationExitInfo.REASON_EXIT_SELF -> "EXIT_SELF"
    ApplicationExitInfo.REASON_SIGNALED -> "SIGNALED"
    ApplicationExitInfo.REASON_LOW_MEMORY -> "LOW_MEMORY"
    ApplicationExitInfo.REASON_CRASH -> "CRASH"
    ApplicationExitInfo.REASON_CRASH_NATIVE -> "CRASH_NATIVE"
    ApplicationExitInfo.REASON_ANR -> "ANR"
    ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "INITIALIZATION_FAILURE"
    ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "PERMISSION_CHANGE"
    ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "EXCESSIVE_RESOURCE_USAGE"
    ApplicationExitInfo.REASON_USER_REQUESTED -> "USER_REQUESTED"
    ApplicationExitInfo.REASON_USER_STOPPED -> "USER_STOPPED"
    ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "DEPENDENCY_DIED"
    ApplicationExitInfo.REASON_OTHER -> "OTHER"
    // Newer than the oldest Android OFFKA runs on, or than OFFKA.
    else -> "reason $reason"
}

/** Android swaps OFFKA and Marmalade out when memory is short, and then both start slowly. */
internal fun Context.noteFreeMemory() = Log.later("Memory") {
    val memory = ActivityManager.MemoryInfo().also(getSystemService(ActivityManager::class.java)::getMemoryInfo)
    val swap = try {
        File("/proc/meminfo").useLines { lines -> lines.find { it.startsWith("SwapFree:") } }
            ?.filter(Char::isDigit)?.toLongOrNull()?.let { "${it / 1024} MB" }
    } catch (_: IOException) {
        null
    }
    val low = if (memory.lowMemory) ", which is low" else ""
    "${memory.availMem.megabytes} of ${memory.totalMem.megabytes} MB free$low, swap free: ${swap ?: "unknown"}"
}

private val Long.megabytes get() = this / (1024 * 1024)
