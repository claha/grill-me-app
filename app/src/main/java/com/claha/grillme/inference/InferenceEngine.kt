package com.claha.grillme.inference

/** A language model backend. Nothing outside this package may depend on a provider's wire format. */
interface InferenceEngine {
    val info: EngineInfo

    /** Returns the reply text, never blank. Throws [InferenceException]. Cancellable. */
    suspend fun reply(request: InferenceRequest): String

    /** Sorted model ids. Throws [InferenceException]. */
    suspend fun listModels(): List<String>
}

data class EngineInfo(
    val name: String,
    val local: Boolean,
    val requiresApiKey: Boolean,
    val listsModels: Boolean,
    val supportsTools: Boolean = false,
    val supportsStreaming: Boolean = false,
)

data class InferenceRequest(
    val system: String,
    val turns: List<Turn>,
    /** What the model may use before it replies. The engine runs them; only the final reply comes back. */
    val tools: List<Tool> = emptyList(),
    /** Told when tools start and stop running, in the caller's coroutine context. */
    val onToolRunning: (Boolean) -> Unit = {},
)

/** Something the model can ask for. All [parameters] are required text; the map holds their descriptions. */
class Tool(
    val name: String,
    val description: String,
    val parameters: Map<String, String>,
    /** Returns text for the model. That includes failures, so it can continue without the result. */
    val run: suspend (arguments: Map<String, String>) -> String,
)

data class Turn(val speaker: Speaker, val text: String)

enum class Speaker { User, Assistant }

/** [message] can be shown to the user. It never contains the API key. */
open class InferenceException(val kind: Kind, final override val message: String, cause: Throwable? = null) :
    Exception(message, cause) {
    enum class Kind { NotConfigured, Unauthorized, RateLimited, Rejected, Unavailable, Timeout, Network, BadReply }
}
