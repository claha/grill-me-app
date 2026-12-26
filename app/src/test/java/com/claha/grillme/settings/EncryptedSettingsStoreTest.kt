package com.claha.grillme.settings

import android.app.Application
import android.content.Context
import java.io.File
import java.util.concurrent.Executor
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [24, 35])
class EncryptedSettingsStoreTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val preferences = app.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** An ordinary AES key in place of the Android Keystore, which does not exist on the JVM. */
    private class MemoryKey : SecretKeySource {
        var key: SecretKey? = null
        override fun existing() = key
        override fun create(): SecretKey =
            KeyGenerator.getInstance("AES").apply { init(256) }.generateKey().also { key = it }
    }

    private class CountingCipher(private val cipher: SecretCipher) : SecretCipher by cipher {
        val encrypted = mutableListOf<String>()
        var decryptions = 0
        override fun encrypt(secret: String) = cipher.encrypt(secret).also { encrypted += secret }
        override fun decrypt(encrypted: String) = cipher.decrypt(encrypted).also { decryptions++ }
    }

    private object BrokenCipher : SecretCipher {
        override fun encrypt(secret: String) = throw IllegalStateException("broken")
        override fun decrypt(encrypted: String) = throw IllegalStateException("broken")
    }

    private class Queue : Executor {
        private val tasks = ArrayDeque<Runnable>()
        override fun execute(task: Runnable) { tasks += task }
        fun runNext() = tasks.removeFirst().run()
        fun runAll() { while (tasks.isNotEmpty()) runNext() }
    }

    private val key = MemoryKey()
    private val cipher = CountingCipher(AesGcmCipher(key))

    private fun store(cipher: SecretCipher = this.cipher, background: Executor = Executor { it.run() }) =
        EncryptedSettingsStore(preferences, cipher, background)

    private fun preferencesFile(): String {
        preferences.edit().commit() // Waits for earlier writes.
        return File(app.dataDir, "shared_prefs/settings.xml").readText()
    }

    @Test
    fun startsWithTheDefaults() {
        val settings = store().settings.value
        assertEquals(Settings(openCodeSessionId = settings.openCodeSessionId), settings)
    }

    @Test
    fun remembersEverything() {
        val first = store()
        first.setEndpoint("http://localhost:8080/v1")
        first.setModel("my-model")
        first.setApiKey("sk-secret")
        first.setShowCleaned(false)
        val expected = Settings("http://localhost:8080/v1", "my-model", "sk-secret", false, first.settings.value.openCodeSessionId)
        assertEquals(expected, first.settings.value)
        assertEquals(expected, store().settings.value)
    }

    @Test
    fun blankEndpointAndModelStayBlank() {
        store().apply { setEndpoint(""); setModel("") }
        assertEquals("", store().settings.value.endpoint)
        assertEquals("", store().settings.value.model)
    }

    @Test
    fun theOpenCodeSessionIdIsStable() {
        val id = store().settings.value.openCodeSessionId
        assertTrue(id, Regex("ses_[0-9a-f]{32}").matches(id))
        assertEquals(id, store().settings.value.openCodeSessionId)
    }

    @Test
    fun theApiKeyIsNotReadableInTheFile() {
        store().setApiKey("sk-secret")
        val file = preferencesFile()
        assertTrue(file, file.contains("api_key_encrypted"))
        assertFalse(file, file.contains("sk-secret"))
        assertFalse(file, file.contains(android.util.Base64.encodeToString("sk-secret".toByteArray(), android.util.Base64.NO_WRAP)))
    }

    @Test
    fun equalKeysAreEncryptedDifferently() {
        assertNotEquals(cipher.encrypt("sk-secret"), cipher.encrypt("sk-secret"))
    }

    @Test
    fun aBlankApiKeyRemovesIt() {
        for (blank in listOf("", "  \n")) {
            val store = store()
            store.setApiKey("sk-secret")
            store.setApiKey(blank)
            assertEquals("", store.settings.value.apiKey)
            assertEquals("", store().settings.value.apiKey)
            assertFalse(preferencesFile().contains("api_key"))
        }
    }

    @Test
    fun trimsAPastedApiKey() {
        store().setApiKey(" sk-secret\n")
        assertEquals("sk-secret", store().settings.value.apiKey)
    }

    @Test
    fun onlyTheLatestOfManyQuickKeysIsSaved() {
        val queue = Queue()
        val store = store(background = queue)
        for (end in 1..9) store.setApiKey("sk-secret".take(end))
        store.setModel("typed meanwhile")
        assertEquals("sk-secret", store.settings.value.apiKey)
        queue.runAll()
        assertEquals(listOf("sk-secret"), cipher.encrypted)
        assertEquals("sk-secret", store().settings.value.apiKey)
        assertEquals("typed meanwhile", store().settings.value.model)
    }

    @Test
    fun aKeyRemovedWhileItIsBeingSavedStaysRemoved() {
        val queue = Queue()
        lateinit var store: EncryptedSettingsStore
        val slow = object : SecretCipher by cipher {
            override fun encrypt(secret: String) = cipher.encrypt(secret).also { store.setApiKey("") }
        }
        store = store(slow, queue)
        store.setApiKey("sk-secret")
        queue.runAll()
        assertFalse(preferencesFile().contains("api_key"))
    }

    @Test
    fun decryptsOnlyOnce() {
        store().setApiKey("sk-secret")
        val store = store()
        repeat(5) { store.settings.value; store.setModel("m$it") }
        assertEquals(1, cipher.decryptions)
    }

    @Test
    fun aLostOrChangedKeyMeansEnteringTheApiKeyAgain() {
        store().setApiKey("sk-secret")
        key.key = null
        assertEquals("", store().settings.value.apiKey)
        key.create()
        assertEquals("", store().settings.value.apiKey)

        store().setApiKey("sk-new")
        assertEquals("sk-new", store().settings.value.apiKey)
    }

    @Test
    fun anInvalidKeyIsReplaced() {
        val invalidOnce = object : SecretKeySource by key {
            override fun existing() = key.key ?: throw IllegalStateException("invalid")
        }
        store(AesGcmCipher(invalidOnce)).setApiKey("sk-secret")
        assertEquals("sk-secret", store().settings.value.apiKey)
    }

    @Test
    fun damagedTextIsIgnored() {
        key.create()
        for (text in listOf("", "AAAA", "not base64!", "A".repeat(64))) {
            preferences.edit().putString("api_key_encrypted", text).commit()
            assertEquals(text, "", store().settings.value.apiKey)
        }
    }

    @Test
    fun aBrokenCipherNeverSavesTheKeyInTheOpen() {
        store().setApiKey("sk-old")
        val store = store(BrokenCipher)
        assertEquals("", store.settings.value.apiKey)
        store.setApiKey("sk-secret")
        assertEquals("sk-secret", store.settings.value.apiKey)
        assertFalse(preferencesFile().contains("sk-secret"))
        assertEquals("", store().settings.value.apiKey)
    }

    /** The JVM has no Android Keystore, so this is a phone where it fails completely. */
    @Test
    fun worksWithoutAKeystore() {
        preferences.edit().putString("api_key_encrypted", "AAAA").commit()
        val store = EncryptedSettingsStore(app)
        store.setApiKey("sk-secret")
        store.setModel("m")
        assertEquals("sk-secret", store.settings.value.apiKey)
        assertEquals("m", store.settings.value.model)
    }

    @Test
    fun settingsFromBeforeWebSearchStillLoad() {
        preferences.edit().putString("endpoint", "http://localhost/v1").putString("model", "m")
            .putBoolean("show_cleaned", false).commit()
        val settings = store().settings.value
        assertEquals("http://localhost/v1", settings.endpoint)
        assertFalse(settings.webSearch)
        assertTrue(settings.webSearchHint)
        assertEquals("", settings.exaApiKey)
    }

    @Test
    fun remembersWebSearch() {
        store().setWebSearch(true)
        assertTrue(store().settings.value.webSearch)
        assertFalse(store().settings.value.webSearchHint)
        store().setWebSearch(false)
        assertFalse(store().settings.value.webSearch)
        assertFalse(store().settings.value.webSearchHint)
    }

    @Test
    fun aDismissedHintStaysAway() {
        store().setWebSearch(false)
        assertTrue(store().settings.value.webSearchHint)
        store().dismissWebSearchHint()
        assertFalse(store().settings.value.webSearchHint)
        assertFalse(store().settings.value.webSearch)
    }

    @Test
    fun theExaKeyIsEncryptedAndKeptApart() {
        val store = store()
        store.setApiKey("sk-secret")
        store.setExaApiKey(" exa-secret\n")
        assertFalse(preferencesFile().contains("exa-secret"))
        assertEquals("exa-secret", store().settings.value.exaApiKey)
        assertEquals("sk-secret", store().settings.value.apiKey)

        store.setExaApiKey("")
        assertFalse(preferencesFile().contains("exa_api_key"))
        assertEquals("sk-secret", store().settings.value.apiKey)
    }

    @Test
    fun keysAreNotInTheText() {
        val text = Settings(apiKey = "sk-secret", exaApiKey = "exa-secret").toString()
        assertFalse(text, "secret" in text)
    }
}
