package app.kusz.offka

import android.Manifest
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import androidx.car.app.testing.TestCarContext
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
import app.kusz.offka.action.SystemPlayback
import app.kusz.offka.action.SystemVolume
import app.kusz.offka.action.VelaCheck
import app.kusz.offka.action.VelaNavigation
import app.kusz.offka.core.port.CheckResult
import app.kusz.offka.core.port.LockState
import app.kusz.offka.core.port.ReadinessItem
import app.kusz.offka.core.port.RecordingResult
import app.kusz.offka.core.port.OptionsStore
import app.kusz.offka.core.port.StartSound
import app.kusz.offka.core.turn.TurnMachine
import app.kusz.offka.core.turn.TurnState
import app.kusz.offka.data.DataStoreAppNames
import app.kusz.offka.data.DataStoreCalendarChoice
import app.kusz.offka.data.DataStoreContactNames
import app.kusz.offka.data.DataStoreDoNotDisturbOwnership
import app.kusz.offka.data.DataStoreHomeStore
import app.kusz.offka.data.DataStoreOptions
import app.kusz.offka.data.AndroidLockState
import app.kusz.offka.data.SystemCalendars
import app.kusz.offka.data.SystemCallLog
import app.kusz.offka.data.SystemContacts
import app.kusz.offka.surface.AssistantCheck
import app.kusz.offka.surface.AppsCheck
import app.kusz.offka.surface.CallBackCheck
import app.kusz.offka.surface.CalendarCheck
import app.kusz.offka.surface.CallsCheck
import app.kusz.offka.surface.HeadsetCheck
import app.kusz.offka.surface.MessagesCheck
import app.kusz.offka.surface.MicrophoneCheck
import app.kusz.offka.voice.ASSISTANT_AUDIO
import app.kusz.offka.voice.MarmaladeCheck
import app.kusz.offka.voice.PhoneMicrophone
import app.kusz.offka.voice.PolishVoiceCheck
import app.kusz.offka.voice.SystemHeadset
import com.google.common.collect.ImmutableList
import java.io.ByteArrayInputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertSame
import kotlinx.coroutines.runBlocking
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.AudioDeviceInfoBuilder
import org.robolectric.shadows.ShadowAudioTrack

@RunWith(RobolectricTestRunner::class)
class OffkaApplicationTest {
    @Test
    fun `the manifest's application creates the real machine`() {
        val application = assertIs<OffkaApplication>(RuntimeEnvironment.getApplication())
        assertIs<DataStoreHomeStore>(application.homeStore)
        assertIs<SystemCurrentLocation>(application.currentLocation)
        assertIs<SystemCallLog>(application.callLog)
        assertIs<DataStoreOptions>(application.optionsStore)
        assertIs<AndroidLockState>(application.lockState)
        assertEquals(TurnState.Idle, application.turnMachine.state.value)
    }

    @Test
    fun `the real machine uses the phone's battery, volume, flashlight and Do Not Disturb`() {
        val application = assertIs<OffkaApplication>(RuntimeEnvironment.getApplication())
        fun used(name: String) =
            TurnMachine::class.java.getDeclaredField(name).apply { isAccessible = true }.get(application.turnMachine)
        assertIs<SystemBattery>(application.battery)
        assertIs<SystemVolume>(application.volume)
        assertIs<SystemFlashlight>(application.flashlight)
        assertIs<DataStoreDoNotDisturbOwnership>(application.doNotDisturbOwnership)
        assertIs<SystemDoNotDisturb>(application.doNotDisturb)
        assertSame<Any?>(application.battery, used("battery"))
        assertSame<Any?>(application.volume, used("volume"))
        assertSame<Any?>(application.flashlight, used("flashlight"))
        assertSame<Any?>(application.doNotDisturb, used("doNotDisturb"))
    }

    /** What the machine really uses, not only what the application offers. */
    @Test
    fun `the car navigates and opens apps through AARE, and the phone by itself`() {
        val application = assertIs<OffkaApplication>(RuntimeEnvironment.getApplication())
        assertIs<VelaNavigation>(application.phoneNavigation)
        assertIs<AareNavigation>(application.carNavigation)
        fun used(name: String) =
            TurnMachine::class.java.getDeclaredField(name).apply { isAccessible = true }.get(application.turnMachine)
        assertSame<Any?>(application.phoneNavigation, used("navigation"))
        assertSame<Any?>(application.carNavigation, used("carNavigation"))
        assertIs<SystemHeadset>(used("headset"))
        assertIs<SystemPlayback>(used("playback"))
        assertIs<ArchiveTuneMusic>(used("music"))
        assertIs<SystemCalls>(used("calls"))
        assertSame<Any?>(assertIs<SystemCallLog>(application.callLog), used("callLog"))
        assertSame<Any?>(assertIs<DataStoreOptions>(application.optionsStore), used("optionsStore"))
        assertSame<Any?>(assertIs<AndroidLockState>(application.lockState), used("lockState"))
        assertIs<SystemClockApp>(used("clockApp"))
        assertIs<SystemApps>(used("apps"))
        assertIs<SystemApps>(used("appOpener"))
        assertIs<AareApps>(used("carAppOpener"))
        // The same as the screen "Nazwy kontaktów i aplikacji" uses.
        assertSame<Any?>(assertIs<SystemContacts>(application.contacts), used("contacts"))
        assertSame<Any?>(assertIs<SystemCalendars>(application.calendars), used("calendars"))
        assertSame<Any?>(assertIs<DataStoreCalendarChoice>(application.calendarChoice), used("calendarChoice"))
        assertSame<Any?>(application.apps, used("apps"))
        assertSame<Any?>(assertIs<DataStoreAppNames>(application.appNames), used("appNames"))
        assertSame<Any?>(assertIs<DataStoreContactNames>(application.contactNames), used("contactNames"))
    }

