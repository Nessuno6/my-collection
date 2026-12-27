package com.nessuno6.mycollection.si

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import androidx.core.content.ContextCompat
import com.nessuno6.mycollection.data.AiPrivacyMode
import com.nessuno6.mycollection.data.SiConnectionStatus
import com.nessuno6.mycollection.data.SiIndexedItem
import com.nessuno6.mycollection.data.SiStats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

data class LocalLlmResult(
    val reply: String,
    val modelName: String,
    val extractedOcr: String = "",
    val offloaded: Boolean = false,
    val peerName: String = "",
    val peerVia: String = "",
)

data class PeerDeviceSnapshot(
    val peerId: String,
    val peerName: String,
    val isPc: Boolean = false,
    val charging: Boolean = false,
    val batteryPct: Int = -1,
    val via: String = "offline",
    val siReady: Boolean = false,
    val llmReady: Boolean = false,
    val computeEnabled: Boolean = true,
) {
    val isOnline: Boolean
        get() = via.equals("lan", ignoreCase = true) ||
            via.equals("direct", ignoreCase = true) ||
            via.equals("internet", ignoreCase = true)

    fun viaDisplay(): String = when (via.lowercase()) {
        "lan" -> "Wi-Fi"
        "direct" -> "Wi-Fi Direct"
        "internet" -> "5G / Internet"
        else -> "Offline"
    }
}

data class PeerOffloadStatus(
    val besInstalled: Boolean = false,
    val pluginInstalled: Boolean = false,
    val paired: Boolean = false,
    val hasChargingPeer: Boolean = false,
    val peerName: String = "",
    val peerVia: String = "offline",
    val peerBattery: Int = 0,
    val peerLlmReady: Boolean = false,
    val localCharging: Boolean = false,
    val peers: List<PeerDeviceSnapshot> = emptyList(),
) {
    fun summaryLabel(): String = when {
        !besInstalled -> "Install Better Ecosystem Services to offload to another device"
        !pluginInstalled -> "Install the Intelligence plugin in Better Ecosystem Services"
        !paired -> "Pair a second device in Better Ecosystem Services"
        hasChargingPeer -> {
            val link = when (peerVia.lowercase()) {
                "lan" -> "Wi-Fi"
                "direct" -> "Wi-Fi Direct"
                "internet" -> "5G / Internet relay"
                else -> peerVia
            }
            val pct = if (peerBattery > 0) " · $peerBattery%" else ""
            "Ready · ${peerName.ifBlank { "Paired device" }} (charging$pct · $link)"
        }
        else -> "No charging paired device connected right now — My Collection will ask you"
    }
}

class PeerOffloadUnavailableException(
    message: String,
    val extractedOcr: String = "",
) : IllegalStateException(message)

data class SiAiConfig(
    val hasApiKeys: Boolean = false,
    val activeKeyCount: Int = 0,
    val geminiModel: String = "gemini-helium",
    val geminiModelDisplay: String = "Gemini Helium",
    val thinkingLevel: String = "HIGH",
    val thinkingLabel: String = "High",
    val privacyMode: AiPrivacyMode = AiPrivacyMode.PRIVATE_HYBRID,
    val allowCollectionInCloud: Boolean = true,
    val allowCalendarInCloud: Boolean = false,
    val allowNotifContactsInCloud: Boolean = false,
    val allowPhotosFilesInCloud: Boolean = false,
    val redactPii: Boolean = true,
    val confirmBeforeSend: Boolean = false,
    val localLlmReady: Boolean = false,
    val localLlmName: String = "",
    val cloudBackupEnabled: Boolean = false,
    val cloudBackupSignedIn: Boolean = false,
    val cloudBackupLastMs: Long = 0L,
    val cloudBackupSummary: String = "",
) {
    fun modelSummary(): String =
        if (thinkingLabel.isNotBlank() && !thinkingLabel.equals("Auto", ignoreCase = true) && !geminiModel.startsWith("gemma-", ignoreCase = true)) {
            "$geminiModelDisplay · $thinkingLabel"
        } else {
            geminiModelDisplay
        }
}

