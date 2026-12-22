package com.nessuno6.mycollection.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts Gemini API keys at rest using an Android Keystore AES-256-GCM key.
 */
class EncryptedKeyStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    fun loadKeys(): List<GeminiApiKeyEntry> {
        val raw = prefs.getString(KEY_BLOB, null) ?: return emptyList()
        return runCatching {
            val plaintext = decrypt(raw)
            json.decodeFromString<List<GeminiApiKeyEntry>>(plaintext)
        }.getOrDefault(emptyList())
    }

    fun saveKeys(keys: List<GeminiApiKeyEntry>) {
        val plaintext = json.encodeToString(keys)
        val encrypted = encrypt(plaintext)
        prefs.edit().putString(KEY_BLOB, encrypted).apply()
    }

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun encrypt(plaintext: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(1 + iv.size + ciphertext.size)
        combined[0] = iv.size.toByte()
        System.arraycopy(iv, 0, combined, 1, iv.size)
        System.arraycopy(ciphertext, 0, combined, 1 + iv.size, ciphertext.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String): String {
        val combined = Base64.decode(encoded, Base64.NO_WRAP)
        val ivLen = combined[0].toInt() and 0xFF
        val iv = combined.copyOfRange(1, 1 + ivLen)
        val ciphertext = combined.copyOfRange(1 + ivLen, combined.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        val plainBytes = cipher.doFinal(ciphertext)
        return String(plainBytes, Charsets.UTF_8)
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "my_collection_gemini_keys_aes_gcm"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val PREFS_NAME = "my_collection_secure_vault"
        private const val KEY_BLOB = "encrypted_gemini_keys_v1"
    }
}

class CollectionPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("my_collection_prefs", Context.MODE_PRIVATE)

    var geminiModel: String
        get() = prefs.getString("gemini_model", DEFAULT_GEMINI_MODEL).orEmpty().ifBlank { DEFAULT_GEMINI_MODEL }
        set(value) = prefs.edit().putString("gemini_model", value.trim().ifBlank { DEFAULT_GEMINI_MODEL }).apply()

    var deepGeminiModel: String
        get() = prefs.getString("deep_gemini_model", DEFAULT_DEEP_MODEL).orEmpty().ifBlank { DEFAULT_DEEP_MODEL }
        set(value) = prefs.edit().putString("deep_gemini_model", value.trim().ifBlank { DEFAULT_DEEP_MODEL }).apply()

    var autoAnalyzeOnCapture: Boolean
        get() = prefs.getBoolean("auto_analyze_capture", false)
        set(value) = prefs.edit().putBoolean("auto_analyze_capture", value).apply()

    var includeSystemIntelligenceInAskAi: Boolean
        get() = prefs.getBoolean("include_si_in_ask_ai", true)
        set(value) = prefs.edit().putBoolean("include_si_in_ask_ai", value).apply()

    var autoSyncSiScreenshots: Boolean
        get() = prefs.getBoolean("auto_sync_si_screenshots", false)
        set(value) = prefs.edit().putBoolean("auto_sync_si_screenshots", value).apply()

    var screenPrivacyInPrivateVault: Boolean
        get() = prefs.getBoolean("screen_privacy_private_vault", true)
        set(value) = prefs.edit().putBoolean("screen_privacy_private_vault", value).apply()

    var lastUpdateCheckMs: Long
        get() = prefs.getLong("last_update_check_ms", 0L)
        set(value) = prefs.edit().putLong("last_update_check_ms", value).apply()

    var lastSiSyncMs: Long
        get() = prefs.getLong("last_si_sync_ms", 0L)
        set(value) = prefs.edit().putLong("last_si_sync_ms", value).apply()

    var activeKeyCursor: Int
        get() = prefs.getInt("active_key_cursor", 0)
        set(value) = prefs.edit().putInt("active_key_cursor", value.coerceAtLeast(0)).apply()

    companion object {
        const val DEFAULT_GEMINI_MODEL = "gemini-flash-latest"
        const val DEFAULT_DEEP_MODEL = "gemini-3.1-pro-preview"
        val PRESET_MODELS = listOf(
            "gemini-flash-latest",
            "gemini-3.8-flash",
            "gemini-3.5-flash-lite",
            "gemini-3.1-pro-preview",
            "gemini-4-hydrogen",
            "gemini-4-neon",
            "gemini-4-carbon",
            "gemma-4-31b-it",
        )
    }
}
