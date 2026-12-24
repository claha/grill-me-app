package com.claha.grillme.settings

import kotlinx.coroutines.flow.StateFlow

data class Settings(
    val endpoint: String = DEFAULT_ENDPOINT,
    val model: String = DEFAULT_MODEL,
    val apiKey: String = "",
    val showCleaned: Boolean = true,
    /** Stable id that opencode.ai requires as a header. */
    val openCodeSessionId: String = "",
) {
    val configured: Boolean get() = endpoint.isNotBlank() && model.isNotBlank() && apiKey.isNotBlank()

    /** Keeps the key out of logs and crash reports. */
    override fun toString() = "Settings(endpoint=$endpoint, model=$model, apiKey=${if (apiKey.isBlank()) "none" else "set"})"

    companion object {
        const val DEFAULT_ENDPOINT = "https://opencode.ai/inference/go/openai/v1"
        const val DEFAULT_MODEL = "deepseek-v4.1-flash"
    }
}

/** Saved settings. The API key is encrypted at rest. */
interface SettingsStore {
    val settings: StateFlow<Settings>

    fun setEndpoint(endpoint: String)
    fun setModel(model: String)

    /** Blank removes the key. */
    fun setApiKey(apiKey: String)
    fun setShowCleaned(showCleaned: Boolean)
}
