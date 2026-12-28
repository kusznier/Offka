package app.kusz.offka.voice

import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import com.google.common.collect.ImmutableList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.AudioDeviceInfoBuilder
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
class AssistantAudioTest {
    private val realVersion = Build.VERSION.SDK_INT

    @AfterTest
    fun restoreVersion() = pretend(realVersion)

    private fun pretend(version: Int) =
        ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", version)

    @Test
    fun `the Assistant has a volume of its own since Android 17, and that of music before`() {
        mapOf(36 to AudioManager.STREAM_MUSIC, 37 to AudioManager.STREAM_ASSISTANT).forEach { (version, volume) ->
            pretend(version)
            assertEquals(volume, ASSISTANT_VOLUME, "Android API $version")
        }
    }

    @Test
    fun `in a headset the Assistant sounds like a call, unless its own sound is heard there`() {
        val application = RuntimeEnvironment.getApplication()
        val manager = shadowOf(application.getSystemService(AudioManager::class.java))
        mapOf(
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER to CALL_AUDIO,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP to CALL_AUDIO,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO to ASSISTANT_AUDIO,
        ).forEach { (type, audio) ->
            val device = AudioDeviceInfoBuilder.newBuilder().setType(type).build()
            manager.setAudioDevicesForAttributes(ASSISTANT_AUDIO, ImmutableList.of(device))
            assertEquals(audio, application.headsetAudio())
        }
    }
}
