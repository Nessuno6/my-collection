package com.nessuno6.mycollection.ai

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import com.nessuno6.mycollection.capture.CaptureHelper
import com.nessuno6.mycollection.data.AiPrivacyMode
import com.nessuno6.mycollection.data.AnalysisPriorityStep
import com.nessuno6.mycollection.data.AnalysisStepKind
import com.nessuno6.mycollection.data.AskAiMessage
import com.nessuno6.mycollection.data.CaptureAnalysisMode
import com.nessuno6.mycollection.data.CollectionItem
import com.nessuno6.mycollection.data.CollectionPreferences
import com.nessuno6.mycollection.data.ContextualAction
import com.nessuno6.mycollection.data.ContextualActionType
import com.nessuno6.mycollection.data.ItemType
import com.nessuno6.mycollection.data.SiIndexedItem
import com.nessuno6.mycollection.si.PeerOffloadUnavailableException
import com.nessuno6.mycollection.si.SystemIntelligenceClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class GeminiItemAnalysis(
    val title: String = "",
    val summary: String = "",
    val extractedText: String = "",
    val tags: List<String> = emptyList(),
    val suggestedCollection: String = "",
    val actions: List<GeminiRawAction> = emptyList(),
)

data class ItemAnalysisOutcome(
    val analysis: GeminiItemAnalysis,
    val engineLabel: String,
    val isOnDevice: Boolean,
    val isOffloaded: Boolean = false,
)

@Serializable
data class GeminiRawAction(
    val type: String = "",
    val label: String = "",
    val value: String = "",
    val extra: String = "",
)

@Serializable
data class GeminiAskResponse(
    val answer: String = "",
    val citedIds: List<String> = emptyList(),
)

enum class AnalysisEnginePreference {
    AUTO,
    PRIORITY_LADDER,
    ON_DEVICE_ONLY,
    PEER_OFFLOAD_ONLY,
    CLOUD_PREFERRED,
}

/**
 * Delegates AI analysis & Ask AI through System Intelligence, routing between:
 * - Cloud Gemini (when API keys are configured, allowed by AI Privacy policy, and selected)
 * - On-device Local Models (Qwen 3.5 / AICore Gemini Nano + ML Kit OCR) whenever On-device
 *   mode is chosen, no API key is set, privacy mode is On-device only, item is Private, or Cloud fails.
 */
class GeminiClient(private val context: Context) {

    private val siClient = SystemIntelligenceClient(context)
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    suspend fun hasEnabledKeys(): Boolean = siClient.fetchAiConfig()?.hasApiKeys == true

    suspend fun hasLocalModelReady(): Boolean {
        val cfg = siClient.fetchAiConfig()
        if (cfg?.localLlmReady == true) return true
        return siClient.probeLocalLlmStatus().first
    }

    /** True whenever System Intelligence is connected with an active Cloud key, local model, or peer offload mode. */
    suspend fun canAnalyze(): Boolean = canAnalyzeForMode(CollectionPreferences(context).captureAnalysisMode)

    suspend fun canAnalyzeForMode(mode: CaptureAnalysisMode): Boolean {
        val cfg = siClient.fetchAiConfig()
        if (cfg != null) {
            if (cfg.hasApiKeys || cfg.localLlmReady) return true
            if (mode == CaptureAnalysisMode.IMMEDIATE_PEER_OFFLOAD || mode == CaptureAnalysisMode.PRIORITY_LADDER) return true
        }
        if ((mode == CaptureAnalysisMode.IMMEDIATE_PEER_OFFLOAD || mode == CaptureAnalysisMode.PRIORITY_LADDER) &&
            siClient.isInstalled() &&
            siClient.hasRuntimePermission()
        ) {
            return true
        }
        return siClient.probeLocalLlmStatus().first
    }

    /**
     * Transcribes a recorded voice item strictly ON THE PHONE using the Whisper Base INT8 model
     * hosted inside System Intelligence (no transcription model lives inside My Collection).
     */
    suspend fun transcribeVoiceItemOnPhone(item: CollectionItem): Result<String> = withContext(Dispatchers.IO) {
        if (item.bodyText.isNotBlank()) {
            return@withContext Result.success(item.bodyText.trim())
        }
        val mediaUri = resolveShareableMediaUri(item)
            ?: return@withContext Result.failure(IllegalStateException("Recorded audio file is missing"))
        siClient.transcribeAudio(mediaUri)
    }

