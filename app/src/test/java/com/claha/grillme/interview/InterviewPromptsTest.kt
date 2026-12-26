package com.claha.grillme.interview

import java.io.File
import org.junit.Assert.assertEquals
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
        )
        for (rule in rules) assertTrue(rule, rule in text)
    }
}
