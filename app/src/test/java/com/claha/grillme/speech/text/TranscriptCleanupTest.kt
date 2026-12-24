package com.claha.grillme.speech.text

import org.junit.Assert.assertEquals
import org.junit.Test

class TranscriptCleanupTest {
    private fun check(raw: String, clean: String) = assertEquals(clean, TranscriptCleanup.clean(raw))

    @Test
    fun removesFillers() {
        check("Um, so I went to, uh, the store.", "So I went to the store.")
        check("It was, you know, a long day.", "It was a long day.")
        check("I I think we we need a new plan.", "I think we need a new plan.")
    }

    @Test
    fun appliesSelfCorrections() {
        check("Let's meet on Monday, no wait, Tuesday.", "Let's meet on Tuesday.")
        check("Order twenty chairs. Scratch that, order thirty chairs.", "Order thirty chairs.")
        check("We need three, scratch that, four people.", "We need four people.")
        check("Ask Jordan, actually ask Sam.", "Ask Sam.")
    }

    @Test
    fun keepsOrdinaryUsesOfCorrectionWords() {
        check("I actually like it.", "I actually like it.")
        check("There is no wait at the door.", "There is no wait at the door.")
    }

    @Test
    fun writesSpokenPunctuation() {
        check("Is that right question mark", "Is that right?")
        check("Hello comma how are you question mark", "Hello, how are you?")
        check("The trial period was too short.", "The trial period was too short.")
        check("send it to john at the rate gmail dot com", "Send it to john@gmail.com.")
    }

    @Test
    fun writesLists() {
        check("First, paint the wall. Second, fix the door. Third, clean up.", "1. Paint the wall.\n2. Fix the door.\n3. Clean up.")
        check("This week. Number one, buy paint. Number two, call the plumber.", "This week.\n1. Buy paint.\n2. Call the plumber.")
        check("I came first and she came second.", "I came first and she came second.")
        check("That was today. New line Tomorrow is another day.", "That was today.\nTomorrow is another day.")
    }

    @Test
    fun fixesCasingSpacingAndTheFinalPeriod() {
        check("  i think i'm gonna   go home . then i sleep", "I think I'm going to go home. Then I sleep.")
        check("Testing one two three", "Testing 1, 2, 3.")
    }

    @Test
    fun fallsBackToRaw() {
        check("", "")
        check("Um.", "Um.")
        assertEquals(" raw ", TranscriptCleanup.cleanOrRaw(" raw ") { error("rule failed") })
        assertEquals("raw", TranscriptCleanup.cleanOrRaw("raw") { " " })
    }
}
