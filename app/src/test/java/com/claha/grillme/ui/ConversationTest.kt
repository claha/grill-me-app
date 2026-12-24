package com.claha.grillme.ui

import com.claha.grillme.session.Answer
import com.claha.grillme.session.Message
import com.claha.grillme.session.Question
import com.claha.grillme.session.Role
import com.claha.grillme.ui.ConversationItem.Answered
import com.claha.grillme.ui.ConversationItem.InterviewerText
import com.claha.grillme.ui.ConversationItem.OpenQuestion
import com.claha.grillme.ui.ConversationItem.UserText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationTest {
    @Test
    fun pairsEachQuestionOfASentRoundWithItsAnswer() {
        val items = conversationItems(session(*firstRoundSent), cleaned = true)

        assertEquals(UserText("m0", OPENING), items[0])
        assertEquals(
            Answered(
                "q1-0",
                Question(
                    "Main goal",
                    "What should the garage be good for once it is done?",
                    "A place to work on the bike, with storage along one wall.",
                ),
                "Mostly the bike, and the tyres need to go up on the wall.",
            ),
            items[1],
        )
        assertEquals(null, (items[3] as Answered).answer)
        assertEquals(4, items.size)
    }

    @Test
    fun showsTheOriginalWordsWhenAsked() {
        val items = conversationItems(inRound, cleaned = false)

        assertTrue((items[0] as UserText).text.startsWith("um So I want"))
        assertTrue((items[1] as Answered).answer!!.startsWith("Uh mostly"))
        assertEquals("the first one i guess", (items[4] as Answered).answer)
    }

    @Test
    fun openRoundShowsWhatIsAnsweredAndThenTheCurrentQuestion() {
        val items = conversationItems(inRound, cleaned = true)

        assertEquals(Answered("q3-0", secondRound.questions[0], "The first one, I guess."), items[4])
        assertEquals(OpenQuestion("q3-1", secondRound.questions[1], 2, 3), items[5])
        assertEquals(6, items.size)
    }

    @Test
    fun sendingARoundKeepsItsRowsWhereTheyWere() {
        val round = secondRound.copy(
            rawReply = "Good, that helps.\n\n$FIRST_REPLY",
            currentIndex = 1,
            answers = listOf(Answer.Skipped, Answer.Unanswered, Answer.Unanswered),
        )
        val open = conversationItems(session(opening, round = round), cleaned = true)
        val sent = conversationItems(session(opening, *reply(round.rawReply, FIRST_ANSWERS)), cleaned = true)

        assertEquals(InterviewerText("m1", "Good, that helps."), open[1])
        assertEquals(open.map { it.key }, sent.take(open.size).map { it.key })
    }

    @Test
    fun understandsTheFormatOfTheOriginalSkill() {
        val items = conversationItems(
            session(
                *reply(
                    "❓ **Q1** - **Scope**: Just the floor,\nor everything?\n\n➡️ Everything.\n\n---\n\n" +
                        "❓ **Q2** - **When**: Before May?\n\n➡️ Yes.",
                    "Q1: Scope: Just the floor,\nor everything?\nA1: All of it.\nAnd the door.\nQ2: When: Before May?\nA2: Yes.",
                ),
            ),
            cleaned = true,
        )

        assertEquals(
            listOf(
                Answered("q0-0", Question("Scope", "Just the floor,\nor everything?", "Everything."), "All of it.\nAnd the door."),
                Answered("q0-1", Question("When", "Before May?", "Yes."), "Yes."),
            ),
            items,
        )
    }

    @Test
    fun aReplyWithoutStructureIsOneQuestion() {
        val items = conversationItems(session(*reply("Tell me more?", "Q1: Tell me more?\nA1: Sure.")), cleaned = true)

        assertEquals(listOf(Answered("q0-0", Question("", "Tell me more?"), "Sure.")), items)
    }

    @Test
    fun showsBothMessagesAsTheyAreWhenTheyDoNotMatch() {
        val twoAnswers = "Q1: One?\nA1: Yes.\nQ2: Two?\nA2: No."
        assertEquals(
            listOf(InterviewerText("m0", "Q1 — One: One?"), UserText("m1", twoAnswers)),
            conversationItems(session(*reply("Q1 — One: One?", twoAnswers)), cleaned = true),
        )
        assertEquals(
            listOf(InterviewerText("m0", "Q1 — One: One?"), UserText("m1", "Something else")),
            conversationItems(session(*reply("Q1 — One: One?", "Something else")), cleaned = true),
        )
    }

    @Test
    fun hidesTheMarkerForNoMoreQuestions() {
        assertEquals(
            listOf(UserText("m1", "One more thing.")),
            conversationItems(session(*reply("NO_MORE_QUESTIONS", "One more thing.")), cleaned = true),
        )
    }

    @Test
    fun summaryTextBecomesHeadingsAndLists() {
        assertEquals(
            listOf(
                TextBlock.Paragraph("You paint the floor."),
                TextBlock.Heading("Decisions"),
                TextBlock.Item("•", "Paint", nested = false),
                TextBlock.Item("•", "Grey", nested = true),
                TextBlock.Heading("Open items"),
                TextBlock.Item("1.", "Budget", nested = false),
            ),
            textBlocks("You paint the floor.\n\n**Decisions:**\n- Paint\n  - Grey\n\n## Open items\n1. Budget"),
        )
        assertEquals("a bold and italic 2 * 3 * 4", emphasised("a **bold** and *italic* 2 * 3 * 4").text)
    }

    private fun reply(interviewer: String, user: String) =
        arrayOf(Message(Role.Interviewer, interviewer, at = 1), Message(Role.User, user, user, at = 2))
}