    suspend fun analyzeItem(
        item: CollectionItem,
        enginePreference: AnalysisEnginePreference = AnalysisEnginePreference.AUTO,
    ): Result<ItemAnalysisOutcome> =
        withContext(Dispatchers.IO) {
            val rawMediaUri = resolveShareableMediaUri(item)

            // Step 1 for voice recordings: ALWAYS transcribe strictly ON THE PHONE using
            // System Intelligence's Whisper model first, then pass ONLY the lightweight transcript
            // to the analysis model (offloaded to paired device, local SI model, or cloud Gemini).
            var phoneTranscript = ""
            val workingItem: CollectionItem
            val mediaUri: Uri?
            val mediaKind: String?
            if (item.type == ItemType.VOICE) {
                if (item.bodyText.isBlank() && rawMediaUri != null) {
                    val tx = siClient.transcribeAudio(rawMediaUri)
                    if (tx.isFailure) {
                        return@withContext Result.failure(
                            tx.exceptionOrNull() ?: IllegalStateException("Voice transcription failed in System Intelligence"),
                        )
                    }
                    phoneTranscript = tx.getOrThrow().trim()
                    workingItem = item.copy(bodyText = phoneTranscript)
                } else {
                    phoneTranscript = item.bodyText.trim()
                    workingItem = item
                }
                mediaUri = null
                mediaKind = null
            } else {
                workingItem = item
                mediaUri = rawMediaUri
                mediaKind = when (item.type) {
                    ItemType.SCREENSHOT, ItemType.IMAGE -> if (rawMediaUri != null) "image" else null
                    else -> null
                }
            }

            fun attachPhoneTranscript(outcome: ItemAnalysisOutcome): ItemAnalysisOutcome =
                if (phoneTranscript.isNotBlank() && outcome.analysis.extractedText.isBlank()) {
                    outcome.copy(analysis = outcome.analysis.copy(extractedText = phoneTranscript))
                } else {
                    outcome
                }

            val resolvedPref = when (enginePreference) {
                AnalysisEnginePreference.AUTO -> when (CollectionPreferences(context).captureAnalysisMode) {
                    CaptureAnalysisMode.PRIORITY_LADDER -> AnalysisEnginePreference.PRIORITY_LADDER
                    CaptureAnalysisMode.IMMEDIATE_ON_DEVICE -> AnalysisEnginePreference.ON_DEVICE_ONLY
                    CaptureAnalysisMode.IMMEDIATE_PEER_OFFLOAD -> AnalysisEnginePreference.PEER_OFFLOAD_ONLY
                    CaptureAnalysisMode.IMMEDIATE_API -> AnalysisEnginePreference.CLOUD_PREFERRED
                    CaptureAnalysisMode.OVERNIGHT -> AnalysisEnginePreference.PRIORITY_LADDER
                }
                else -> enginePreference
            }

            if (resolvedPref == AnalysisEnginePreference.PRIORITY_LADDER) {
                return@withContext analyzeItemWithPriorityLadder(
                    workingItem = workingItem,
                    mediaUri = mediaUri,
                    mediaKind = mediaKind,
                    phoneTranscript = phoneTranscript,
                    attachPhoneTranscript = ::attachPhoneTranscript,
                )
            }

            if (resolvedPref == AnalysisEnginePreference.PEER_OFFLOAD_ONLY) {
                val res = analyzeItemOnDevice(
                    item = workingItem,
                    mediaUri = mediaUri,
                    mediaKind = mediaKind,
                    preferPeerOffload = true,
                    allowLocalFallback = false,
                )
                return@withContext res.fold(
                    onSuccess = { Result.success(attachPhoneTranscript(it)) },
                    onFailure = { err ->
                        if (err is PeerOffloadUnavailableException && phoneTranscript.isNotBlank() && err.extractedOcr.isBlank()) {
                            Result.failure(PeerOffloadUnavailableException(err.message ?: "No charging paired device connected", phoneTranscript))
                        } else {
                            Result.failure(err)
                        }
                    },
                )
            }

            val cfg = siClient.fetchAiConfig()
            val canUseCloud = resolvedPref != AnalysisEnginePreference.ON_DEVICE_ONLY &&
                cfg != null &&
                cfg.hasApiKeys &&
                cfg.privacyMode != AiPrivacyMode.ON_DEVICE_ONLY &&
                cfg.allowCollectionInCloud &&
                !workingItem.isPrivate
            val localAvailable = cfg?.localLlmReady == true || siClient.probeLocalLlmStatus().first

            if (canUseCloud) {
                val cloudRes = analyzeItemCloud(workingItem, mediaUri, mediaKind)
                if (cloudRes.isSuccess) {
                    return@withContext Result.success(
                        attachPhoneTranscript(
                            ItemAnalysisOutcome(
                                analysis = cloudRes.getOrThrow(),
                                engineLabel = cfg.geminiModelDisplay.ifBlank { "Gemini" },
                                isOnDevice = false,
                            ),
                        ),
                    )
                }
                if (!localAvailable) {
                    return@withContext Result.failure(cloudRes.exceptionOrNull() ?: IllegalStateException("Analysis failed"))
                }
            }

            if (localAvailable) {
                return@withContext analyzeItemOnDevice(workingItem, mediaUri, mediaKind)
                    .map(::attachPhoneTranscript)
            }

            Result.failure(
                IllegalStateException("Connect System Intelligence or enable an on-device or cloud model first"),
            )
        }

