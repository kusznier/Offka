package app.kusz.offka.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import app.kusz.offka.Log
import app.kusz.offka.core.port.DoNotDisturbOwnership
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** Whether OFFKA itself turned Do Not Disturb on. False when unreadable, so it never claims the user's mode. */
class DataStoreDoNotDisturbOwnership(private val settings: DataStore<Preferences>) : DoNotDisturbOwnership {
    override suspend fun read(): Boolean {
        val stored = attempt("read") { settings.data.first() } ?: return false
        return stored[OWNED] == true
    }

    override suspend fun set(owned: Boolean): Boolean =
        attempt("saved") { settings.edit { it[OWNED] = owned } } != null

    /** Null if the storage fails or takes too long. */
    private suspend fun <T : Any> attempt(what: String, access: suspend () -> T): T? = try {
        withTimeoutOrNull(TIMEOUT) { access() }.also {
            if (it == null) Log.w(TAG, "Do Not Disturb ownership could not be $what in time")
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "Do Not Disturb ownership could not be $what: ${e.javaClass.simpleName}")
        null
    }

    private companion object {
        const val TAG = "DoNotDisturb"
        val OWNED = booleanPreferencesKey("do_not_disturb_owned")
        val TIMEOUT = 5.seconds
    }
}
