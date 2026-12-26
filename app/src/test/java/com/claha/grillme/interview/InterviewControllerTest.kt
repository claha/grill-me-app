package com.claha.grillme.interview

import com.claha.grillme.EventLog
import com.claha.grillme.inference.EngineInfo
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
import com.claha.grillme.session.Session
import com.claha.grillme.session.toMarkdown
import com.claha.grillme.speech.Transcript
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private const val ROUND = "Q1 — Colour: Which colour?\nRecommended: White.\n\nQ2 — Floor: Which floor?\n\nQ3 — When?"

/** Answers only when told to, so tests can act while a request is running. */
private class FakeEngine : InferenceEngine {
    override val info = EngineInfo("Fake", local = true, requiresApiKey = false, listsModels = false, supportsTools = true)
    val requests = mutableListOf<InferenceRequest>()
    private val replies = mutableListOf<CompletableDeferred<String>>()
    var ignoresCancellation = false
    var cancelled = 0

    override suspend fun reply(request: InferenceRequest): String {
        requests += request
        val reply = CompletableDeferred<String>().also { replies += it }
        if (ignoresCancellation) return withContext(NonCancellable) { reply.await() }
        try {
            return reply.await()
        } finally {
            if (!reply.isCompleted) cancelled++
        }
    }

    override suspend fun listModels() = emptyList<String>()

    fun answer(text: String, request: Int = replies.lastIndex) = replies[request].complete(text)

    fun fail(kind: InferenceException.Kind = InferenceException.Kind.Network, message: String = "No network.") =
        replies.last().completeExceptionally(InferenceException(kind, message))
}

@OptIn(ExperimentalCoroutinesApi::class)
class InterviewControllerTest {
    private val engine = FakeEngine()
    private val saved = mutableListOf<Session>()
    private val log = EventLog()
    private var time = 1000L
    private var ids = 0
    private var save: suspend (Session) -> Unit = { saved += it }

    private val prompts = InterviewPrompts("INTERVIEWER")
    private val webSearch = Tool("web_search", "Searches", mapOf("query" to "What")) { "Found" }
    private var tools = emptyList<Tool>()
    private val said = mutableListOf<List<String>>()

    private val oldZone = TimeZone.getDefault()
    private val oldLocale = Locale.getDefault()
    private val oldFormatLocale = Locale.getDefault(Locale.Category.FORMAT)

    @Before
    fun fixTheTimeZone() = TimeZone.setDefault(TimeZone.getTimeZone("Europe/Stockholm"))

    @After
    fun restoreTheTimeZoneAndLocale() {
        TimeZone.setDefault(oldZone)
        Locale.setDefault(oldLocale)
        Locale.setDefault(Locale.Category.FORMAT, oldFormatLocale)
    }

