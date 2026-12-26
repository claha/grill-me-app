package com.claha.grillme.interview

import com.claha.grillme.session.Answer
import com.claha.grillme.session.Question
import com.claha.grillme.session.Role
import com.claha.grillme.session.Round
import com.claha.grillme.session.Session

/** A finished round as one message: each question followed by its answer. */
internal fun Round.combined(text: (Answer.Spoken) -> String): String =
    questions.indices.joinToString("\n") { index ->
        questions[index].asked(index) + ((answers[index] as? Answer.Spoken)?.let(text) ?: "(skipped)")
    }

private fun Question.asked(index: Int): String {
    val question = if (title.isBlank()) body else "$title: $body"
    return "Q${index + 1}: $question\nA${index + 1}: "
}

/** The user's own words. User messages also repeat the interviewer's questions, which are left out here. */
internal fun Session.saidByUser(): List<String> = messages.flatMapIndexed { index, message ->
    val previous = messages.getOrNull(index - 1)
    when {
        message.role != Role.User -> emptyList()
        previous?.role != Role.Interviewer -> listOf(message.text(cleaned = true))
        else -> answers(message.text(cleaned = true), previous.raw)
    }
}

/**
 * Takes [combined] apart. The exact questions are removed rather than looking for "A1:", because a
 * question may contain that too. Empty when the message does not match the reply.
 */
private fun answers(message: String, reply: String): List<String> {
    val round = RoundParser.parse(reply) as? RoundReply.Questions ?: return emptyList()
    val answers = mutableListOf<String>()
    var rest = "\n$message"
    round.questions.forEachIndexed { index, question ->
        val asked = "\n" + question.asked(index)
        val start = rest.indexOf(asked)
        if (start < 0 || index == 0 && start > 0) return emptyList()
        if (index > 0) answers += rest.substring(0, start)
        rest = rest.substring(start + asked.length)
    }
    return answers + rest
}
