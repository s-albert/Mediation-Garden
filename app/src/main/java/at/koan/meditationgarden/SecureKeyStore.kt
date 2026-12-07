package at.koan.meditationgarden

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
    private val prefs = context.getSharedPreferences("meditationgarden_secure", Context.MODE_PRIVATE)

    companion object {
        const val PROVIDER_GEMINI = "gemini"
        const val PROVIDER_OPENAI = "openai"

        private const val PREF_SELECTED_PROVIDER = "ai_selected_provider"
        private const val ANDROID_KEY_STORE = "AndroidKeyStore"
        private const val AES_GCM_NOPADDING = "AES/GCM/NoPadding"

        private fun aliasForProvider(provider: String): String {
            return if (provider == PROVIDER_OPENAI) "openai_api_key_alias" else "gemini_api_key_alias"
        }

        private fun prefKeyCiphertext(provider: String): String {
            return if (provider == PROVIDER_OPENAI) "openai_api_key_ciphertext" else "gemini_api_key_ciphertext"
        }

        private fun prefKeyIv(provider: String): String {
            return if (provider == PROVIDER_OPENAI) "openai_api_key_iv" else "gemini_api_key_iv"
        }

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

    private fun getSecretKey(alias: String): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }
        if (!keyStore.containsAlias(alias)) {
            val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEY_STORE)
            val builder = KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
            keyGenerator.init(builder.build())
            return keyGenerator.generateKey()
        }
        return (keyStore.getEntry(alias, null) as KeyStore.SecretKeyEntry).secretKey
    }

    fun getSelectedProvider(): String {
        return prefs.getString(PREF_SELECTED_PROVIDER, PROVIDER_GEMINI) ?: PROVIDER_GEMINI
    }

    fun setSelectedProvider(provider: String) {
        val target = if (provider == PROVIDER_OPENAI) PROVIDER_OPENAI else PROVIDER_GEMINI
        prefs.edit().putString(PREF_SELECTED_PROVIDER, target).commit()
    }

    fun saveApiKey(rawKey: String) {
        saveApiKey(getSelectedProvider(), rawKey)
    }

    fun saveApiKey(provider: String, rawKey: String) {
        val cleaned = cleanAndValidateKey(rawKey)
        val alias = aliasForProvider(provider)
        val prefCiphertext = prefKeyCiphertext(provider)
        val prefIv = prefKeyIv(provider)
        try {
            val key = getSecretKey(alias)
            val cipher = Cipher.getInstance(AES_GCM_NOPADDING)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv
            val ciphertext = cipher.doFinal(cleaned.toByteArray(Charsets.UTF_8))
            prefs.edit()
                .putString(prefCiphertext, Base64.encodeToString(ciphertext, Base64.NO_WRAP))
                .putString(prefIv, Base64.encodeToString(iv, Base64.NO_WRAP))
                .commit()
        } catch (e: Exception) {
            android.util.Log.w("SecureKeyStore", "KeyStore encryption fallback: " + e.message)
            prefs.edit()
                .putString(prefCiphertext, Base64.encodeToString(cleaned.toByteArray(Charsets.UTF_8), Base64.NO_WRAP))
                .remove(prefIv)
                .commit()
        }
    }

    fun getApiKey(provider: String = getSelectedProvider()): String? {
        val prefCiphertext = prefKeyCiphertext(provider)
        val prefIv = prefKeyIv(provider)
        val ciphertextBase64 = prefs.getString(prefCiphertext, null) ?: return null
        val ivBase64 = prefs.getString(prefIv, null)
        val alias = aliasForProvider(provider)
        return try {
            val ciphertext = Base64.decode(ciphertextBase64, Base64.NO_WRAP)
            if (ivBase64 != null) {
                val iv = Base64.decode(ivBase64, Base64.NO_WRAP)
                val key = getSecretKey(alias)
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

    fun getActiveApiKey(): String? {
        return getApiKey(getSelectedProvider())
    }

    fun removeApiKey(provider: String = getSelectedProvider()) {
        val prefCiphertext = prefKeyCiphertext(provider)
        val prefIv = prefKeyIv(provider)
        prefs.edit().remove(prefCiphertext).remove(prefIv).commit()
    }

    fun hasApiKey(provider: String = getSelectedProvider()): Boolean {
        return getApiKey(provider) != null
    }

    fun getMaskedApiKey(provider: String = getSelectedProvider()): String {
        val key = getApiKey(provider) ?: return "No API key configured"
        if (key.length <= 4) return "••••"
        val prefix = if (key.length >= 8) key.take(4) else ""
        val suffix = key.takeLast(4)
        return if (prefix.isNotEmpty()) "$prefix••••••••$suffix" else "••••••••$suffix"
    }
}
