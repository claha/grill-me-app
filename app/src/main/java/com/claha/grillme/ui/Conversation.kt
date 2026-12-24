package com.claha.grillme.ui

import com.claha.grillme.session.Answer
import com.claha.grillme.session.Question
import com.claha.grillme.session.Role
import com.claha.grillme.session.Session

/** One row of the conversation. The summary is shown separately. */
internal sealed interface ConversationItem {
    val key: String

    data class UserText(override val key: String, val text: String) : ConversationItem
    data class InterviewerText(override val key: String, val text: String) : ConversationItem

    /** A question that has been dealt with. [answer] is null when it was skipped. */
    data class Answered(override val key: String, val question: Question, val answer: String?) : ConversationItem

    data class OpenQuestion(
        override val key: String,
        val question: Question,
        val number: Int,
        val total: Int,
    ) : ConversationItem
}

/**
 * The messages, then the open round. A sent round is stored as the interviewer's reply followed by
 * one user message with every question and answer; those two become one row per question.
 *
 * An open round uses the keys it will have once sent, so sending it does not move anything.
 */
internal fun conversationItems(session: Session, cleaned: Boolean): List<ConversationItem> = buildList {
    val messages = session.messages
    var index = 0
    while (index < messages.size) {
        val message = messages[index]
        val next = messages.getOrNull(index + 1)
        val answered = if (message.role == Role.Interviewer && next?.role == Role.User) {
            pairAnswers(message.raw, next.text(cleaned))
        } else {
            null
        }
        when {
            answered != null -> {
                addIntroduction(index, message.raw)
                answered.forEachIndexed { number, (question, answer) ->
                    add(ConversationItem.Answered("q$index-$number", question, answer))
                }
                index++
            }
            message.role == Role.User ->
                add(ConversationItem.UserText("m$index", message.text(cleaned)))
            message.role == Role.Interviewer && message.raw.trim() != "NO_MORE_QUESTIONS" ->
                add(ConversationItem.InterviewerText("m$index", message.raw.trim()))
        }
        index++
    }

    session.activeRound?.let { round ->
        addIntroduction(messages.size, round.rawReply)
        round.questions.take(round.currentIndex).forEachIndexed { number, question ->
            val answer = (round.answers.getOrNull(number) as? Answer.Spoken)
                ?.let { spoken -> spoken.clean.takeIf { cleaned && it.isNotBlank() } ?: spoken.raw }
            add(ConversationItem.Answered("q${messages.size}-$number", question, answer))
        }
        add(
            ConversationItem.OpenQuestion(
                "q${messages.size}-${round.currentIndex}",
                round.currentQuestion,
                round.currentIndex + 1,
                round.questions.size,
            ),
        )
    }
}

/** Anything the interviewer said before the first question. */
private fun MutableList<ConversationItem>.addIntroduction(index: Int, reply: String) {
    val lines = reply.lines()
    val first = lines.indexOfFirst { QuestionStart.containsMatchIn(it) }
    if (first <= 0) return
    val text = lines.take(first).filterNot(::isRule).joinToString("\n").trim()
    if (text.isNotEmpty()) add(ConversationItem.InterviewerText("m$index", text))
}

/** Null when the two messages do not clearly belong together; they are then shown as they are. */
private fun pairAnswers(reply: String, answers: String): List<Pair<Question, String?>>? {
    val spoken = splitAnswers(answers) ?: return null
    val questions = splitQuestions(reply, QuestionStart)
        ?: splitQuestions(reply, NumberedStart)
        ?: listOf(Question(title = "", body = reply.withoutBold().trim()))
    if (questions.size != spoken.size) return null
    return questions.zip(spoken) { question, answer ->
        question to answer.takeUnless { it.startsWith("(skipped", ignoreCase = true) }
    }
}

/** Splits "Q1: ...\nA1: ...\nQ2: ...". */
private fun splitAnswers(text: String): List<String>? {
    val lines = text.lines()
    if (!lines.first().startsWith("Q1:")) return null
    val answers = mutableListOf<String>()
    var line = 0
    while (line < lines.size) {
        val number = answers.size + 1
        val start = (line until lines.size).firstOrNull { lines[it].startsWith("A$number:") } ?: return null
        val end = (start + 1 until lines.size).firstOrNull { lines[it].startsWith("Q${number + 1}:") } ?: lines.size
        answers += lines.subList(start, end).joinToString("\n").removePrefix("A$number:").trim()
        line = end
    }
    return answers
}

// "Q1 — Title: body", also with the skill's own decoration: "❓ **Q1** - **Title**: body".
private val QuestionStart = Regex("""^[\s*_#>❓\uFE0F]*Q(\d+)[\s*_—–:.)-]+""")
private val NumberedStart = Regex("""^[\s*_#>]*(\d+)[*_]*[.)][\s*_]+""")
private val RecommendedStart = Regex("""^[\s*_>]*(?:➡\uFE0F?|Recommended(?: answer)?[*_]*:)[\s*_]*""", RegexOption.IGNORE_CASE)

private fun splitQuestions(reply: String, start: Regex): List<Question>? {
    val blocks = mutableListOf<MutableList<String>>()
    for (line in reply.lines()) {
        val number = start.find(line)?.groupValues?.get(1)?.toIntOrNull()
        when {
            // Only the next number starts a question, so a line about "Q4 sales" stays in the text.
            number == blocks.size + 1 -> blocks += mutableListOf(line.replaceFirst(start, ""))
            blocks.isNotEmpty() && !isRule(line) -> blocks.last() += line
        }
    }
    return blocks.map(::question).ifEmpty { null }
}

private fun question(lines: List<String>): Question {
    val split = lines.indexOfFirst { RecommendedStart.containsMatchIn(it) }
    val asked = if (split < 0) lines else lines.take(split)
    val recommended = if (split < 0) emptyList() else lines.drop(split)
    val text = asked.joinToString("\n").withoutBold().trim()
    val title = text.lineSequence().first().substringBefore(':', "").trim()
        .takeIf { it.length <= 80 }.orEmpty()
    return Question(
        title = title,
        body = if (title.isEmpty()) text else text.substringAfter(':').trim(),
        recommended = recommended.joinToString("\n").replaceFirst(RecommendedStart, "").withoutBold().trim(),
    )
}

private fun isRule(line: String) = line.trim().let { it.length >= 3 && it.all { char -> char == '-' } }

private fun String.withoutBold() = replace("**", "").replace("__", "")
