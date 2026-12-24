package com.claha.grillme.interview

import com.claha.grillme.session.Question

sealed interface RoundReply {
    /** Empty only when the reply held nothing that can be asked. */
    data class Questions(val questions: List<Question>) : RoundReply
    data object NoMoreQuestions : RoundReply
}

/**
 * Splits a model reply into questions. Understands the app's format (`Q1 — Title: body`, `Recommended: ...`),
 * the grilling skill's own (`❓ **Q1** - **Title**: body`, `➡️ ...`) and numbered lists.
 * Any other reply becomes one question, so nothing the model says is lost.
 */
object RoundParser {
    fun parse(reply: String): RoundReply {
        val lines = reply.lines().filterNot { codeFence.matches(it) }
        val saysDone = noMoreQuestions.containsMatchIn(reply)

        val questions = questionBlocks(lines).mapNotNull(::parseBlock)
        // Next to NO_MORE_QUESTIONS, Q-lines that ask nothing are a recap of what was settled.
        if (questions.isNotEmpty() && (!saysDone || questions.any(::asksSomething))) {
            return RoundReply.Questions(questions)
        }

        val numbered = numberedBlocks(lines)
        if (numbered.isNotEmpty() && (areQuestions(numbered) || !saysDone && '?' !in reply)) {
            return RoundReply.Questions(numbered.mapNotNull(::parseBlock))
        }

        val done = if (saysDone) '?' !in reply || lines.any(::startsWithDone)
        else noMoreInWords.matches(clean(reply))
        if (done) return RoundReply.NoMoreQuestions
        return RoundReply.Questions(listOfNotNull(question("", lines)))
    }

    /** [head] is what follows the question number on its line, markup included. */
    private class Block(val head: String) {
        val more = mutableListOf<String>()
    }

    private fun questionBlocks(lines: List<String>): List<Block> {
        val blocks = mutableListOf<Block>()
        for (line in lines) {
            val head = questionHead(line)
            if (head != null) blocks += Block(head) else blocks.lastOrNull()?.more?.add(line)
        }
        return blocks
    }

    private fun questionHead(line: String): String? {
        val (prefix, open, close, separator, rest) = questionHeader.matchEntire(line)?.destructured ?: return null
        val marked = separator.isNotEmpty() || close.isNotEmpty() || open.isNotEmpty() || rest.isEmpty() ||
            rest.startsWith("**") || prefix.any { it in "#❓❔" }
        // "Q1 depends on this" and "Q1–Q3 are related" are ordinary sentences.
        if (!marked || questionReference.containsMatchIn(rest)) return null
        return balance(open, close, rest)
    }

    private fun numberedBlocks(lines: List<String>): List<Block> {
        val blocks = mutableListOf<Block>()
        var indent = 0
        var last = 0
        for (line in lines) {
            val match = numberedHeader.matchEntire(line)
            val space = match?.groupValues?.get(1)?.length ?: 0
            val number = match?.groupValues?.get(3)?.toInt() ?: 0
            // Deeper or out-of-order numbers are options inside a question.
            if (match == null || blocks.isNotEmpty() && (space > indent || number != last + 1)) {
                blocks.lastOrNull()?.more?.add(line)
                continue
            }
            if (blocks.isEmpty()) indent = space
            last = number
            val (_, open, _, close, rest) = match.destructured
            blocks += Block(balance(open, close, rest))
        }
        return blocks
    }

    /** Tells a list of questions from a list of options or steps. Text after a blank line may belong to the whole list. */
    private fun areQuestions(blocks: List<Block>): Boolean {
        val last = blocks.last()
        return blocks.dropLast(1).any { block -> '?' in block.head || block.more.any { '?' in it } } ||
            '?' in last.head || last.more.takeWhile { it.isNotBlank() }.any { '?' in it } ||
            blocks.any { !parseBlock(it)?.recommended.isNullOrEmpty() }
    }

    private fun startsWithDone(line: String) =
        noMoreQuestions.matchesAt(line.trimStart { !it.isLetter() }, 0)

    private fun asksSomething(question: Question) =
        '?' in question.title || '?' in question.body || question.recommended.isNotEmpty()

    /** Emphasis may open before the number and close after the title. Leaves [rest] with matching marks. */
    private fun balance(open: String, close: String, rest: String): String = when {
        open.isEmpty() || close.isNotEmpty() -> rest
        rest.startsWith(open) -> rest.removePrefix(open).trimStart()
        open in rest -> open + rest
        else -> rest
    }

    private fun parseBlock(block: Block): Question? {
        val lines = (listOf(block.head) + block.more)
            .flatMap { inlineRecommendation.replace(it, "\n").lines() }
            .dropWhile { it.isBlank() }
        val head = lines.firstOrNull() ?: return null
        val more = lines.drop(1)
        if (recommendation.containsMatchIn(clean(head))) return question("", lines)
        val bodyFollows = more.map(::clean).firstOrNull { it.isNotEmpty() && !separatorLine.matches(it) }
            ?.let { !recommendation.containsMatchIn(it) } ?: false
        val (title, body) = splitTitle(head, bodyFollows)
        return question(title, listOf(body) + more)
    }

    private fun question(title: String, lines: List<String>): Question? {
        val body = mutableListOf<String>()
        val recommended = mutableListOf<String>()
        var recommending = false
        var ended = false
        for (line in lines.map(::clean)) {
            val match = recommendation.find(line)
            when {
                match != null -> {
                    recommending = true
                    ended = false
                    recommended += line.substring(match.range.last + 1)
                }
                // Whatever follows the rule after a recommendation is a closing remark, not the answer.
                separatorLine.matches(line) -> ended = recommending
                ended || noMoreQuestions.matches(line) -> Unit
                recommending -> recommended += line
                else -> body += line
            }
        }
        val asked = body.joinToString("\n").trim()
        val realTitle = title.takeUnless { noMoreQuestions.matches(it) }.orEmpty()
        val answer = recommended.joinToString("\n").trim()
        return when {
            asked.isNotEmpty() -> Question(realTitle, asked, answer)
            realTitle.isNotEmpty() -> Question("", realTitle, answer)
            else -> null
        }
    }

