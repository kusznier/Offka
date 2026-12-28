package app.kusz.offka.action

import android.content.Context
import android.media.AudioManager
import app.kusz.offka.Log
import app.kusz.offka.core.port.SoundKind
import app.kusz.offka.core.port.StreamVolume
import app.kusz.offka.core.port.Volume
import app.kusz.offka.voice.ASSISTANT_VOLUME
import kotlinx.coroutines.CancellationException

/** Reads and sets the music or OFFKA voice stream through Android's [AudioManager]. Never throws. */
class SystemVolume(private val context: Context) : Volume {
    override suspend fun read(kind: SoundKind): StreamVolume? {
        val reading = readNow(kind)
        if (reading == null) Log.i(TAG, "Volume unreadable") else Log.i(TAG, "Volume read")
        return reading
    }

    override suspend fun set(kind: SoundKind, level: Int): StreamVolume? {
        val after = try {
            val manager = context.getSystemService(AudioManager::class.java)
            if (manager == null) {
                null
            } else {
                val stream = streamOf(kind)
                val min = manager.getStreamMinVolume(stream)
                val max = manager.getStreamMaxVolume(stream)
                if (max < min) {
                    null
                } else {
                    manager.setStreamVolume(stream, level.coerceIn(min, max), 0)
                    readNow(kind)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (after == null) Log.i(TAG, "Volume change failed") else Log.i(TAG, "Volume changed")
        return after
    }

    private fun readNow(kind: SoundKind): StreamVolume? = try {
        val manager = context.getSystemService(AudioManager::class.java) ?: return null
        val stream = streamOf(kind)
        val min = manager.getStreamMinVolume(stream)
        val max = manager.getStreamMaxVolume(stream)
        val level = manager.getStreamVolume(stream)
        if (max < min || level < 0) {
            null
        } else {
            StreamVolume(level.coerceIn(min, max), min, max, fixed = manager.isVolumeFixed)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private fun streamOf(kind: SoundKind): Int = when (kind) {
        SoundKind.MUSIC -> AudioManager.STREAM_MUSIC
        SoundKind.ASSISTANT -> ASSISTANT_VOLUME
    }

    private companion object {
        const val TAG = "Volume"
    }
}
