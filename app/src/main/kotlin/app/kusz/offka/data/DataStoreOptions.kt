package app.kusz.offka.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import app.kusz.offka.Log
import app.kusz.offka.core.options.LockBehavior
import app.kusz.offka.core.options.Options
import app.kusz.offka.core.options.OptionsResult
import app.kusz.offka.core.options.WakeMode
import app.kusz.offka.core.port.OptionsStore
import app.kusz.offka.core.port.SaveResult
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** The options in the one settings file. The former callback switch keeps its key, so it stays on or off. */
class DataStoreOptions(private val settings: DataStore<Preferences>) : OptionsStore {
    @Volatile
    override var latestSave: Options? = null
        private set

    private val generation = java.util.concurrent.atomic.AtomicLong()
    override val callbackGeneration: Long get() = generation.get()

    override suspend fun read(): OptionsResult = attempt("read") {
        val stored = settings.data.first()
        if (stored[OPTIONS_LOST] == true) return@attempt OptionsResult.Unreadable
        val lockBehavior = when (val name = stored[LOCK_BEHAVIOR]) {
            null -> LockBehavior.ALL
            // A value this version does not know is damage, not a reason to make the locked phone more open.
            else -> LockBehavior.entries.firstOrNull { it.name == name } ?: return@attempt OptionsResult.Unreadable
        }
        OptionsResult.Read(
            Options(
                lockBehavior = lockBehavior,
                carBypassLock = stored[CAR_BYPASS_LOCK] ?: true,
                calls = stored[CALLS] ?: true,
                callback = stored[CALLBACK_ENABLED] ?: false,
                calendarAndReminders = stored[CALENDAR_AND_REMINDERS] ?: true,
                musicAndPlayback = stored[MUSIC_AND_PLAYBACK] ?: true,
                apps = stored[APPS] ?: true,
                messages = stored[MESSAGES] ?: false,
                notificationApps = stored[NOTIFICATION_APPS].orEmpty(),
                closePanelAfterGlance = stored[CLOSE_PANEL_AFTER_GLANCE] ?: true,
                spokenAnswers = stored[SPOKEN_ANSWERS] ?: true,
                startSound = stored[START_SOUND] ?: true,
                soundAfterAnswer = stored[SOUND_AFTER_ANSWER] ?: true,
                // Unknown means off: listening is never switched on by damage.
                wakeMode = WakeMode.entries.firstOrNull { it.name == stored[WAKE_MODE] } ?: WakeMode.OFF,
            ),
        )
    } ?: OptionsResult.Unreadable

    override suspend fun save(options: Options): SaveResult {
        val saved = attempt("saved") {
            settings.edit {
                it[LOCK_BEHAVIOR] = options.lockBehavior.name
                it[CAR_BYPASS_LOCK] = options.carBypassLock
                it[CALLS] = options.calls
                it[CALLBACK_ENABLED] = options.callback
                it[CALENDAR_AND_REMINDERS] = options.calendarAndReminders
                it[MUSIC_AND_PLAYBACK] = options.musicAndPlayback
                it[APPS] = options.apps
                it[MESSAGES] = options.messages
                it[NOTIFICATION_APPS] = options.notificationApps
                it[CLOSE_PANEL_AFTER_GLANCE] = options.closePanelAfterGlance
                it[SPOKEN_ANSWERS] = options.spokenAnswers
                it[START_SOUND] = options.startSound
                it[SOUND_AFTER_ANSWER] = options.soundAfterAnswer
                if (options.wakeMode == WakeMode.OFF) it.remove(WAKE_MODE) else it[WAKE_MODE] = options.wakeMode.name
                it.remove(OLD_WAKE)
                it.remove(OPTIONS_LOST)
            }
        }
        if (saved != null) latestSave = options.copy()
        if (saved != null && (!options.calls || !options.callback)) generation.incrementAndGet()
        return if (saved == null) SaveResult.FAILED else SaveResult.SAVED
    }

    /** Null if the storage fails or takes too long. */
    private suspend fun <T : Any> attempt(what: String, access: suspend () -> T): T? = try {
        withTimeoutOrNull(TIMEOUT) { access() }.also {
            if (it == null) Log.w(TAG, "Options could not be $what in time")
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "Options could not be $what: ${e.javaClass.simpleName}")
        null
    }

    private companion object {
        const val TAG = "Options"
        val WAKE_MODE = stringPreferencesKey("wake_mode")

        /** The former switch, never read. */
        val OLD_WAKE = booleanPreferencesKey("wake_diagnostics")
        val LOCK_BEHAVIOR = stringPreferencesKey("lock_behavior")
        val CAR_BYPASS_LOCK = booleanPreferencesKey("car_bypass_lock")
        val CALLS = booleanPreferencesKey("calls_enabled")
        val CALLBACK_ENABLED = booleanPreferencesKey("callback_enabled")
        val CALENDAR_AND_REMINDERS = booleanPreferencesKey("calendar_and_reminders_enabled")
        val MUSIC_AND_PLAYBACK = booleanPreferencesKey("music_and_playback_enabled")
        val APPS = booleanPreferencesKey("apps_enabled")
        val MESSAGES = booleanPreferencesKey("messages_enabled")
        val NOTIFICATION_APPS = stringSetPreferencesKey("notification_apps")
        val CLOSE_PANEL_AFTER_GLANCE = booleanPreferencesKey("close_panel_after_glance")
        val SPOKEN_ANSWERS = booleanPreferencesKey("spoken_answers")
        val START_SOUND = booleanPreferencesKey("start_sound")
        val SOUND_AFTER_ANSWER = booleanPreferencesKey("sound_after_answer")
        val TIMEOUT = 5.seconds
    }
}