    /**
     * Executes the user's ordered on-demand priority ladder from top to bottom
     * (e.g. Tab S12 Ultra if charging -> Desktop PC -> On-device -> Gemini API key).
     * Automatically skips offline / unplugged / unconfigured rungs and falls through to the next rung.
     */
    private suspend fun analyzeItemWithPriorityLadder(
        workingItem: CollectionItem,
        mediaUri: Uri?,
        mediaKind: String?,
        phoneTranscript: String,
        attachPhoneTranscript: (ItemAnalysisOutcome) -> ItemAnalysisOutcome,
    ): Result<ItemAnalysisOutcome> {
        val prefs = CollectionPreferences(context)
        val peerStatus = siClient.probePeerOffloadStatus(allowInternet = true, waitMs = 1_000L)
        val ladder = prefs.reconcilePriorityLadder(peerStatus.peers)
        val enabledSteps = ladder.filter { it.enabled }
        if (enabledSteps.isEmpty()) {
            return Result.failure(IllegalStateException("Enable at least one step in your Auto-analysis priority ladder"))
        }

        val livePeersById = peerStatus.peers.associateBy { it.peerId }
        val cfg = siClient.fetchAiConfig()
        val canUseCloud = cfg != null &&
            cfg.hasApiKeys &&
            cfg.privacyMode != AiPrivacyMode.ON_DEVICE_ONLY &&
            cfg.allowCollectionInCloud &&
            !workingItem.isPrivate
        var localAvailableCache: Boolean? = null
        suspend fun isLocalAvailable(): Boolean {
            localAvailableCache?.let { return it }
            val ready = cfg?.localLlmReady == true || siClient.probeLocalLlmStatus().first
            localAvailableCache = ready
            return ready
        }

        var currentItem = workingItem
        var cachedOcr = phoneTranscript
        val failureReasons = mutableListOf<String>()
        var onlyPeersEnabled = enabledSteps.all { it.kind == AnalysisStepKind.PEER }

        for (step in enabledSteps) {
            when (step.kind) {
                AnalysisStepKind.PEER -> {
                    val live = livePeersById[step.peerId]
                    val label = step.peerName.ifBlank { live?.peerName ?: "Paired device" }
                    if (live != null) {
                        if (!live.isOnline) {
                            failureReasons += "$label offline"
                            continue
                        }
                        if (step.requireCharging && !live.isPc && !live.charging) {
                            failureReasons += "$label not charging"
                            continue
                        }
                        if (!live.computeEnabled) {
                            failureReasons += "$label offload disabled"
                            continue
                        }
                    }
                    val peerRes = analyzeItemOnDevice(
                        item = currentItem,
                        mediaUri = mediaUri,
                        mediaKind = mediaKind,
                        preferPeerOffload = true,
                        allowLocalFallback = false,
                        targetPeerId = step.peerId,
                        peerRequireCharging = step.requireCharging && !step.isPc,
                    )
                    if (peerRes.isSuccess) {
                        return Result.success(attachPhoneTranscript(peerRes.getOrThrow()))
                    }
                    val err = peerRes.exceptionOrNull()
                    if (err is PeerOffloadUnavailableException && err.extractedOcr.isNotBlank() && cachedOcr.isBlank()) {
                        cachedOcr = err.extractedOcr
                        if (currentItem.bodyText.isBlank()) {
                            currentItem = currentItem.copy(bodyText = cachedOcr)
                        }
                    }
                    failureReasons += err?.message?.take(60) ?: "$label unavailable"
                }

                AnalysisStepKind.ON_DEVICE -> {
                    if (!isLocalAvailable()) {
                        failureReasons += "On-device model not ready"
                        continue
                    }
                    val localRes = analyzeItemOnDevice(
                        item = currentItem,
                        mediaUri = mediaUri,
                        mediaKind = mediaKind,
                        preferPeerOffload = false,
                        allowLocalFallback = true,
                    )
                    if (localRes.isSuccess) {
                        return Result.success(attachPhoneTranscript(localRes.getOrThrow()))
                    }
                    failureReasons += localRes.exceptionOrNull()?.message?.take(60) ?: "On-device failed"
                }

                AnalysisStepKind.API_KEY -> {
                    if (!canUseCloud) {
                        failureReasons += when {
                            currentItem.isPrivate -> "API key skipped for Private item"
                            cfg == null || !cfg.hasApiKeys -> "No Gemini API key"
                            else -> "Cloud blocked by privacy policy"
                        }
                        continue
                    }
                    val cloudRes = analyzeItemCloud(currentItem, mediaUri, mediaKind)
                    if (cloudRes.isSuccess) {
                        return Result.success(
                            attachPhoneTranscript(
                                ItemAnalysisOutcome(
                                    analysis = cloudRes.getOrThrow(),
                                    engineLabel = cfg?.geminiModelDisplay?.ifBlank { "Gemini API" } ?: "Gemini API",
                                    isOnDevice = false,
                                ),
                            ),
                        )
                    }
                    failureReasons += cloudRes.exceptionOrNull()?.message?.take(60) ?: "API key failed"
                }
            }
        }

        val summary = failureReasons.distinct().joinToString(" · ").ifBlank { "No analysis engine available" }
        return if (onlyPeersEnabled) {
            Result.failure(PeerOffloadUnavailableException(summary, cachedOcr))
        } else {
            Result.failure(IllegalStateException(summary))
        }
    }

