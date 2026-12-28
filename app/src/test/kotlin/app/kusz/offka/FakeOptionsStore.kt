package app.kusz.offka

import app.kusz.offka.core.options.Options
import app.kusz.offka.core.options.OptionsResult
import app.kusz.offka.core.port.OptionsStore
import app.kusz.offka.core.port.SaveResult
import kotlinx.coroutines.CompletableDeferred

/** Options in memory, with optional gates so a test can look at a read or save while it is still going. */
class FakeOptionsStore(var options: Options = Options()) : OptionsStore {
    var unreadable = false
    var reading = CompletableDeferred(Unit)
    var saving = SaveResult.SAVED
    val writes = mutableListOf<Options>()

    override suspend fun read(): OptionsResult {
        reading.await()
        return if (unreadable) OptionsResult.Unreadable else OptionsResult.Read(options)
    }

    override suspend fun save(options: Options): SaveResult {
        writes += options
        if (saving == SaveResult.SAVED) {
            this.options = options
            unreadable = false
        }
        return saving
    }
}
