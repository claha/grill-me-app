package com.claha.grillme.settings

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Encrypts short secrets as text. Both calls may throw any exception, and may be slow. */
internal interface SecretCipher {
    fun encrypt(secret: String): String
    fun decrypt(encrypted: String): String
}

/** Where [AesGcmCipher] gets its key. */
internal interface SecretKeySource {
    /** Null when there is no key yet, or it was lost. */
    fun existing(): SecretKey?

    /** Makes a new key, replacing any existing one. */
    fun create(): SecretKey
}

/** Text is Base64 of the 12-byte IV followed by the AES-GCM output. */
internal class AesGcmCipher(private val keys: SecretKeySource) : SecretCipher {
    override fun encrypt(secret: String): String {
        val cipher = try {
            encryptor(keys.existing() ?: keys.create())
        } catch (_: Exception) {
            // The saved key can be unreadable or invalid for good, so start over with a new one.
            encryptor(keys.create())
        }
        return Base64.encodeToString(cipher.iv + cipher.doFinal(secret.toByteArray()), Base64.NO_WRAP)
    }

    override fun decrypt(encrypted: String): String {
        val key = keys.existing() ?: throw GeneralSecurityException("The encryption key is gone")
        val bytes = Base64.decode(encrypted, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, bytes, 0, IV_BYTES))
        return String(cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES))
    }

    // The keystore insists on choosing the IV itself.
    private fun encryptor(key: SecretKey) =
        Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key) }

    private companion object {
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
    }
}

/** A key that never leaves the Android Keystore. */
internal class AndroidKeystoreKey(private val alias: String) : SecretKeySource {
    override fun existing(): SecretKey? =
        KeyStore.getInstance(PROVIDER).apply { load(null) }.getKey(alias, null) as SecretKey?

    override fun create(): SecretKey {
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).apply { init(spec) }.generateKey()
    }

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
    }
}