    private suspend fun analyzeItemCloud(
        item: CollectionItem,
        mediaUri: Uri?,
        mediaKind: String?,
    ): Result<GeminiItemAnalysis> {
        val langName = com.nessuno6.mycollection.ui.AppLanguage.fromCode(
            CollectionPreferences(context).appLanguageCode.ifBlank { null },
        ).promptName
        val prompt = buildString {
            appendLine("You are the Galaxy AI assistant inside Samsung My Collection.")
            appendLine("Write title, summary, tags, suggestedCollection, and action labels in $langName.")
            appendLine("Analyze this saved item and return ONLY a valid JSON object matching this schema:")
            appendLine(
                """
                {
                  "title": "Concise descriptive title (3-8 words)",
                  "summary": "Clear 1-3 sentence summary capturing the essential details",
                  "extractedText": "Full OCR text from image or transcript from voice memo, or empty if text is already complete",
                  "tags": ["tag1", "tag2", "tag3", "tag4"],
                  "suggestedCollection": "Short collection name such as Travel, Receipts, Shopping, Recipes, Reading List, Events, Work, Inspiration, or Voice Memos",
                  "actions": [
                    {
                      "type": "CALENDAR_EVENT | SAMSUNG_NOTES_LIST | OPEN_URL | OPEN_MAPS | CALL_PHONE | SEND_EMAIL | COPY_CODE",
                      "label": "Short action label (e.g. Save list to Samsung Notes, Add flight to Calendar, Open link, Copy order code)",
                      "value": "List title for SAMSUNG_NOTES_LIST, or the URL, address, phone number, email, code, or event title",
                      "extra": "For SAMSUNG_NOTES_LIST: clean newline-separated list items (one item per line, no chat timestamps or UI noise). For CALENDAR_EVENT: optional ISO date/time or location"
                    }
                  ]
                }
                """.trimIndent(),
            )
            appendLine("Item metadata:")
            appendLine("- Type: ${item.type.key}")
            if (item.title.isNotBlank()) appendLine("- Current title: ${item.title}")
            if (item.sourceAppName.isNotBlank()) appendLine("- Source app: ${item.sourceAppName}")
            if (item.sourceUrl.isNotBlank()) appendLine("- Source URL: ${item.sourceUrl}")
            if (item.bodyText.isNotBlank()) appendLine("- Existing text / OCR: ${item.bodyText.take(4000)}")
            if (item.tags.isNotEmpty()) appendLine("- Existing tags: ${item.tags.joinToString(", ")}")
            appendLine("If the item contains a shopping list, grocery list, ingredients, packing list, or to-do checklist (including WhatsApp/chat screenshots), ALWAYS include a SAMSUNG_NOTES_LIST action with the clean item-by-item list in extra.")
            appendLine("Only include actions that are truly grounded in the item content.")
        }

        return siClient.runCloudGemini(
            prompt = prompt,
            temperature = 0.2,
            responseMimeType = "application/json",
            mediaUri = mediaUri,
            mediaKind = mediaKind,
            audioMimeType = item.mimeType.ifBlank { "audio/mp4" },
        ).mapCatching { rawText ->
            val parsed = parseItemAnalysisLenient(rawText, fallbackTitle = item.title, extractedOcr = "")
            ensureNotesListActionIfMissing(parsed, fallbackText = parsed.extractedText.ifBlank { item.bodyText })
        }
    }

