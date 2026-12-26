package com.claha.grillme.interview

import com.claha.grillme.session.Session
import com.claha.grillme.speech.Transcript
import kotlinx.coroutines.flow.StateFlow

/**
 * The interview itself: opening, rounds and summary. Knows nothing about audio, HTTP or UI.
 *
 * Call everything from the main thread. Actions that make no sense in the current state are ignored.
 */
interface Interview {
    val state: StateFlow<InterviewState>

    /** Starts an empty session. Nothing is saved or sent until something has been said. */
    fun start()

    /** Continues or shows a saved session. An interrupted request appears as a failure that can be retried. */
    fun open(session: Session)

    /** Leaves the session. It stays saved; a request in progress is cancelled and can be retried later. */
    fun close()

    /**
     * Commits spoken text: in a round it answers the current question and moves on, otherwise it is
     * sent at once. The round is sent when its last question is answered or skipped.
     */
    fun submit(transcript: Transcript)

    fun skipQuestion()

    /** Sends the round now. Unanswered questions count as skipped. */
    fun sendRound()

    /** Commits any answers in the open round, then asks for the final summary. */
    fun finish()

    /** Repeats the request that failed. */
    fun retry()
}

data class InterviewState(
    val session: Session? = null,
    /** True while waiting for the model. What it is waiting for is in [Session.awaiting]. */
    val busy: Boolean = false,
    /** While [busy]: the interviewer is using a tool, such as a web search. */
    val lookingUp: Boolean = false,
    /** Why the last request failed, for the user. The session keeps its [Session.awaiting]. */
    val failure: String? = null,
    /** The interviewer has nothing more to ask. The user can add something or finish. */
    val noMoreQuestions: Boolean = false,
    /** The latest change could not be written to storage. */
    val saveFailed: Boolean = false,
)
