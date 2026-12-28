package app.kusz.offka.action

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.Looper
import app.kusz.offka.Log
import app.kusz.offka.core.port.Flashlight
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/** Turns the phone's torch on or off and reports the state read back from the camera service. Never throws. */
class SystemFlashlight(
    private val context: Context,
    private val timeLimit: Duration = 2.seconds,
) : Flashlight {
    override suspend fun set(on: Boolean): Boolean? {
        val result = try {
            val manager = context.getSystemService(CameraManager::class.java) ?: return fail()
            val id = cameraWithFlash(manager) ?: return fail()
            applyTorch(manager, id, on)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        when {
            result == null -> Log.i(TAG, "Flashlight failed")
            result -> Log.i(TAG, "Flashlight on")
            else -> Log.i(TAG, "Flashlight off")
        }
        return result
    }

    private fun fail(): Boolean? {
        Log.i(TAG, "Flashlight failed")
        return null
    }

    private fun cameraWithFlash(manager: CameraManager): String? {
        val cameras = manager.cameraIdList.mapNotNull { id ->
            try {
                val characteristics = manager.getCameraCharacteristics(id)
                if (characteristics.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) != true) {
                    null
                } else {
                    val back = characteristics.get(CameraCharacteristics.LENS_FACING) ==
                        CameraCharacteristics.LENS_FACING_BACK
                    id to back
                }
            } catch (_: Exception) {
                null
            }
        }
        return (cameras.firstOrNull { it.second } ?: cameras.firstOrNull())?.first
    }

    private suspend fun applyTorch(manager: CameraManager, id: String, on: Boolean): Boolean? {
        val answer = CompletableDeferred<Boolean?>()
        val callback = object : CameraManager.TorchCallback() {
            override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
                if (cameraId == id && enabled == on) answer.complete(enabled)
            }

            override fun onTorchModeUnavailable(cameraId: String) {
                if (cameraId == id) answer.complete(null)
            }
        }
        val handler = Handler(Looper.getMainLooper())
        manager.registerTorchCallback(callback, handler)
        try {
            manager.setTorchMode(id, on)
            return withTimeoutOrNull(timeLimit) { answer.await() }
        } finally {
            try {
                manager.unregisterTorchCallback(callback)
            } catch (_: RuntimeException) {
                // Nothing more can be done.
            }
        }
    }

    private companion object {
        const val TAG = "Flashlight"
    }
}
