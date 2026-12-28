package app.kusz.offka.core.port

import app.kusz.offka.core.options.Options
import app.kusz.offka.core.options.OptionsResult

/** The one place where the user's options are kept. Always answers in bounded time and never throws. */
interface OptionsStore {
    /** Fresh immutable snapshot for each successful save in this process. */
    val latestSave: Options? get() = null

    /** Invalidates pending log lookups even if consent is restored immediately. */
    val callbackGeneration: Long get() = 0L

    /** Reads all options, or says that the stored file could not be read. */
    suspend fun read(): OptionsResult

    /** Replaces all options. If this fails, the earlier values stay. */
    suspend fun save(options: Options): SaveResult
}
