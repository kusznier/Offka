package app.kusz.offka.action

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Handler
import kotlin.test.assertFailsWith
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowCameraCharacteristics
import org.robolectric.shadows.ShadowCameraManager
import org.robolectric.shadows.ShadowLog

@RunWith(RobolectricTestRunner::class)
@Config(shadows = [SystemFlashlightTest.TestCameraManagerShadow::class])
class SystemFlashlightTest {
    private val application: Application = RuntimeEnvironment.getApplication()
    private val manager = application.getSystemService(CameraManager::class.java)
    private val shadow = shadowOf(manager)
    private val testShadow get() = shadow as TestCameraManagerShadow

    private fun flashlight(context: Context = application) =
        SystemFlashlight(context, timeLimit = 200.milliseconds)

    private fun camera(id: String, flash: Boolean, facing: Int?) {
        val characteristics = ShadowCameraCharacteristics.newCameraCharacteristics()
        shadowOf(characteristics).apply {
            set(CameraCharacteristics.FLASH_INFO_AVAILABLE, flash)
            if (facing != null) set(CameraCharacteristics.LENS_FACING, facing)
        }
        shadow.addCamera(id, characteristics)
    }

    @Test
    fun `torch is turned on and off and read back`() = runBlocking {
        camera("back", flash = true, facing = CameraCharacteristics.LENS_FACING_BACK)
        assertEquals(true, flashlight().set(true))
        assertTrue(shadow.getTorchMode("back"))
        assertEquals(false, flashlight().set(false))
        assertFalse(shadow.getTorchMode("back"))
    }

    @Test
    fun `a torch that is already on stays on`() = runBlocking {
        camera("back", flash = true, facing = CameraCharacteristics.LENS_FACING_BACK)
        manager.setTorchMode("back", true)
        assertEquals(true, flashlight().set(true))
        assertTrue(shadow.getTorchMode("back"))
    }

    @Test
    fun `the back camera with a flash is preferred, and any camera with a flash is next`() = runBlocking {
        camera("front", flash = true, facing = CameraCharacteristics.LENS_FACING_FRONT)
        camera("back", flash = true, facing = CameraCharacteristics.LENS_FACING_BACK)
        assertEquals(true, flashlight().set(true))
        assertTrue(shadow.getTorchMode("back"))

        shadow.removeCamera("back")
        shadow.removeCamera("front")
        camera("front-no-flash", flash = false, facing = CameraCharacteristics.LENS_FACING_FRONT)
        camera("front-flash", flash = true, facing = CameraCharacteristics.LENS_FACING_FRONT)
        assertEquals(true, flashlight().set(true))
        assertTrue(shadow.getTorchMode("front-flash"))
    }

    @Test
    fun `no camera or no camera with a flash fails`() = runBlocking {
        assertNull(flashlight().set(true))
        camera("back", flash = false, facing = CameraCharacteristics.LENS_FACING_BACK)
        assertNull(flashlight().set(true))
        assertNull(flashlight().set(false))
    }

    @Test
    fun `a camera whose characteristics fail is skipped for a usable one`() = runBlocking {
        camera("broken", flash = true, facing = CameraCharacteristics.LENS_FACING_BACK)
        camera("usable", flash = true, facing = CameraCharacteristics.LENS_FACING_FRONT)
        testShadow.characteristicsFailures = mapOf(
            "broken" to CameraAccessException(CameraAccessException.CAMERA_IN_USE, "in use"),
        )
        assertEquals(true, flashlight().set(true))
        assertTrue(shadow.getTorchMode("usable"))
    }

    @Test
    fun `an unavailable torch fails at once and unregisters`() = runBlocking {
        camera("back", flash = true, facing = CameraCharacteristics.LENS_FACING_BACK)
        testShadow.unavailable = true
        assertNull(flashlight().set(true))
        assertTrue(testShadow.callbacks.isEmpty())
    }

    @Test
    fun `a torch the camera service refuses fails and unregisters`() = runBlocking {
        camera("back", flash = true, facing = CameraCharacteristics.LENS_FACING_BACK)
        testShadow.setTorchFailure = CameraAccessException(CameraAccessException.CAMERA_IN_USE, "in use")
        assertNull(flashlight().set(true))
        assertTrue(testShadow.callbacks.isEmpty())
    }

    @Test
    fun `a torch callback that never comes fails after the time limit and unregisters`() = runBlocking {
        camera("back", flash = true, facing = CameraCharacteristics.LENS_FACING_BACK)
        testShadow.notify = false
        assertNull(SystemFlashlight(application, timeLimit = 20.milliseconds).set(true))
        assertTrue(testShadow.callbacks.isEmpty())
    }

    @Test
    fun `cancelling while waiting for the torch callback propagates and unregisters`() = runBlocking {
        camera("back", flash = true, facing = CameraCharacteristics.LENS_FACING_BACK)
        testShadow.notify = false
        assertFailsWith<TimeoutCancellationException> {
            withTimeout(50.milliseconds) {
                SystemFlashlight(application, timeLimit = 2.seconds).set(true)
            }
        }
        assertTrue(testShadow.callbacks.isEmpty())
    }

    @Test
    fun `a missing or failing service fails`() = runBlocking {
        camera("back", flash = true, facing = CameraCharacteristics.LENS_FACING_BACK)
        listOf(null, IllegalStateException("camera in use")).forEach { outcome ->
            val context = object : ContextWrapper(application) {
                override fun getSystemService(name: String): Any? {
                    if (name == Context.CAMERA_SERVICE) {
                        if (outcome != null) throw outcome
                        return null
                    }
                    return super.getSystemService(name)
                }
            }
            assertNull(flashlight(context).set(true))
        }
    }

    @Test
    fun `the log holds only the state, never a number`() = runBlocking {
        camera("back", flash = true, facing = CameraCharacteristics.LENS_FACING_BACK)
        flashlight().set(true)
        flashlight().set(false)
        shadow.removeCamera("back")
        flashlight().set(true)
        val logged = ShadowLog.getLogs().filter { it.tag == "Flashlight" }.map { it.msg.orEmpty() }
        assertEquals(listOf("Flashlight on", "Flashlight off", "Flashlight failed"), logged)
        assertFalse(logged.any { message -> message.any(Char::isDigit) })
    }

    /** Lets a test fail one camera's characteristics, make the torch unavailable or silent, or make it refuse. */
    @Implements(CameraManager::class)
    class TestCameraManagerShadow : ShadowCameraManager() {
        var characteristicsFailures: Map<String, Exception> = emptyMap()
        var setTorchFailure: Exception? = null
        var notify = true
        var unavailable = false
        val callbacks = mutableListOf<CameraManager.TorchCallback>()

        @Implementation
        public override fun getCameraCharacteristics(cameraId: String): CameraCharacteristics {
            characteristicsFailures[cameraId]?.let { throw it }
            return super.getCameraCharacteristics(cameraId)
        }

        @Implementation
        public override fun registerTorchCallback(callback: CameraManager.TorchCallback, handler: Handler) {
            callbacks += callback
            super.registerTorchCallback(callback, handler)
        }

        @Implementation
        public override fun unregisterTorchCallback(callback: CameraManager.TorchCallback) {
            callbacks -= callback
            super.unregisterTorchCallback(callback)
        }

        @Implementation
        public override fun setTorchMode(cameraId: String, enabled: Boolean) {
            setTorchFailure?.let { throw it }
            if (unavailable) {
                callbacks.toList().forEach { it.onTorchModeUnavailable(cameraId) }
            } else if (notify) {
                super.setTorchMode(cameraId, enabled)
            }
        }
    }
}
