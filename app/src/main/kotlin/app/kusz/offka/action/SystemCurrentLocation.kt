package app.kusz.offka.action

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.location.LocationRequest
import android.os.CancellationSignal
import app.kusz.offka.Log
import app.kusz.offka.core.port.Coordinates
import app.kusz.offka.core.port.CurrentLocation
import app.kusz.offka.core.port.LocationResult
import kotlin.coroutines.resume
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/** Android's own location, without Google Play services. */
class SystemCurrentLocation(private val context: Context) : CurrentLocation {
    private val manager = context.getSystemService(LocationManager::class.java)

    override suspend fun locate(): LocationResult {
        val result = try {
            find()
        } catch (_: SecurityException) {
            // Withdrawn in the meantime.
            LocationResult.PermissionMissing
        }
        // The class only: neither the place nor its accuracy.
        Log.i(TAG, "Location: ${result.javaClass.simpleName}")
        return result
    }

    private suspend fun find(): LocationResult {
        if (!isGranted(Manifest.permission.ACCESS_FINE_LOCATION)) {
            val approximate = isGranted(Manifest.permission.ACCESS_COARSE_LOCATION)
            return if (approximate) LocationResult.ApproximateOnly else LocationResult.PermissionMissing
        }
        if (!manager.isLocationEnabled) return LocationResult.TurnedOff
        val provider = PROVIDERS.firstOrNull { manager.hasProvider(it) && manager.isProviderEnabled(it) }
            ?: return LocationResult.NoFix
        val location = withTimeoutOrNull(FIX_TIMEOUT) { currentLocation(provider) } ?: return LocationResult.NoFix
        val coordinates = Coordinates.of(location.latitude, location.longitude) ?: return LocationResult.NoFix
        return LocationResult.Found(coordinates, if (location.hasAccuracy()) location.accuracy else null)
    }

    @Throws(SecurityException::class)
    private suspend fun currentLocation(provider: String): Location? = suspendCancellableCoroutine { caller ->
        val cancellation = CancellationSignal()
        caller.invokeOnCancellation { cancellation.cancel() }
        val request = LocationRequest.Builder(0)
            .setQuality(LocationRequest.QUALITY_HIGH_ACCURACY)
            .setDurationMillis(FIX_TIMEOUT.inWholeMilliseconds)
            .build()
        manager.getCurrentLocation(provider, request, cancellation, context.mainExecutor) { caller.resume(it) }
    }

    private fun isGranted(permission: String) =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    internal companion object {
        private const val TAG = "CurrentLocation"
        val FIX_TIMEOUT = 30.seconds

        /** In order of preference. The first combines satellites with networks where the phone has both. */
        private val PROVIDERS = listOf(LocationManager.FUSED_PROVIDER, LocationManager.GPS_PROVIDER)
    }
}
