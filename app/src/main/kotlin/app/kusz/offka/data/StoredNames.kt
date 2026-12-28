package app.kusz.offka.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import app.kusz.offka.Log
import app.kusz.offka.core.port.SaveResult
import java.io.IOException
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** Names in the app's settings under [key], each as one text. [tag] is for the log. */
internal class StoredNames<T : Any>(
    private val settings: DataStore<Preferences>,
    private val tag: String,
    key: String,
    private val encode: (T) -> String,
    /** Null if the text is not one that [encode] gives. */
    private val decode: (String) -> T?,
) {
    private val key = stringSetPreferencesKey(key)

    /** Null if the storage failed. */
    suspend fun read(): List<T>? {
        val texts = attempt("read") { settings.data.first() }?.texts ?: return null
        val names = texts.mapNotNull(decode)
        val unreadable = texts.size - names.size
        if (unreadable > 0) Log.w(tag, "Unreadable names: $unreadable")
        return names
    }

    /** What cannot be read stays as it is, because it may hold a name. */
    suspend fun update(change: (List<T>) -> List<T>): SaveResult {
        val saved = attempt("saved") {
            settings.edit { stored ->
                val (readable, unreadable) = stored.texts.partition { decode(it) != null }
                stored[key] = change(readable.mapNotNull(decode)).map(encode).toSet() + unreadable
            }
        }
        saved?.let { Log.i(tag, "Names saved, now ${it.texts.size}") }
        return if (saved == null) SaveResult.FAILED else SaveResult.SAVED
    }

    private val Preferences.texts get() = this[key].orEmpty()

    /** Null if the storage fails or takes too long. */
    private suspend fun <R : Any> attempt(what: String, access: suspend () -> R): R? = try {
        withTimeoutOrNull(TIMEOUT) { access() }.also {
            if (it == null) Log.w(tag, "Names could not be $what in time")
        }
    } catch (e: IOException) {
        Log.w(tag, "Names could not be $what: ${e.javaClass.simpleName}")
        null
    }

    companion object {
        /** Between the parts of a text. The name comes last, so that nothing in it can be taken for one. */
        const val SEPARATOR = "\n"
        private val TIMEOUT = 5.seconds
    }
}
