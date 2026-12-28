package app.kusz.offka.core.turn

import app.kusz.offka.core.options.Options
import app.kusz.offka.core.options.OptionsResult
import app.kusz.offka.core.port.LockState
import app.kusz.offka.core.port.OptionsStore
import app.kusz.offka.core.port.SaveResult
import kotlinx.coroutines.CompletableDeferred

/** The stored options in memory. Its answer can be delayed or replaced with an unreadable one. */
internal class FakeOptionsStore(var options: Options = Options()) : OptionsStore {
    @Volatile
    override var latestSave: Options? = null
        private set

    private val generation = java.util.concurrent.atomic.AtomicLong()
    override val callbackGeneration: Long get() = generation.get()

    /** Used instead of [options] when set. */
    var result: OptionsResult? = null

    /** Reading waits for it. */
    var reading = CompletableDeferred(Unit)
    var reads = 0

    /** Called at the start of every read, for tests that check the order of reads. */
    var onRead: (() -> Unit)? = null
    var saving = SaveResult.SAVED
    val writes = mutableListOf<Options>()

    override suspend fun read(): OptionsResult {
        reads++
        onRead?.invoke()
        reading.await()
        return result ?: OptionsResult.Read(options)
    }

    override suspend fun save(options: Options): SaveResult {
        if (saving == SaveResult.SAVED && (!options.calls || !options.callback)) generation.incrementAndGet()
        if (saving == SaveResult.SAVED) latestSave = options.copy()
        writes += options
        if (saving == SaveResult.SAVED) this.options = options
        return saving
    }
}

/** The phone's lock state in memory. */
internal class FakeLockState(var locked: Boolean = false) : LockState {
    override fun isLocked(): Boolean = locked
}
