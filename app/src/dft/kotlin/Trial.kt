package app.kusz.offka.voice

internal const val BALANCED = false
internal const val DEFAULT_THRESHOLD = .9375f
internal const val HOP = 20
internal const val HOLD = 7
internal const val MODEL_NAME = "DFT"

/** Only the Balanced trial model may start Sessions. */
internal fun app.kusz.offka.OffkaApplication.startWake(token: String): Unit = throw UnsupportedOperationException()
