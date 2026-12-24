package com.claha.grillme.session

import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionMarkdownTest {
    private val start = 1_766_570_400_000 // 2025-12-24 10:00 UTC

    private fun session(vararg messages: Message, round: Round? = null) =
        Session("id", start, start + 3_600_000, messages.toList(), round)

    private fun user(text: String) = Message(Role.User, "raw $text", text, start)
    private fun interviewer(text: String) = Message(Role.Interviewer, text, at = start)
    private fun summary(text: String) = Message(Role.Summary, text, at = start)
    private fun Session.markdown() = toMarkdown(TimeZone.getTimeZone("UTC"))

    /** The conversation part of an interview that opened with "Hi". */
    private fun conversation(vararg messages: Message) =
        session(user("Hi"), *messages).markdown().substringAfter("**You:** Hi\n\n").trimEnd()

    private fun spoken(text: String) = session(user(text)).markdown().substringAfter("## Conversation\n\n").trimEnd()

    @Test
    fun emptySession() {
        assertEquals(
            """
            # Untitled interview

            - Started: 2025-12-24 10:00
            - Updated: 2025-12-24 11:00
            - Status: In progress

            ## Conversation

            _Nothing has been said yet._

            """.trimIndent(),
            session().markdown(),
        )
    }

    @Test
    fun finishedSession() {
        val markdown = session(
            user("I want to fix the garage."),
            interviewer(
                """
                Q1 — Budget: What can you spend?

                Is it fixed?
                Recommended: Set a limit first.

                Q2 — Time: When do you start?
                Recommended: In spring.
                """.trimIndent(),
            ),
            user("Q1: Budget: What can you spend?\n\nIs it fixed?\nA1: About ten thousand.\nQ2: Time: When do you start?\nA2: (skipped)"),
            interviewer("NO_MORE_QUESTIONS"),
            summary("# Garage\n\nA plan.\n\n## Money\n\n- 10 000"),
        ).markdown()
        assertEquals(
            """
            # I want to fix the garage.

            - Started: 2025-12-24 10:00
            - Updated: 2025-12-24 11:00
            - Status: Finished

            ## Summary

            ### Garage

            A plan.

            #### Money

            - 10 000

            ## Conversation

            **You:** I want to fix the garage.

            ### Round 1

            **1. Budget**

            What can you spend?

            Is it fixed?

            **Recommended:** Set a limit first.

            **You:** About ten thousand.

            **2. Time**

            When do you start?

            **Recommended:** In spring.

            _Skipped._

            _The interviewer had no more questions._

            """.trimIndent(),
            markdown,
        )
    }

    @Test
    fun openRound() {
        val round = Round(
            rawReply = "Good start.\n\nQ1 — Where: Which room?\nRecommended: The big one.\nQ2: When?\nQ3: Who?\nQ4: Why?",
            questions = listOf(Question("Where", "Which room?", "The big one."), Question("", "When?"), Question("", "Who?"), Question("", "Why?")),
            currentIndex = 3,
            answers = listOf(Answer.Spoken("uh the garage", "The garage."), Answer.Skipped, Answer.Spoken("me", ""), Answer.Unanswered),
        )
        assertEquals(
            """
            ## Open round

            Good start.

            **1. Where**

            Which room?

            **Recommended:** The big one.

            **You:** The garage.

            **Question 2**

            When?

            _Skipped._

            **Question 3**

            Who?

            **You:** me

            **Question 4**

            Why?

            _Not answered yet._

            """.trimIndent(),
            session(user("Hi"), round = round).markdown().substringAfter("**You:** Hi\n\n"),
        )
    }

    @Test
    fun readsOtherReplyFormats() {
        val expected = """
            ### Round 1

            **1. Where**

            Which room?

            **Recommended:** The big one.

            **You:** Here.

            **2. When**

            Which day?

            **You:** Now.
        """.trimIndent()
        val answers = user("Q1: Where: Which room?\nA1: Here.\nQ2: When: Which day?\nA2: Now.")
        for (reply in listOf(
            "❓ **Q1** - **Where**: Which room?\n\n➡️ The big one.\n\n---\n\n❓ **Q2** - **When**: Which day?",
            "**Q4 — Where:** Which room?\n**Recommended:** The big one.\n***\n**Q5 — When:** Which day?",
            "1. Where: Which room?\nRecommended answer: The big one.\n2. When: Which day?",
        )) {
            assertEquals(reply, expected, conversation(interviewer(reply), answers))
        }
    }

    @Test
    fun anUnstructuredReplyIsOneQuestion() {
        assertEquals(
            "### Round 1\n\n**Question 1**\n\nTell me more.\n\n**You:** No.",
            conversation(interviewer("Tell me more."), user("Q1: Tell me more.\nA1: No.")),
        )
    }

    @Test
    fun keepsBothTextsWhenTheReplyDoesNotMatchTheAnswers() {
        assertEquals(
            "### Round 1\n\n**Interviewer:** Something else entirely.\n\n" +
                "**Question 1**\n\nWhich room?\n\n**You:** Here.\n\n**Question 2**\n\nWhen?\n\n**You:** Now.",
            conversation(interviewer("Something else entirely."), user("Q1: Which room?\nA1: Here.\nQ2: When?\nA2: Now.")),
        )
    }

    @Test
    fun anInterviewerMessageWithoutAnswersIsKept() {
        assertEquals("**Interviewer:** Go on.\n\n**You:** Sure.", conversation(interviewer("Go on."), user("Sure.")))
        assertEquals("**Interviewer:**\n\n- a\n- b", conversation(interviewer("- a\n- b")))
    }

    @Test
    fun usesRawTextWhenThereIsNoCleanedText() {
        val markdown = session(Message(Role.User, "um hi", clean = " ", at = start)).markdown()
        assertTrue(markdown.contains("**You:** um hi"))
    }

    @Test
    fun speechCannotCreateMarkdown() {
        assertEquals("""**You:** \# not a heading""", spoken("# not a heading"))
        assertEquals("""**You:** \> no quote""", spoken("> no quote"))
        assertEquals("**You:** Hi  \n\\---", spoken("Hi\n---"))
        assertEquals("**You:** Hi  \n\\===", spoken("Hi\n==="))
        assertEquals("""**You:** 2026\. That was a year.""", spoken("2026. That was a year."))
        assertEquals("""**You:** \- one thing""", spoken("- one thing"))
        assertEquals("""**You:** \*\*a\*\* \_b\_ \`c\` \[d\](e) \<f> \\""", spoken("""**a** _b_ `c` [d](e) <f> \"""))
        assertEquals("**You:** \\`\\`\\`  \ncode", spoken("```\n    code"))
        assertEquals("**You:** One.\n\nTwo.", spoken("One.\n\nTwo."))
        assertEquals("# Learn C#", session(user("Learn C#")).markdown().lines().first())
        assertEquals("""# \*Learn\* C \##""", session(user("*Learn* C ##")).markdown().lines().first())
    }

    @Test
    fun dictatedListsStayLists() {
        assertEquals("**You:** Buy:\n\n1. Milk\n2. Eggs\n\nThat is all.", spoken("Buy:\n1. Milk\n2. Eggs\nThat is all."))
        assertEquals("**You:**\n\n- Milk\n- Eggs", spoken("- Milk\n- Eggs"))
    }

    @Test
    fun modelMarkdownStaysInsideItsSection() {
        val markdown = session(user("Hi"), summary("# A\nText\n---\n```\n# code\n")).markdown()
        assertTrue(markdown, markdown.contains("### A\nText\n\n---\n```\n# code\n```\n\n## Conversation"))
        assertFalse(markdown.contains("\n# A"))
    }
}
