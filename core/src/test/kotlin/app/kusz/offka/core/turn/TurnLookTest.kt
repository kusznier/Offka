package app.kusz.offka.core.turn

import app.kusz.offka.core.interpret.Destination
import app.kusz.offka.core.options.Feature
import app.kusz.offka.core.port.DoNotDisturbOutcome
import app.kusz.offka.core.port.FailureReason
import app.kusz.offka.core.port.PlaybackAction
import app.kusz.offka.core.port.RecognitionResult
import app.kusz.offka.core.port.SendResult
import kotlin.test.Test
import kotlin.test.assertEquals

class TurnLookTest {
    private val question = OpenQuestion(MusicQuestion.IsItMusic("Niemen"))

    private fun look(phase: Phase, question: OpenQuestion? = null) =
        TurnState.InSession(SessionId(1), phase, question = question).look

    @Test
    fun `each phase has its look`() {
        assertEquals(TurnLook.READY, TurnState.Idle.look)
        assertEquals(TurnLook.READY, look(Phase.STARTING))
        assertEquals(TurnLook.LISTENING, look(Phase.LISTENING))
        assertEquals(TurnLook.WORKING, look(Phase.PROCESSING))
        assertEquals(TurnLook.WORKING, look(Phase.ACTING))
        assertEquals(TurnLook.SPEAKING, look(Phase.SPEAKING))
        Screen.entries.forEach { assertEquals(TurnLook.PROBLEM, TurnState.PermissionMissing(it).look) }
    }

    @Test
    fun `an awaited answer is told only while it is listened for`() {
        val looks = Phase.entries.associateWith { look(it, question) }
        assertEquals(TurnLook.ASKING, looks[Phase.LISTENING])
        assertEquals(1, looks.values.count { it == TurnLook.ASKING })
        Phase.entries.filter { it != Phase.LISTENING }.forEach { assertEquals(look(it), looks[it]) }
    }

    @Test
    fun `what was done, answered or refused by the user ends well`() {
        listOf(
            Answer.PlaybackDone(PlaybackAction.PAUSE),
            Answer.PlaybackFailed(FailureReason.NOTHING_PLAYING),
            Answer.PlayingDone,
            Answer.Navigating(Destination.Home),
            Answer.NoCallBacks,
            Answer.NotCalling,
            Answer.Cancelled,
            Answer.DoNotDisturb(true, DoNotDisturbOutcome.ENABLED),
            Answer.SendingEnded(SendResult.Sent(1)),
            Answer.SendingEnded(SendResult.Passed("Signal")),
            Answer.NotSending,
            notReading,
            Answer.Notification("Karola, SMS: Hej."),
            Answer.Ask(ReadFirst(app.kusz.offka.core.port.Conversation("k", "Jan", "SMS", false, 1), "Czytać?", setOf("sms"))),
            Answer.NotPreparing,
            Answer.SendingEnded(SendResult.DraftOpened),
            Answer.Capabilities(listOf(Capability.NAVIGATION, Capability.QUICK_QUESTIONS)),
        ).forEach { assertEquals(TurnLook.DONE, TurnState.Ended(it).look, "$it") }
    }

    @Test
    fun `what was not done, or not said, ends with a problem`() {
        listOf(
            Answer.NotUnderstood,
            Answer.PlaybackFailed(FailureReason.NO_NOTIFICATION_ACCESS),
            Answer.NeedsUnlock,
            Answer.Notification("Nie ma powiadomień z wiadomościami.", problem = true),
            Answer.OptionsUnreadable,
            Answer.FunctionOff(Feature.MESSAGES),
            Answer.FunctionOff(Feature.CALLS),
            Answer.NoSuchContact,
            Answer.DoNotDisturb(true, DoNotDisturbOutcome.NO_ACCESS),
            Answer.Fault(RecognitionResult.Failed),
            Answer.SendingEnded(SendResult.Unknown),
            Answer.SendingEnded(SendResult.ReplyUnknown),
            Answer.SendingEnded(SendResult.ReplyFailed),
            Answer.SendingEnded(SendResult.Gone),
            Answer.SendingEnded(SendResult.NoAccess),
            Answer.SendingEnded(SendResult.NoNetwork),
            Answer.MessageFailed(MessageProblem.NO_PERMISSION),
        ).forEach { assertEquals(TurnLook.PROBLEM, TurnState.Ended(it).look, "$it") }
        SendResult.DraftFailure.entries.forEach {
            assertEquals(TurnLook.PROBLEM, TurnState.Ended(Answer.SendingEnded(it)).look, it.name)
        }
        SpeechNote.entries.forEach {
            assertEquals(TurnLook.PROBLEM, TurnState.Ended(Answer.PlayingDone, note = it).look)
        }
    }
}
