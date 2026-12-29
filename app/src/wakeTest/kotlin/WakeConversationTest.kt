package app.kusz.offka.voice

import android.content.Intent
import android.os.Looper
import app.kusz.offka.surface.AssistActivity
import org.robolectric.Robolectric
import app.kusz.offka.core.port.*
import app.kusz.offka.core.turn.*
import app.kusz.offka.surface.MainActivityTest.SilentApplication
import kotlinx.coroutines.*
import kotlin.test.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = SilentApplication::class)
class WakeConversationTest {
    private val app get() = RuntimeEnvironment.getApplication() as SilentApplication

    private class SyntheticCommandDetector : CommandDetector {
        override var windows = 0
        override var hits = 0
        override var phraseCleared = false
        var closed = false
        override fun feed(samples: ShortArray, count: Int) {
            windows++
            phraseCleared = samples.first().toInt() == 0
            if (!phraseCleared) hits++
        }
        override fun reset() { hits = 0 }
        override fun close() { closed = true }
    }

    @Test fun releasedHitRunsNormalTurnThenRequiresClearBeforeAnotherHit() {
        val monitor = Monitoring()
        app.capture = monitor
        app.heard = RecognitionResult.Recognized("Która godzina?")
        app.spoken = SpeechResult.Spoken
        val microphone = kotlinx.coroutines.channels.Channel<ByteArray>(1)
        app.sounds = microphone
        val machine = app.turnMachine
        var passes = 0
        val first = SyntheticCommandDetector()
        monitor.arm { token ->
            val worker = MainScope().launch(start = CoroutineStart.LAZY) {
                monitor.listen(token, { machine }, { true }) { resumed ->
                    passes++
                    if (resumed) {
                        assertTrue(first.closed)
                        assertEquals(0, first.hits)
                        assertIs<Answer.Time>(assertIs<TurnState.Ended>(machine.state.value).answer)
                        assertTrue(detect(SyntheticCommandDetector(), { 0L }, true, {}) { sink ->
                            assertTrue(sink.write(byteArrayOf(1, 0), 2))
                            assertTrue(sink.write(byteArrayOf(0, 0), 2))
                            assertFalse(sink.write(byteArrayOf(1, 0), 2))
                            RecordingResult.SinkClosed
                        })
                        false
                    } else detect(first, { 0L }, false, {}) { sink ->
                        assertFalse(sink.write(byteArrayOf(1, 0), 2))
                        assertEquals(0, app.focusRequests)
                        RecordingResult.SinkClosed
                    }
                }
            }
            assertTrue(monitor.attach(token, worker))
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, passes)
        assertTrue(first.closed)
        assertTrue(microphone.trySend(ByteArray(3200) { 42 }).isSuccess)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, app.cues)
        microphone.close()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(2, passes)
        assertEquals(1, app.recordings)
        assertEquals(listOf(FocusUse.LISTENING, FocusUse.SPEAKING), app.focusUses)
    }

    /** One hit, then [afterHit], then the phrase is said: the recognizer must hear it and listening must resume. */
    private fun wakeSession(afterHit: (TurnMachine) -> Unit): Monitoring {
        val monitor = Monitoring()
        app.capture = monitor
        app.heard = RecognitionResult.Recognized("Która godzina?")
        app.spoken = SpeechResult.Spoken
        val microphone = kotlinx.coroutines.channels.Channel<ByteArray>(1)
        app.sounds = microphone
        val machine = app.turnMachine
        var passes = 0
        var activated = 0
        monitor.armWake { token ->
            val worker = MainScope().launch(start = CoroutineStart.LAZY) {
                monitor.listenWake(token, { machine }, {}, { activated++ }) { resumed ->
                    passes++
                    if (resumed) awaitCancellation()
                    true
                }
            }
            assertTrue(monitor.attach(token, worker))
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, passes)
        assertEquals(1, activated)
        afterHit(machine)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(microphone.trySend(ByteArray(3200) { 42 }).isSuccess)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, app.cues)
        assertEquals(1, app.recordings)
        microphone.close()
        shadowOf(Looper.getMainLooper()).idle()
        // The answer was spoken; an attached panel has closed by now, leaving Idle.
        assertFalse(machine.state.value is TurnState.InSession)
        assertEquals(2, passes)
        assertEquals(1, monitor.status.value.activations)
        assertEquals(listOf(FocusUse.LISTENING, FocusUse.SPEAKING), app.focusUses)
        return monitor
    }

    @Test fun attachedPanelHearsAfterTheCueWithoutASecondStart() {
        val monitor = wakeSession {
            val panel = Robolectric.buildActivity(
                AssistActivity::class.java,
                Intent(app, AssistActivity::class.java).putExtra(AssistActivity.EXTRA_ATTACH, true),
            ).setup()
            shadowOf(Looper.getMainLooper()).idle()
            val shown = assertIs<TurnState.InSession>(it.state.value)
            assertEquals(Screen.PANEL, shown.screen)
            assertNotNull(shown.wake)
            assertFalse(panel.get().isFinishing)
        }
        assertTrue(monitor.status.value.armed)
        monitor.stop()
    }

    /** The silent panel: the panel's own start adopted the Session, and the release waited for the loop. */
    @Test fun adoptedWakeSessionDoesNotWaitForTheLoop() {
        val monitor = wakeSession {
            it.send(TurnEvent.Assist(Screen.PANEL))
            assertNull(assertIs<TurnState.InSession>(it.state.value).wake)
        }
        assertTrue(monitor.status.value.armed)
        monitor.stop()
    }

    @Test fun failedSessionsPauseAfterThreeInARowButCancelAndSuccessDoNot() {
        val monitor = Monitoring()
        app.capture = monitor
        val machine = app.turnMachine
        var cancel = false
        val endings = mutableListOf<Any?>()
        fun session(answer: Answer? = null, focus: FocusResult = FocusResult.Granted, spoken: SpeechResult = SpeechResult.Spoken,
                    heard: Boolean = true, cancelled: Boolean = false) = {
            app.focus = focus
            app.spoken = spoken
            app.heard = if (heard) RecognitionResult.Recognized("Która godzina?") else null
            app.sounds = kotlinx.coroutines.channels.Channel<ByteArray>().apply { close() }
            cancel = cancelled
        }
        // Fault, sound in use, success, note, cancelled, fault, sound in use: the third failure in a row is the last.
        val outcomes = listOf(
            session(heard = false), session(focus = FocusResult.Refused), session(),
            session(spoken = SpeechResult.VoiceMissing), session(cancelled = true),
            session(heard = false), session(focus = FocusResult.Refused), session(),
        )
        var hits = 0
        monitor.armWake { token ->
            val worker = MainScope().launch(start = CoroutineStart.LAZY) {
                monitor.listenWake(token, { machine }, {
                    (machine.state.value as? TurnState.Ended)?.let { endings += it.answer to it.note }
                }, { if (cancel) machine.send(TurnEvent.Cancel) }) {
                    outcomes[hits++]()
                    true
                }
            }
            assertTrue(monitor.attach(token, worker))
        }
        repeat(20) { shadowOf(Looper.getMainLooper()).idle() }
        assertEquals(7, hits, endings.toString())
        assertTrue(monitor.paused)
        assertFalse(monitor.status.value.armed)
    }

    @Test fun countersAloneNeverGrantCommandsAndReleaseFailureAborts() = runBlocking {
        val counters = object : WakeWordDetector by SyntheticCommandDetector() {}
        assertFalse(detect(counters, { 0L }, false, {}) { sink ->
            assertTrue(sink.write(byteArrayOf(1, 0), 2))
            assertEquals(1, counters.hits)
            RecordingResult.SinkClosed
        })
        val detector = SyntheticCommandDetector()
        assertFailsWith<IllegalStateException> {
            detect(detector, { 0L }, false, {}) { sink ->
                assertFalse(sink.write(byteArrayOf(1, 0), 2))
                error("release failed")
            }
        }
        assertTrue(detector.closed)
    }

    @Test fun stopInvalidatesPendingAndActiveRequests() {
        val monitor = Monitoring()
        app.capture = monitor
        val machine = app.turnMachine
        for (pending in listOf(true, false)) {
            monitor.arm { token ->
                val worker = MainScope().launch(start = CoroutineStart.LAZY) {
                    monitor.listen(token, { machine }, { true }) {
                        if (pending) monitor.stop()
                        true
                    }
                }
                assertTrue(monitor.attach(token, worker))
                shadowOf(Looper.getMainLooper()).idle()
                if (pending) assertEquals(0, app.recordings) else assertIs<TurnState.InSession>(machine.state.value)
                monitor.stop()
                machine.send(TurnEvent.Wake(token))
                shadowOf(Looper.getMainLooper()).idle()
                assertFalse(machine.state.value is TurnState.InSession)
                assertTrue(worker.isCompleted)
            }
        }
        assertEquals(1, app.recordings)
    }
}