    private suspend fun analyzeItemOnDevice(
        item: CollectionItem,
        mediaUri: Uri?,
        mediaKind: String?,
        preferPeerOffload: Boolean = false,
        allowLocalFallback: Boolean = true,
        targetPeerId: String = "",
        peerRequireCharging: Boolean = true,
    ): Result<ItemAnalysisOutcome> {
        val langName = com.nessuno6.mycollection.ui.AppLanguage.fromCode(
            CollectionPreferences(context).appLanguageCode.ifBlank { null },
        ).promptName
        val systemInstruction = """
            Analyze a saved mobile screenshot or note. Write title, summary, tags, suggestedCollection, and action labels in $langName. Return ONLY valid JSON.
            Schema: {"title":"3-8 word title","summary":"1-2 sentence summary with exact dates/names/numbers","tags":["tag1","tag2","tag3"],"suggestedCollection":"Events|Work|Study|Travel|Receipts|Shopping|Recipes|Notes|Reading List","actions":[{"type":"CALENDAR_EVENT|SAMSUNG_NOTES_LIST|OPEN_URL|OPEN_MAPS|CALL_PHONE|SEND_EMAIL|COPY_CODE","label":"Short action","value":"List title or event title or value","extra":"Newline-separated list items for SAMSUNG_NOTES_LIST, or YYYY-MM-DD HH:mm/location for CALENDAR_EVENT"}]}
            If the text contains a shopping list, grocery list, ingredients, packing list, or to-do list (even across WhatsApp/chat messages), ALWAYS include a SAMSUNG_NOTES_LIST action with clean newline-separated items in extra (strip chat timestamps).
            Example output: {"title":"Grocery Shopping List","summary":"Shopping list including tagliatelle, pancetta, minced meat, sausages, carrots, celery, and tomato pulp.","tags":["shopping list","groceries"],"suggestedCollection":"Shopping","actions":[{"type":"SAMSUNG_NOTES_LIST","label":"Save list to Samsung Notes","value":"Grocery Shopping List","extra":"3 confezioni tagliatelle Conad\n1 confezione pancetta\n3 etti macinato fassona"}]}
        """.trimIndent()

        val prompt = buildString {
            appendLine("Type: ${item.type.label}")
            if (item.sourceAppName.isNotBlank()) appendLine("App: ${item.sourceAppName}")
            if (item.title.isNotBlank()) appendLine("Current title: ${item.title}")
            if (item.sourceUrl.isNotBlank()) appendLine("URL: ${item.sourceUrl}")
            if (item.bodyText.isNotBlank()) {
                appendLine("<text>")
                appendLine(item.bodyText.take(2000))
                appendLine("</text>")
            }
        }

        return siClient.runLocalLlmWithMedia(
            system = systemInstruction,
            prompt = prompt,
            mediaUri = if (mediaKind == "image" || mediaKind == "audio") mediaUri else null,
            mediaKind = if (mediaKind == "image" || mediaKind == "audio") mediaKind else null,
            preferOvernight = true,
            preferPeerOffload = preferPeerOffload,
            allowLocalFallback = allowLocalFallback,
            allowInternetOffload = true,
            targetPeerId = targetPeerId,
            peerRequireCharging = peerRequireCharging,
        ).map { res ->
            val parsed = parseItemAnalysisLenient(
                rawText = res.reply,
                fallbackTitle = item.title,
                extractedOcr = res.extractedOcr,
            )
            val heuristicActions = if (res.extractedOcr.isNotBlank()) {
                CaptureHelper.extractHeuristicActions(res.extractedOcr, item.sourceUrl).map { act ->
                    GeminiRawAction(
                        type = act.type.name,
                        label = act.label,
                        value = act.value,
                        extra = act.extra,
                    )
                }
            } else {
                emptyList()
            }
            val merged = ensureNotesListActionIfMissing(
                parsed.copy(
                    extractedText = parsed.extractedText.ifBlank { res.extractedOcr },
                    actions = (parsed.actions + heuristicActions).distinctBy { it.type to it.value },
                ),
                fallbackText = res.extractedOcr.ifBlank { item.bodyText },
            )
            ItemAnalysisOutcome(
                analysis = merged,
                engineLabel = res.modelName,
                isOnDevice = true,
                isOffloaded = res.offloaded,
            )
        }
    }

