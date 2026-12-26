package com.claha.grillme.settings

import kotlinx.coroutines.flow.StateFlow

data class Settings(
    val endpoint: String = DEFAULT_ENDPOINT,
    val model: String = DEFAULT_MODEL,
    val apiKey: String = "",
    val showCleaned: Boolean = true,
    /** Stable id that opencode.ai requires as a header. */
    val openCodeSessionId: String = "",
    /** Lets the interviewer search the web. Off until the user has read what is sent, and to whom. */
    val webSearch: Boolean = false,
    /** Optional. Raises the limit of the search service. */
    val exaApiKey: String = "",
    /** Whether to mention that web search exists. False for good once dismissed or turned on. */
    val webSearchHint: Boolean = true,
) {
    /** Keeps the keys out of logs and crash reports. */
    override fun toString() = "Settings(endpoint=$endpoint, model=$model, apiKey=${presence(apiKey)}, " +
        "webSearch=$webSearch, exaApiKey=${presence(exaApiKey)})"

    private fun presence(key: String) = if (key.isBlank()) "none" else "set"

    companion object {
        const val DEFAULT_ENDPOINT = "https://opencode.ai/inference/go/openai/v1"
        const val DEFAULT_MODEL = "deepseek-v4.1-flash"
    }
}

/** Saved settings. The API keys are encrypted at rest. */
interface SettingsStore {
    val settings: StateFlow<Settings>

    fun setEndpoint(endpoint: String)
    fun setModel(model: String)

    /** Blank removes the key. */
    fun setApiKey(apiKey: String)
    fun setShowCleaned(showCleaned: Boolean)

    /** Turning it on also ends the hint about it. */
    fun setWebSearch(on: Boolean)

    /** Blank removes the key. */
    fun setExaApiKey(apiKey: String)
    fun dismissWebSearchHint()
}
