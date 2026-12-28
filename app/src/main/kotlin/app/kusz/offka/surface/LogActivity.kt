package app.kusz.offka.surface

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.kusz.offka.Log
import app.kusz.offka.OffkaApplication
import app.kusz.offka.core.log.LogText
import app.kusz.offka.data.LogFile
import java.io.File
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** The "Dziennik" screen: OFFKA's own log. Never starts or ends a Session, and sends nothing by itself. */
class LogActivity : ComponentActivity() {
    private val model: LogViewModel by viewModels {
        viewModelFactory { initializer { LogViewModel((application as OffkaApplication).logFile) } }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val content by model.content.collectAsStateWithLifecycle()
            val shareFailed by model.shareFailed.collectAsStateWithLifecycle()
            LogScreen(content, shareFailed, onShare = model::share, onClear = model::clear)
        }
        lifecycleScope.launch {
            // After a rotation meanwhile, the new screen offers it.
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                model.toOffer.collect { file -> if (file != null) model.offered(offer(file)) }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        model.load()
    }

    /** Lets the user choose the app that gets the log. */
    private fun offer(file: File): Boolean = try {
        val address = FileProvider.getUriForFile(this, "$packageName.log", file)
        startActivity(chooser(address))
        true
    } catch (e: ActivityNotFoundException) {
        Log.w(TAG, "The log could not be shared: ${e.javaClass.simpleName}")
        false
    } catch (e: IllegalArgumentException) {
        Log.w(TAG, "The log could not be shared: ${e.javaClass.simpleName}")
        false
    }

    private fun chooser(address: Uri): Intent {
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_STREAM, address)
            .putExtra(Intent.EXTRA_SUBJECT, "OFFKA: ${LogText.TITLE}")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(null, address)
        // The screen "Dom" takes text too, but only a shared place.
        return Intent.createChooser(send, null)
            .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(this, HomeActivity::class.java)))
    }

    /** Keeps the entries, and a sharing that has begun, over a rotation. */
    private class LogViewModel(private val file: LogFile) : ViewModel() {
        val content = MutableStateFlow<LogContent>(LogContent.Loading)

        /** The copy of the log that is ready to be offered to other apps. */
        val toOffer = MutableStateFlow<File?>(null)

        /** Until the next action. */
        val shareFailed = MutableStateFlow(false)
        private var sharing: Job? = null

        fun load() {
            viewModelScope.launch { read() }
        }

        fun share() {
            shareFailed.value = false
            if (sharing?.isActive == true) return
            sharing = viewModelScope.launch {
                val copy = file.export()
                if (copy == null) shareFailed.value = true else toOffer.value = copy
            }
        }

        fun offered(isDone: Boolean) {
            toOffer.value = null
            shareFailed.value = !isDone
        }

        fun clear() {
            shareFailed.value = false
            viewModelScope.launch {
                file.clear()
                read()
            }
        }

        private suspend fun read() {
            content.value = file.read()?.let { LogContent.Entries(it) } ?: LogContent.Unreadable
        }
    }

    private companion object {
        const val TAG = "LogActivity"
    }
}