    suspend fun summarizeCollection(collectionName: String, items: List<CollectionItem>): Result<String> =
        withContext(Dispatchers.IO) {
            if (items.isEmpty()) return@withContext Result.success("Add items to generate an AI collection summary.")
            val contextBlock = items.take(25).joinToString("\n") { item ->
                "- [${item.type.label}] ${item.title}: ${item.aiSummary.ifBlank { item.bodyText.take(160) }} (tags: ${item.tags.joinToString(", ")})"
            }
            val prompt = """
                Write a concise 2-3 sentence summary synthesizing the "$collectionName" collection (${items.size} items).
                Highlight common themes, upcoming dates/events, or key references without markdown bullet noise.

                Items:
                $contextBlock
            """.trimIndent()

            val cfg = siClient.fetchAiConfig()
            val canUseCloud = cfg != null &&
                cfg.hasApiKeys &&
                cfg.privacyMode != AiPrivacyMode.ON_DEVICE_ONLY &&
                cfg.allowCollectionInCloud
            val localAvailable = cfg?.localLlmReady == true || siClient.probeLocalLlmStatus().first

            if (canUseCloud) {
                val cloud = siClient.runCloudGemini(
                    prompt = prompt,
                    temperature = 0.3,
                    maxOutputTokens = 280,
                ).map { it.trim() }
                if (cloud.isSuccess || !localAvailable) return@withContext cloud
            }

            if (localAvailable) {
                return@withContext siClient.runLocalLlm(
                    system = "Summarize the collection clearly in 2-3 plain sentences.",
                    prompt = prompt,
                ).map { (reply, _) ->
                    reply.replace(Regex("<think>[\\s\\S]*?</think>"), "").trim()
                }
            }

            Result.failure(
                IllegalStateException("Connect System Intelligence or enable an on-device or cloud model first"),
            )
        }

    suspend fun askCollection(
        question: String,
        localItems: List<CollectionItem>,
        siItems: List<SiIndexedItem>,
        history: List<AskAiMessage>,
        redactPii: Boolean = true,
    ): Result<GeminiAskResponse> = withContext(Dispatchers.IO) {
        fun clean(raw: String, maxLen: Int): String {
            val trimmed = raw.take(maxLen)
            return if (redactPii) PrivacyContextEngine.redactForCloud(trimmed) else trimmed
        }

        val localBlock = localItems.take(8).joinToString("\n") { item ->
            buildString {
                append("ID=${item.id} | Type=${item.type.label} | Title=${clean(item.title, 120)}")
                if (item.sourceAppName.isNotBlank()) append(" | App=${item.sourceAppName}")
                if (item.sourceUrl.isNotBlank()) append(" | URL=${clean(item.sourceUrl, 160)}")
                if (item.aiSummary.isNotBlank()) append(" | Summary=${clean(item.aiSummary, 220)}")
                if (item.bodyText.isNotBlank()) append(" | Text=${clean(item.bodyText, 240)}")
                if (item.tags.isNotEmpty()) append(" | Tags=${item.tags.joinToString(", ")}")
            }
        }

        val siBlock = siItems.take(6).joinToString("\n") { si ->
            buildString {
                append("SI_ID=${si.id} | Type=${si.type} | Title=${clean(si.title, 120)}")
                if (si.subtitle.isNotBlank()) append(" | Info=${clean(si.subtitle, 120)}")
                if (si.shortDescription.isNotBlank()) append(" | Desc=${clean(si.shortDescription, 180)}")
                if (si.bodyText.isNotBlank()) append(" | Text=${clean(si.bodyText, 200)}")
            }
        }

        // Never leak private on-device turns (or the user prompts that triggered them) into cloud history
        val cloudSafeHistory = buildList {
            for (i in history.indices) {
                val msg = history[i]
                if (msg.isPrivateOnDevice) continue
                val next = history.getOrNull(i + 1)
                if (msg.isUser && next != null && next.isPrivateOnDevice) continue
                add(msg)
            }
        }
        val recentTurns = cloudSafeHistory.takeLast(4).joinToString("\n") { msg ->
            "${if (msg.isUser) "User" else "Assistant"}: ${clean(msg.text, 240)}"
        }

        val prompt = """
            You are the AI assistant inside My Collection.
            Only minimal, pre-filtered items matching the user's request are provided below for privacy.
            Answer accurately using ONLY the provided items when referencing personal data. If nothing matches, say so clearly without guessing.
            Return ONLY valid JSON:
            {
              "answer": "Helpful, direct answer in plain text",
              "citedIds": ["exact IDs from ID=... that you used"]
            }

            Recent conversation:
            ${recentTurns.ifBlank { "(none)" }}

            Matched My Collection items:
            ${localBlock.ifBlank { "(none shared)" }}

            Matched device index items:
            ${siBlock.ifBlank { "(none shared)" }}

            User question: ${if (redactPii) PrivacyContextEngine.redactForCloud(question) else question}
        """.trimIndent()

        siClient.runCloudGemini(
            prompt = prompt,
            temperature = 0.25,
            responseMimeType = "application/json",
        ).mapCatching { rawText ->
            val cleaned = stripCodeFence(rawText)
            json.decodeFromString<GeminiAskResponse>(cleaned)
        }
    }

