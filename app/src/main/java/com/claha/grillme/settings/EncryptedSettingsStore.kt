package com.claha.grillme.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import java.util.UUID
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Settings in app-private preferences. Use one instance per app.
 *
 * The API keys are decrypted once, when the store is created. After that everything is read from memory.
 * Setters take effect at once; the API keys are encrypted and written on [background].
 */
class EncryptedSettingsStore internal constructor(
    private val preferences: SharedPreferences,
    private val cipher: SecretCipher,
    /** Must run one task at a time, in order. */
    private val background: Executor,
) : SettingsStore {

    constructor(context: Context) : this(
        preferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE),
        cipher = AesGcmCipher(AndroidKeystoreKey("settings")),
        background = Executors.newSingleThreadExecutor { Thread(it, "settings") },
    )

    private val lock = Any()
    private val current = MutableStateFlow(read())
    override val settings: StateFlow<Settings> = current.asStateFlow()

    override fun setEndpoint(endpoint: String) = synchronized(lock) {
        current.value = current.value.copy(endpoint = endpoint)
        preferences.edit { putString(ENDPOINT, endpoint) }
    }

    override fun setModel(model: String) = synchronized(lock) {
        current.value = current.value.copy(model = model)
        preferences.edit { putString(MODEL, model) }
    }

    override fun setShowCleaned(showCleaned: Boolean) = synchronized(lock) {
        current.value = current.value.copy(showCleaned = showCleaned)
        preferences.edit { putBoolean(SHOW_CLEANED, showCleaned) }
    }

    override fun setWebSearch(on: Boolean) = synchronized(lock) {
        current.value = current.value.copy(webSearch = on, webSearchHint = current.value.webSearchHint && !on)
        preferences.edit {
            putBoolean(WEB_SEARCH, on)
            putBoolean(WEB_SEARCH_HINT, current.value.webSearchHint)
        }
    }

    override fun dismissWebSearchHint() = synchronized(lock) {
        current.value = current.value.copy(webSearchHint = false)
        preferences.edit { putBoolean(WEB_SEARCH_HINT, false) }
    }

    override fun setApiKey(apiKey: String) = setSecret(API_KEY, apiKey, { it.apiKey }) { copy(apiKey = it) }

    override fun setExaApiKey(apiKey: String) =
        setSecret(EXA_API_KEY, apiKey, { it.exaApiKey }) { copy(exaApiKey = it) }

    private fun setSecret(name: String, text: String, read: (Settings) -> String, change: Settings.(String) -> Settings) {
        // Pasted keys often come with a line break, which is not allowed in an HTTP header.
        val key = text.trim()
        synchronized(lock) {
            current.value = current.value.change(key)
            if (key.isEmpty()) preferences.edit { remove(name) }
        }
        if (key.isNotEmpty()) background.execute { saveSecret(name, key, read) }
    }

    private fun saveSecret(name: String, key: String, read: (Settings) -> String) {
        // While typing, only the latest key is worth encrypting.
        if (read(current.value) != key) return
        val encrypted = try {
            cipher.encrypt(key)
        } catch (_: Exception) {
            null
        }
        synchronized(lock) {
            if (read(current.value) != key) return
            // If it cannot be encrypted it is not saved: it works until the app closes, then must be entered again.
            preferences.edit { if (encrypted == null) remove(name) else putString(name, encrypted) }
        }
    }

    private fun read() = Settings(
        endpoint = preferences.getString(ENDPOINT, null) ?: Settings.DEFAULT_ENDPOINT,
        model = preferences.getString(MODEL, null) ?: Settings.DEFAULT_MODEL,
        apiKey = readSecret(API_KEY),
        showCleaned = preferences.getBoolean(SHOW_CLEANED, true),
        openCodeSessionId = preferences.getString(OPENCODE_SESSION, null) ?: createOpenCodeSessionId(),
        webSearch = preferences.getBoolean(WEB_SEARCH, false),
        exaApiKey = readSecret(EXA_API_KEY),
        webSearchHint = preferences.getBoolean(WEB_SEARCH_HINT, true),
    )

    /** The saved text stays when it cannot be read, because the keystore can fail for a moment. */
    private fun readSecret(name: String): String {
        val encrypted = preferences.getString(name, null) ?: return ""
        return try {
            cipher.decrypt(encrypted)
        } catch (_: Exception) {
            ""
        }
    }

    private fun createOpenCodeSessionId(): String {
        val id = "ses_" + UUID.randomUUID().toString().replace("-", "")
        preferences.edit { putString(OPENCODE_SESSION, id) }
        return id
    }

    private companion object {
        const val ENDPOINT = "endpoint"
        const val MODEL = "model"
        const val API_KEY = "api_key_encrypted"
        const val SHOW_CLEANED = "show_cleaned"
        const val WEB_SEARCH = "web_search"
        const val WEB_SEARCH_HINT = "web_search_hint"
        const val EXA_API_KEY = "exa_api_key_encrypted"
        const val OPENCODE_SESSION = "opencode_session_id"
    }
}
