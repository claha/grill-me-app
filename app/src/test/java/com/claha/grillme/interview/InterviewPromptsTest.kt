package com.claha.grillme.interview

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InterviewPromptsTest {
    private val skill = File("src/main/assets/grilling/SKILL.md").readText()

    @Test
    fun interviewerPromptIsTheSkillVerbatimPlusTheRoundFormat() {
        val prompt = InterviewPrompts(skill).interviewer

        assertTrue(prompt.startsWith(skill))
        val override = prompt.removePrefix(skill)
        assertTrue("Q1 — <short question title>: <question body>" in override)
        assertTrue("Recommended: <your recommended answer>" in override)
        assertTrue("NO_MORE_QUESTIONS" in override)
        assertTrue("voice" in override)
    }

    @Test
    fun theExampleFormatInTheSkillCanBeParsed() {
        val example = skill.substringAfter("```\n").substringBefore("```")
        val reply = RoundParser.parse(example) as RoundReply.Questions

        assertEquals(listOf("<question title>", "<question title>"), reply.questions.map { it.title })
        assertEquals("<your recommended answer>", reply.questions[0].recommended)
    }
}
