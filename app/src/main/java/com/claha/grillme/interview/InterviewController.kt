package com.claha.grillme.interview

import com.claha.grillme.EventLog
import com.claha.grillme.inference.InferenceEngine
import com.claha.grillme.inference.InferenceException
import com.claha.grillme.inference.InferenceRequest
import com.claha.grillme.inference.Speaker
import com.claha.grillme.inference.Tool
import com.claha.grillme.inference.Turn
import com.claha.grillme.session.Answer
import com.claha.grillme.session.Awaiting
import com.claha.grillme.session.Message
import com.claha.grillme.session.Role
import com.claha.grillme.session.Round
import com.claha.grillme.session.Session
import com.claha.grillme.speech.Transcript
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** [scope] must run on the main thread. [save] must move blocking work off it. */
class InterviewController(
    private val scope: CoroutineScope,
    private val engine: () -> InferenceEngine,
    private val prompts: InterviewPrompts,
    private val save: suspend (Session) -> Unit,
    private val log: EventLog,
    private val now: () -> Long = System::currentTimeMillis,
    private val newId: () -> String = { UUID.randomUUID().toString() },
    /** What the interviewer can use in a round, given everything the user has said. Asked for each round. */
    private val tools: (said: List<String>) -> List<Tool> = { emptyList() },
) : Interview {
    private val mutableState = MutableStateFlow(InterviewState())
    override val state: StateFlow<InterviewState> = mutableState.asStateFlow()

    private var request: Job? = null
    /** Changes whenever earlier replies stop being welcome, even if their engine ignores cancellation. */
    private var requestNumber = 0

    private val unsaved = ArrayDeque<Session>()
    private var saving = false

    override fun start() {
        leave()
        val time = now()
        mutableState.value = InterviewState(Session(id = newId(), createdAt = time, updatedAt = time))
    }

    override fun open(session: Session) {
        // The stored copy can be behind what is in memory, for example after a failed save.
        val latest = mutableState.value.session
            ?.takeIf { it.id == session.id && it.updatedAt > session.updatedAt } ?: session
        leave()
        mutableState.value = InterviewState(
            session = latest,
            failure = when (latest.awaiting) {
                Awaiting.Nothing -> null
                Awaiting.Round -> "The interviewer's reply never arrived. Try again to continue."
                Awaiting.Summary -> "The summary was not finished. Try again to get it."
            },
            // Only NO_MORE_QUESTIONS leaves an unfinished conversation without a round or a request.
            noMoreQuestions = latest.messages.isNotEmpty() && !latest.finished &&
                latest.activeRound == null && latest.awaiting == Awaiting.Nothing,
        )
    }

    override fun close() {
        leave()
        mutableState.value = InterviewState()
    }

    override fun submit(transcript: Transcript) {
        val session = idleSession() ?: return
        val raw = transcript.raw.ifBlank { transcript.clean }
        val clean = transcript.clean.ifBlank { raw }
        if (raw.isBlank()) return
        val round = session.activeRound
        if (round != null) {
            answer(session, round, Answer.Spoken(raw, clean))
        } else {
            val message = Message(Role.User, raw, clean, now())
            request(session.copy(messages = session.messages + message, awaiting = Awaiting.Round))
        }
    }

    override fun skipQuestion() {
        val session = idleSession() ?: return
        answer(session, session.activeRound ?: return, Answer.Skipped)
    }

    override fun sendRound() {
        val session = idleSession() ?: return
        sendRound(session, session.activeRound ?: return)
    }

    override fun finish() {
        val session = idleSession() ?: return
        if (session.messages.isEmpty()) return
        val round = session.activeRound
        val answered = round != null && round.answers.any { it is Answer.Spoken }
        val committed = if (answered) session.withSentRound(round) else session.copy(activeRound = null)
        request(committed.copy(awaiting = Awaiting.Summary))
    }

    override fun retry() {
        val session = idleSession() ?: return
        if (session.awaiting != Awaiting.Nothing) request(session)
    }

    /** The open session, unless it is finished or waiting for the model. */
    private fun idleSession(): Session? =
        mutableState.value.takeUnless { it.busy }?.session?.takeUnless { it.finished }

    private fun answer(session: Session, round: Round, answer: Answer) {
        val answers = round.answers.toMutableList().also { it[round.currentIndex] = answer }
        if (round.currentIndex == round.questions.lastIndex) {
            sendRound(session, round.copy(answers = answers))
        } else {
            val next = round.copy(answers = answers, currentIndex = round.currentIndex + 1)
            update(session.copy(activeRound = next))
        }
    }

    private fun sendRound(session: Session, round: Round) {
        request(session.withSentRound(round).copy(awaiting = Awaiting.Round))
    }

    private fun Session.withSentRound(round: Round): Session {
        val time = now()
        return copy(
            messages = messages +
                Message(Role.Interviewer, round.rawReply, at = time) +
                Message(Role.User, round.combined { it.raw }, round.combined { it.clean }, time),
            activeRound = null,
        )
    }

    /** Saves [session] and asks the model for what it is awaiting. */
    private fun request(session: Session) {
        val number = ++requestNumber
        update(session) { it.copy(busy = true, failure = null, noMoreQuestions = false) }
        request = scope.launch {
            val reply = try {
                val engine = engine()
                engine.reply(session.toRequest(number, engine.info.supportsTools))
            } catch (e: Exception) {
                // An engine may give up with a timeout, which is also a CancellationException.
                if (e is CancellationException) ensureActive()
                if (number == requestNumber) fail(session, e)
                return@launch
            }
            if (number == requestNumber) receive(session, reply)
        }
    }

    private fun Session.toRequest(number: Int, canUseTools: Boolean): InferenceRequest {
        val summary = awaiting == Awaiting.Summary
        val turns = mutableListOf<Turn>()
        fun add(speaker: Speaker, text: String) {
            // Some servers reject two turns in a row from the same speaker.
            val previous = turns.lastOrNull()
            if (previous?.speaker == speaker) turns[turns.lastIndex] = Turn(speaker, "${previous.text}\n\n$text")
            else turns += Turn(speaker, text)
        }
        for (message in messages) {
            when (message.role) {
                Role.User -> add(Speaker.User, message.text(cleaned = true))
                Role.Interviewer -> add(Speaker.Assistant, message.raw)
                Role.Summary -> Unit
            }
        }
        if (summary) add(Speaker.User, prompts.summaryRequest)
        val tools = if (summary || !canUseTools) emptyList() else tools(saidByUser())
        val prompt = (if (summary) prompts.summary else prompts.interviewer).trimEnd()
        val dates = prompts.dates(now(), createdAt)
        if (tools.isEmpty()) return InferenceRequest("$prompt\n\n$dates", turns)
        return InferenceRequest("$prompt\n\n${prompts.web}\n\n$dates", turns, tools) { running ->
            if (number == requestNumber) mutableState.value = mutableState.value.copy(lookingUp = running)
        }
    }

    private fun receive(session: Session, reply: String) {
        val (title, text) = TitledReply.read(reply)
        val answered = session.copy(awaiting = Awaiting.Nothing)
        if (session.awaiting == Awaiting.Summary) {
            if (text.isBlank()) return fail(session, emptyReply())
            log.add("Summary received")
            val finished = answered.copy(
                messages = session.messages + Message(Role.Summary, text, at = now()),
                generatedTitle = title ?: session.generatedTitle,
            )
            update(finished) { it.copy(busy = false) }
            return
        }
        when (val parsed = RoundParser.parse(text)) {
            RoundReply.NoMoreQuestions -> {
                log.add("The interviewer has no more questions")
                // Blank rather than null, so that a later round is not taken for the first reply.
                val done = answered.copy(generatedTitle = session.generatedTitle.orEmpty())
                update(done) { it.copy(busy = false, noMoreQuestions = true) }
            }
            is RoundReply.Questions -> {
                if (parsed.questions.isEmpty()) return fail(session, emptyReply())
                log.add("Round received, questions: ${parsed.questions.size}")
                // Interviews from before titles were stored can have rounds but no title.
                val first = session.generatedTitle == null && session.messages.none { it.role == Role.Interviewer }
                val asked = answered.copy(
                    activeRound = Round(text, parsed.questions),
                    generatedTitle = if (first) title.orEmpty() else session.generatedTitle,
                )
                update(asked) { it.copy(busy = false) }
            }
        }
    }

    private fun emptyReply() =
        InferenceException(InferenceException.Kind.BadReply, "The interviewer sent an empty reply. Try again.")

    private fun fail(session: Session, error: Exception) {
        log.add("Request failed: ${(error as? InferenceException)?.kind ?: error.javaClass.simpleName}")
        val message = (error as? InferenceException)?.message ?: "Something went wrong. Try again."
        update(session) { it.copy(busy = false, failure = message) }
    }

    /** Drops the current request and makes a last attempt at a save that failed. */
    private fun leave() {
        requestNumber++
        request?.cancel()
        request = null
        val old = mutableState.value
        if (old.saveFailed) old.session?.let(::persist)
    }

    private fun update(session: Session, change: (InterviewState) -> InterviewState = { it }) {
        val changed = session.copy(updatedAt = maxOf(now(), session.updatedAt))
        mutableState.value = change(mutableState.value).copy(session = changed)
        persist(changed)
    }

    /** Saves in the background, one at a time and in order, so the newest version is always written last. */
    private fun persist(session: Session) {
        unsaved += session
        if (saving) return
        saving = true
        // Outlives the scope: the last answer must be stored even when the screen is going away.
        scope.launch(NonCancellable) {
            while (true) {
                val next = unsaved.removeFirstOrNull() ?: break
                val failed = try {
                    save(next)
                    false
                } catch (e: Exception) {
                    log.add("Saving failed: ${e.javaClass.simpleName}")
                    true
                }
                val current = mutableState.value
                if (current.session?.id == next.id) mutableState.value = current.copy(saveFailed = failed)
            }
            saving = false
        }
    }
}
