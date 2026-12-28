package app.kusz.offka.surface

import android.content.ActivityNotFoundException
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.kusz.offka.Log
import app.kusz.offka.OffkaApplication
import app.kusz.offka.core.names.NamesSetup

/** The "Nazwy kontaktów i aplikacji" screen: whom OFFKA calls and what it opens by which name. Never starts a Session. */
class NamesActivity : ComponentActivity() {
    private val model: NamesViewModel by viewModels {
        viewModelFactory { initializer { NamesViewModel(application as OffkaApplication) } }
    }
    private val setup get() = model.setup

    /** The typed name while the user chooses its contact. Android may end OFFKA meanwhile. */
    private var pendingName: String? = null

    private val contactChoice = registerForActivityResult(ActivityResultContracts.PickContact()) { address ->
        val name = pendingName
        pendingName = null
        if (address != null && name != null) setup.add(name, address.toString())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingName = savedInstanceState?.getString(KEY_PENDING_NAME)
        enableEdgeToEdge()
        setContent {
            val state by setup.state.collectAsStateWithLifecycle()
            NamesScreen(
                state = state,
                onChooseContact = ::chooseContact,
                onRemove = setup::remove,
                onChooseApp = setup::chooseApp,
                onAppChosen = setup::appChosen,
                onReplace = setup::replace,
                onDismiss = setup::dismiss,
                onRemoveApp = setup::remove,
                onOpenAppSettings = ::openAppSettings,
            )
        }
    }

    override fun onStart() {
        super.onStart()
        setup.shown()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_PENDING_NAME, pendingName)
    }

    private fun chooseContact(name: String) {
        if (!setup.accepts(name)) return
        pendingName = name
        try {
            contactChoice.launch(null)
        } catch (_: ActivityNotFoundException) {
            Log.w("NamesActivity", "List of contacts: not available")
            pendingName = null
            setup.contactListMissing()
        }
    }

    /** Keeps [setup] over a rotation, but not between openings of the screen. */
    private class NamesViewModel(application: OffkaApplication) : ViewModel() {
        val setup = NamesSetup(
            viewModelScope, application.contactNames, application.contacts, application.appNames, application.apps,
        )
    }

    private companion object {
        const val KEY_PENDING_NAME = "pending_name"
    }
}
