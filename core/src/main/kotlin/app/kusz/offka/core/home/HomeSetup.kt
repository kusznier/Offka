package app.kusz.offka.core.home

import app.kusz.offka.core.port.Coordinates
import app.kusz.offka.core.port.CurrentLocation
import app.kusz.offka.core.port.HomeResult
import app.kusz.offka.core.port.HomeStore
import app.kusz.offka.core.port.LocationResult
import app.kusz.offka.core.port.SaveResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the "Dom" screen shows. Printing it never reveals where home is. */
data class HomeState(
    /** Null until it has been read. */
    val home: HomeResult? = null,
    /** A shared place that waits for the user's decision. */
    val offer: Coordinates? = null,
    val work: HomeWork? = null,
    val message: HomeMessage? = null,
)

enum class HomeWork { LOCATING, SAVING }

/** The outcome of what the user did last. */
sealed interface HomeMessage {
    data object Saved : HomeMessage

    /** The current location was saved. [accuracyMeters] is null if unknown. */
    data class LocationSaved(val accuracyMeters: Float?) : HomeMessage

    data object SaveFailed : HomeMessage

    data object BadCoordinates : HomeMessage

    /** Something without coordinates was shared. */
    data object BadShare : HomeMessage

    data class NotLocated(val reason: LocationResult) : HomeMessage

    /** The user left while the location was being found. */
    data object LocatingStopped : HomeMessage
}

/** Setting home, for one opening of the "Dom" screen. Used only on the single thread of [scope]'s dispatcher. */
class HomeSetup(
    private val scope: CoroutineScope,
    private val homeStore: HomeStore,
    private val currentLocation: CurrentLocation,
) {
    private val mutableState = MutableStateFlow(HomeState())
    val state: StateFlow<HomeState> = mutableState.asStateFlow()

    private var locating: Job? = null

    init {
        scope.launch {
            val home = homeStore.read()
            // A home saved in the meantime is newer.
            mutableState.update { if (it.home == null) it.copy(home = home) else it }
        }
    }

    /** [text] was shared to OFFKA. Nothing is saved until [acceptOffer]. */
    fun offer(text: String?) {
        stopLocating()
        val place = text?.let(Coordinates::parse)
        mutableState.update {
            it.copy(offer = place, message = if (place == null) HomeMessage.BadShare else null)
        }
    }

    fun acceptOffer() {
        state.value.offer?.let { save(it, HomeMessage.Saved) }
    }

    fun declineOffer() {
        if (state.value.work == null) mutableState.update { it.copy(offer = null, message = null) }
    }

    fun savePasted(text: String) {
        if (state.value.work != null) return
        val home = Coordinates.parse(text)
        if (home == null) {
            mutableState.update { it.copy(message = HomeMessage.BadCoordinates) }
        } else {
            save(home, HomeMessage.Saved)
        }
    }

    /** Also explains a missing permission, so call it whatever the user has answered. */
    fun saveCurrentLocation() {
        if (state.value.work != null) return
        mutableState.update { it.copy(work = HomeWork.LOCATING, message = null) }
        locating = scope.launch {
            val result = currentLocation.locate()
            ensureActive()
            mutableState.update { it.copy(work = null) }
            when (result) {
                is LocationResult.Found ->
                    save(result.coordinates, HomeMessage.LocationSaved(result.accuracyMeters))
                else -> mutableState.update { it.copy(message = HomeMessage.NotLocated(result)) }
            }
        }
    }

    /** The screen is no longer visible. OFFKA never looks for the location in the background. */
    fun hidden() {
        if (stopLocating()) mutableState.update { it.copy(message = HomeMessage.LocatingStopped) }
    }

    private fun stopLocating(): Boolean {
        if (state.value.work != HomeWork.LOCATING) return false
        locating?.cancel()
        mutableState.update { it.copy(work = null) }
        return true
    }

    private fun save(home: Coordinates, success: HomeMessage) {
        if (state.value.work != null) return
        mutableState.update { it.copy(work = HomeWork.SAVING, message = null) }
        scope.launch {
            // Closing the screen right after the tap must not lose the home.
            val result = withContext(NonCancellable) { homeStore.save(home) }
            mutableState.update {
                when (result) {
                    SaveResult.SAVED -> it.copy(
                        home = HomeResult.Saved(home),
                        // Another place may have been shared while this one was being saved.
                        offer = it.offer.takeIf { offer -> offer != home },
                        work = null,
                        message = success,
                    )
                    SaveResult.FAILED -> it.copy(work = null, message = HomeMessage.SaveFailed)
                }
            }
        }
    }
}
