package app.kusz.offka.surface

import android.content.Intent
import android.speech.RecognizerIntent

/** The signals with which Android starts an assistant. The manifest lists the same. */
internal object AssistSignal {
    /** The button of a Bluetooth headset or of a car's hands-free. */
    const val BLUETOOTH_BUTTON = Intent.ACTION_VOICE_COMMAND

    /** Hidden in [Intent]. */
    private const val VOICE_ASSIST = "android.intent.action.VOICE_ASSIST"

    /** Those of Bluetooth and wired headsets. */
    val FROM_HEADSETS = listOf(
        BLUETOOTH_BUTTON,
        RecognizerIntent.ACTION_VOICE_SEARCH_HANDS_FREE,
        RecognizerIntent.ACTION_WEB_SEARCH,
    )

    /**
     * All but [Intent.ACTION_ASSIST], which goes straight to the default assistant. Any app can offer itself for
     * these, and Android asks which one to use.
     */
    val OPEN_TO_ALL = FROM_HEADSETS + VOICE_ASSIST
}
