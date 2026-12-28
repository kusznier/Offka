package app.kusz.offka.surface

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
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
import app.kusz.offka.OffkaApplication
import app.kusz.offka.core.home.HomeSetup

/** The "Dom" screen: sets home, also from a place shared by another app. Never starts a Session. */
class HomeActivity : ComponentActivity() {
    private val model: HomeViewModel by viewModels {
        viewModelFactory { initializer { HomeViewModel(application as OffkaApplication) } }
    }
    private val setup get() = model.setup

    private val permissionRequest = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        setup.saveCurrentLocation()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Not after a rotation, when the place may already have been decided on.
        if (!model.shareTaken) offerShared(intent)
        enableEdgeToEdge()
        setContent {
            val state by setup.state.collectAsStateWithLifecycle()
            HomeScreen(
                state = state,
                onSaveCurrentLocation = ::saveCurrentLocation,
                onSavePasted = setup::savePasted,
                onAcceptOffer = setup::acceptOffer,
                onDeclineOffer = setup::declineOffer,
                onOpenAppSettings = ::openAppSettings,
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        offerShared(intent)
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) setup.hidden()
    }

    private fun offerShared(intent: Intent) {
        model.shareTaken = true
        if (intent.action == Intent.ACTION_SEND) {
            setup.offer(intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString())
        }
    }

    private fun saveCurrentLocation() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            setup.saveCurrentLocation()
        } else {
            permissionRequest.launch(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
            )
        }
    }

    /** Keeps [setup] over a rotation, but not between openings of the screen. */
    private class HomeViewModel(application: OffkaApplication) : ViewModel() {
        val setup = HomeSetup(viewModelScope, application.homeStore, application.currentLocation)
        var shareTaken = false
    }
}
