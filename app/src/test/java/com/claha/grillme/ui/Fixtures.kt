package com.claha.grillme.ui

import com.claha.grillme.interview.InterviewState
import com.claha.grillme.session.Answer
import com.claha.grillme.session.Awaiting
import com.claha.grillme.session.Message
import com.claha.grillme.session.Question
import com.claha.grillme.session.Role
import com.claha.grillme.session.Round
import com.claha.grillme.session.Session
import com.claha.grillme.speech.SpeechModelState
import java.lang.reflect.Proxy

/** Implements an actions interface by noting each call, such as "openSession(a)". */
inline fun <reified T> recordCalls(calls: MutableList<String>): T =
    Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, args ->
        when (method.name) {
            "hashCode" -> calls.hashCode()
            "equals" -> false
            "toString" -> "actions"
            else -> {
                calls += method.name + args.orEmpty().joinToString(prefix = "(", postfix = ")")
                Unit.takeUnless { method.returnType == Void.TYPE }
            }
        }
    } as T

const val OPENING = "So I want to redo the garage before summer. The floor is cracked, there is no light at the " +
    "back, and I keep tripping over the winter tyres. I have about two weekends and I would rather not hire anyone."

const val FIRST_REPLY = """Q1 — Main goal: What should the garage be good for once it is done?
Recommended: A place to work on the bike, with storage along one wall.

Q2 — Floor: Do you want to repair the cracks, or cover the whole floor?
Recommended: Repair the cracks and paint. It fits in one weekend.

Q3 — Budget: How much are you ready to spend?
Recommended: Set a ceiling first, then split it between floor, light and storage."""

const val FIRST_ANSWERS = """Q1: Main goal: What should the garage be good for once it is done?
A1: Mostly the bike, and the tyres need to go up on the wall.
Q2: Floor: Do you want to repair the cracks, or cover the whole floor?
A2: Repair and paint, as you say.
Q3: Budget: How much are you ready to spend?
A3: (skipped)"""

const val SUMMARY = """Summary: You will make the garage a place to work on the bike, in two weekends and without hiring anyone.

Decisions
- Repair the cracks and paint the floor
- Hang the winter tyres on the wall
- Put a **bright** light at the back

Open items
- Set a budget
- Check whether the paint dries below 10 degrees"""

val secondRound = Round(
    rawReply = "",
    questions = listOf(
        Question("Order of work", "Which weekend do you want to give to the floor?", "The first one, so it can dry before anything goes back in."),
        Question("Light", "Is there a socket at the back, or does the light need new wiring?", "A battery light with a motion sensor needs no electrician."),
        Question("Storage", "Where do the tyres go while you paint?"),
    ),
)

val opening = Message(Role.User, "um $OPENING", OPENING, at = 1)

fun session(
    vararg messages: Message,
    round: Round? = null,
    awaiting: Awaiting = Awaiting.Nothing,
) = Session("garage", createdAt = 0, updatedAt = 0, messages.toList(), round, awaiting)

val firstRoundSent = arrayOf(
    opening,
    Message(Role.Interviewer, FIRST_REPLY, at = 2),
    Message(Role.User, FIRST_ANSWERS.replace("Mostly", "Uh mostly"), FIRST_ANSWERS, at = 3),
)

val inRound = session(
    *firstRoundSent,
    round = secondRound.copy(
        currentIndex = 1,
        answers = listOf(
            Answer.Spoken("the first one i guess", "The first one, I guess."),
            Answer.Unanswered,
            Answer.Unanswered,
        ),
    ),
)

val finished = session(*firstRoundSent, Message(Role.Summary, SUMMARY, at = 4))

fun interview(session: Session?, change: InterviewState.() -> InterviewState = { this }) = InterviewUiState(
    interview = InterviewState(session).change(),
    speechModel = SpeechModelState.Ready,
    configured = true,
)