    /** The machine's own start sound, in a headset that gets the Assistant's sound, and in one that does not. */
    @Test
    fun `the start sound in a headset is played as what is heard there`() = runBlocking {
        val application = assertIs<OffkaApplication>(RuntimeEnvironment.getApplication())
        val sound = TurnMachine::class.java.getDeclaredField("startSound").apply { isAccessible = true }
            .get(application.turnMachine) as StartSound
        val usages = mutableListOf<Int>()
        ShadowAudioTrack.addAudioDataListener { track, _, _ -> usages += track.audioAttributes.usage }
        val manager = shadowOf(application.getSystemService(AudioManager::class.java))
        listOf(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BLUETOOTH_SCO).forEach { type ->
            val device = AudioDeviceInfoBuilder.newBuilder().setType(type).build()
            manager.setAudioDevicesForAttributes(ASSISTANT_AUDIO, ImmutableList.of(device))
            sound.play(inHeadset = true)
        }
        // Played by the phone, the silence after it depends on whether it goes to Bluetooth.
        val sizes = mutableListOf<Int>()
        ShadowAudioTrack.addAudioDataListener { _, data, _ -> sizes += data.size }
        listOf(
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLE_SPEAKER,
        ).forEach { type ->
            val device = AudioDeviceInfoBuilder.newBuilder().setType(type).build()
            manager.setAudioDevicesForAttributes(ASSISTANT_AUDIO, ImmutableList.of(device))
            sound.play(inHeadset = false)
        }
        ShadowAudioTrack.resetTest()
        assertEquals(listOf(41_280, 50_880, 50_880), sizes)
        assertEquals(listOf(AudioAttributes.USAGE_VOICE_COMMUNICATION, AudioAttributes.USAGE_ASSISTANT), usages.take(2))
    }

    @Test
    fun `every item of readiness has its real check`() = runBlocking {
        val application = assertIs<OffkaApplication>(RuntimeEnvironment.getApplication())
        val checks = application.readinessChecks
        assertEquals(ReadinessItem.entries, checks.keys.toList())
        assertIs<AssistantCheck>(checks[ReadinessItem.ASSISTANT])
        assertIs<MicrophoneCheck>(checks[ReadinessItem.MICROPHONE])
        assertIs<HeadsetCheck>(checks[ReadinessItem.HEADSET])
        assertIs<MarmaladeCheck>(checks[ReadinessItem.RECOGNITION])
        assertIs<PolishVoiceCheck>(checks[ReadinessItem.VOICE])
        assertIs<PlaybackCheck>(checks[ReadinessItem.PLAYBACK])
        assertEquals(CheckResult.NOT_SET_UP, checks[ReadinessItem.HOME]?.check())
        assertIs<CallsCheck>(checks[ReadinessItem.CALLS])
        assertIs<CallBackCheck>(checks[ReadinessItem.CALL_BACK])
        assertEquals(CheckResult.OFF, checks[ReadinessItem.CALL_BACK]?.check())
        assertIs<CalendarCheck>(checks[ReadinessItem.CALENDAR])
        assertIs<AppsCheck>(checks[ReadinessItem.APPS])
        assertIs<MessagesCheck>(checks[ReadinessItem.MESSAGES])
        assertEquals(CheckResult.OFF, checks[ReadinessItem.MESSAGES]?.check())
        assertIs<ClockCheck>(checks[ReadinessItem.CLOCK])
        assertIs<VelaCheck>(checks[ReadinessItem.VELA])
        assertIs<ArchiveTuneCheck>(checks[ReadinessItem.ARCHIVETUNE])
        assertIs<AareCheck>(checks[ReadinessItem.AARE])
        Unit
    }

    @Test
    fun `the car's microphone is that of the connected car, and the phone's is the phone's`() = runBlocking {
        val application = assertIs<OffkaApplication>(RuntimeEnvironment.getApplication())
        shadowOf(application).grantPermissions(Manifest.permission.RECORD_AUDIO)
        assertIs<PhoneMicrophone>(application.phoneMicrophone)
        assertEquals(RecordingResult.Unavailable, application.carMicrophone.record { _, _ -> true })

        val car = TestCarContext.createCarContext(application)
        car.fakeHost.setMicrophoneInputData(ByteArrayInputStream(ByteArray(100) { 5 }))
        application.carContext = car
        var heard = 0
        application.carMicrophone.record { _, length ->
            heard += length
            true
        }
        assertEquals(100, heard)
    }
}
