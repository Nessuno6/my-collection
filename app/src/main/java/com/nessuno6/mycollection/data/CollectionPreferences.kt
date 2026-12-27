package com.nessuno6.mycollection.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.serialization.Serializable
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

enum class ThinkingLevel(val apiValue: String?, val label: String) {
    AUTO(null, "Auto"),
    MINIMAL("MINIMAL", "Minimal"),
    LOW("LOW", "Low"),
    MEDIUM("MEDIUM", "Medium"),
    HIGH("HIGH", "High"),
    XHIGH("XHIGH", "XHigh"),
    ;

    companion object {
        fun fromName(raw: String?): ThinkingLevel =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: AUTO
    }
}

@Serializable
enum class AnalysisStepKind {
    PEER,
    ON_DEVICE,
    API_KEY,
}

@Serializable
data class AnalysisPriorityStep(
    val id: String,
    val kind: AnalysisStepKind,
    val enabled: Boolean = true,
    val peerId: String = "",
    val peerName: String = "",
    val isPc: Boolean = false,
    val requireCharging: Boolean = true,
) {
    companion object {
        const val ID_ON_DEVICE = "on_device"
        const val ID_API_KEY = "api_key"
        fun peerStepId(peerId: String): String = "peer:$peerId"
    }
}

enum class CaptureAnalysisMode(
    val key: String,
    val label: String,
    val shortLabel: String,
    val summary: String,
) {
    PRIORITY_LADDER(
        key = "PRIORITY_LADDER",
        label = "Priority ladder (On-demand)",
        shortLabel = "Priority ladder",
        summary = "Try each enabled option in order (e.g. tablet if charging → desktop PC → this device → API key)",
    ),
    IMMEDIATE_ON_DEVICE(
        key = "IMMEDIATE_ON_DEVICE",
        label = "Right away (On-device)",
        shortLabel = "On-device",
        summary = "Analyze captures immediately on this device (Qwen 3.5 / AICore)",
    ),
    IMMEDIATE_PEER_OFFLOAD(
        key = "IMMEDIATE_PEER_OFFLOAD",
        label = "Right away (Other device)",
        shortLabel = "Other device",
        summary = "Offload AI to a charging paired device over Wi-Fi or 5G; asks in My Collection if none is connected",
    ),
    IMMEDIATE_API(
        key = "IMMEDIATE_API",
        label = "Right away (API key)",
        shortLabel = "API key",
        summary = "Analyze captures immediately using your Gemini API key",
    ),
    OVERNIGHT(
        key = "OVERNIGHT",
        label = "During the night",
        shortLabel = "Overnight",
        summary = "Save instantly and batch-analyze while charging overnight",
    ),
    ;

    companion object {
        fun fromKey(raw: String?): CaptureAnalysisMode =
            entries.firstOrNull { it.key.equals(raw, ignoreCase = true) } ?: PRIORITY_LADDER
    }
}

data class GeminiModelOption(
    val id: String,
    val displayName: String,
    val group: String,
    val supportsThinking: Boolean = true,
    val supportsXHigh: Boolean = false,
    val defaultThinking: ThinkingLevel = ThinkingLevel.MEDIUM,
)

class CollectionPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("my_collection_prefs", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    var geminiModel: String
        get() {
            val raw = prefs.getString("gemini_model", DEFAULT_GEMINI_MODEL).orEmpty().trim()
            return if (raw.isBlank() || raw.equals("gemini-4-hydrogen", ignoreCase = true)) {
                DEFAULT_GEMINI_MODEL
            } else {
                raw
            }
        }
        set(value) {
            val clean = value.trim()
            val resolved = if (clean.isBlank() || clean.equals("gemini-4-hydrogen", ignoreCase = true)) {
                DEFAULT_GEMINI_MODEL
            } else {
                clean
            }
            prefs.edit().putString("gemini_model", resolved).apply()
        }

    fun getThinkingLevel(modelId: String): ThinkingLevel {
        val stored = prefs.getString("thinking_level_$modelId", null)
        if (stored != null) return ThinkingLevel.fromName(stored)
        return MODEL_CATALOG.firstOrNull { it.id == modelId }?.defaultThinking ?: ThinkingLevel.AUTO
    }

    fun setThinkingLevel(modelId: String, level: ThinkingLevel) {
        prefs.edit().putString("thinking_level_$modelId", level.name).apply()
    }

    fun getAllThinkingLevels(modelIds: Collection<String>): Map<String, ThinkingLevel> =
        modelIds.associateWith { getThinkingLevel(it) }

    var captureAnalysisMode: CaptureAnalysisMode
        get() {
            val parsed = CaptureAnalysisMode.fromKey(
                prefs.getString("capture_analysis_mode", CaptureAnalysisMode.PRIORITY_LADDER.key),
            )
            return if (parsed == CaptureAnalysisMode.OVERNIGHT) {
                CaptureAnalysisMode.OVERNIGHT
            } else {
                CaptureAnalysisMode.PRIORITY_LADDER
            }
        }
        set(value) = prefs.edit().putString("capture_analysis_mode", value.key).apply()

    var analysisPriorityLadder: List<AnalysisPriorityStep>
        get() {
            val raw = prefs.getString(KEY_PRIORITY_LADDER, null)
            if (raw.isNullOrBlank()) return defaultPriorityLadder(emptyList())
            return runCatching {
                json.decodeFromString<List<AnalysisPriorityStep>>(raw)
            }.getOrDefault(defaultPriorityLadder(emptyList()))
        }
        set(value) {
            val normalized = ensureCoreSteps(value)
            prefs.edit().putString(KEY_PRIORITY_LADDER, json.encodeToString(normalized)).apply()
        }

    fun hasSavedPriorityLadder(): Boolean = !prefs.getString(KEY_PRIORITY_LADDER, null).isNullOrBlank()

    fun reconcilePriorityLadder(
        knownPeers: List<com.nessuno6.mycollection.si.PeerDeviceSnapshot>,
    ): List<AnalysisPriorityStep> {
        if (!hasSavedPriorityLadder()) {
            val initial = defaultPriorityLadder(knownPeers)
            if (knownPeers.isNotEmpty()) {
                analysisPriorityLadder = initial
            }
            return initial
        }
        val current = analysisPriorityLadder.toMutableList()
        val byPeerId = knownPeers.associateBy { it.peerId }
        var changed = false

        // Update names / PC flag for already-known peers without disturbing user ordering
        for (i in current.indices) {
            val step = current[i]
            if (step.kind == AnalysisStepKind.PEER) {
                val fresh = byPeerId[step.peerId]
                if (fresh != null) {
                    val updated = step.copy(
                        peerName = fresh.peerName.ifBlank { step.peerName },
                        isPc = fresh.isPc,
                        requireCharging = if (fresh.isPc) false else step.requireCharging,
                    )
                    if (updated != step) {
                        current[i] = updated
                        changed = true
                    }
                }
            }
        }

        // Insert any newly paired peers in smart default slots:
        // non-PC devices (e.g. Tab S12 Ultra) before the first PC peer or before On-device;
        // PC devices right before On-device.
        val existingIds = current.map { it.id }.toSet()
        val newPeers = knownPeers
            .filter { AnalysisPriorityStep.peerStepId(it.peerId) !in existingIds }
            .sortedWith(compareBy<com.nessuno6.mycollection.si.PeerDeviceSnapshot> { it.isPc }.thenBy { it.peerName.lowercase() })

        for (peer in newPeers) {
            val newStep = AnalysisPriorityStep(
                id = AnalysisPriorityStep.peerStepId(peer.peerId),
                kind = AnalysisStepKind.PEER,
                enabled = true,
                peerId = peer.peerId,
                peerName = peer.peerName.ifBlank { "Paired device" },
                isPc = peer.isPc,
                requireCharging = !peer.isPc,
            )
            val insertIdx = if (!peer.isPc) {
                val firstPcIdx = current.indexOfFirst { it.kind == AnalysisStepKind.PEER && it.isPc }
                val firstNonPeerIdx = current.indexOfFirst { it.kind != AnalysisStepKind.PEER }
                when {
                    firstPcIdx >= 0 -> firstPcIdx
                    firstNonPeerIdx >= 0 -> firstNonPeerIdx
                    else -> current.size
                }
            } else {
                val firstNonPeerIdx = current.indexOfFirst { it.kind != AnalysisStepKind.PEER }
                if (firstNonPeerIdx >= 0) firstNonPeerIdx else current.size
            }
            current.add(insertIdx, newStep)
            changed = true
        }

        val normalized = ensureCoreSteps(current)
        if (changed || normalized.size != current.size) {
            analysisPriorityLadder = normalized
        }
        return normalized
    }

    fun resetPriorityLadder(
        knownPeers: List<com.nessuno6.mycollection.si.PeerDeviceSnapshot>,
    ): List<AnalysisPriorityStep> {
        val mergedPeers = if (knownPeers.isNotEmpty()) {
            knownPeers
        } else {
            analysisPriorityLadder
                .filter { it.kind == AnalysisStepKind.PEER && it.peerId.isNotBlank() }
                .map {
                    com.nessuno6.mycollection.si.PeerDeviceSnapshot(
                        peerId = it.peerId,
                        peerName = it.peerName,
                        isPc = it.isPc,
                    )
                }
        }
        val fresh = defaultPriorityLadder(mergedPeers)
        analysisPriorityLadder = fresh
        return fresh
    }

    private fun ensureCoreSteps(steps: List<AnalysisPriorityStep>): List<AnalysisPriorityStep> {
        val out = steps.distinctBy { it.id }.toMutableList()
        if (out.none { it.kind == AnalysisStepKind.ON_DEVICE }) {
            out.add(
                AnalysisPriorityStep(
                    id = AnalysisPriorityStep.ID_ON_DEVICE,
                    kind = AnalysisStepKind.ON_DEVICE,
                    enabled = true,
                    requireCharging = false,
                ),
            )
        }
        if (out.none { it.kind == AnalysisStepKind.API_KEY }) {
            out.add(
                AnalysisPriorityStep(
                    id = AnalysisPriorityStep.ID_API_KEY,
                    kind = AnalysisStepKind.API_KEY,
                    enabled = true,
                    requireCharging = false,
                ),
            )
        }
        return out
    }

    private fun defaultPriorityLadder(
        knownPeers: List<com.nessuno6.mycollection.si.PeerDeviceSnapshot>,
    ): List<AnalysisPriorityStep> {
        val out = mutableListOf<AnalysisPriorityStep>()
        // 1. Mobile / tablet paired devices first (requireCharging = true by default, e.g. Tab S12 Ultra if charging)
        knownPeers
            .filter { !it.isPc }
            .sortedBy { it.peerName.lowercase() }
            .forEach { p ->
                out.add(
                    AnalysisPriorityStep(
                        id = AnalysisPriorityStep.peerStepId(p.peerId),
                        kind = AnalysisStepKind.PEER,
                        enabled = true,
                        peerId = p.peerId,
                        peerName = p.peerName.ifBlank { "Paired device" },
                        isPc = false,
                        requireCharging = true,
                    ),
                )
            }
        // 2. Desktop PC paired devices second (always plugged in)
        knownPeers
            .filter { it.isPc }
            .sortedBy { it.peerName.lowercase() }
            .forEach { p ->
                out.add(
                    AnalysisPriorityStep(
                        id = AnalysisPriorityStep.peerStepId(p.peerId),
                        kind = AnalysisStepKind.PEER,
                        enabled = true,
                        peerId = p.peerId,
                        peerName = p.peerName.ifBlank { "Desktop PC" },
                        isPc = true,
                        requireCharging = false,
                    ),
                )
            }
        // 3. On-device local model
        out.add(
            AnalysisPriorityStep(
                id = AnalysisPriorityStep.ID_ON_DEVICE,
                kind = AnalysisStepKind.ON_DEVICE,
                enabled = true,
                requireCharging = false,
            ),
        )
        // 4. Gemini Cloud API key
        out.add(
            AnalysisPriorityStep(
                id = AnalysisPriorityStep.ID_API_KEY,
                kind = AnalysisStepKind.API_KEY,
                enabled = true,
                requireCharging = false,
            ),
        )
        return out
    }

    var autoAnalyzeOnCapture: Boolean
        get() = captureAnalysisMode != CaptureAnalysisMode.OVERNIGHT
        set(value) {
            captureAnalysisMode = if (value) CaptureAnalysisMode.PRIORITY_LADDER else CaptureAnalysisMode.OVERNIGHT
        }

    var includeSystemIntelligenceInAskAi: Boolean
        get() = prefs.getBoolean("include_si_in_ask_ai", true)
        set(value) = prefs.edit().putBoolean("include_si_in_ask_ai", value).apply()

    var autoSyncSiScreenshots: Boolean
        get() = prefs.getBoolean("auto_sync_si_screenshots", false)
        set(value) = prefs.edit().putBoolean("auto_sync_si_screenshots", value).apply()

    var screenPrivacyInPrivateVault: Boolean
        get() = prefs.getBoolean("screen_privacy_private_vault", true)
        set(value) = prefs.edit().putBoolean("screen_privacy_private_vault", value).apply()

    var saveCapturesToGallery: Boolean
        get() = prefs.getBoolean("save_captures_to_gallery", true)
        set(value) = prefs.edit().putBoolean("save_captures_to_gallery", value).apply()

    var appLanguageCode: String
        get() = prefs.getString("app_language_code", "").orEmpty()
        set(value) = prefs.edit().putString("app_language_code", value).apply()

    // ─── AI & API Key Privacy Controls ───────────────────────────────────────────

    var aiPrivacyMode: AiPrivacyMode
        get() = AiPrivacyMode.fromKey(prefs.getString("ai_privacy_mode", AiPrivacyMode.PRIVATE_HYBRID.key))
        set(value) = prefs.edit().putString("ai_privacy_mode", value.key).apply()

    var allowCollectionItemsInCloud: Boolean
        get() = prefs.getBoolean("cloud_allow_collection", true)
        set(value) = prefs.edit().putBoolean("cloud_allow_collection", value).apply()

    var allowCalendarInCloud: Boolean
        get() = prefs.getBoolean("cloud_allow_calendar", false)
        set(value) = prefs.edit().putBoolean("cloud_allow_calendar", value).apply()

    var allowNotificationsContactsInCloud: Boolean
        get() = prefs.getBoolean("cloud_allow_notif_contacts", false)
        set(value) = prefs.edit().putBoolean("cloud_allow_notif_contacts", value).apply()

    var allowPhotosFilesInCloud: Boolean
        get() = prefs.getBoolean("cloud_allow_photos_files", false)
        set(value) = prefs.edit().putBoolean("cloud_allow_photos_files", value).apply()

    var redactPiiBeforeCloud: Boolean
        get() = prefs.getBoolean("cloud_redact_pii", true)
        set(value) = prefs.edit().putBoolean("cloud_redact_pii", value).apply()

    var confirmBeforeCloudSend: Boolean
        get() = prefs.getBoolean("cloud_confirm_before_send", false)
        set(value) = prefs.edit().putBoolean("cloud_confirm_before_send", value).apply()

    var lastUpdateCheckMs: Long
        get() = prefs.getLong("last_update_check_ms", 0L)
        set(value) = prefs.edit().putLong("last_update_check_ms", value).apply()

    var lastSiSyncMs: Long
        get() = prefs.getLong("last_si_sync_ms", 0L)
        set(value) = prefs.edit().putLong("last_si_sync_ms", value).apply()

    var lastBesSyncMs: Long
        get() = prefs.getLong("last_bes_sync_ms", 0L)
        set(value) = prefs.edit().putLong("last_bes_sync_ms", value).apply()

    var lastBesSyncPeer: String
        get() = prefs.getString("last_bes_sync_peer", "").orEmpty()
        set(value) = prefs.edit().putString("last_bes_sync_peer", value).apply()

    var lastBesSyncSummary: String
        get() = prefs.getString("last_bes_sync_summary", "").orEmpty()
        set(value) = prefs.edit().putString("last_bes_sync_summary", value).apply()

    var activeKeyCursor: Int
        get() = prefs.getInt("active_key_cursor", 0)
        set(value) = prefs.edit().putInt("active_key_cursor", value.coerceAtLeast(0)).apply()

    companion object {
        private const val KEY_PRIORITY_LADDER = "analysis_priority_ladder_v1"
        const val DEFAULT_GEMINI_MODEL = "gemini-helium"
        val MODEL_CATALOG = listOf(
            GeminiModelOption("gemini-helium", "Gemini Helium", "Gemini 4", supportsThinking = true, supportsXHigh = true, defaultThinking = ThinkingLevel.HIGH),
            GeminiModelOption("gemini-4-neon", "Gemini 4 Neon", "Gemini 4", supportsThinking = true, supportsXHigh = true, defaultThinking = ThinkingLevel.HIGH),
            GeminiModelOption("gemini-4-carbon", "Gemini 4 Carbon", "Gemini 4", supportsThinking = true, supportsXHigh = false, defaultThinking = ThinkingLevel.MEDIUM),
            GeminiModelOption("gemini-4-argon", "Gemini 4 Argon", "Gemini 4", supportsThinking = true, supportsXHigh = false, defaultThinking = ThinkingLevel.MEDIUM),
            GeminiModelOption("gemini-3.8-flash", "Gemini 3.8 Flash", "Gemini 3", supportsThinking = true, supportsXHigh = false, defaultThinking = ThinkingLevel.MEDIUM),
            GeminiModelOption("gemini-3.5-flash-lite", "Gemini 3.5 Flash-Lite", "Gemini 3", supportsThinking = true, supportsXHigh = false, defaultThinking = ThinkingLevel.MINIMAL),
            GeminiModelOption("gemma-4-31b-it", "Gemma 4 31B", "Open", supportsThinking = false, supportsXHigh = false, defaultThinking = ThinkingLevel.AUTO),
        )
        val PRESET_MODELS: List<String> = MODEL_CATALOG.map { it.id }
    }
}
