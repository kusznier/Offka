package app.kusz.offka.voice

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

/** Serialize writes with deletion, including across screen recreation. */
internal class TrainingFiles {
    private val worker = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    val totals = MutableStateFlow<Totals?>(null)
    val message = MutableStateFlow("")
    val writing = MutableStateFlow(false)
    private var store: SampleStore? = null

    fun open(base: () -> java.io.File) = worker.launch {
        runCatching {
            val files = store ?: SampleStore(base().resolve("wake-samples")).also { store = it }
            files.cleanParts()
            totals.value = files.totals()
        }.onFailure { errorMessage() }
    }

    private fun errorMessage() {
        totals.value = null
        message.value = "Błąd plików. Sprawdź pamięć i odśwież liczniki."
    }

    fun update(success: String, audio: ByteArray? = null, action: SampleStore.() -> Unit) {
        if (!writing.compareAndSet(false, true)) {
            audio?.fill(0)
            message.value = "Trwa zapis. Powtórz próbę."
            return
        }
        worker.launch {
            try {
                val files = checkNotNull(store)
                files.action()
                totals.value = files.totals()
                if (success.isNotEmpty()) message.value = success
            } catch (_: Exception) {
                errorMessage()
            } finally {
                audio?.fill(0)
                writing.value = false
            }
        }
    }
}
