package com.claha.grillme.session

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** The interview as notes: the summary first, then the conversation with each answer under its question. */
fun Session.toMarkdown(timeZone: TimeZone = TimeZone.getDefault()): String {
    val time = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).also { it.timeZone = timeZone }
    val summaries = messages.filter { it.role == Role.Summary }
    val conversation = messages.filter { it.role != Role.Summary }

    val blocks = buildList {
        add("# " + escapeInline(title.ifBlank { UNTITLED }).replace(closingHashes, "$1\\\\$2"))
        add(
            "- Started: ${time.format(Date(createdAt))}\n" +
                "- Updated: ${time.format(Date(updatedAt))}\n" +
                "- Status: ${if (finished) "Finished" else "In progress"}",
        )
        if (summaries.isNotEmpty()) {
            add("## Summary")
            summaries.forEach { add(modelText(it.raw, topHeading = 3)) }
        }
        add("## Conversation")
        if (conversation.isEmpty()) add("_Nothing has been said yet._")
        addAll(conversationBlocks(conversation))
        activeRound?.let { round ->
            add("## Open round")
            val reply = readReply(round.rawReply, round.questions.map { it.title + it.body })
            if (reply != null) add(modelText(reply.intro))
            round.questions.forEachIndexed { index, question ->
                addAll(questionBlocks(index, question))
                add(answerBlock(round.answers.getOrElse(index) { Answer.Unanswered }))
            }
        }
    }
    return blocks.filter { it.isNotBlank() }.joinToString("\n\n", postfix = "\n")
}

private fun conversationBlocks(messages: List<Message>): List<String> = buildList {
    var round = 0
    var index = 0
    while (index < messages.size) {
        val message = messages[index++]
        if (message.role == Role.User) {
            add(youSaid(message.text(cleaned = true)))
            continue
        }
        val exchanges = messages.getOrNull(index)
            ?.takeIf { it.role == Role.User }
            ?.let { readAnswers(it.text(cleaned = true)) }
        when {
            exchanges != null -> {
                index++
                add("### Round ${++round}")
                val reply = readReply(message.raw, exchanges.map { it.question })
                // If the reply cannot be matched to the answers, repeat the questions rather than lose text.
                add(if (reply != null) modelText(reply.intro) else label("Interviewer", modelText(message.raw)))
                exchanges.forEachIndexed { number, exchange ->
                    addAll(questionBlocks(number, reply?.questions?.get(number) ?: Question("", exchange.question)))
                    add(if (exchange.answer == "(skipped)") SKIPPED else youSaid(exchange.answer))
                }
            }
            message.raw.trim() == "NO_MORE_QUESTIONS" -> add("_The interviewer had no more questions._")
            else -> add(label("Interviewer", modelText(message.raw)))
        }
    }
}

private const val SKIPPED = "_Skipped._"

private fun questionBlocks(index: Int, question: Question): List<String> = listOf(
    if (question.title.isBlank()) {
        "**Question ${index + 1}**"
    } else {
        "**${index + 1}. ${escapeInline(question.title.replace(whitespace, " ").trim())}**"
    },
    modelText(question.body),
    if (question.recommended.isBlank()) "" else label("Recommended", modelText(question.recommended)),
)

private fun answerBlock(answer: Answer): String = when (answer) {
    Answer.Unanswered -> "_Not answered yet._"
    Answer.Skipped -> SKIPPED
    is Answer.Spoken -> youSaid(answer.clean.ifBlank { answer.raw })
}

private fun youSaid(text: String) = label("You", spokenText(text).ifEmpty { "_(nothing)_" })

/** Lists, headings and the like only work at the start of a line. */
private fun label(name: String, text: String): String =
    if (blockStart.containsMatchIn(text)) "**$name:**\n\n$text" else "**$name:** $text"

private val blockStart = Regex("""^(?:[-*+]\s|\d+[.)]\s|[#>|]|```|~~~)""")
private val whitespace = Regex("""\s+""")

// Reading back a sent round

private class Reply(val intro: String, val questions: List<Question>)

private class Exchange(val question: String, val answer: String)

private val questionHeader =
    Regex("""^\s*(?:❓\s*)?[*_]*\s*Q\s*\d+\s*[*_]*\s*[—–:.)-]\s*(.*)$""", RegexOption.IGNORE_CASE)
private val numberedHeader = Regex("""^\s*[*_]*\s*\d+\s*[*_]*\s*[.)]\s+(.+)$""")
private val recommendation = Regex(
    """^\s*(?:(?:➡\uFE0F?\s*)?[*_]*Recommended(?: answer)?[*_]*\s*:[*_]*|➡\uFE0F?)\s*(.*)$""",
    RegexOption.IGNORE_CASE,
)
private val separator = Regex("""^\s*(?:-{3,}|\*{3,}|_{3,})\s*$""")

/** Splits the model's reply into the questions that were [asked]. Null unless every word of them matches. */
private fun readReply(reply: String, asked: List<String>): Reply? =
    sequenceOf(splitReply(reply, questionHeader), splitReply(reply, numberedHeader), Reply("", listOf(Question("", reply))))
        .filterNotNull()
        .find { candidate -> candidate.questions.map { words(it.title + it.body) } == asked.map(::words) }

private fun words(text: String) = text.filter { it.isLetterOrDigit() }.lowercase(Locale.ROOT)

