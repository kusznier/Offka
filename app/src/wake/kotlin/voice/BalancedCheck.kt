package app.kusz.offka.voice

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.kusz.wakeprobe.Detector
import kotlin.concurrent.thread

class BalancedCheck : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!BALANCED) return
        val pending = goAsync()
        thread {
            try {
                val start = android.os.SystemClock.elapsedRealtime()
                Detector(context, true).use {
                    pending.resultData = "${it.diagnostics()} ms=${android.os.SystemClock.elapsedRealtime()-start}"
                    pending.resultCode = 1
                }
            } catch (failure: Throwable) {
                pending.resultData = failure.toString()
            } finally {
                pending.finish()
            }
        }
    }
}
