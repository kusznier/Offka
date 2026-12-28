package app.kusz.offka.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build

/** How Android should treat everything the Assistant plays. */
internal val ASSISTANT_AUDIO: AudioAttributes = AudioAttributes.Builder()
    .setUsage(AudioAttributes.USAGE_ASSISTANT)
    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
    .build()

/** Played wherever a call is heard, which is the headset while its connection for calls is open. */
internal val CALL_AUDIO: AudioAttributes = AudioAttributes.Builder()
    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
    .build()

/**
 * What to play as while the headset's connection for calls is open, so that it is heard in the headset. Android need
 * not send the Assistant's sound there.
 */
internal fun Context.headsetAudio(): AudioAttributes {
    val devices = getSystemService(AudioManager::class.java).getAudioDevicesForAttributes(ASSISTANT_AUDIO)
    return if (devices.any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO }) ASSISTANT_AUDIO else CALL_AUDIO
}

/** Whether [ASSISTANT_AUDIO] is now sent to anything connected by Bluetooth, which plays it later than the phone. */
internal fun Context.isAssistantInBluetooth(): Boolean =
    getSystemService(AudioManager::class.java).getAudioDevicesForAttributes(ASSISTANT_AUDIO).any { it.type in BLUETOOTH }

private val BLUETOOTH = setOf(
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
    AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
    AudioDeviceInfo.TYPE_BLE_HEADSET,
    AudioDeviceInfo.TYPE_BLE_SPEAKER,
    AudioDeviceInfo.TYPE_BLE_BROADCAST,
    AudioDeviceInfo.TYPE_HEARING_AID,
)

/** The volume that [ASSISTANT_AUDIO] is played at. Since Android 17 it is not that of music. */
internal val ASSISTANT_VOLUME: Int
    get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
        AudioManager.STREAM_ASSISTANT
    } else {
        AudioManager.STREAM_MUSIC
    }
