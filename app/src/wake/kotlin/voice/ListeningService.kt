package app.kusz.offka.voice

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.PowerManager
import android.os.SystemClock
import app.kusz.offka.OffkaApplication
import app.kusz.offka.core.port.AudioSink
import app.kusz.wakeprobe.Detector
import app.kusz.offka.permissionsGranted
import java.util.concurrent.Executors
import kotlinx.coroutines.*

class ListeningService : Service() {
    private val app get() = application as OffkaApplication
    private val monitor get() = app.monitoring as Monitoring
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }
    private val audio by lazy { getSystemService(AudioManager::class.java) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var owner: String? = null

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val token = intent?.getStringExtra("generation").orEmpty()
        if (!BALANCED || intent?.action == "stop" || !monitor.current(token)) {
            if (monitor.current(token)) monitor.stop()
            if (owner == null) stopSelfResult(startId)
            return START_NOT_STICKY
        }
        if (owner != null) return START_NOT_STICKY
        owner = token
        try {
            notifications.createNotificationChannel(NotificationChannel(CHANNEL, "Nasłuch", NotificationManager.IMPORTANCE_LOW))
            if (!allowed()) {
                finish(token, PERMISSIONS)
                return START_NOT_STICKY
            }
            val cursor = monitor.recording ?: run {
                finish(token, PERMISSIONS)
                return START_NOT_STICKY
            }
            startForeground(ID, notification(token), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            val job = scope.launch(start = CoroutineStart.LAZY) {
                var reason = PERMISSIONS
                try {
                    withTimeout(3000) { while (!visible()) delay(100) }
                    reason = "Sprawdź model, dostęp do mikrofonu i inne nagrania. Uruchom ponownie."
                    timedTraining { listenTraining(token, cursor) }
                } catch (_: TimeoutCancellationException) {
                    if (reason != PERMISSIONS) reason = "Upłynął czas treningu."
                } catch (_: java.io.IOException) {
                    reason = "Błąd zapisu lub modelu. Sprawdź wolne miejsce i nagranie."
                    if (!monitor.current(token)) monitor.stop(reason)
                } catch (_: Exception) {
                    // Fail closed; do not log model or audio data.
                } catch (_: LinkageError) {
                    reason = "Brak biblioteki modelu. Zainstaluj poprawną wersję."
                } finally {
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

    private fun notification(token: String): Notification {
        val stop = PendingIntent.getService(
            this, 0, Intent(this, ListeningService::class.java).setAction("stop")
                .setIdentifier(token).putExtra("generation", token), PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Trening OFFKI · nagrywanie mikrofonu")
            .setContentText("Ciągły zapis dźwięku na telefonie, także w tle.")
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .setOngoing(true)
            .setDeleteIntent(stop)
            .addAction(Notification.Action.Builder(null, "Zatrzymaj", stop).build()).build()
    }

    private suspend fun listenTraining(token: String, cursor: TrainingCursor) {
        val lock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "OFFKA:diagnostics")
        lock.acquire(LIMIT_MS + 5000)
        try {
            Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { thread ->
                withContext(thread) {
                    check(eligible() && audio.activeRecordingConfigurations.isEmpty())
                    Detector(app, true).use { detector ->
                        val events = TrainingEvents()
                        detector.configure(DEFAULT_THRESHOLD, events)
                        ensureActive()
                        saveContinuous(app.noBackupFilesDir, cursor, SystemClock::elapsedRealtime, detector::feed, {
                            val text = "$it\n${events.summary(cursor)}"
                            scope.launch { monitor.report(token, text) }
                        }) { sink -> record(sink, thread) }
                    }
                }
            }
        } finally {
            if (lock.isHeld) lock.release()
        }
    }

    private suspend fun record(sink: AudioSink, thread: CoroutineDispatcher): app.kusz.offka.core.port.RecordingResult {
        var nextCheck = 0L
        val coroutineContext = currentCoroutineContext()
        return app.recordSpeech(sink, "Diagnostics", dispatcher = thread, prepare = {
            coroutineContext.ensureActive()
            check(eligible() && audio.activeRecordingConfigurations.isEmpty())
        }, ended = { recorder ->
            coroutineContext.ensureActive()
            val now = SystemClock.elapsedRealtime()
            if (now >= nextCheck) {
                nextCheck = now + 250
                check(eligible() && audio.activeRecordingConfigurations.size <= 1 &&
                    recorder.activeRecordingConfiguration?.isClientSilenced != true)
            }
            null
        })
    }

    private fun finish(token: String, reason: String) {
        if (monitor.current(token)) monitor.stop(reason)
        if (owner == token) {
            owner = null
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    override fun onDestroy() {
        owner?.let { if (monitor.current(it)) monitor.stop() }
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val CHANNEL = "listening"
        const val ID = 1801
        const val PERMISSIONS = "Sprawdź uprawnienia mikrofonu i kanał powiadomień Nasłuch. Uruchom ponownie."
    }
}
