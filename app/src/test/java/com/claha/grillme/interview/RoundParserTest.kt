package com.claha.grillme.interview

import com.claha.grillme.session.Question
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RoundParserTest {
    private fun questions(reply: String) = (RoundParser.parse(reply.trimIndent()) as RoundReply.Questions).questions

    private fun assertQuestions(reply: String, vararg expected: Question) =
        assertEquals(expected.toList(), questions(reply))

    private fun assertDone(reply: String) =
        assertEquals(RoundReply.NoMoreQuestions, RoundParser.parse(reply.trimIndent()))

    @Test
    fun appFormat() = assertQuestions(
        """
        Q1 — Budget: How much do you want to spend?
        Recommended: Around 2000 euros.

        Q2 — Timing: when should it be done?
        Recommended: Before the winter.
        """,
        Question("Budget", "How much do you want to spend?", "Around 2000 euros."),
        Question("Timing", "when should it be done?", "Before the winter."),
    )

    @Test
    fun skillFormat() = assertQuestions(
        """
        ❓ **Q1** - **Wall colour**: Should the walls be white?

        ➡️ Yes, a warm white.

        ---

        ❓ **Q2** - **Floor**: Do you keep the old floor?

        It has a few scratches.

        ➡ Keep it.
        And sand it.
        """,
        Question("Wall colour", "Should the walls be white?", "Yes, a warm white."),
        Question("Floor", "Do you keep the old floor?\n\nIt has a few scratches.", "Keep it.\nAnd sand it."),
    )

    @Test
    fun theExampleInTheSkill() = assertQuestions(
        """
        ❓ **Q1** - **<question title>**: <question body, might be multiple paragraphs, including multiple choices>

        ➡️ <your recommended answer>

        ---

        ❓ **Q2** - **<question title>**: <question body, might be multiple paragraphs, including multiple choices>

        ➡️ <your recommended answer>
        """,
        Question("<question title>", "<question body, might be multiple paragraphs, including multiple choices>", "<your recommended answer>"),
        Question("<question title>", "<question body, might be multiple paragraphs, including multiple choices>", "<your recommended answer>"),
    )

    @Test
    fun headerVariants() {
        val expected = listOf(Question("Budget", "How much is it?", "A lot."))
        val headers = listOf(
            "Q1: Budget: How much is it?",
            "Q1 - Budget: How much is it?",
            "Q1 – Budget: How much is it?",
            "Q1. Budget: How much is it?",
            "Q1) Budget: How much is it?",
            "q1 — Budget: How much is it?",
            "Question 1: Budget: How much is it?",
            "Question 1 of 3 — Budget: How much is it?",
            "**Q1 — Budget:** How much is it?",
            "**Q1 — Budget**: How much is it?",
            "**Q1 — Budget** How much is it?",
            "**Q1:** **Budget** — How much is it?",
            "**Q1** **Budget**: How much is it?",
            "__Q1__ - __Budget__: How much is it?",
            "**❓ Q1 — Budget:** How much is it?",
            "❓ Q1 Budget: How much is it?",
            "### Q1 — Budget\nHow much is it?",
            "### Q1\n**Budget**: How much is it?",
            "**Q1 — Budget**\n\nHow much is it?",
            "- Q1 — Budget: How much is it?",
            "> Q1 — Budget: How much is it?",
            "Q1 — Budget — How much is it?",
            "Q1 — *Budget*: How much is it?",
            "**Q1 — Budget: How much is it?**",
        )
        for (header in headers) assertEquals(header, expected, questions("$header\nRecommended: A lot."))
    }

    @Test
    fun recommendationVariants() {
        val variants = listOf(
            "Recommended: Yes.", "**Recommended:** Yes.", "**Recommended**: Yes.", "*Recommended:* Yes.",
            "_Recommended: Yes._", "- Recommended: Yes.", "Recommended answer: Yes.", "Recommendation: Yes.",
            "My recommendation: Yes.", "RECOMMENDED: Yes.", "Recommended — Yes.", "➡️ **Recommended:** Yes.",
            "➡️ Yes.", "➡Yes.", "Recommended:\nYes.",
        )
        for (variant in variants) {
            assertEquals(variant, listOf(Question("Tea", "Do you want tea?", "Yes.")), questions("Q1 — Tea: Do you want tea?\n$variant"))
        }
    }

    @Test
    fun recommendationOnTheQuestionLine() = assertQuestions(
        """
        Q1 — Tea: Do you want tea? Recommended: Yes.
        Q2 — Milk: With milk? **Recommended:** No.
        Q3 — Cake: Any cake? ➡️ Always.
        """,
        Question("Tea", "Do you want tea?", "Yes."),
        Question("Milk", "With milk?", "No."),
        Question("Cake", "Any cake?", "Always."),
    )

    @Test
    fun multiLineBodyAndRecommendation() = assertQuestions(
        """
        Q1 — Heating: How do you want to heat the garage?

        It is not insulated today, so this affects the cost.

        - Electric
        - Heat pump

        Recommended: A heat pump.

        It costs more now but less every winter.

        Q2 — Door: Do you need a new door?
        """,
        Question(
            "Heating",
            "How do you want to heat the garage?\n\nIt is not insulated today, so this affects the cost.\n\n- Electric\n- Heat pump",
            "A heat pump.\n\nIt costs more now but less every winter.",
        ),
        Question("Door", "Do you need a new door?"),
    )

    @Test
    fun numberedOptionsStayInTheQuestion() = assertQuestions(
        """
        Q1 — Dinner: What do you feel like?
        1. Pasta
        2. Soup
        3) Something else?
        Recommended: 1. Pasta

        Q2 — Dessert: Do you want any?
        """,
        Question("Dinner", "What do you feel like?\n1. Pasta\n2. Soup\n3) Something else?", "1. Pasta"),
        Question("Dessert", "Do you want any?"),
    )

    @Test
    fun aColonWithoutATitleStaysInTheQuestion() {
        val bodies = listOf(
            "Which do you prefer: red or blue?",
            "What matters most to you here: Speed or price?",
            "You said the budget is tight: is that still true?",
            "When you think about the kitchen, what comes first: looks or function?",
            "Do you want: a big one or a small one?",
            "Does 10:30 work for you?",
            "Is this the right page, https://example.com/a?",
            "So you like it? One more thing: why?",
            "Is it ready?",
        )
        for (body in bodies) assertEquals(body, listOf(Question("", body)), questions("Q1 — $body"))
    }

    @Test
    fun titlesMayStartWithAQuestionWord() = assertQuestions(
        """
        Q1 — Why now: What made you start this week?
        Q2 — Who helps: Do you do this alone?
        """,
        Question("Why now", "What made you start this week?"),
        Question("Who helps", "Do you do this alone?"),
    )

    @Test
    fun aBoldWholeQuestionHasNoTitle() = assertQuestions(
        """
        **Q1 — What colour do you want?**
        Recommended: Blue.
        **Q2 — Do you want: red or blue?**
        """,
        Question("", "What colour do you want?", "Blue."),
        Question("", "Do you want: red or blue?"),
    )

    @Test
    fun aTitleAloneIsTheQuestion() = assertQuestions(
        "Q1 — Wall colour\nRecommended: White.",
        Question("", "Wall colour", "White."),
    )

    @Test
    fun codeFencesPreambleAndClosingRemarkAreDropped() = assertQuestions(
        """
        Great, that helps! Here is the next round. Q1 is the most important one.

        ```text
        Q1 — Size: How big is the room?
        Recommended: Measure it.

        Q2 — Light: Is there a window?
        Recommended: Yes.
        ```

        ---

        Take your time with these!
        """,
        Question("Size", "How big is the room?", "Measure it."),
        Question("Light", "Is there a window?", "Yes."),
    )

    @Test
    fun sentencesAboutQuestionsAreNotHeaders() = assertQuestions(
        """
        Q1 — Budget: What is it?
        Q1 decides the rest.
        Q1–Q2 belong together.
        Q2 — Time: How long?
        """,
        Question("Budget", "What is it?\nQ1 decides the rest.\nQ1–Q2 belong together."),
        Question("Time", "How long?"),
    )

    @Test
    fun anyNumberOfQuestionsAndAnyNumbering() {
        val reply = (7..46).joinToString("\n\n") { "Q$it — Topic $it: What about $it?\nRecommended: $it" }
        val parsed = questions(reply)
        assertEquals(40, parsed.size)
        assertEquals(Question("Topic 46", "What about 46?", "46"), parsed.last())
    }

    @Test
    fun windowsLineEndings() = assertEquals(
        listOf(Question("A", "One?", "Yes."), Question("B", "Two?", "No.")),
        questions("Q1 — A: One?\r\nRecommended: Yes.\r\n\r\nQ2 — B: Two?\r\nRecommended: No.\r\n"),
    )

    @Test
    fun numberedListFallback() = assertQuestions(
        """
        A few questions:

        1. **Budget**: How much can you spend?
           1. Under 1000
           2. Over 1000
           Recommended: Under 1000.
        2. **Timing**

           When do you start?
        3) How long will it take?
        """,
        Question("Budget", "How much can you spend?\n1. Under 1000\n2. Over 1000", "Under 1000."),
        Question("Timing", "When do you start?"),
        Question("", "How long will it take?"),
    )

    @Test
    fun numberedListOfRequests() = assertQuestions(
        "1. Tell me about the budget.\n2. Describe the timeline.",
        Question("", "Tell me about the budget."),
        Question("", "Describe the timeline."),
    )

    @Test
    fun numberedOptionsOrStepsAreOneQuestion() {
        val replies = listOf(
            "Which one do you want?\n1. Red\n2. Blue",
            "Here is the plan:\n1. Paint\n2. Let it dry\n\nDoes that look right?",
        )
        for (reply in replies) assertEquals(listOf(Question("", reply)), questions(reply))
    }

    @Test
    fun wholeReplyFallback() {
        assertQuestions(
            "Interesting.\n\nWhat made **you** think of that?\nRecommended: Curiosity.",
            Question("", "Interesting.\n\nWhat made you think of that?", "Curiosity."),
        )
        assertQuestions("2024 was busy, 2. was calm", Question("", "2024 was busy, 2. was calm"))
    }

    @Test
    fun nothingToAsk() {
        for (reply in listOf("", " \n ", "---", "```\n```")) {
            assertEquals(RoundReply.Questions(emptyList()), RoundParser.parse(reply))
        }
    }

    @Test
    fun noMoreQuestions() {
        assertDone("NO_MORE_QUESTIONS")
        assertDone("\n**NO_MORE_QUESTIONS**.\n")
        assertDone("```\nNO_MORE_QUESTIONS\n```")
        assertDone("no_more_questions")
        assertDone("NO\\_MORE\\_QUESTIONS")
        assertDone("No more questions.")
        assertDone("We have covered everything. NO_MORE_QUESTIONS")
        assertDone("NO_MORE_QUESTIONS\n\nAre you ready for the summary?")
        assertDone("NO_MORE_QUESTIONS\n\nSettled:\n1. Paint it white\n2. Keep the floor")
        assertDone("NO_MORE_QUESTIONS\n\nQ1 — Colour: white\nQ2 — Floor: keep it")
        assertDone("Q1: NO_MORE_QUESTIONS")
    }

    @Test
    fun realQuestionsWinOverNoMoreQuestions() {
        val question = Question("Colour", "Is white fine?", "Yes.")
        assertQuestions("Q1 — Colour: Is white fine?\nRecommended: Yes.\n\nNO_MORE_QUESTIONS", question)
        assertQuestions("NO_MORE_QUESTIONS for the floor.\n\nQ1 — Colour: Is white fine?\nRecommended: Yes.", question)
        assertQuestions(
            "After this I will say NO_MORE_QUESTIONS.\n1. Is white fine?\n2. And the floor?",
            Question("", "Is white fine?"), Question("", "And the floor?"),
        )
        assertTrue(questions("I cannot say NO_MORE_QUESTIONS yet. What colour is it?").single().body.endsWith("What colour is it?"))
    }
}
