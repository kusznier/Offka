package app.kusz.offka.surface

import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import app.kusz.offka.core.port.RecognitionResult
import app.kusz.offka.core.turn.Answer
import app.kusz.offka.core.turn.Phase
import app.kusz.offka.core.turn.Screen
import app.kusz.offka.core.turn.SessionId
import app.kusz.offka.core.turn.SpeechNote
import app.kusz.offka.core.turn.TurnState
import app.kusz.offka.core.turn.details
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ListeningScreenTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val controller = Robolectric.buildActivity(ComponentActivity::class.java)
    private var state by mutableStateOf<TurnState>(TurnState.Idle)

    private val session = TurnState.InSession(
        SessionId(1),
        Phase.LISTENING,
        Answer.AskToRepeat,
        RecognitionResult.Recognized("Prowadź do domu"),
        SpeechNote.VOICE_MISSING,
    )

    @BeforeTest
    fun setUp() {
        controller.setup()
        controller.get().setContent {
            ListeningScreen(
                state, MutableStateFlow(0f), problem = false,
                onAction = {}, onHome = {}, onNames = {}, onCalendar = {}, onReadiness = {}, onOptions = {},
            )
        }
    }

    @AfterTest
    fun tearDown() {
        controller.close()
    }

    @Test
    fun `every detail line is shown`() {
        state = session
        compose.waitForIdle()
        assertEquals(3, session.details.size)
        session.details.forEach { compose.onNodeWithText(it).assertIsDisplayed() }
    }

    @Test
    fun `the screen is kept on only during a Session`() {
        listOf(
            TurnState.Idle to false,
            session to true,
            TurnState.Ended(Answer.NotUnderstood) to false,
            session to true,
            TurnState.PermissionMissing(Screen.MAIN) to false,
        ).forEach { (shown, keptOn) ->
            state = shown
            compose.waitForIdle()
            assertEquals(keptOn, controller.get().window.decorView.keepsScreenOn(), shown.toString())
        }
    }
}

internal fun View.keepsScreenOn(): Boolean =
    keepScreenOn || (this is ViewGroup && (0 until childCount).any { getChildAt(it).keepsScreenOn() })
