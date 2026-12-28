package app.kusz.offka

import android.util.Log as AndroidLog
import app.kusz.offka.data.LogFile

/**
 * The only way OFFKA writes to a log: to Android's, and to its own on the phone, which the screen "Dziennik" shows.
 * A text holds only kinds of events and results, durations and counts, and never words, names, titles, phone numbers
 * or places. That goes for the message of an exception too, so only its class is written. Only a debug build also
 * writes what was heard, under the tag "Heard", to make debugging easier.
 *
 * Usable from every thread. Returns at once and never throws a failure.
 */
object Log {
    /** Null until OFFKA has started. */
    @Volatile
    private var file: LogFile? = null

    fun keepIn(file: LogFile) {
        this.file = file
    }

    /**
     * Notes the class of an exception that ends OFFKA, and then leaves everything to [next], which is Android's own
     * handler. The process is lost anyway, so this may take a moment, but whatever fails here changes nothing.
     */
    class Uncaught(private val next: Thread.UncaughtExceptionHandler?) : Thread.UncaughtExceptionHandler {
        override fun uncaughtException(thread: Thread, exception: Throwable) {
            try {
                file?.let {
                    it.add("E Offka: Ended by ${exception.javaClass.name}")
                    it.awaitWritten(LAST_ENTRY_MILLIS)
                }
            } catch (_: Throwable) {
                // Nothing more can be done.
            } finally {
                next?.uncaughtException(thread, exception) ?: exception.printStackTrace()
            }
        }
    }

    private const val LAST_ENTRY_MILLIS = 500L

    fun i(tag: String, text: String) {
        AndroidLog.i(tag, text)
        file?.add("I $tag: $text")
    }

    fun w(tag: String, text: String) {
        AndroidLog.w(tag, text)
        file?.add("W $tag: $text")
    }

    /** For a [text] that takes a moment to find out, which is done on the log's own thread. */
    fun later(tag: String, text: () -> String) {
        file?.add {
            "I $tag: ${text().also { AndroidLog.i(tag, it) }}"
        }
    }
}
