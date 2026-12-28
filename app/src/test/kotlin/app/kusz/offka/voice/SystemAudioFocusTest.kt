package app.kusz.offka.voice

import android.app.Application
import android.media.AudioAttributes
import android.media.AudioManager
import app.kusz.offka.core.port.FocusResult
import app.kusz.offka.core.port.FocusUse
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class SystemAudioFocusTest {
    private val application: Application = RuntimeEnvironment.getApplication()
    private val manager = shadowOf(application.getSystemService(AudioManager::class.java))
    private val focus = SystemAudioFocus(application)
    private var losses = 0

    private fun request(use: FocusUse) = focus.request(use) { losses++ }
    private val lastRequest get() = manager.lastAudioFocusRequest.audioFocusRequest
    private val lastListener get() = manager.lastAudioFocusRequest.listener

    @Test
    fun `is exclusive for listening and duckable for speaking, as one client`() {
        assertEquals(FocusResult.Granted, request(FocusUse.LISTENING))
        assertEquals(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE, lastRequest.focusGain)
        assertEquals(AudioAttributes.USAGE_ASSISTANT, lastRequest.audioAttributes.usage)
        val listener = lastListener

        assertEquals(FocusResult.Granted, request(FocusUse.SPEAKING))
        assertEquals(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK, lastRequest.focusGain)
        assertEquals(AudioAttributes.USAGE_ASSISTANT, lastRequest.audioAttributes.usage)
        assertSame(listener, lastListener)
        assertEquals(null, manager.lastAbandonedAudioFocusRequest)

        focus.release()
        assertSame(lastRequest, manager.lastAbandonedAudioFocusRequest)
        request(FocusUse.LISTENING)
        assertNotSame(listener, lastListener)
    }

    @Test
    fun `stopping others takes the sound for good before it is released`() {
        request(FocusUse.LISTENING)
        assertEquals(FocusResult.Granted, request(FocusUse.STOPPING_OTHERS))
        assertEquals(AudioManager.AUDIOFOCUS_GAIN, lastRequest.focusGain)
        focus.release()
        assertSame(lastRequest, manager.lastAbandonedAudioFocusRequest)
    }

    @Test
    fun `reports a loss, but not a request to be quieter`() {
        request(FocusUse.LISTENING)
        lastListener.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)
        assertEquals(0, losses)
        lastListener.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        assertEquals(1, losses)
        lastListener.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS)
        assertEquals(2, losses)
    }

    @Test
    fun `a refusal is reported and can be released`() {
        manager.setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        assertEquals(FocusResult.Refused, request(FocusUse.LISTENING))
        focus.release()
        assertEquals(null, manager.lastAbandonedAudioFocusRequest)
    }

    @Test
    fun `a refused change still releases what was granted before`() {
        request(FocusUse.LISTENING)
        val granted = lastRequest
        manager.setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        assertEquals(FocusResult.Refused, request(FocusUse.SPEAKING))
        focus.release()
        assertSame(granted, manager.lastAbandonedAudioFocusRequest)
    }
}