/**
 * Client bridge into the user's System Intelligence app (`com.nessuno6.systemintelligence`).
 * Uses the `com.nessuno6.systemintelligence.provider` ContentProvider guarded by
 * `com.nessuno6.systemintelligence.permission.ACCESS_INDEXED_FILES` and respects
 * System Intelligence's Zero-Trust Privacy allowlist.
 */
class SystemIntelligenceClient(private val context: Context) {

    fun isInstalled(): Boolean = runCatching {
        context.packageManager.getPackageInfo(PACKAGE_NAME, 0)
        true
    }.getOrDefault(false)

    fun hasRuntimePermission(): Boolean =
        ContextCompat.checkSelfPermission(context, PERMISSION_ACCESS_INDEXED_FILES) ==
            PackageManager.PERMISSION_GRANTED

    fun openSystemIntelligenceApp(): Boolean = runCatching {
        val intent = context.packageManager.getLaunchIntentForPackage(PACKAGE_NAME)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } ?: return false
        context.startActivity(intent)
        true
    }.getOrDefault(false)

    /** Deep-links directly into System Intelligence's Settings -> Cloud AI & Models section. */
    fun openAiSettings(section: String = ""): Boolean {
        val targeted = runCatching {
            val intent = Intent(ACTION_OPEN_AI_SETTINGS).apply {
                setPackage(PACKAGE_NAME)
                if (section.isNotBlank()) putExtra("section", section)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
        return targeted || openSystemIntelligenceApp()
    }

    private fun <T> runBoundedIpc(timeoutMs: Long, block: () -> T): T? {
        val future = ipcProbeExecutor.submit<T>(block)
        return try {
            future.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (_: Throwable) {
            future.cancel(true)
            null
        }
    }

    suspend fun probeStatusAndStats(): Pair<SiConnectionStatus, SiStats?> = withContext(Dispatchers.IO) {
        if (!isInstalled()) return@withContext SiConnectionStatus.NOT_INSTALLED to null
        if (!hasRuntimePermission()) return@withContext SiConnectionStatus.PERMISSION_REQUIRED to null

        runBoundedIpc(4_000L) {
            try {
                val uri = Uri.parse("content://$AUTHORITY/stats")
                context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val stats = SiStats(
                            totalItems = c.getIntOrDefault("total_items", 0),
                            embeddedItems = c.getIntOrDefault("embedded_items", 0),
                            lastRunMs = c.getLongOrDefault("last_run_ms", 0L),
                            lastRunSummary = c.getStringOrEmpty("last_run_summary"),
                            modelSignature = c.getStringOrEmpty("model_signature"),
                        )
                        return@runBoundedIpc SiConnectionStatus.CONNECTED to stats
                    }
                }
                SiConnectionStatus.CONNECTED to SiStats()
            } catch (_: SecurityException) {
                SiConnectionStatus.LOCKED_IN_SI to null
            } catch (_: Exception) {
                SiConnectionStatus.LOCKED_IN_SI to null
            }
        } ?: (SiConnectionStatus.CONNECTED to null)
    }

    suspend fun fetchRecentItems(type: String? = null, limit: Int = 80): Result<List<SiIndexedItem>> =
        withContext(Dispatchers.IO) {
            if (!isInstalled()) return@withContext Result.failure(IllegalStateException("System Intelligence is not installed"))
            if (!hasRuntimePermission()) return@withContext Result.failure(SecurityException("Permission required"))

            runCatching {
                val builder = Uri.parse("content://$AUTHORITY/items").buildUpon()
                    .appendQueryParameter("limit", limit.coerceIn(1, 300).toString())
                if (!type.isNullOrBlank()) {
                    builder.appendQueryParameter("type", type)
                }
                queryItemsCursor(builder.build())
            }
        }

    suspend fun fetchRecentScreenshots(limit: Int = 60): Result<List<SiIndexedItem>> =
        withContext(Dispatchers.IO) {
            if (!isInstalled()) return@withContext Result.failure(IllegalStateException("System Intelligence is not installed"))
            if (!hasRuntimePermission()) return@withContext Result.failure(SecurityException("Permission required"))

            runCatching {
                // First fetch recent photos and pick screenshots; also try keyword search "screenshot"
                val recentPhotos = queryItemsCursor(
                    Uri.parse("content://$AUTHORITY/photos").buildUpon()
                        .appendQueryParameter("limit", (limit * 2).coerceIn(20, 300).toString())
                        .build(),
                )
                val screenshots = recentPhotos.filter { it.isLikelyScreenshot() }
                if (screenshots.size >= 8) {
                    screenshots.take(limit)
                } else {
                    val searched = queryItemsCursor(
                        Uri.parse("content://$AUTHORITY/search").buildUpon()
                            .appendQueryParameter("q", "screenshot")
                            .appendQueryParameter("type", "PHOTO")
                            .appendQueryParameter("semantic", "false")
                            .appendQueryParameter("limit", limit.toString())
                            .build(),
                    )
                    (screenshots + searched).distinctBy { it.id }.take(limit)
                }
            }
        }

    suspend fun search(query: String, type: String? = null, semantic: Boolean = true, limit: Int = 25): Result<List<SiIndexedItem>> =
        withContext(Dispatchers.IO) {
            val clean = query.trim()
            if (clean.length < 2) return@withContext Result.success(emptyList())
            if (!isInstalled() || !hasRuntimePermission()) return@withContext Result.success(emptyList())

            runCatching {
                val builder = Uri.parse("content://$AUTHORITY/search").buildUpon()
                    .appendQueryParameter("q", clean)
                    .appendQueryParameter("semantic", if (semantic) "true" else "false")
                    .appendQueryParameter("limit", limit.coerceIn(1, 100).toString())
                if (!type.isNullOrBlank()) {
                    builder.appendQueryParameter("type", type)
                }
                queryItemsCursor(builder.build())
            }
        }

    private fun queryItemsCursor(uri: Uri): List<SiIndexedItem> {
        val list = mutableListOf<SiIndexedItem>()
        context.contentResolver.query(uri, null, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val id = c.getStringOrEmpty("id")
                if (id.isBlank()) continue
                list.add(
                    SiIndexedItem(
                        id = id,
                        type = c.getStringOrEmpty("type").ifBlank { "FILE" },
                        title = c.getStringOrEmpty("title"),
                        subtitle = c.getStringOrEmpty("subtitle"),
                        shortDescription = c.getStringOrEmpty("short_description"),
                        bodyText = c.getStringOrEmpty("body_text"),
                        tags = c.getStringOrEmpty("tags"),
                        uri = c.getStringOrEmpty("uri"),
                        mimeType = c.getStringOrEmpty("mime_type"),
                        path = c.getStringOrEmpty("path"),
                        sizeBytes = c.getLongOrDefault("size_bytes", 0L),
                        timestampMs = c.getLongOrDefault("timestamp_ms", 0L),
                        score = c.getDoubleOrDefault("score", 0.5),
                        matchSource = c.getStringOrEmpty("match_source"),
                    ),
                )
            }
        }
        return list
    }

    private fun Cursor.getStringOrEmpty(col: String): String {
        val idx = getColumnIndex(col)
        return if (idx >= 0 && !isNull(idx)) getString(idx).orEmpty() else ""
    }

    private fun Cursor.getIntOrDefault(col: String, fallback: Int): Int {
        val idx = getColumnIndex(col)
        return if (idx >= 0 && !isNull(idx)) getInt(idx) else fallback
    }

    private fun Cursor.getLongOrDefault(col: String, fallback: Long): Long {
        val idx = getColumnIndex(col)
        return if (idx >= 0 && !isNull(idx)) getLong(idx) else fallback
    }

    private fun Cursor.getDoubleOrDefault(col: String, fallback: Double): Double {
        val idx = getColumnIndex(col)
        return if (idx >= 0 && !isNull(idx)) getDouble(idx) else fallback
    }

    suspend fun probeLocalLlmStatus(): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        if (!isInstalled() || !hasRuntimePermission()) return@withContext false to ""
        runBoundedIpc(4_000L) {
            runCatching {
                val bundle = context.contentResolver.call(
                    Uri.parse("content://$AUTHORITY"),
                    METHOD_LOCAL_LLM_STATUS,
                    null,
                    null,
                )
                val ready = bundle?.getBoolean("ready", false) == true
                val modelName = bundle?.getString("model_name").orEmpty()
                ready to modelName
            }.getOrDefault(false to "")
        } ?: (false to "")
    }

    /**
     * Runs an on-device prompt through System Intelligence's local LLM (Gemini Nano via AICore
     * or Qwen 3.5 via LiteRT-LM) so sensitive data like calendar events never leaves the device.
     */
    suspend fun runLocalLlm(system: String, prompt: String): Result<Pair<String, String>> =
        runLocalLlmWithMedia(system = system, prompt = prompt).map { it.reply to it.modelName }

    suspend fun probePeerOffloadStatus(
        allowInternet: Boolean = true,
        waitMs: Long = 0L,
    ): PeerOffloadStatus = withContext(Dispatchers.IO) {
        if (!isInstalled() || !hasRuntimePermission()) return@withContext PeerOffloadStatus()
        runBoundedIpc((waitMs + 4_500L).coerceAtLeast(4_500L)) {
            runCatching {
                val extras = Bundle().apply {
                    putBoolean("allow_internet", allowInternet)
                    putLong("wait_ms", waitMs)
                }
                val b = context.contentResolver.call(
                    Uri.parse("content://$AUTHORITY"),
                    METHOD_PEER_OFFLOAD_STATUS,
                    null,
                    extras,
                ) ?: return@runCatching PeerOffloadStatus()
                val peersList = parsePeersJson(b.getString("peers_json"))
                PeerOffloadStatus(
                    besInstalled = b.getBoolean("bes_installed", false),
                    pluginInstalled = b.getBoolean("plugin_installed", false),
                    paired = b.getBoolean("paired", false),
                    hasChargingPeer = b.getBoolean("has_charging_peer", false),
                    peerName = b.getString("peer_name").orEmpty(),
                    peerVia = b.getString("peer_via").orEmpty().ifBlank { "offline" },
                    peerBattery = b.getInt("peer_battery", 0),
                    peerLlmReady = b.getBoolean("peer_llm_ready", false),
                    localCharging = b.getBoolean("local_charging", false),
                    peers = peersList,
                )
            }.getOrDefault(PeerOffloadStatus())
        } ?: PeerOffloadStatus()
    }

    private fun parsePeersJson(raw: String?): List<PeerDeviceSnapshot> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = org.json.JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("peer_id").trim()
                    if (id.isBlank()) continue
                    add(
                        PeerDeviceSnapshot(
                            peerId = id,
                            peerName = o.optString("peer_name").ifBlank { "Paired device" },
                            isPc = o.optBoolean("is_pc", false),
                            charging = o.optBoolean("charging", false),
                            batteryPct = o.optInt("battery", -1),
                            via = o.optString("via").ifBlank { "offline" },
                            siReady = o.optBoolean("si_ready", false),
                            llmReady = o.optBoolean("llm_ready", false),
                            computeEnabled = o.optBoolean("compute_enabled", true),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    /**
     * Transcribes a recorded voice note strictly ON THE PHONE using the Whisper Base INT8 model
     * hosted inside System Intelligence (zero transcription models live inside My Collection).
     */
    suspend fun transcribeAudio(mediaUri: Uri): Result<String> = withContext(Dispatchers.IO) {
        if (!isInstalled()) {
            return@withContext Result.failure(IllegalStateException("System Intelligence is not installed"))
        }
        if (!hasRuntimePermission()) {
            return@withContext Result.failure(SecurityException("Connect System Intelligence in Settings first"))
        }
        runCatching {
            runCatching {
                context.grantUriPermission(PACKAGE_NAME, mediaUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val extras = Bundle().apply {
                putString("media_uri", mediaUri.toString())
            }
            val bundle = context.contentResolver.call(
                Uri.parse("content://$AUTHORITY"),
                METHOD_TRANSCRIBE_AUDIO,
                mediaUri.toString(),
                extras,
            ) ?: throw IllegalStateException("No response from System Intelligence transcriber")
            val ok = bundle.getBoolean("ok", false)
            val transcript = bundle.getString("transcript").orEmpty().trim()
            if (!ok || transcript.isBlank()) {
                val err = bundle.getString("error").orEmpty().ifBlank { "Unable to transcribe voice recording" }
                throw IllegalStateException(err)
            }
            transcript
        }
    }

    /**
     * Runs an on-device prompt (with optional image URI for on-device OCR + multimodal AICore)
     * through System Intelligence's local LLM, or offloads the OCR text to a charging paired device
     * via Better Ecosystem Services when [preferPeerOffload] is true.
     */
    suspend fun runLocalLlmWithMedia(
        system: String,
        prompt: String,
        mediaUri: Uri? = null,
        mediaKind: String? = null,
        preferOvernight: Boolean = false,
        preferPeerOffload: Boolean = false,
        allowLocalFallback: Boolean = true,
        allowInternetOffload: Boolean = true,
        targetPeerId: String = "",
        peerRequireCharging: Boolean = true,
    ): Result<LocalLlmResult> = withContext(Dispatchers.IO) {
        if (!isInstalled()) return@withContext Result.failure(IllegalStateException("System Intelligence is not installed"))
        if (!hasRuntimePermission()) return@withContext Result.failure(SecurityException("Permission required"))
        runCatching {
            if (mediaUri != null) {
                runCatching {
                    context.grantUriPermission(PACKAGE_NAME, mediaUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            }
            val extras = Bundle().apply {
                putString("system", system)
                putString("prompt", prompt)
                putBoolean("prefer_overnight", preferOvernight)
                putBoolean("prefer_peer_offload", preferPeerOffload)
                putBoolean("allow_local_fallback", allowLocalFallback)
                putBoolean("allow_internet_offload", allowInternetOffload)
                putBoolean("peer_require_charging", peerRequireCharging)
                if (targetPeerId.isNotBlank()) putString("target_peer_id", targetPeerId)
                if (mediaUri != null) putString("media_uri", mediaUri.toString())
                if (!mediaKind.isNullOrBlank()) putString("media_kind", mediaKind)
            }
            val bundle = context.contentResolver.call(
                Uri.parse("content://$AUTHORITY"),
                METHOD_RUN_LOCAL_LLM,
                prompt,
                extras,
            ) ?: throw IllegalStateException("No response from on-device model")
            val ok = bundle.getBoolean("ok", false)
            val noPeer = bundle.getBoolean("no_peer", false)
            val reply = bundle.getString("reply").orEmpty().trim()
            val modelName = bundle.getString("model_name").orEmpty().ifBlank { "On-device" }
            val extractedOcr = bundle.getString("extracted_ocr").orEmpty().trim()
            val offloaded = bundle.getBoolean("offloaded", false)
            val peerName = bundle.getString("peer_name").orEmpty()
            val peerVia = bundle.getString("peer_via").orEmpty()
            if (!ok || reply.isBlank()) {
                val err = bundle.getString("error").orEmpty().ifBlank { "On-device model unavailable" }
                if (preferPeerOffload && !allowLocalFallback && noPeer) {
                    throw PeerOffloadUnavailableException(err, extractedOcr)
                }
                throw IllegalStateException(err)
            }
            LocalLlmResult(
                reply = reply,
                modelName = modelName,
                extractedOcr = extractedOcr,
                offloaded = offloaded,
                peerName = peerName,
                peerVia = peerVia,
            )
        }
    }

    /**
     * Forwards analyzed text to System Intelligence so dated events and tasks appear in the
     * Actions approval queue (best-effort, strictly on-device).
     */
    suspend fun proposeActions(text: String, sourceId: String, sourceTitle: String): Result<Int> =
        withContext(Dispatchers.IO) {
            if (!isInstalled() || !hasRuntimePermission() || text.isBlank()) {
                return@withContext Result.success(0)
            }
            runCatching {
                val extras = Bundle().apply {
                    putString("text", text.take(2200))
                    putString("source_id", sourceId)
                    putString("source_title", sourceTitle)
                }
                val bundle = context.contentResolver.call(
                    Uri.parse("content://$AUTHORITY"),
                    METHOD_PROPOSE_ACTIONS,
                    text.take(2200),
                    extras,
                )
                bundle?.getInt("created", 0) ?: 0
            }
        }

    /**
     * Cross-app action sync: notifies System Intelligence that an action (e.g. saving a list
     * to Samsung Notes or adding a calendar event) was already executed in My Collection, so
     * any matching Pending proposal in System Intelligence is marked Approved automatically.
     */
    suspend fun markProposalCompleted(
        sourceItemId: String,
        kind: String,
        title: String,
    ): Int = withContext(Dispatchers.IO) {
        if (!isInstalled() || !hasRuntimePermission()) return@withContext 0
        runCatching {
            val extras = Bundle().apply {
                putString("source_item_id", sourceItemId)
                putString("kind", kind)
                putString("title", title)
            }
            val bundle = context.contentResolver.call(
                Uri.parse("content://$AUTHORITY"),
                METHOD_MARK_PROPOSAL_COMPLETED,
                title,
                extras,
            )
            bundle?.getInt("updated", 0) ?: 0
        }.getOrDefault(0)
    }

    suspend fun fetchAiConfig(): SiAiConfig? = withContext(Dispatchers.IO) {
        if (!isInstalled() || !hasRuntimePermission()) return@withContext null
        runBoundedIpc(4_000L) {
            runCatching {
                val b = context.contentResolver.call(
                    Uri.parse("content://$AUTHORITY"),
                    METHOD_AI_CONFIG_STATUS,
                    null,
                    null,
                ) ?: return@runCatching null
                SiAiConfig(
                    hasApiKeys = b.getBoolean("has_api_keys", false),
                    activeKeyCount = b.getInt("active_key_count", 0),
                    geminiModel = b.getString("gemini_model").orEmpty().ifBlank { "gemini-helium" },
                    geminiModelDisplay = b.getString("gemini_model_display").orEmpty().ifBlank { "Gemini Helium" },
                    thinkingLevel = b.getString("thinking_level").orEmpty().ifBlank { "AUTO" },
                    thinkingLabel = b.getString("thinking_label").orEmpty().ifBlank { "Auto" },
                    privacyMode = AiPrivacyMode.fromKey(b.getString("privacy_mode")),
                    allowCollectionInCloud = b.getBoolean("allow_collection_cloud", true),
                    allowCalendarInCloud = b.getBoolean("allow_calendar_cloud", false),
                    allowNotifContactsInCloud = b.getBoolean("allow_notif_contacts_cloud", false),
                    allowPhotosFilesInCloud = b.getBoolean("allow_photos_files_cloud", false),
                    redactPii = b.getBoolean("redact_pii", true),
                    confirmBeforeSend = b.getBoolean("confirm_before_send", false),
                    localLlmReady = b.getBoolean("local_llm_ready", false),
                    localLlmName = b.getString("local_llm_name").orEmpty(),
                    cloudBackupEnabled = b.getBoolean("cloud_backup_enabled", false),
                    cloudBackupSignedIn = b.getBoolean("cloud_backup_signed_in", false),
                    cloudBackupLastMs = b.getLong("cloud_backup_last_ms", 0L),
                    cloudBackupSummary = b.getString("cloud_backup_summary").orEmpty(),
                )
            }.getOrNull()
        }
    }

    /**
     * Executes a Cloud Gemini request via System Intelligence's encrypted API key vault and active model.
     * My Collection never stores or touches raw API keys.
     */
    suspend fun runCloudGemini(
        prompt: String,
        temperature: Double = 0.25,
        responseMimeType: String? = null,
        maxOutputTokens: Int? = null,
        mediaUri: Uri? = null,
        mediaKind: String? = null,
        audioMimeType: String? = null,
    ): Result<String> = withContext(Dispatchers.IO) {
        if (!isInstalled()) return@withContext Result.failure(IllegalStateException("Install System Intelligence to manage AI models & keys"))
        if (!hasRuntimePermission()) return@withContext Result.failure(SecurityException("Connect System Intelligence in Settings first"))
        runCatching {
            if (mediaUri != null) {
                runCatching {
                    context.grantUriPermission(PACKAGE_NAME, mediaUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            }
            val extras = Bundle().apply {
                putString("prompt", prompt)
                putDouble("temperature", temperature)
                if (!responseMimeType.isNullOrBlank()) putString("response_mime_type", responseMimeType)
                if (maxOutputTokens != null && maxOutputTokens > 0) putInt("max_output_tokens", maxOutputTokens)
                if (mediaUri != null) putString("media_uri", mediaUri.toString())
                if (!mediaKind.isNullOrBlank()) putString("media_kind", mediaKind)
                if (!audioMimeType.isNullOrBlank()) putString("audio_mime_type", audioMimeType)
            }
            val bundle = context.contentResolver.call(
                Uri.parse("content://$AUTHORITY"),
                METHOD_RUN_CLOUD_GEMINI,
                prompt,
                extras,
            ) ?: throw IllegalStateException("System Intelligence returned no response")
            val ok = bundle.getBoolean("ok", false)
            val reply = bundle.getString("reply").orEmpty()
            if (!ok || reply.isBlank()) {
                val err = bundle.getString("error").orEmpty().ifBlank { "Cloud AI request failed in System Intelligence" }
                throw IllegalStateException(err)
            }
            reply
        }
    }

    companion object {
        private val ipcProbeExecutor = Executors.newCachedThreadPool()
        const val PACKAGE_NAME = "com.nessuno6.systemintelligence"
        const val AUTHORITY = "com.nessuno6.systemintelligence.provider"
        const val PERMISSION_ACCESS_INDEXED_FILES =
            "com.nessuno6.systemintelligence.permission.ACCESS_INDEXED_FILES"
        const val METHOD_LOCAL_LLM_STATUS = "local_llm_status"
        const val METHOD_TRANSCRIBE_AUDIO = "transcribe_audio"
        const val METHOD_RUN_LOCAL_LLM = "run_local_llm"
        const val METHOD_PEER_OFFLOAD_STATUS = "peer_offload_status"
        const val METHOD_PROPOSE_ACTIONS = "propose_actions"
        const val METHOD_MARK_PROPOSAL_COMPLETED = "mark_proposal_completed"
        const val METHOD_AI_CONFIG_STATUS = "ai_config_status"
        const val METHOD_RUN_CLOUD_GEMINI = "run_cloud_gemini"
        const val ACTION_OPEN_AI_SETTINGS = "com.nessuno6.systemintelligence.ACTION_OPEN_AI_SETTINGS"
    }
}
