package app.kusz.offka.voice

import android.content.Context
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import app.kusz.offka.Log
import app.kusz.offka.core.port.AudioFocus
import app.kusz.offka.core.port.FocusResult
import app.kusz.offka.core.port.FocusUse

/** Android's audio focus. The only owner of it in the app. Main thread only. */
class SystemAudioFocus(context: Context) : AudioFocus {
    private val manager = context.getSystemService(AudioManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var held: AudioFocusRequest? = null

    /**
     * Android recognizes a client by its listener. Requests until [release] share one, so that music paused by the
     * first stays paused. The next Session gets a new one, so that a late loss cannot reach it.
     */
    private var listener: LossListener? = null

    override fun request(use: FocusUse, onLost: () -> Unit): FocusResult {
        val sharedListener = listener ?: LossListener().also { listener = it }
        sharedListener.onLost = onLost
        val request = AudioFocusRequest.Builder(use.gain)
            .setAudioAttributes(ASSISTANT_AUDIO)
            .setOnAudioFocusChangeListener(sharedListener, mainHandler)
            .build()
        val result = manager.requestAudioFocus(request)
        Log.i(TAG, "Focus for $use: $result")
        if (result != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return FocusResult.Refused
        held = request
        return FocusResult.Granted
    }

    override fun release() {
        listener = null
        held?.let {
            manager.abandonAudioFocusRequest(it)
            Log.i(TAG, "Focus released")
        }
        held = null
    }

    private class LossListener : AudioManager.OnAudioFocusChangeListener {
        var onLost: () -> Unit = {}

        override fun onAudioFocusChange(focusChange: Int) {
            Log.i(TAG, "Focus change $focusChange")
            when (focusChange) {
                AudioManager.AUDIOFOCUS_LOSS, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> onLost()
                // Includes AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK: the Session goes on at the same volume, because
                // Android does not lower speech, which ASSISTANT_AUDIO declares.
                else -> Unit
            }
        }
    }

    private val FocusUse.gain: Int
        get() = when (this) {
            FocusUse.LISTENING -> AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE
            FocusUse.SPEAKING -> AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
            // For good, so Android never tells the players that lost it that they can go on.
            FocusUse.STOPPING_OTHERS -> AudioManager.AUDIOFOCUS_GAIN
        }

    private companion object {
        const val TAG = "AudioFocus"
    }
}
