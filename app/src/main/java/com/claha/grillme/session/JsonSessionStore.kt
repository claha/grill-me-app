package com.claha.grillme.session

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Keeps each session in `<id>.json` inside [directory]. Use one instance per directory. */
class JsonSessionStore(private val directory: File) : SessionStore {

    @Synchronized
    override fun save(session: Session) {
        if (!validId.matches(session.id)) throw IOException("Invalid session id")
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Cannot create the session folder")

        val temp = tempFile(session.id)
        try {
            FileOutputStream(temp).use { out ->
                out.write(session.toJson().toString().toByteArray())
                // Without this, a power cut could leave the renamed file empty.
                out.fd.sync()
            }
            // Replaces the old file in one step on Android and Linux.
            if (!temp.renameTo(file(session.id))) throw IOException("Cannot replace the saved session")
        } finally {
            temp.delete()
        }
    }

    override fun load(id: String): Session? = if (validId.matches(id)) read(file(id)) else null

    override fun list(): List<SessionSummary> {
        deleteLeftovers()
        return directory.listFiles().orEmpty()
            .filter { it.extension == "json" && validId.matches(it.nameWithoutExtension) }
            .mapNotNull(::read)
            .sortedByDescending { it.updatedAt }
            .map {
                SessionSummary(
                    id = it.id,
                    title = it.title.ifBlank { UNTITLED },
                    updatedAt = it.updatedAt,
                    finished = it.finished,
                    messageCount = it.messages.size,
                )
            }
    }

    @Synchronized
    override fun delete(id: String): Boolean {
        if (!validId.matches(id)) return false
        tempFile(id).delete()
        return file(id).let { it.isFile && it.delete() }
    }

    /** Holding the lock means no save is in progress, so every temp file is from a crash. */
    @Synchronized
    private fun deleteLeftovers() {
        directory.listFiles().orEmpty()
            .filter { it.name.endsWith(TEMP_SUFFIX) && validId.matches(it.name.removeSuffix(TEMP_SUFFIX)) }
            .forEach { it.delete() }
    }

    private fun file(id: String) = File(directory, "$id.json")

    private fun tempFile(id: String) = File(directory, id + TEMP_SUFFIX)

    /** Needs no lock: a rename means the file is always either the old or the new version. */
    private fun read(file: File): Session? = try {
        JSONObject(file.readText())
            .takeIf { it.getInt("schemaVersion") == SCHEMA_VERSION }
            ?.toSession()
            ?.takeIf { it.id == file.nameWithoutExtension }
    } catch (_: IOException) {
        null
    } catch (_: JSONException) {
        null
    }

    private companion object {
        const val TEMP_SUFFIX = ".json.tmp"
        val validId = Regex("[A-Za-z0-9_-]{1,64}")
    }
}

internal const val UNTITLED = "Untitled interview"

private const val SCHEMA_VERSION = 1

private const val SPOKEN = "Spoken"
private const val SKIPPED = "Skipped"
private const val UNANSWERED = "Unanswered"

private fun Session.toJson() = JSONObject()
    .put("schemaVersion", SCHEMA_VERSION)
    .put("id", id)
    .put("createdAt", createdAt)
    .put("updatedAt", updatedAt)
    .put("awaiting", awaiting.name)
    .putOpt("generatedTitle", generatedTitle)
    .put("messages", messages.toJsonArray { it.toJson() })
    .putOpt("activeRound", activeRound?.toJson())

private fun Message.toJson() = JSONObject()
    .put("role", role.name)
    .put("raw", raw)
    .putOpt("clean", clean)
    .put("at", at)

private fun Round.toJson() = JSONObject()
    .put("rawReply", rawReply)
    .put("currentIndex", currentIndex)
    .put("questions", questions.toJsonArray { it.toJson() })
    .put("answers", answers.toJsonArray { it.toJson() })

private fun Question.toJson() = JSONObject()
    .put("title", title)
    .put("body", body)
    .put("recommended", recommended)

private fun Answer.toJson() = when (this) {
    Answer.Unanswered -> JSONObject().put("state", UNANSWERED)
    Answer.Skipped -> JSONObject().put("state", SKIPPED)
    is Answer.Spoken -> JSONObject().put("state", SPOKEN).put("raw", raw).put("clean", clean)
}

private fun JSONObject.toSession() = Session(
    id = getString("id"),
    createdAt = getLong("createdAt"),
    updatedAt = getLong("updatedAt"),
    messages = getJSONArray("messages").objects().map { it.toMessage() },
    activeRound = optJSONObject("activeRound")?.toRound(),
    awaiting = Awaiting.entries.find { it.name == optString("awaiting") } ?: Awaiting.Nothing,
    generatedTitle = optionalString("generatedTitle"),
)

private fun JSONObject.toMessage() = Message(
    role = getString("role").let { name ->
        Role.entries.find { it.name == name } ?: throw JSONException("Unknown role $name")
    },
    raw = getString("raw"),
    clean = optionalString("clean"),
    at = getLong("at"),
)

/** Restores what [Round] promises: at least one question, one answer for each, and a valid index. */
private fun JSONObject.toRound(): Round? {
    val questions = getJSONArray("questions").objects().map { it.toQuestion() }
    if (questions.isEmpty()) return null
    val saved = optJSONArray("answers")
    val answers = questions.indices.map { saved?.optJSONObject(it)?.toAnswer() ?: Answer.Unanswered }
    val index = optInt("currentIndex", -1)
    return Round(
        rawReply = getString("rawReply"),
        questions = questions,
        currentIndex = when {
            index in questions.indices -> index
            Answer.Unanswered in answers -> answers.indexOf(Answer.Unanswered)
            else -> questions.lastIndex
        },
        answers = answers,
    )
}

private fun JSONObject.toQuestion() = Question(
    title = getString("title"),
    body = getString("body"),
    recommended = optString("recommended"),
)

private fun JSONObject.toAnswer(): Answer = when (optString("state")) {
    SPOKEN -> optString("raw").let { Answer.Spoken(raw = it, clean = optString("clean", it)) }
    SKIPPED -> Answer.Skipped
    else -> Answer.Unanswered
}

private fun JSONObject.optionalString(name: String) = if (isNull(name)) null else getString(name)

private fun <T> List<T>.toJsonArray(transform: (T) -> JSONObject) =
    JSONArray().also { array -> forEach { array.put(transform(it)) } }

private fun JSONArray.objects(): List<JSONObject> = List(length()) { getJSONObject(it) }
