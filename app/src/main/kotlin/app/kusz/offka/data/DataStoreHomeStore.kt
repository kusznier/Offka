package app.kusz.offka.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import app.kusz.offka.Log
import app.kusz.offka.core.port.Coordinates
import app.kusz.offka.core.port.HomeResult
import app.kusz.offka.core.port.HomeStore
import app.kusz.offka.core.port.SaveResult
import java.io.IOException
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** Home as two numbers in the app's settings. */
class DataStoreHomeStore(private val settings: DataStore<Preferences>) : HomeStore {
    override suspend fun read(): HomeResult {
        val stored = attempt("read") { settings.data.first() } ?: return HomeResult.Unreadable
        val latitude = stored[LATITUDE]
        val longitude = stored[LONGITUDE]
        return when {
            stored[HOME_LOST] == true -> HomeResult.Unreadable
            latitude == null && longitude == null -> HomeResult.NotSaved
            latitude == null || longitude == null -> HomeResult.Unreadable
            else -> Coordinates.of(latitude, longitude)?.let(HomeResult::Saved) ?: HomeResult.Unreadable
        }
    }

    override suspend fun save(home: Coordinates): SaveResult {
        val saved = attempt("saved") {
            settings.edit {
                it[LATITUDE] = home.latitude
                it[LONGITUDE] = home.longitude
                it.remove(HOME_LOST)
            }
        }
        return if (saved == null) SaveResult.FAILED else SaveResult.SAVED
    }

    /** Null if the storage fails or takes too long. */
    private suspend fun <T : Any> attempt(what: String, access: suspend () -> T): T? = try {
        withTimeoutOrNull(TIMEOUT) { access() }.also {
            if (it == null) Log.w(TAG, "Home could not be $what in time")
        }
    } catch (e: IOException) {
        Log.w(TAG, "Home could not be $what: ${e.javaClass.simpleName}")
        null
    }

    private companion object {
        const val TAG = "HomeStore"
        val LATITUDE = doublePreferencesKey("home_latitude")
        val LONGITUDE = doublePreferencesKey("home_longitude")
        val TIMEOUT = 5.seconds
    }
}
