package app.kusz.offka.voice

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.BatteryManager
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import app.kusz.offka.OffkaApplication
import app.kusz.offka.core.options.WakeMode
import app.kusz.offka.core.port.AudioSink
import app.kusz.offka.core.port.RecordingResult
import app.kusz.offka.permissionsGranted
import app.kusz.offka.surface.AssistActivity
import app.kusz.offka.surface.OptionsActivity
import java.util.concurrent.Executors
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first

internal fun OffkaApplication.startWake(token: String) {
    startForegroundService(Intent(this, WakeService::class.java).putExtra("generation", token))
}

/**
 * Listens for “Hej, Offka” across Sessions, debug builds with the Balanced trial model only. Started from a visible Opcje screen,
 * never sticky and never after a reboot. Nothing heard is stored or logged.
 */
class WakeService : Service() {
    private val app get() = application as OffkaApplication
    private val monitor get() = app.monitoring as Monitoring
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }
    private val audio by lazy { getSystemService(AudioManager::class.java) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val charging = MutableStateFlow(false)
    private var owner: String? = null
    private var power: BroadcastReceiver? = null

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val token = intent?.getStringExtra("generation").orEmpty()
        if (intent?.action == STOP || !monitor.currentWake(token)) {
            if (monitor.currentWake(token)) monitor.pause()
            if (owner == null) stopSelfResult(startId)
            return START_NOT_STICKY
        }
        if (owner != null) return START_NOT_STICKY
        owner = token
        try {
            notifications.createNotificationChannel(NotificationChannel(CHANNEL, "Aktywacja głosem", NotificationManager.IMPORTANCE_LOW))
            if (!allowed()) {
                finish(token, PERMISSIONS)
                return START_NOT_STICKY
            }
            startForeground(ID, notification(token, monitor.status.value), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            watchPower()
            val job = scope.launch(start = CoroutineStart.LAZY) {
                var reason = PERMISSIONS
                val updates = launch {
                    monitor.status.collect { if (monitor.currentWake(token)) notifications.notify(ID, notification(token, it)) }
                }
                try {
                    withTimeout(3000) { while (!visible()) delay(100) }
                    reason = "Sprawdź model i mikrofon, potem otwórz Opcje."
                    monitor.listenWake(token, { app.turnMachine }, { ready(token) }, ::showPanel) { pass(it) }
                } catch (_: TimeoutCancellationException) {
                } catch (_: java.io.IOException) {
                    reason = "Błąd modelu. Zainstaluj poprawną wersję."
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Fail closed; do not log model or audio data.
                } catch (_: LinkageError) {
                    reason = "Brak biblioteki modelu. Zainstaluj poprawną wersję."
                } finally {
                    updates.cancel()
                    finish(token, reason)
                }
            }
            if (!monitor.attach(token, job)) {
                job.cancel()
                finish(token, PERMISSIONS)
            }
        } catch (_: RuntimeException) {
            finish(token, PERMISSIONS)
        }
        return START_NOT_STICKY
    }

    private fun allowed() = app.permissionsGranted() && notifications.areNotificationsEnabled() &&
        (notifications.getNotificationChannel(CHANNEL)?.importance ?: 0) > NotificationManager.IMPORTANCE_NONE

    private fun visible() = notifications.activeNotifications.any { it.id == ID }

    private fun eligible() = allowed() && visible() && !audio.isMicrophoneMute &&
        audio.mode == AudioManager.MODE_NORMAL && app.carContext == null

    /** Waits without recording while unplugged in [WakeMode.CHARGING], in a call or in the car. */
    private suspend fun ready(token: String) {
        while (true) {
            if (monitor.wakeMode == WakeMode.CHARGING && !charging.value) {
                monitor.wakeStatus(token, "Czeka na ładowanie. Mikrofon wyłączony.")
                // Also a change of the mode ends the wait.
                combine(charging, monitor.wakeModes) { plugged, mode -> plugged || mode != WakeMode.CHARGING }.first { it }
                continue
            }
            if (eligible()) break
            monitor.wakeStatus(token, "Czeka. Mikrofon jest zajęty lub wyciszony.")
            delay(2000)
        }
        monitor.wakeStatus(token, "Nasłuch aktywny")
    }

    private fun watchPower() {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                charging.value = intent.action == Intent.ACTION_POWER_CONNECTED
                if (!charging.value && monitor.wakeMode == WakeMode.CHARGING) monitor.interrupt()
            }
        }
        registerReceiver(receiver, IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }, RECEIVER_NOT_EXPORTED)
        power = receiver
        val battery = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        charging.value = (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
    }

    /** Over the lock screen when allowed. Otherwise the Session goes on without it. */
    private fun showPanel() {
        if (!Settings.canDrawOverlays(this)) return
        try {
            startActivity(
                Intent(this, AssistActivity::class.java).putExtra(AssistActivity.EXTRA_ATTACH, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } catch (_: RuntimeException) {
            // Android refused the start from the background.
        }
    }

    /** One recorder until a hit. Replaced only by tests. */
    internal var pass: suspend (waitForClear: Boolean) -> Boolean = ::listenOnce

    /** One recorder until a hit, released before this returns. */
    private suspend fun listenOnce(waitForClear: Boolean): Boolean {
        val lock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "OFFKA:wake")
        lock.setReferenceCounted(false)
        lock.acquire(LOCK_MS)
        try {
            return Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { thread ->
                withContext(thread) {
                    check(eligible() && audio.activeRecordingConfigurations.isEmpty())
                    // The report is called about once a second and only keeps the processor awake.
                    detect(WakeDetector(app), SystemClock::elapsedRealtime, waitForClear, { lock.acquire(LOCK_MS) }) {
                        record(it, thread)
                    }
                }
            }
        } finally {
            if (lock.isHeld) lock.release()
        }
    }

    private suspend fun record(sink: AudioSink, thread: CoroutineDispatcher): RecordingResult {
        var nextCheck = 0L
        val context = currentCoroutineContext()
        return app.recordSpeech(sink, "Wake", dispatcher = thread, prepare = {
            context.ensureActive()
            check(eligible() && audio.activeRecordingConfigurations.isEmpty())
        }, ended = { recorder ->
            context.ensureActive()
            val now = SystemClock.elapsedRealtime()
            if (now >= nextCheck) {
                nextCheck = now + 250
                // Unplugged, a call or the car: a wait, not a failure.
                if (!eligible() || monitor.wakeMode == WakeMode.CHARGING && !charging.value) {
                    throw CancellationException("not eligible")
                }
                check(audio.activeRecordingConfigurations.size <= 1 &&
                    recorder.activeRecordingConfiguration?.isClientSilenced != true)
            }
            null
        })
    }

    private fun notification(token: String, status: Status): Notification {
        val stop = PendingIntent.getService(
            this, 0, Intent(this, WakeService::class.java).setAction(STOP)
                .setIdentifier(token).putExtra("generation", token), PendingIntent.FLAG_IMMUTABLE,
        )
        val options = PendingIntent.getActivity(
            this, 0, Intent(this, OptionsActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("OFFKA · Hej, Offka")
            .setContentText("${status.message} · Aktywacje: ${status.activations}")
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(options)
            .setDeleteIntent(stop)
            .addAction(Notification.Action.Builder(null, "Zatrzymaj", stop).build()).build()
    }

    private fun finish(token: String, reason: String) {
        if (monitor.current(token)) monitor.stop(reason)
        if (owner == token) {
            owner = null
            power?.let(::unregisterReceiver)
            power = null
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    override fun onDestroy() {
        owner?.let { if (monitor.current(it)) monitor.stop() }
        power?.let(::unregisterReceiver)
        power = null
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val STOP = "stop"
        const val CHANNEL = "wake"
        const val ID = 1802
        const val LOCK_MS = 60_000L
        const val PERMISSIONS = "Sprawdź uprawnienia mikrofonu i kanał powiadomień Aktywacja głosem."
    }
}
