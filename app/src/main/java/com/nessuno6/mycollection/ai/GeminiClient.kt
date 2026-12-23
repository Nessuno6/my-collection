package com.nessuno6.mycollection.ai

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import com.nessuno6.mycollection.capture.CaptureHelper
import com.nessuno6.mycollection.data.AiPrivacyMode
import com.nessuno6.mycollection.data.AskAiMessage
import com.nessuno6.mycollection.data.CollectionItem
import com.nessuno6.mycollection.data.ContextualAction
import com.nessuno6.mycollection.data.ContextualActionType
import com.nessuno6.mycollection.data.ItemType
import com.nessuno6.mycollection.data.SiIndexedItem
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

/**
 * Delegates AI analysis & Ask AI through System Intelligence, automatically routing between:
 * - Cloud Gemini (when API keys are configured and allowed by System Intelligence's AI Privacy policy)
 * - On-device Local Models (AICore Gemini Nano + ML Kit OCR, or Qwen 3.5 9B) whenever no API key
 *   is set, privacy mode is On-device only, the item is Private, or Cloud fails.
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

    /** True whenever EITHER a Cloud API key OR an on-device local model is ready in System Intelligence. */
    suspend fun canAnalyze(): Boolean {
        val cfg = siClient.fetchAiConfig()
        if (cfg != null && (cfg.hasApiKeys || cfg.localLlmReady)) return true
        return siClient.probeLocalLlmStatus().first
    }

    suspend fun analyzeItem(item: CollectionItem): Result<ItemAnalysisOutcome> =
        withContext(Dispatchers.IO) {
            val mediaUri = resolveShareableMediaUri(item)
            val mediaKind = when (item.type) {
                ItemType.SCREENSHOT, ItemType.IMAGE -> if (mediaUri != null) "image" else null
                ItemType.VOICE -> if (mediaUri != null) "audio" else null
                else -> null
            }

            val cfg = siClient.fetchAiConfig()
            val canUseCloud = cfg != null &&
                cfg.hasApiKeys &&
                cfg.privacyMode != AiPrivacyMode.ON_DEVICE_ONLY &&
                cfg.allowCollectionInCloud &&
                !item.isPrivate
            val localAvailable = cfg?.localLlmReady == true || siClient.probeLocalLlmStatus().first

            if (canUseCloud) {
                val cloudRes = analyzeItemCloud(item, mediaUri, mediaKind)
                if (cloudRes.isSuccess) {
                    return@withContext Result.success(
                        ItemAnalysisOutcome(
                            analysis = cloudRes.getOrThrow(),
                            engineLabel = cfg.geminiModelDisplay.ifBlank { "Gemini" },
                            isOnDevice = false,
                        ),
                    )
                }
                if (!localAvailable) {
                    return@withContext Result.failure(cloudRes.exceptionOrNull() ?: IllegalStateException("Analysis failed"))
                }
            }

            if (localAvailable) {
                return@withContext analyzeItemOnDevice(item, mediaUri, mediaKind)
            }

            Result.failure(
                IllegalStateException("Connect System Intelligence or enable an on-device or cloud model first"),
            )
        }

    private suspend fun analyzeItemCloud(
        item: CollectionItem,
        mediaUri: Uri?,
        mediaKind: String?,
    ): Result<GeminiItemAnalysis> {
        val prompt = buildString {
            appendLine("You are the Galaxy AI assistant inside Samsung My Collection.")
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
                      "type": "CALENDAR_EVENT | OPEN_URL | OPEN_MAPS | CALL_PHONE | SEND_EMAIL | COPY_CODE",
                      "label": "Short action label (e.g. Add flight to Calendar, Open link, Copy order code)",
                      "value": "The URL, address, phone number, email, code, or event title",
                      "extra": "Optional ISO date/time or location for CALENDAR_EVENT"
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
            parseItemAnalysisLenient(rawText, fallbackTitle = item.title, extractedOcr = "")
        }
    }

    private suspend fun analyzeItemOnDevice(
        item: CollectionItem,
        mediaUri: Uri?,
        mediaKind: String?,
    ): Result<ItemAnalysisOutcome> {
        val systemInstruction = """
            Analyze a saved mobile screenshot or note. Return ONLY valid JSON.
            Schema: {"title":"3-8 word title","summary":"1-2 sentence summary with exact dates/names/numbers","tags":["tag1","tag2","tag3"],"suggestedCollection":"Events|Work|Study|Travel|Receipts|Shopping|Notes|Reading List","actions":[{"type":"CALENDAR_EVENT|OPEN_URL|OPEN_MAPS|CALL_PHONE|SEND_EMAIL|COPY_CODE","label":"Short action","value":"Event title or value","extra":"YYYY-MM-DD HH:mm or location"}]}
            Example output: {"title":"Accounting Exam — 15 Jan 09:00","summary":"Written exam for Financial and Business Accounting booked for 15 January at 09:00 with Prof. Manzi.","tags":["exam","accounting","university"],"suggestedCollection":"Events","actions":[{"type":"CALENDAR_EVENT","label":"Add exam to Calendar","value":"Financial and Business Accounting Exam","extra":"2027-01-15 09:00"}]}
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
            mediaUri = if (mediaKind == "image") mediaUri else null,
            mediaKind = if (mediaKind == "image") "image" else null,
            preferOvernight = true,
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
            val merged = parsed.copy(
                extractedText = parsed.extractedText.ifBlank { res.extractedOcr },
                actions = (parsed.actions + heuristicActions).distinctBy { it.type to it.value },
            )
            ItemAnalysisOutcome(
                analysis = merged,
                engineLabel = res.modelName,
                isOnDevice = true,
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

    private fun stripCodeFence(raw: String): String {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("```")) return trimmed
        val firstNewline = trimmed.indexOf('\n')
        val withoutStart = if (firstNewline >= 0) trimmed.substring(firstNewline + 1) else trimmed.removePrefix("```")
        return withoutStart.removeSuffix("```").trim()
    }

    companion object {
        fun mapRawActions(raw: List<GeminiRawAction>): List<ContextualAction> =
            raw.mapNotNull { r ->
                val value = r.value.trim()
                if (value.isBlank()) return@mapNotNull null
                val type = runCatching { ContextualActionType.valueOf(r.type.trim().uppercase()) }.getOrNull()
                    ?: return@mapNotNull null
                ContextualAction(
                    type = type,
                    label = r.label.trim().ifBlank { defaultLabelFor(type) },
                    value = value,
                    extra = r.extra.trim(),
                )
            }

        private fun defaultLabelFor(type: ContextualActionType): String = when (type) {
            ContextualActionType.CALENDAR_EVENT -> "Add to Calendar"
            ContextualActionType.OPEN_URL -> "Open link"
            ContextualActionType.OPEN_MAPS -> "Open in Maps"
            ContextualActionType.CALL_PHONE -> "Call number"
            ContextualActionType.SEND_EMAIL -> "Send email"
            ContextualActionType.COPY_CODE -> "Copy code"
        }
    }
}
