package com.claha.grillme.interview

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TitledReplyTest {
    @Test
    fun readsATitleHoweverItIsDecorated() {
        val lines = listOf(
            "Title: Garage", "title: \"Garage\"", "**Title:** Garage", "**Title**: Garage", "**Title: Garage**",
            "**Title: \"Garage\"**", "Title: **“Garage”**", "Title: \"**Garage**\"", "_Title:_ 'Garage'", "## Title: Garage",
            "  TITLE :Garage  ", "\n \nTitle: Garage",
        )
        for (line in lines) assertEquals(line, TitledReply("Garage", "Q1 — A: B?\n\nC"), TitledReply.read("$line\n\nQ1 — A: B?\n\nC"))
        assertEquals(TitledReply("Garage", "Summary: A\nB"), TitledReply.read("Title: Garage\r\nSummary: A\r\nB"))
        assertEquals(TitledReply("\"A\" or \"B\"", ""), TitledReply.read("Title: \"A\" or \"B\""))
        assertEquals(TitledReply("The kids' \"new\" room: part 2", ""), TitledReply.read("Title: The kids' \"new\" room: part 2"))
    }

    @Test
    fun aTitleLineWithNothingInItGivesNoTitle() {
        for (line in listOf("Title:", "**Title:**", "Title: \"\"", "Title: **")) {
            assertEquals(line, TitledReply(null, "Q1 — A: B?"), TitledReply.read("$line\n\nQ1 — A: B?"))
        }
    }

    @Test
    fun anyOtherReplyStaysAsItIs() {
        val replies = listOf(
            "", " \n", "NO_MORE_QUESTIONS", "Q1 — Title: What should the book be called?", "1. Title: Which one?",
            "Title of the book: which one?", "Titles: a, b", "Subtitle: a", "Title page or not?",
            "\n Summary: A\r\nTitle: Garage\n", "Q1 — A: B?\n\nTitle: Garage",
        )
        for (reply in replies) assertEquals(TitledReply(null, reply), TitledReply.read(reply))
    }
}
