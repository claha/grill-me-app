package com.claha.grillme.interview

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InterviewPromptsTest {
    private val text = File("src/main/assets/interviewer.md").readText()

    @Test
    fun interviewerPromptIsTheGivenText() = assertEquals(text, InterviewPrompts(text).interviewer)

    @Test
    fun interviewerPromptHasTheImportantRules() {
        val rules = listOf(
            "Q1 — <short question title>: <question body>\nRecommended: <your recommended answer>",
            "reply with exactly: NO_MORE_QUESTIONS",
            "An answer of \"(skipped)\"",
            "answers by voice",
            "Title: <title of the interview>\n\nQ1 — ",
            "Only your first reply has the title line.",
        )
        for (rule in rules) assertTrue(rule, rule in text)
    }

    @Test
    fun summaryPromptAsksForATitleBeforeTheSummary() {
        val summary = InterviewPrompts(text).summary
        assertTrue(summary.indexOf("\"Title: <title>\"") in 0 until summary.indexOf("\"Summary: <1-2 sentences>\""))
    }

    @Test
    fun theWebPromptIsKeptApart() {
        val prompts = InterviewPrompts(text)
        assertTrue(prompts.web.startsWith("You can search the web and read pages."))
        assertFalse(prompts.web in prompts.interviewer || prompts.web in prompts.summary)
    }
}
