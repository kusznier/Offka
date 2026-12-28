package app.kusz.offka.voice

import android.content.Context
import app.kusz.offka.core.port.CheckResult
import app.kusz.offka.core.port.ReadinessCheck
import app.kusz.offka.core.port.SpeechResult
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Whether the default speech engine has a Polish voice. Says nothing. Uses a connection of its own, so that an
 * answer being spoken by [SystemSpeech] is not disturbed.
 */
class PolishVoiceCheck(
    private val context: Context,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
    private val engineDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ReadinessCheck {
    override suspend fun check(): CheckResult = withContext(mainDispatcher) {
        val engine = SpeechEngine(context, engineDispatcher)
        try {
            withTimeoutOrNull(SystemSpeech.PREPARE_TIMEOUT) {
                when (engine.awaitReady() ?: engine.selectPolish()) {
                    null -> CheckResult.READY
                    SpeechResult.VoiceMissing -> CheckResult.NOT_SET_UP
                    else -> CheckResult.NOT_CHECKED
                }
            } ?: CheckResult.NOT_CHECKED
        } finally {
            engine.shutdown()
        }
    }
}
