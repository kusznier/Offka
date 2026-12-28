package app.kusz.offka.core.port

/** Where the phone is now. */
interface CurrentLocation {
    /** Always answers in bounded time and never throws a failure. Cancelling stops the search. */
    suspend fun locate(): LocationResult
}

sealed interface LocationResult {
    /** [accuracyMeters] is null if the phone does not state it. */
    data class Found(val coordinates: Coordinates, val accuracyMeters: Float?) : LocationResult

    data object PermissionMissing : LocationResult

    /** Only the approximate location is allowed, which is too rough for a home. */
    data object ApproximateOnly : LocationResult

    /** Location is turned off for the whole phone. */
    data object TurnedOff : LocationResult

    data object NoFix : LocationResult
}