    private fun parseItemAnalysisLenient(
        rawText: String,
        fallbackTitle: String,
        extractedOcr: String,
    ): GeminiItemAnalysis {
        val noThink = rawText.replace(Regex("<think>[\\s\\S]*?</think>"), "").trim()
        val unfenced = stripCodeFence(noThink)
        val start = unfenced.indexOf('{')
        val end = unfenced.lastIndexOf('}')
        if (start >= 0 && end > start) {
            val slice = unfenced.substring(start, end + 1)
            val parsed = runCatching { json.decodeFromString<GeminiItemAnalysis>(slice) }.getOrNull()
            if (parsed != null && (parsed.title.isNotBlank() || parsed.summary.isNotBlank())) {
                return parsed.copy(extractedText = parsed.extractedText.ifBlank { extractedOcr })
            }
            // Resilient JSONObject fallback for local LLMs (e.g. Qwen 3.5 4B / Gemini Nano) that
            // emit string entries inside "actions" or alternative keys like "url"/"text"/"title".
            val tolerant = parseJsonObjectTolerant(slice, fallbackTitle, extractedOcr)
            if (tolerant != null && (tolerant.title.isNotBlank() || tolerant.summary.isNotBlank())) {
                return tolerant
            }
        }
        // Graceful fallback if a lightweight on-device model replied with plain prose instead of JSON
        val cleanProse = unfenced.replace(Regex("\\s+"), " ").trim().take(360)
        val derivedTitle = extractedOcr.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.length in 5..64 }
            ?: fallbackTitle
        return GeminiItemAnalysis(
            title = derivedTitle,
            summary = cleanProse.ifBlank { extractedOcr.take(240) },
            extractedText = extractedOcr,
        )
    }

    private fun parseJsonObjectTolerant(
        slice: String,
        fallbackTitle: String,
        extractedOcr: String,
    ): GeminiItemAnalysis? = runCatching {
        val obj = org.json.JSONObject(slice)
        val title = obj.optString("title").trim().ifBlank { fallbackTitle }
        val summary = obj.optString("summary").trim()
        val extracted = obj.optString("extractedText").trim().ifBlank { extractedOcr }
        val suggestedCollection = obj.optString("suggestedCollection").trim()
        val tags = mutableListOf<String>()
        obj.optJSONArray("tags")?.let { arr ->
            for (i in 0 until arr.length()) {
                val t = arr.optString(i).trim()
                if (t.isNotBlank()) tags.add(t)
            }
        }
        val actions = mutableListOf<GeminiRawAction>()
        obj.optJSONArray("actions")?.let { arr ->
            for (i in 0 until arr.length()) {
                val elem = arr.opt(i) ?: continue
                if (elem is org.json.JSONObject) {
                    val type = elem.optString("type").trim()
                    val value = elem.optString("value").trim()
                        .ifBlank { elem.optString("url").trim() }
                        .ifBlank { elem.optString("text").trim() }
                        .ifBlank { elem.optString("code").trim() }
                        .ifBlank { elem.optString("title").trim() }
                    val label = elem.optString("label").trim()
                        .ifBlank { elem.optString("title").trim() }
                    val extra = elem.optString("extra").trim().ifBlank {
                        listOf(
                            elem.optString("date").trim(),
                            elem.optString("time").trim(),
                            elem.optString("location").trim(),
                            elem.optString("description").trim(),
                        ).filter { it.isNotBlank() }.joinToString(" · ")
                    }
                    if (type.isNotBlank() && value.isNotBlank()) {
                        actions.add(GeminiRawAction(type = type, label = label, value = value, extra = extra))
                    }
                }
            }
        }
        GeminiItemAnalysis(
            title = title,
            summary = summary,
            extractedText = extracted,
            tags = tags,
            suggestedCollection = suggestedCollection,
            actions = actions,
        )
    }.getOrNull()

    private fun resolveShareableMediaUri(item: CollectionItem): Uri? {
        if (item.localMediaPath.isNotBlank()) {
            val file = File(item.localMediaPath)
            if (file.exists()) {
                return runCatching {
                    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                }.getOrNull()
            }
        }
        if (item.mediaUri.isNotBlank()) {
            return runCatching { Uri.parse(item.mediaUri) }.getOrNull()
        }
        return null
    }

    private fun ensureNotesListActionIfMissing(
        analysis: GeminiItemAnalysis,
        fallbackText: String,
    ): GeminiItemAnalysis {
        val alreadyHasList = analysis.actions.any {
            resolveActionType(it.type) == ContextualActionType.SAMSUNG_NOTES_LIST
        }
        if (alreadyHasList) return analysis

        val hay = buildString {
            append(analysis.title).append(' ')
            append(analysis.summary).append(' ')
            append(analysis.suggestedCollection).append(' ')
            append(analysis.tags.joinToString(" ")).append(' ')
            append(fallbackText.take(600))
        }.lowercase()

        val listKeywords = listOf(
            "shopping list", "grocery", "groceries", "da comprare", "lista della spesa",
            "spesa", "to-do", "todo list", "checklist", "packing list", "ingredients",
            "ingredienti", "cose da fare", "items to buy",
        )
        val isListLike = analysis.suggestedCollection.equals("Shopping", ignoreCase = true) ||
            analysis.suggestedCollection.equals("Recipes", ignoreCase = true) ||
            listKeywords.any { hay.contains(it) }
        if (!isListLike) return analysis

        val cleanedLines = extractCleanListLines(fallbackText)
        if (cleanedLines.size < 3) return analysis

        val listTitle = analysis.title.trim().ifBlank { "Shopping List" }
        val action = GeminiRawAction(
            type = ContextualActionType.SAMSUNG_NOTES_LIST.name,
            label = "Save list to Samsung Notes",
            value = listTitle,
            extra = cleanedLines.joinToString("\n"),
        )
        return analysis.copy(actions = listOf(action) + analysis.actions)
    }

    private fun extractCleanListLines(raw: String): List<String> {
        if (raw.isBlank()) return emptyList()
        val timeStampOnly = Regex("^\\d{1,2}[:.]\\d{2}$")
        val trailingTime = Regex("\\s+\\d{1,2}[:.]\\d{2}\\s*$")
        val leadingBullet = Regex("^[\\-*•☐☑✓✔\\[\\]\\s]+")
        val headerNoise = setOf(
            "today", "yesterday", "oggi", "ieri", "da comprare", "shopping list",
            "grocery list", "lista della spesa", "to-do", "todo", "gallery", "screenshots",
        )
        return raw.lineSequence()
            .map { it.trim().replace(trailingTime, "").replace(leadingBullet, "").trim() }
            .filter { line ->
                line.length in 3..140 &&
                    !timeStampOnly.matches(line) &&
                    line.lowercase() !in headerNoise &&
                    !line.matches(Regex("^\\d+%?$")) &&
                    line.any { it.isLetter() }
            }
            .distinct()
            .take(40)
            .toList()
    }

    private fun stripCodeFence(raw: String): String {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("```")) return trimmed
        val firstNewline = trimmed.indexOf('\n')
        val withoutStart = if (firstNewline >= 0) trimmed.substring(firstNewline + 1) else trimmed.removePrefix("```")
        return withoutStart.removeSuffix("```").trim()
    }

    companion object {
        private fun resolveActionType(rawType: String): ContextualActionType? =
            when (rawType.trim().uppercase()) {
                "SAMSUNG_NOTES_LIST", "NOTES_LIST", "SAMSUNG_NOTES", "CHECKLIST", "SHOPPING_LIST", "NOTE_LIST" ->
                    ContextualActionType.SAMSUNG_NOTES_LIST
                else -> runCatching { ContextualActionType.valueOf(rawType.trim().uppercase()) }.getOrNull()
            }

        fun mapRawActions(raw: List<GeminiRawAction>): List<ContextualAction> =
            raw.mapNotNull { r ->
                val value = r.value.trim()
                if (value.isBlank()) return@mapNotNull null
                val type = resolveActionType(r.type) ?: return@mapNotNull null
                ContextualAction(
                    type = type,
                    label = r.label.trim().ifBlank { defaultLabelFor(type) },
                    value = value,
                    extra = r.extra.trim(),
                )
            }

        private fun defaultLabelFor(type: ContextualActionType): String = when (type) {
            ContextualActionType.CALENDAR_EVENT -> "Add to Calendar"
            ContextualActionType.SAMSUNG_NOTES_LIST -> "Save list to Samsung Notes"
            ContextualActionType.OPEN_URL -> "Open link"
            ContextualActionType.OPEN_MAPS -> "Open in Maps"
            ContextualActionType.CALL_PHONE -> "Call number"
            ContextualActionType.SEND_EMAIL -> "Send email"
            ContextualActionType.COPY_CODE -> "Copy code"
        }
    }
}