private fun splitReply(reply: String, header: Regex): Reply? {
    val lines = reply.lines().filterNot { separator.matches(it) }
    val starts = lines.indices.filter { header.matches(lines[it]) }
    if (starts.isEmpty()) return null
    return Reply(
        intro = lines.take(starts.first()).joinToString("\n"),
        questions = starts.mapIndexed { index, start ->
            readQuestion(lines.subList(start, starts.getOrElse(index + 1) { lines.size }), header)
        },
    )
}

private fun readQuestion(lines: List<String>, header: Regex): Question {
    val first = header.matchEntire(lines.first())!!.groupValues[1].replace("**", "").replace("__", "")
    val rest = lines.drop(1)
    val split = rest.indexOfFirst { recommendation.matches(it) }.let { if (it < 0) rest.size else it }
    val recommended = rest.drop(split).mapIndexed { index, line ->
        if (index == 0) recommendation.matchEntire(line)!!.groupValues[1] else line
    }
    return Question(
        title = first.substringBefore(':', missingDelimiterValue = "").trim(),
        body = (listOf(first.substringAfter(':').trim()) + rest.take(split)).joinToString("\n").trim(),
        recommended = recommended.joinToString("\n").trim(),
    )
}

/** Reads "Q1: …\nA1: …\nQ2: …" as sent to the model. Null when the text is anything else. */
private fun readAnswers(text: String): List<Exchange>? {
    val exchanges = mutableListOf<Exchange>()
    val question = mutableListOf<String>()
    val answer = mutableListOf<String>()
    var answering = true
    fun finishExchange() {
        if (question.isNotEmpty()) exchanges += Exchange(question.joinToString("\n").trim(), answer.joinToString("\n").trim())
        question.clear()
        answer.clear()
    }
    var number = 0
    for (line in text.trim().lines()) {
        when {
            answering && line.startsWith("Q${number + 1}:") -> {
                finishExchange()
                number++
                answering = false
                question += line.substringAfter(':')
            }
            !answering && line.startsWith("A$number:") -> {
                answering = true
                answer += line.substringAfter(':')
            }
            number == 0 -> return null
            answering -> answer += line
            else -> question += line
        }
    }
    if (!answering) return null
    finishExchange()
    return exchanges
}

// Text that must fit inside the document

private val heading = Regex("""^ {0,3}(#{1,6})(?=\s|$)""")
private val fence = Regex("""^ {0,3}(`{3,}|~{3,})(.*)$""")
private val dashes = Regex("""^ {0,3}-{3,}\s*$""")

/** The model writes Markdown. Keep it, but fit its headings under ours and close any open code block. */
private fun modelText(text: String, topHeading: Int = 4): String {
    var openFence: String? = null
    val lines = text.trim().lines().map { line ->
        val marker = fence.find(line)
        val open = openFence
        val code = open != null || marker != null
        if (open == null) {
            openFence = marker?.groupValues?.get(1)
        } else if (marker != null && marker.groupValues[1].startsWith(open) && marker.groupValues[2].isBlank()) {
            openFence = null
        }
        line to code
    }
    val highest = lines.mapNotNull { (line, code) -> if (code) null else heading.find(line)?.groupValues?.get(1)?.length }
        .minOrNull() ?: topHeading
    val shift = (topHeading - highest).coerceAtLeast(0)

    return buildString {
        lines.forEachIndexed { index, (line, code) ->
            if (index > 0) append('\n')
            when {
                code -> append(line)
                // Directly under text, dashes would turn that text into a large heading.
                index > 0 && dashes.matches(line) && lines[index - 1].first.isNotBlank() -> append('\n').append(line)
                else -> append(
                    heading.replace(line) { "#".repeat((it.groupValues[1].length + shift).coerceAtMost(6)) },
                )
            }
        }
        openFence?.let { append('\n').append(it) }
    }
}

private val inlineSyntax = Regex("""[\\`*_\[\]<~|]""")
private val closingHashes = Regex("""(\s)(#+)$""")
private val numberedLine = Regex("""^(\d{1,9})([.)])(?=\s|$)""")

private fun escapeInline(text: String) = inlineSyntax.replace(text) { "\\" + it.value }

/** Speech is plain text. Only its line breaks and the lists made by the transcript cleanup are kept. */
private fun spokenText(text: String): String {
    val lines = text.trim().lines().map { it.trim() }
    val hasBullets = lines.count { it.startsWith("- ") } > 1
    val hasNumbers = lines.any { it.startsWith("1. ") } && lines.any { it.startsWith("2. ") }
    var nextNumber = 1

    return buildString {
        var previousWasItem = false
        lines.forEachIndexed { index, line ->
            val item = (hasBullets && line.startsWith("- ")) || (hasNumbers && line.startsWith("$nextNumber. "))
            if (item && !line.startsWith("- ")) nextNumber++
            if (index > 0) {
                val previousBlank = lines[index - 1].isEmpty()
                append(
                    when {
                        line.isEmpty() || previousBlank || (item && previousWasItem) -> "\n"
                        item || previousWasItem -> "\n\n"
                        else -> "  \n"
                    },
                )
            }
            val escaped = escapeInline(line)
            append(
                when {
                    item -> escaped
                    escaped.firstOrNull() in setOf('#', '>', '-', '+', '=') -> "\\" + escaped
                    else -> escaped.replace(numberedLine, "$1\\\\$2")
                },
            )
            previousWasItem = item
        }
    }
}
