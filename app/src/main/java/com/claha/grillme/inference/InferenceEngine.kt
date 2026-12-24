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

data class InferenceRequest(val system: String, val turns: List<Turn>)

data class Turn(val speaker: Speaker, val text: String)

enum class Speaker { User, Assistant }

/** [message] can be shown to the user. It never contains the API key. */
class InferenceException(val kind: Kind, override val message: String, cause: Throwable? = null) :
    Exception(message, cause) {
    enum class Kind { NotConfigured, Unauthorized, RateLimited, Rejected, Unavailable, Timeout, Network, BadReply }
}