    private fun splitTitle(head: String, bodyFollows: Boolean): Pair<String, String> {
        boldStart.matchEntire(head.trim())?.let { match ->
            val (_, bold, separator, rest) = match.destructured
            val title = clean(bold)
            val separated = title.endsWith(':') || separator.isNotEmpty()
            if (separated && (rest.isNotBlank() || bodyFollows) || rest.isNotBlank() && startsSentence(clean(rest))) {
                return title.removeSuffix(":").trim() to clean(rest)
            }
        }

        val text = clean(head)
        titleColon.find(text)?.let { colon ->
            val title = text.substring(0, colon.range.first).trim()
            val rest = text.substring(colon.range.last + 1).trim()
            if ((rest.isNotEmpty() || bodyFollows) && looksLikeTitle(title, rest)) return title to rest
        }
        titleDash.find(text)?.let { dash ->
            val title = text.substring(0, dash.range.first).trim()
            val rest = text.substring(dash.range.last + 1).trim()
            if (startsSentence(rest) && looksLikeTitle(title, rest)) return title to rest
        }
        if (bodyFollows && !text.endsWith('.') && looksLikeTitle(text, "")) return text to ""
        return "" to text
    }

    /** A title is a short label. "Which do you prefer: red or blue?" has none. */
    private fun looksLikeTitle(title: String, rest: String): Boolean {
        val words = title.split(' ').size
        if (title.isEmpty() || title.length > 60 || words > 8) return false
        if (title.any { it in "?!;" } || ". " in title || askingInside.containsMatchIn(title)) return false
        val newSentence = rest.isEmpty() || startsSentence(rest)
        return if (askingStart.containsMatchIn(title)) words <= 4 && newSentence else words <= 5 || newSentence
    }

    private fun startsSentence(text: String): Boolean =
        text.firstOrNull { it.isLetterOrDigit() }?.let { it.isUpperCase() || it.isDigit() } ?: false

    /** The app shows plain text, so markdown is dropped. */
    private fun clean(line: String): String = line.trim()
        .replace(linePrefix, "")
        .replace("**", "")
        .replace(starEmphasis, "$1")
        .replace(underscoreEmphasis, "$1")
        .trim()

    private const val MARKS = "[*_]{0,3}"
    private const val PREFIX = """(?:(?:#{1,6}|[>•*-])\s+)*"""
    private const val RECOMMENDED = """(?:my )?(?:recommended|recommendation)(?: answer)?"""

    private val questionHeader = Regex(
        """^(\s*$PREFIX(?:[❓❔]\uFE0F?\s*)?)($MARKS)(?:[❓❔]\uFE0F?\s*)?(?:Q|Question\s)\s*\d{1,3}(?![a-z0-9])(?:\s*(?:/|of)\s*\d+)?($MARKS)\s*([—–:.)-]?)\s*(.*)$""",
        RegexOption.IGNORE_CASE,
    )
    private val questionReference = Regex("""^Q\d""", RegexOption.IGNORE_CASE)
    private val numberedHeader = Regex("""^(\s*)$PREFIX($MARKS)(\d{1,3})($MARKS)[.)](?=[\s*_]|$)\s*(.*)$""")

    private val noMoreQuestions = Regex("""NO\\?_MORE\\?_QUESTIONS[.!]?""", RegexOption.IGNORE_CASE)
    private val noMoreInWords = Regex("""(?:I have )?no (?:more|further) questions[.!]?""", RegexOption.IGNORE_CASE)

    private val recommendation = Regex("""^(?:[•*-]\s+)?(?:➡\uFE0F?\s*(?:$RECOMMENDED\s*:\s*)?|$RECOMMENDED\s*[—–:]\s*)""", RegexOption.IGNORE_CASE)
    private val inlineRecommendation = Regex("""(?<=[\p{L}\p{N}.?!):]\*{0,2})\s+(?=➡|$MARKS(?:My )?Recommend(?:ed|ation)(?: answer)?$MARKS:)""")

    private val boldStart = Regex("""^(\*\*|__)(.+?)\1\s*([—–:-]?)\s*(.*)$""")
    private val titleColon = Regex(""":(?=\s|$|\p{Lu})""")
    private val titleDash = Regex("""\s[—–-]\s""")
    private val askingStart = Regex(
        """^(?:what|which|who|whose|when|where|why|how|do|does|did|is|are|was|were|should|shall|would|could|can|will|have|has)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val askingInside = Regex(
        """\b(?:do|does|did|are|is|was|were|should|shall|would|could|can|will|have)\s+(?:you|we|i|it|they|the|this|that|your)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val codeFence = Regex("""^\s*(?:```|~~~)\s*[\w-]*\s*$""")
    private val separatorLine = Regex("""^(?:-{3,}|\*{1,}|_{3,}|—{2,})$""")
    private val linePrefix = Regex("""^(?:(?:#{1,6}|>)(?:\s+|$))+""")
    private val starEmphasis = Regex("""(?<![\w*])\*(?=[^\s*])(.+?)(?<=[^\s*])\*(?![\w*])""")
    private val underscoreEmphasis = Regex("""(?<!\w)_{1,3}(?=[^\s_])(.+?)(?<=[^\s_])_{1,3}(?!\w)""")
}
