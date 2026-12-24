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
 * The API key is decrypted once, when the store is created. After that everything is read from memory.
 * Setters take effect at once; the API key is encrypted and written on [background].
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

    override fun setApiKey(apiKey: String) {
        // Pasted keys often come with a line break, which is not allowed in an HTTP header.
        val key = apiKey.trim()
        synchronized(lock) {
            current.value = current.value.copy(apiKey = key)
            if (key.isEmpty()) preferences.edit { remove(API_KEY) }
        }
        if (key.isNotEmpty()) background.execute { saveApiKey(key) }
    }

    private fun saveApiKey(key: String) {
        // While typing, only the latest key is worth encrypting.
        if (current.value.apiKey != key) return
        val encrypted = try {
            cipher.encrypt(key)
        } catch (_: Exception) {
            null
        }
        synchronized(lock) {
            if (current.value.apiKey != key) return
            // If it cannot be encrypted it is not saved: it works until the app closes, then must be entered again.
            preferences.edit { if (encrypted == null) remove(API_KEY) else putString(API_KEY, encrypted) }
        }
    }

    private fun read() = Settings(
        endpoint = preferences.getString(ENDPOINT, null) ?: Settings.DEFAULT_ENDPOINT,
        model = preferences.getString(MODEL, null) ?: Settings.DEFAULT_MODEL,
        apiKey = readApiKey(),
        showCleaned = preferences.getBoolean(SHOW_CLEANED, true),
        openCodeSessionId = preferences.getString(OPENCODE_SESSION, null) ?: createOpenCodeSessionId(),
    )

    /** The saved text stays when it cannot be read, because the keystore can fail for a moment. */
    private fun readApiKey(): String {
        val encrypted = preferences.getString(API_KEY, null) ?: return ""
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
        const val OPENCODE_SESSION = "opencode_session_id"
    }
}
