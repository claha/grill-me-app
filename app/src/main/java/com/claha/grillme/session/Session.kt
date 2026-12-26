package com.claha.grillme.session

/** One saved interview conversation. Immutable: every step produces a new copy. */
data class Session(
    val id: String,
    val createdAt: Long,
    val updatedAt: Long,
    val messages: List<Message> = emptyList(),
    val activeRound: Round? = null,
    /** The reply the conversation is waiting for. Saved, so a failed or interrupted request can be retried. */
    val awaiting: Awaiting = Awaiting.Nothing,
    /** The model's own title. Null until its first reply, blank when that reply gave none. */
    val generatedTitle: String? = null,
) {
    val finished: Boolean get() = messages.any { it.role == Role.Summary }

    /** The model's title or else the opening words, shortened to one line. Blank when nothing has been said. */
    val title: String
        get() {
            val full = generatedTitle?.takeIf { it.isNotBlank() }
                ?: messages.firstOrNull { it.role == Role.User }?.text(cleaned = true).orEmpty()
            val line = full.replace(Regex("\\s+"), " ").trim()
            return if (line.length <= 60) line else line.take(59).trimEnd() + "…"
        }
}

enum class Awaiting { Nothing, Round, Summary }

enum class Role { User, Interviewer, Summary }

/** Raw is what was actually said or returned. [clean] is only set for spoken text. */
data class Message(val role: Role, val raw: String, val clean: String? = null, val at: Long) {
    fun text(cleaned: Boolean): String = clean?.takeIf { cleaned && it.isNotBlank() } ?: raw
}

/** One model reply holding the whole frontier. [answers] always has one entry per question. */
data class Round(
    val rawReply: String,
    val questions: List<Question>,
    val currentIndex: Int = 0,
    val answers: List<Answer> = questions.map { Answer.Unanswered },
) {
    val currentQuestion: Question get() = questions[currentIndex]
}

data class Question(val title: String, val body: String, val recommended: String = "")

sealed interface Answer {
    data object Unanswered : Answer
    data object Skipped : Answer
    data class Spoken(val raw: String, val clean: String) : Answer
}

/** What the Saved interviews list needs, without the whole conversation. */
data class SessionSummary(
    val id: String,
    val title: String,
    val updatedAt: Long,
    val finished: Boolean,
    val messageCount: Int,
)

/** App-private storage. Calls block, so run them off the main thread. */
interface SessionStore {
    /** Throws [java.io.IOException] if the session could not be written; the previous version is then intact. */
    fun save(session: Session)

    /** Null when the session is missing or unreadable. */
    fun load(id: String): Session?

    /** Newest first. Unreadable files are left out. */
    fun list(): List<SessionSummary>

    fun delete(id: String): Boolean
}
