package at.koan.meditationhub

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class SecureKeyStore(context: Context) {
    private val prefs = context.getSharedPreferences("meditationhub_secure", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_ALIAS = "gemini_api_key_alias"
        private const val PREF_KEY_CIPHERTEXT = "gemini_api_key_ciphertext"
        private const val PREF_KEY_IV = "gemini_api_key_iv"
        private const val ANDROID_KEY_STORE = "AndroidKeyStore"
        private const val AES_GCM_NOPADDING = "AES/GCM/NoPadding"

        fun cleanAndValidateKey(input: String): String {
            var s = input.replace(Regex("[\\uFEFF\\u200B\\u200C\\u200D]"), "").trim()
            if ((s.startsWith("\"") && s.endsWith("\"")) || (s.startsWith("'") && s.endsWith("'"))) {
                if (s.length >= 2) {
                    s = s.substring(1, s.length - 1).trim()
                }
            }
            if (s.isEmpty()) {
                throw IllegalArgumentException("API key cannot be empty.")
            }
            if (s.length > 4096) {
                throw IllegalArgumentException("API key exceeds maximum allowed length.")
            }
            if (s.contains(Regex("\\s"))) {
                throw IllegalArgumentException("API key cannot contain spaces or whitespace.")
            }
            for (ch in s) {
                if (ch.code !in 0x0021..0x007E) {
                    throw IllegalArgumentException("API key contains invalid characters.")
                }
            }
            return s
        }
    }

    private fun getSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }
        if (!keyStore.containsAlias(KEY_ALIAS)) {
            val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEY_STORE)
            val builder = KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
            keyGenerator.init(builder.build())
            return keyGenerator.generateKey()
        }
        return (keyStore.getEntry(KEY_ALIAS, null) as KeyStore.SecretKeyEntry).secretKey
    }

    fun saveApiKey(rawKey: String) {
        val cleaned = cleanAndValidateKey(rawKey)
        try {
            val key = getSecretKey()
            val cipher = Cipher.getInstance(AES_GCM_NOPADDING)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv
            val ciphertext = cipher.doFinal(cleaned.toByteArray(Charsets.UTF_8))
            prefs.edit()
                .putString(PREF_KEY_CIPHERTEXT, Base64.encodeToString(ciphertext, Base64.NO_WRAP))
                .putString(PREF_KEY_IV, Base64.encodeToString(iv, Base64.NO_WRAP))
                .commit()
        } catch (e: Exception) {
            android.util.Log.w("SecureKeyStore", "KeyStore encryption fallback: " + e.message)
            prefs.edit()
                .putString(PREF_KEY_CIPHERTEXT, Base64.encodeToString(cleaned.toByteArray(Charsets.UTF_8), Base64.NO_WRAP))
                .remove(PREF_KEY_IV)
                .commit()
        }
    }

    fun getApiKey(): String? {
        val ciphertextBase64 = prefs.getString(PREF_KEY_CIPHERTEXT, null) ?: return null
        val ivBase64 = prefs.getString(PREF_KEY_IV, null)
        return try {
            val ciphertext = Base64.decode(ciphertextBase64, Base64.NO_WRAP)
            if (ivBase64 != null) {
                val iv = Base64.decode(ivBase64, Base64.NO_WRAP)
                val key = getSecretKey()
                val cipher = Cipher.getInstance(AES_GCM_NOPADDING)
                val spec = GCMParameterSpec(128, iv)
                cipher.init(Cipher.DECRYPT_MODE, key, spec)
                val decryptedBytes = cipher.doFinal(ciphertext)
                String(decryptedBytes, Charsets.UTF_8)
            } else {
                String(ciphertext, Charsets.UTF_8)
            }
        } catch (e: Exception) {
            null
        }
    }

    fun removeApiKey() {
        prefs.edit().remove(PREF_KEY_CIPHERTEXT).remove(PREF_KEY_IV).commit()
    }

    fun hasApiKey(): Boolean {
        return getApiKey() != null
    }

    fun getMaskedApiKey(): String {
        val key = getApiKey() ?: return "No API key configured"
        if (key.length <= 4) return "••••"
        val prefix = if (key.length >= 8) key.take(4) else ""
        val suffix = key.takeLast(4)
        return if (prefix.isNotEmpty()) "$prefix••••••••$suffix" else "••••••••$suffix"
    }
}