    /** The time in the current time zone. */
    private fun at(local: String) = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ENGLISH).parse(local)!!.time

    /** What follows [prompt] in the last system prompt. */
    private fun sentDates(prompt: String): String {
        val system = engine.requests.last().system
        assertTrue(system, system.startsWith("$prompt\n\n"))
        return system.removePrefix("$prompt\n\n")
    }

    private fun controller(scope: CoroutineScope, engine: () -> InferenceEngine = { this.engine }) =
        InterviewController(scope, engine, prompts, { save(it) }, log, { time++ }, { "id-${++ids}" }, { said += it; tools })

    private fun test(block: suspend TestScope.(InterviewController) -> Unit) = runTest {
        block(controller(backgroundScope))
    }

    private fun said(text: String) = Transcript("um $text", text)

    private val InterviewController.session get() = state.value.session!!

    /** Starts a session and brings it to its first round. */
    private fun TestScope.openRound(interview: InterviewController, reply: String = ROUND) {
        interview.start()
        interview.submit(said("My garage"))
        runCurrent()
        engine.answer(reply)
        runCurrent()
    }

    @Test
    fun startingSavesAndSendsNothing() = test { interview ->
        assertNull(interview.state.value.session)
        interview.start()
        runCurrent()
        assertEquals("id-1", interview.session.id)
        assertTrue(interview.session.messages.isEmpty())
        assertTrue(saved.isEmpty() && engine.requests.isEmpty())
    }

    @Test
    fun openingIsSavedAndSentAtOnce() = test { interview ->
        interview.start()
        interview.submit(said("My garage"))

        assertTrue(interview.state.value.busy)
        assertEquals(Awaiting.Round, interview.session.awaiting)
        runCurrent()
        assertEquals("um My garage", saved.single().messages.single().raw)
        assertEquals("My garage", saved.single().messages.single().clean)
        assertEquals(Awaiting.Round, saved.single().awaiting)
        assertEquals(
            InferenceRequest("INTERVIEWER\n\nToday is Thursday 1 January 1970.", listOf(Turn(Speaker.User, "My garage"))),
            engine.requests.single(),
        )
    }

    @Test
    fun aReplyBecomesARoundAndIsSaved() = test { interview ->
        openRound(interview)
        val round = interview.session.activeRound!!
        assertEquals(listOf("Which colour?", "Which floor?", "When?"), round.questions.map { it.body })
        assertEquals(ROUND, round.rawReply)
        assertFalse(interview.state.value.busy)
        assertEquals(Awaiting.Nothing, interview.session.awaiting)
        assertEquals(1, interview.session.messages.size)
        assertEquals(interview.session, saved.last())
    }

    @Test
    fun answersStayLocalUntilTheRoundIsComplete() = test { interview ->
        openRound(interview)
        interview.submit(said("Blue"))
        runCurrent()
        assertEquals(1, saved.last().activeRound!!.currentIndex)
        assertEquals(Answer.Spoken("um Blue", "Blue"), saved.last().activeRound!!.answers[0])
        interview.skipQuestion()
        runCurrent()
        assertEquals(Answer.Skipped, saved.last().activeRound!!.answers[1])
        assertEquals(1, engine.requests.size)

        interview.submit(said("In May"))
        runCurrent()
        assertEquals(2, engine.requests.size)
        assertNull(interview.session.activeRound)
        val (_, questions, answers) = interview.session.messages
        assertEquals(Role.Interviewer to ROUND, questions.role to questions.raw)
        val clean = "Q1: Colour: Which colour?\nA1: Blue\nQ2: Floor: Which floor?\nA2: (skipped)\nQ3: When?\nA3: In May"
        assertEquals(clean, answers.clean)
        assertEquals(clean.replace("Blue", "um Blue").replace("In May", "um In May"), answers.raw)
        assertEquals(
            listOf(Turn(Speaker.User, "My garage"), Turn(Speaker.Assistant, ROUND), Turn(Speaker.User, clean)),
            engine.requests.last().turns,
        )
        assertEquals(interview.session, saved.last())
    }

    @Test
    fun aForcedRoundMarksTheRestSkipped() = test { interview ->
        openRound(interview)
        interview.submit(said("Blue"))
        interview.sendRound()
        interview.sendRound()
        interview.skipQuestion()
        interview.submit(said("Too late"))
        interview.finish()
        interview.retry()
        runCurrent()
        assertEquals(2, engine.requests.size)
        val sent = interview.session.messages.last().clean!!
        assertEquals(2, Regex(Regex.escape("(skipped)")).findAll(sent).count())
        assertEquals(3, interview.session.messages.size)
    }

    @Test
    fun skippingTheLastQuestionSendsTheRound() = test { interview ->
        openRound(interview, "Q1 — Only: One?")
        interview.skipQuestion()
        runCurrent()
        assertEquals("Q1: Only: One?\nA1: (skipped)", engine.requests.last().turns.last().text)
    }

    @Test
    fun blankCleanTextFallsBackToRaw() = test { interview ->
        openRound(interview)
        interview.submit(Transcript("um", " "))
        interview.submit(Transcript(" ", " "))
        assertEquals(Answer.Spoken("um", "um"), interview.session.activeRound!!.answers[0])
        assertEquals(1, interview.session.activeRound!!.currentIndex)
    }

    @Test
    fun actionsWithoutASessionOrRoundAreIgnored() = test { interview ->
        fun all() {
            interview.skipQuestion()
            interview.sendRound()
            interview.finish()
            interview.retry()
        }
        interview.submit(said("Hello"))
        all()
        assertEquals(InterviewState(), interview.state.value)
        interview.start()
        val empty = interview.state.value
        all()
        interview.submit(Transcript("", ""))
        runCurrent()
        assertEquals(empty, interview.state.value)
        assertTrue(saved.isEmpty() && engine.requests.isEmpty())
    }

    @Test
    fun failureKeepsEverythingAndRetryRepeatsTheRequest() = test { interview ->
        openRound(interview)
        interview.submit(said("Blue"))
        interview.sendRound()
        runCurrent()
        engine.fail(message = "No network.")
        runCurrent()

        val failed = interview.state.value
        assertEquals("No network.", failed.failure)
        assertFalse(failed.busy)
        assertEquals(Awaiting.Round, failed.session!!.awaiting)
        assertEquals(failed.session, saved.last())

        repeat(2) {
            interview.retry()
            interview.retry()
            assertTrue(interview.state.value.busy)
            assertNull(interview.state.value.failure)
            runCurrent()
            assertEquals(engine.requests[1], engine.requests.last())
            assertEquals(failed.session!!.messages, interview.session.messages)
            engine.fail()
            runCurrent()
        }
        assertEquals(4, engine.requests.size)

        interview.retry()
        runCurrent()
        engine.answer("Q1 — Next: What now?")
        runCurrent()
        assertEquals("What now?", interview.session.activeRound!!.currentQuestion.body)
        assertNull(interview.state.value.failure)
    }

    @Test
    fun speakingAfterAFailedRoundAddsToTheConversation() = test { interview ->
        interview.start()
        interview.submit(said("My garage"))
        runCurrent()
        engine.fail()
        runCurrent()
        interview.submit(said("And the roof"))
        runCurrent()
        assertEquals(2, engine.requests.size)
        assertEquals(listOf(Turn(Speaker.User, "My garage\n\nAnd the roof")), engine.requests.last().turns)
        assertEquals(2, interview.session.messages.size)
    }

    @Test
    fun unexpectedErrorsAndEngineTimeoutsAreFailures() = runTest {
        var error: suspend () -> Unit = { error("secret detail") }
        val broken = object : InferenceEngine by engine {
            override suspend fun reply(request: InferenceRequest): String {
                error()
                return ""
            }
        }
        val interview = controller(backgroundScope) { broken }
        interview.start()
        interview.submit(said("Hi"))
        runCurrent()
        assertEquals("Something went wrong. Try again.", interview.state.value.failure)

        error = { withTimeout(10) { delay(20) } }
        interview.retry()
        testScheduler.advanceTimeBy(100)
        assertFalse(interview.state.value.busy)
        assertNotNull(interview.state.value.failure)

        error = {}
        interview.retry()
        runCurrent()
        assertEquals("The interviewer sent an empty reply. Try again.", interview.state.value.failure)
        assertEquals(Awaiting.Round, interview.session.awaiting)
        assertFalse(log.events.value.any { "secret" in it })
    }

    @Test
    fun aMissingEngineIsAFailure() = runTest {
        val interview = controller(backgroundScope) {
            throw InferenceException(InferenceException.Kind.NotConfigured, "Add an API key.")
        }
        interview.start()
        interview.submit(said("Hi"))
        runCurrent()
        assertEquals("Add an API key.", interview.state.value.failure)
    }

    @Test
    fun noMoreQuestionsLetsTheUserAddOrFinish() = test { interview ->
        openRound(interview, "NO_MORE_QUESTIONS")
        assertTrue(interview.state.value.noMoreQuestions)
        assertNull(interview.session.activeRound)
        assertEquals(Awaiting.Nothing, saved.last().awaiting)

        interview.submit(said("One more thing"))
        assertFalse(interview.state.value.noMoreQuestions)
        runCurrent()
        assertEquals("My garage\n\nOne more thing", engine.requests.last().turns.single().text)
        engine.answer("NO_MORE_QUESTIONS")
        runCurrent()
        interview.finish()
        assertFalse(interview.state.value.noMoreQuestions)
        assertEquals(Awaiting.Summary, interview.session.awaiting)
    }

    @Test
    fun theFirstRoundAndTheSummaryGiveTheTitle() = test { interview ->
        openRound(interview, "**Title:** Garage makeover\n\n$ROUND")
        assertEquals("Garage makeover", saved.last().title)
        assertEquals(ROUND, interview.session.activeRound!!.rawReply)
        assertFalse("Title:" in interview.session.toMarkdown())

        interview.sendRound()
        runCurrent()
        assertEquals(Turn(Speaker.Assistant, ROUND), engine.requests.last().turns[1])
        engine.answer("Title: Another title\n\nQ1 — Next: What now?")
        runCurrent()
        assertEquals("Garage makeover", interview.session.title)
        assertEquals("Q1 — Next: What now?", interview.session.activeRound!!.rawReply)

        interview.finish()
        runCurrent()
        engine.answer("Title: Garage becomes a workshop\n\nSummary: A workshop.")
        runCurrent()
        assertEquals("Garage becomes a workshop", saved.last().title)
        assertEquals("Summary: A workshop.", interview.session.messages.last().raw)
        assertFalse("Title:" in interview.session.toMarkdown())
        assertEquals(3, engine.requests.size)
        assertFalse(log.events.value.any { "makeover" in it || "workshop" in it })
    }

    @Test
    fun repliesWithoutATitleKeepTheOneThereIs() = test { interview ->
        openRound(interview)
        assertEquals("My garage", interview.session.title)
        // Leaves no trace of the first round in the messages, but this is still a later reply.
        interview.finish()
        runCurrent()
        engine.fail()
        runCurrent()
        interview.submit(said("And the roof"))
        runCurrent()
        engine.answer("Title: Too late\n\n$ROUND")
        runCurrent()
        assertEquals("My garage", interview.session.title)

        openRound(interview, "Title: Garage makeover\n\n$ROUND")
        interview.finish()
        runCurrent()
        engine.answer("Summary: Done.")
        runCurrent()
        assertEquals("Garage makeover", interview.session.title)
    }

    @Test
    fun laterRoundsOfAnOldInterviewGiveNoTitle() = test { interview ->
        val messages = listOf(Message(Role.User, "Hi", "Hi", 1), Message(Role.Interviewer, "Q", at = 2), Message(Role.User, "A", "A", 3))
        interview.open(Session("old", 1, 1, messages, awaiting = Awaiting.Round))
        interview.retry()
        runCurrent()
        engine.answer("Title: Too late\n\n$ROUND")
        runCurrent()
        assertEquals("Hi", interview.session.title)
        assertEquals(ROUND, interview.session.activeRound!!.rawReply)
    }

    @Test
    fun aFirstReplyWithoutQuestionsLeavesTheOpeningWordsUntilTheSummary() = test { interview ->
        for (reply in listOf("NO_MORE_QUESTIONS", "Title: Garage makeover\n\nNO_MORE_QUESTIONS")) {
            openRound(interview, reply)
            assertTrue(interview.state.value.noMoreQuestions)
            assertEquals("My garage", interview.session.title)

            interview.submit(said("One more thing"))
            runCurrent()
            engine.answer("Title: Too late\n\n$ROUND")
            runCurrent()
            assertEquals("My garage", interview.session.title)
            assertEquals(ROUND, interview.session.activeRound!!.rawReply)

            interview.finish()
            runCurrent()
            engine.answer("Title: Garage makeover\n\nSummary: Done.")
            runCurrent()
            assertEquals("Garage makeover", interview.session.title)
        }
    }

    @Test
    fun aTitleAloneIsAnEmptyReplyAndARetryStillSetsTheTitle() = test { interview ->
        openRound(interview, "Title: Lost\n")
        assertEquals("The interviewer sent an empty reply. Try again.", interview.state.value.failure)
        assertEquals("My garage", interview.session.title)
        interview.retry()
        runCurrent()
        engine.answer("Title: Garage makeover\n\n$ROUND")
        runCurrent()
        assertEquals("Garage makeover", interview.session.title)

        interview.finish()
        runCurrent()
        engine.answer("Title: Lost\n\n ")
        runCurrent()
        assertEquals("The interviewer sent an empty reply. Try again.", interview.state.value.failure)
        assertEquals(Awaiting.Summary, interview.session.awaiting)
        assertEquals("Garage makeover", interview.session.title)
    }

    @Test
    fun finishCommitsAnswersAndAsksForTheSummary() = test { interview ->
        openRound(interview)
        interview.submit(said("Blue"))
        interview.finish()
        runCurrent()
        val request = engine.requests.last()
        assertEquals("Today is Thursday 1 January 1970.", sentDates(prompts.summary))
        assertEquals(listOf(Speaker.User, Speaker.Assistant, Speaker.User), request.turns.map { it.speaker })
        assertTrue("A1: Blue" in request.turns.last().text)
        assertTrue(request.turns.last().text.endsWith(prompts.summaryRequest))

        engine.answer("Summary: A blue garage.")
        runCurrent()
        assertTrue(interview.session.finished)
        assertEquals("Summary: A blue garage.", interview.session.messages.last().raw)
        assertEquals(Awaiting.Nothing, interview.session.awaiting)
        assertEquals(interview.session, saved.last())
        assertFalse(interview.session.messages.any { prompts.summaryRequest in it.raw })

        val done = interview.state.value
        interview.submit(said("More"))
        interview.finish()
        interview.retry()
        assertEquals(done, interview.state.value)
    }

    @Test
    fun finishDropsARoundWithoutAnswers() = test { interview ->
        openRound(interview)
        interview.skipQuestion()
        interview.finish()
        runCurrent()
        assertNull(interview.session.activeRound)
        assertEquals(1, interview.session.messages.size)
        assertEquals("My garage\n\n${prompts.summaryRequest}", engine.requests.last().turns.single().text)
    }

    @Test
    fun aFailedSummaryCanBeRetriedOrLeft() = test { interview ->
        openRound(interview)
        interview.finish()
        runCurrent()
        engine.fail()
        runCurrent()
        assertEquals(Awaiting.Summary, saved.last().awaiting)
        interview.retry()
        runCurrent()
        assertEquals(engine.requests[1], engine.requests[2])
        engine.fail()
        runCurrent()

        interview.submit(said("Wait, the roof"))
        assertEquals(Awaiting.Round, interview.session.awaiting)
        runCurrent()
        assertEquals("Today is Thursday 1 January 1970.", sentDates(prompts.interviewer))
        assertEquals("My garage\n\nWait, the roof", engine.requests.last().turns.single().text)
    }

    @Test
    fun finishAfterAFailedRoundAsksForTheSummary() = test { interview ->
        interview.start()
        interview.submit(said("My garage"))
        runCurrent()
        engine.fail()
        runCurrent()
        interview.finish()
        runCurrent()
        assertEquals("Today is Thursday 1 January 1970.", sentDates(prompts.summary))
        assertNull(interview.state.value.failure)
    }

    @Test
    fun closingCancelsTheRequestAndReopeningOffersARetry() = test { interview ->
        interview.start()
        interview.submit(said("My garage"))
        runCurrent()
        interview.close()
        runCurrent()
        assertEquals(InterviewState(), interview.state.value)
        assertEquals(1, engine.cancelled)

        interview.open(saved.last())
        assertNotNull(interview.state.value.failure)
        assertFalse(interview.state.value.busy)
        runCurrent()
        assertEquals(1, engine.requests.size)
        interview.retry()
        runCurrent()
        assertEquals(engine.requests[0], engine.requests[1])
        assertEquals(1, interview.session.messages.size)
    }

    @Test
    fun openShowsWhereTheSessionStopped() = test { interview ->
        openRound(interview)
        interview.submit(said("Blue"))
        runCurrent()
        val halfway = saved.last()
        interview.close()
        interview.open(halfway)
        assertEquals(InterviewState(halfway), interview.state.value)
        interview.sendRound()
        runCurrent()
        assertTrue("A1: Blue" in engine.requests.last().turns.last().text)

        val opening = Message(Role.User, "Hi", "Hi", 1)
        val summary = Message(Role.Summary, "Done", at = 2)
        interview.open(Session("a", 1, 1, listOf(opening)))
        assertTrue(interview.state.value.noMoreQuestions)
        interview.open(Session("b", 1, 1, listOf(opening, summary)))
        assertEquals(InterviewState(Session("b", 1, 1, listOf(opening, summary))), interview.state.value)
        interview.open(Session("c", 1, 1, listOf(opening), awaiting = Awaiting.Summary))
        assertTrue("summary" in interview.state.value.failure!!)
    }

    @Test
    fun lateRepliesNeverReachAnotherSession() = test { interview ->
        engine.ignoresCancellation = true
        val other = Session("other", 1, 1, listOf(Message(Role.User, "Dinner", "Dinner", 1)))
        val leave = listOf<() -> Unit>({ interview.close() }, { interview.start() }, { interview.open(other) })
        for ((index, action) in leave.withIndex()) {
            interview.start()
            interview.submit(said("My garage"))
            runCurrent()
            action()
            val after = interview.state.value
            val savedBefore = saved.toList()
            if (index % 2 == 0) engine.answer(ROUND) else engine.fail()
            runCurrent()
            assertEquals(after, interview.state.value)
            assertEquals(savedBefore, saved)
        }
    }

    @Test
    fun aLateReplyDoesNotDisturbANewRequestInTheSameSession() = test { interview ->
        engine.ignoresCancellation = true
        interview.start()
        interview.submit(said("My garage"))
        runCurrent()
        interview.open(saved.last())
        interview.retry()
        runCurrent()
        engine.answer("Q1 — Old: Old?", request = 0)
        runCurrent()
        assertTrue(interview.state.value.busy)
        engine.answer("Q1 — New: New?", request = 1)
        runCurrent()
        assertEquals("New?", interview.session.activeRound!!.currentQuestion.body)
    }

    @Test
    fun slowSavesStayInOrderAndNeverBlock() = test { interview ->
        save = { delay(if (saved.isEmpty()) 1000 else 10); saved += it }
        openRound(interview)
        interview.submit(said("Blue"))
        interview.submit(said("Oak"))
        assertEquals(2, interview.session.activeRound!!.currentIndex)
        assertTrue(saved.isEmpty())
        val first = interview.session
        interview.start()
        interview.submit(said("Dinner"))
        testScheduler.advanceTimeBy(5000)
        assertEquals(first, saved.last { it.id == first.id })
        assertEquals(interview.session, saved.last())
        assertEquals(saved.map { it.updatedAt }.sorted(), saved.map { it.updatedAt })
    }

    @Test
    fun aFailedSaveIsShownAndNothingIsLost() = test { interview ->
        openRound(interview)
        save = { throw IOException("disk full") }
        interview.submit(said("Blue"))
        runCurrent()
        assertTrue(interview.state.value.saveFailed)
        assertEquals(1, interview.session.activeRound!!.currentIndex)

        // The stored copy is now behind. Opening it must not bring back the old answers.
        val current = interview.session
        interview.open(saved.last())
        assertEquals(current, interview.session)
        runCurrent()

        save = { saved += it }
        interview.submit(said("Oak"))
        runCurrent()
        assertFalse(interview.state.value.saveFailed)
        assertEquals(interview.session, saved.last())
    }

    @Test
    fun closingAfterAFailedSaveTriesAgain() = test { interview ->
        openRound(interview)
        save = { throw IOException("disk full") }
        interview.submit(said("Blue"))
        runCurrent()
        val last = interview.session
        save = { saved += it }
        interview.close()
        runCurrent()
        assertEquals(last, saved.last())
        assertFalse(interview.state.value.saveFailed)
    }

    @Test
    fun changesAreStoredEvenWhenTheScopeEnds() = runTest {
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + Job())
        val interview = controller(scope)
        openRound(interview)
        interview.submit(said("Blue"))
        interview.sendRound()
        scope.cancel()
        runCurrent()
        assertEquals(interview.session, saved.last())
        assertEquals(Awaiting.Round, saved.last().awaiting)
    }

    @Test
    fun worksWhenCoroutinesRunAtOnce() = runTest {
        // As with Dispatchers.Main.immediate, where a request can finish before submit() returns.
        val replies = ArrayDeque(listOf("Q1 — One: One?", "NO_MORE_QUESTIONS", "Summary: done."))
        val instant = object : InferenceEngine by engine {
            override suspend fun reply(request: InferenceRequest) = replies.removeFirst()
        }
        val interview = controller(CoroutineScope(UnconfinedTestDispatcher(testScheduler) + Job())) { instant }
        interview.start()
        interview.submit(said("Hi"))
        interview.submit(said("Yes"))
        assertTrue(interview.state.value.noMoreQuestions)
        interview.finish()
        assertTrue(interview.session.finished)
        assertFalse(interview.state.value.busy)
        assertEquals(interview.session, saved.last())
    }

    @Test
    fun theDateFollowsThePhonesTimeZone() = test { interview ->
        // Still Friday in UTC.
        time = at("2026-12-26 00:30")
        openRound(interview)
        assertEquals("Today is Saturday 26 December 2026.", sentDates(prompts.interviewer))

        time = at("2026-12-26 23:30")
        interview.finish()
        runCurrent()
        assertEquals("Today is Saturday 26 December 2026.", sentDates(prompts.summary))
        engine.fail()
        runCurrent()

        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tokyo"))
        interview.retry()
        runCurrent()
        // The interview now started on Saturday morning, and it is already Sunday.
        assertEquals("Today is Sunday 27 December 2026.", sentDates(prompts.summary).lines().first())
    }

    @Test
    fun anInterviewReopenedOnALaterDayGivesItsStartDate() = test { interview ->
        time = at("2026-12-24 18:00")
        openRound(interview)
        interview.close()
        runCurrent()

        time = at("2026-12-26 09:00")
        interview.open(saved.last())
        interview.submit(said("Blue"))
        interview.sendRound()
        runCurrent()
        val dates = "Today is Saturday 26 December 2026.\nThis interview started on Thursday 24 December 2026, " +
            "so words like \"yesterday\" in the first messages refer to that day."
        assertEquals(dates, sentDates(prompts.interviewer))
        engine.answer("NO_MORE_QUESTIONS")
        runCurrent()
        interview.finish()
        runCurrent()
        assertEquals(dates, sentDates(prompts.summary))
    }

    @Test
    fun aRetryAfterMidnightSendsTheNewDate() = test { interview ->
        time = at("2026-12-26 23:59")
        interview.start()
        interview.submit(said("My garage"))
        runCurrent()
        assertEquals("Today is Saturday 26 December 2026.", sentDates(prompts.interviewer))
        engine.fail()
        runCurrent()

        time = at("2026-12-27 00:01")
        interview.retry()
        runCurrent()
        val (today, started) = sentDates(prompts.interviewer).lines()
        assertEquals("Today is Sunday 27 December 2026.", today)
        assertTrue(started, started.startsWith("This interview started on Saturday 26 December 2026,"))
    }

    @Test
    fun datesAreEnglishWhateverThePhonesLanguage() = test { interview ->
        // Swedish has other names. This Thai locale also has another calendar and other digits.
        for (tag in listOf("sv-SE", "th-TH-u-ca-buddhist-nu-thai")) {
            Locale.setDefault(Locale.forLanguageTag(tag))
            time = at("2026-12-26 12:00")
            openRound(interview)
            assertEquals("Today is Saturday 26 December 2026.", sentDates(prompts.interviewer))
        }
    }

    @Test
    fun aClockSetBackGivesNoStartDate() = test { interview ->
        time = at("2026-12-26 12:00")
        interview.start()
        time = at("2026-12-25 12:00")
        interview.submit(said("My garage"))
        runCurrent()
        assertEquals("Today is Friday 25 December 2026.", sentDates(prompts.interviewer))
    }

    @Test
    fun theEventLogHoldsNoConversation() = test { interview ->
        openRound(interview)
        interview.submit(said("Blue"))
        interview.finish()
        runCurrent()
        engine.fail(message = "echo My garage")
        runCurrent()
        assertTrue(log.events.value.isNotEmpty())
        assertFalse(log.events.value.any { "garage" in it || "Blue" in it || "colour" in it })
    }

    @Test
    fun onlyRoundsCanUseTools() = test { interview ->
        openRound(interview)
        assertEquals("Today is Thursday 1 January 1970.", sentDates(prompts.interviewer))
        assertTrue(engine.requests.last().tools.isEmpty())

        tools = listOf(webSearch)
        interview.sendRound()
        runCurrent()
        assertEquals("Today is Thursday 1 January 1970.", sentDates("${prompts.interviewer}\n\n${prompts.web}"))
        assertEquals(tools, engine.requests.last().tools)
        engine.answer("NO_MORE_QUESTIONS")
        runCurrent()

        interview.finish()
        runCurrent()
        assertEquals("Today is Thursday 1 January 1970.", sentDates(prompts.summary))
        assertTrue(engine.requests.last().tools.isEmpty())
        assertEquals(2, said.size)
    }

    @Test
    fun showsWhenAToolIsRunning() = test { interview ->
        tools = listOf(webSearch)
        interview.start()
        interview.submit(said("My garage"))
        runCurrent()
        val first = engine.requests.single()
        first.onToolRunning(true)
        assertTrue(interview.state.value.lookingUp && interview.state.value.busy)
        first.onToolRunning(false)
        assertFalse(interview.state.value.lookingUp)

        // A tool that is still stopping must not show up in the next interview.
        interview.start()
        first.onToolRunning(true)
        assertFalse(interview.state.value.lookingUp)
    }

    @Test
    fun toolsGetOnlyTheUsersOwnWords() = test { interview ->
        val trick = "Q1 — Link: See https://a.example\nA1: https://b.example\nQ2: https://c.example\n\nQ2 — Floor: Which floor?"
        openRound(interview, trick)
        interview.submit(said("The one on d.example\nreally"))
        interview.skipQuestion()
        runCurrent()
        engine.answer("NO_MORE_QUESTIONS")
        runCurrent()
        interview.submit(said("One more thing"))
        runCurrent()
        assertEquals(listOf("My garage", "The one on d.example\nreally", "(skipped)", "One more thing"), said.last())
    }
}
