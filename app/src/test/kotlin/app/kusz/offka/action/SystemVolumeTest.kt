package app.kusz.offka.action

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.media.AudioManager
import android.os.Build
import app.kusz.offka.core.port.SoundKind
import app.kusz.offka.core.port.StreamVolume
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
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
class SystemVolumeTest {
    private val application: Application = RuntimeEnvironment.getApplication()
    private val manager = application.getSystemService(AudioManager::class.java)
    private val shadow = shadowOf(manager)

    private fun volume() = SystemVolume(application)

    @Test
    fun `music volume is read, clamped and read back`() = runBlocking {
        shadow.setStreamMinVolume(0)
        shadow.setStreamMaxVolume(25)
        shadow.setStreamVolume(10)
        assertEquals(StreamVolume(10, 0, 25), volume().read(SoundKind.MUSIC))

        assertEquals(StreamVolume(25, 0, 25), volume().set(SoundKind.MUSIC, 30))
        assertEquals(StreamVolume(0, 0, 25), volume().set(SoundKind.MUSIC, -5))
        assertEquals(StreamVolume(12, 0, 25), volume().set(SoundKind.MUSIC, 12))
    }

    @Test
    fun `a minimum above zero is respected`() = runBlocking {
        shadow.setStreamMinVolume(5)
        shadow.setStreamMaxVolume(15)
        shadow.setStreamVolume(10)
        assertEquals(StreamVolume(10, 5, 15), volume().read(SoundKind.MUSIC))
        assertEquals(StreamVolume(5, 5, 15), volume().set(SoundKind.MUSIC, 0))
        assertEquals(StreamVolume(15, 5, 15), volume().set(SoundKind.MUSIC, 100))
    }

    @Test
    fun `before Android 17 OFFKA speaks at the music volume`() = runBlocking {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) return@runBlocking
        shadow.setStreamMinVolume(0)
        shadow.setStreamMaxVolume(25)
        manager.setStreamVolume(AudioManager.STREAM_MUSIC, 10, 0)
        assertEquals(StreamVolume(10, 0, 25), volume().read(SoundKind.ASSISTANT))
        assertEquals(StreamVolume(20, 0, 25), volume().set(SoundKind.ASSISTANT, 20))
        assertEquals(20, manager.getStreamVolume(AudioManager.STREAM_MUSIC))
    }

    @Test
    fun `since Android 17 OFFKA speaks at its own stream`() = runBlocking {
        val old = Build.VERSION.SDK_INT
        ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", Build.VERSION_CODES.CINNAMON_BUN)
        try {
            shadow.setStreamMinVolume(0)
            shadow.setStreamMaxVolume(25)
            manager.setStreamVolume(AudioManager.STREAM_MUSIC, 5, 0)
            manager.setStreamVolume(AudioManager.STREAM_ASSISTANT, 9, 0)
            assertEquals(StreamVolume(9, 0, 25), volume().read(SoundKind.ASSISTANT))
            assertEquals(StreamVolume(5, 0, 25), volume().read(SoundKind.MUSIC))
            assertEquals(StreamVolume(20, 0, 25), volume().set(SoundKind.ASSISTANT, 20))
            assertEquals(20, manager.getStreamVolume(AudioManager.STREAM_ASSISTANT))
            assertEquals(5, manager.getStreamVolume(AudioManager.STREAM_MUSIC))
        } finally {
            ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", old)
        }
    }

    @Test
    fun `a missing, failing or invalid stream is unreadable and writes nothing`() = runBlocking {
        listOf(null, IllegalStateException("12"), Exception("12")).forEach { outcome ->
            val context = object : ContextWrapper(application) {
                override fun getSystemService(name: String): Any? {
                    if (name == Context.AUDIO_SERVICE) {
                        if (outcome != null) throw outcome
                        return null
                    }
                    return super.getSystemService(name)
                }
            }
            assertNull(SystemVolume(context).read(SoundKind.MUSIC))
            assertNull(SystemVolume(context).set(SoundKind.MUSIC, 10))
        }

        shadow.setStreamMinVolume(5)
        shadow.setStreamMaxVolume(0)
        assertNull(volume().read(SoundKind.MUSIC))
        assertNull(volume().set(SoundKind.MUSIC, 3))
    }

    @Test
    fun `cancellation from reading or setting is not swallowed`(): Unit = runBlocking {
        val context = object : ContextWrapper(application) {
            override fun getSystemService(name: String): Any? {
                if (name == Context.AUDIO_SERVICE) throw CancellationException("cancelled")
                return super.getSystemService(name)
            }
        }
        assertFailsWith<CancellationException> { SystemVolume(context).read(SoundKind.MUSIC) }
        assertFailsWith<CancellationException> { SystemVolume(context).set(SoundKind.MUSIC, 10) }
    }

    @Test
    fun `the log holds no numbers`() = runBlocking {
        shadow.setStreamMinVolume(0)
        shadow.setStreamMaxVolume(25)
        shadow.setStreamVolume(10)
        volume().read(SoundKind.MUSIC)
        volume().set(SoundKind.MUSIC, 12)
        val missing = object : ContextWrapper(application) {
            override fun getSystemService(name: String): Any? =
                if (name == Context.AUDIO_SERVICE) null else super.getSystemService(name)
        }
        SystemVolume(missing).read(SoundKind.MUSIC)
        SystemVolume(missing).set(SoundKind.MUSIC, 12)
        val logged = ShadowLog.getLogs().filter { it.tag == "Volume" }.map { it.msg.orEmpty() }
        assertEquals(listOf("Volume read", "Volume changed", "Volume unreadable", "Volume change failed"), logged)
        assertFalse(logged.any { message -> message.any(Char::isDigit) })
    }
}
