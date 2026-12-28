package app.kusz.offka.action

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import app.kusz.offka.core.port.Coordinates
import app.kusz.offka.core.port.LocationResult
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowLooper

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class SystemCurrentLocationTest {
    private val application: Application = RuntimeEnvironment.getApplication()
    private val manager = application.getSystemService(LocationManager::class.java)
    private val location = SystemCurrentLocation(application)

    @BeforeTest
    fun setUp() {
        shadowOf(manager).setLocationEnabled(true)
        shadowOf(manager).setProviderEnabled(LocationManager.GPS_PROVIDER, true)
    }

    private fun allow(vararg permissions: String) = shadowOf(application).grantPermissions(*permissions)

    private fun TestScope.locate(): Deferred<LocationResult> = async { location.locate() }.also { runCurrent() }

    private fun fix() = Location(LocationManager.GPS_PROVIDER).apply {
        latitude = 50.0614
        longitude = 19.9366
        accuracy = 8f
        time = System.currentTimeMillis()
    }

    @Test
    fun `a fix is returned with its accuracy`() = runTest {
        allow(Manifest.permission.ACCESS_FINE_LOCATION)
        val result = locate()
        shadowOf(manager).simulateLocation(LocationManager.GPS_PROVIDER, fix())
        ShadowLooper.idleMainLooper()
        assertEquals(LocationResult.Found(checkNotNull(Coordinates.of(50.0614, 19.9366)), 8f), result.await())
    }

    @Test
    fun `the manifest requests both permissions`() {
        val info = application.packageManager.getPackageInfo(
            application.packageName,
            PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()),
        )
        val requested = info.requestedPermissions.orEmpty().toList()
        assertContains(requested, Manifest.permission.ACCESS_FINE_LOCATION)
        assertContains(requested, Manifest.permission.ACCESS_COARSE_LOCATION)
    }

    @Test
    fun `the fused provider is preferred`() = runTest {
        allow(Manifest.permission.ACCESS_FINE_LOCATION)
        shadowOf(manager).setProviderEnabled(LocationManager.FUSED_PROVIDER, true)
        val result = locate()
        assertEquals(1, shadowOf(manager).getLocationRequests(LocationManager.FUSED_PROVIDER).size)
        assertEquals(0, shadowOf(manager).getLocationRequests(LocationManager.GPS_PROVIDER).size)
        result.cancel()
    }

    @Test
    fun `missing and approximate permissions are told apart`() = runTest {
        assertEquals(LocationResult.PermissionMissing, location.locate())
        allow(Manifest.permission.ACCESS_COARSE_LOCATION)
        assertEquals(LocationResult.ApproximateOnly, location.locate())
    }

    @Test
    fun `location turned off is reported`() = runTest {
        allow(Manifest.permission.ACCESS_FINE_LOCATION)
        shadowOf(manager).setLocationEnabled(false)
        assertEquals(LocationResult.TurnedOff, location.locate())
    }

    @Test
    fun `the search is given up in time`() = runTest {
        allow(Manifest.permission.ACCESS_FINE_LOCATION)
        assertEquals(LocationResult.NoFix, locate().await())
        assertEquals(SystemCurrentLocation.FIX_TIMEOUT.inWholeMilliseconds, currentTime)
    }

    @Test
    fun `cancelling stops the search`() = runTest {
        allow(Manifest.permission.ACCESS_FINE_LOCATION)
        val result = locate()
        val requests = { shadowOf(manager).getLocationRequests(LocationManager.GPS_PROVIDER).size }
        assertEquals(1, requests())
        result.cancel()
        runCurrent()
        ShadowLooper.idleMainLooper()
        assertEquals(0, requests())
    }
}
