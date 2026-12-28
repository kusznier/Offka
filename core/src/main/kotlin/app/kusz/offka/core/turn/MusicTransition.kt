package app.kusz.offka.core.turn

import app.kusz.offka.core.interpret.Command
import app.kusz.offka.core.interpret.MusicAnswer
import app.kusz.offka.core.interpret.bareMusicName
import app.kusz.offka.core.interpret.mentionsMusic
import app.kusz.offka.core.interpret.musicAnswer
import app.kusz.offka.core.port.RecognitionResult

// The part of [transition] that asks whether to play music that a phrase no rule understands mentions.

sealed interface MusicQuestion : Question {
    /** [name] is in the user's own words. */
    data class IsItMusic(val name: String) : MusicQuestion {
        override fun toString() = "IsItMusic"
    }
}

internal val MusicQuestion.text: String
    get() = when (this) {
        is MusicQuestion.IsItMusic -> "Zagrać: $name?"
    }

/** Null unless [heard] is the first phrase of the Session, mentions music with a name, and could be played. */
internal fun askAboutMusic(
    state: TurnState.InSession,
    heard: RecognitionResult.Recognized,
    musicAvailable: Boolean,
): Transition? {
    // Silence before it is no phrase.
    if (state.heard != null || !musicAvailable || !mentionsMusic(heard.text)) return null
    val name = bareMusicName(heard.text) ?: return null
    return ask(state.copy(heard = heard), MusicQuestion.IsItMusic(name))
}

/** [heard] is the answer to [question], which [open] holds. */
internal fun answerMusicQuestion(
    state: TurnState.InSession,
    open: OpenQuestion,
    question: MusicQuestion,
    heard: RecognitionResult.Recognized,
    event: AdapterEvent.RecognitionEnded,
): Transition {
    val answered = state.copy(question = null)
    val name = when (question) {
        is MusicQuestion.IsItMusic -> question.name
    }
    return when (val answer = musicAnswer(heard.text, name)) {
        is MusicAnswer.Perhaps -> {
            val refuses = answer.otherwise == MusicAnswer.No
            guessCall(state, answer.call, heard, event, refuses) ?: withoutMusic(state, open, heard, refuses)
        }
        MusicAnswer.Yes -> carryOut(answered, Command.PlayMusic(name), heard, event)
        is MusicAnswer.Instead -> carryOut(answered, answer.command, heard, event)
        MusicAnswer.No -> withoutMusic(state, open, heard, refuses = true)
        MusicAnswer.Cancel -> say(answered, Answer.NotPlaying, heard)
        MusicAnswer.Unclear -> withoutMusic(state, open, heard, refuses = false)
    }
}

/** What follows an answer that is neither a yes nor a command: another try after a "nie", or else the end. */
internal fun withoutMusic(
    state: TurnState.InSession,
    open: OpenQuestion,
    heard: RecognitionResult.Recognized,
    refuses: Boolean,
): Transition = if (refuses) say(state.copy(question = null), Answer.SayAgain, heard) else askAgain(state, open, heard)
