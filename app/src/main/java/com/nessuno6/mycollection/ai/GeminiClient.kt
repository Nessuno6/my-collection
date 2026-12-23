package com.nessuno6.mycollection.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import com.nessuno6.mycollection.data.AskAiMessage
import com.nessuno6.mycollection.data.CollectionItem
import com.nessuno6.mycollection.data.CollectionPreferences
import com.nessuno6.mycollection.data.ContextualAction
import com.nessuno6.mycollection.data.ContextualActionType
import com.nessuno6.mycollection.data.EncryptedKeyStore
import com.nessuno6.mycollection.data.GeminiApiKeyEntry
import com.nessuno6.mycollection.data.ItemType
import com.nessuno6.mycollection.data.SiIndexedItem
import com.nessuno6.mycollection.data.ThinkingLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

@Serializable
data class GeminiItemAnalysis(
    val title: String = "",
    val summary: String = "",
    val extractedText: String = "",
    val tags: List<String> = emptyList(),
    val suggestedCollection: String = "",
    val actions: List<GeminiRawAction> = emptyList(),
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

class GeminiClient(private val context: Context) {

    private val keyStore = EncryptedKeyStore(context)
    private val prefs = CollectionPreferences(context)
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    fun hasEnabledKeys(): Boolean = keyStore.loadKeys().any { it.enabled && it.apiKey.isNotBlank() }

    /**
     * Fetches the live list of generateContent-capable models directly from Google's Gemini API
     * using the first enabled API key so newly released Google models appear automatically.
     */
    suspend fun fetchAvailableModels(): Result<List<String>> = withContext(Dispatchers.IO) {
        val activeKey = keyStore.loadKeys().firstOrNull { it.enabled && it.apiKey.isNotBlank() }?.apiKey?.trim()
            ?: return@withContext Result.failure(IllegalStateException("Add an API key first"))
        runCatching {
            val conn = (URL("https://generativelanguage.googleapis.com/v1beta/models?pageSize=100").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 12_000
                readTimeout = 15_000
                setRequestProperty("x-goog-api-key", activeKey)
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code")
            }
            val modelsArray = json.parseToJsonElement(body).jsonObject["models"]?.jsonArray
                ?: return@runCatching emptyList()
            modelsArray.mapNotNull { el ->
                val obj = el.jsonObject
                val methods = obj["supportedGenerationMethods"]?.jsonArray
                    ?.mapNotNull { it.jsonPrimitive.contentOrNull }
                    .orEmpty()
                if ("generateContent" !in methods) return@mapNotNull null
                val rawName = obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                rawName.removePrefix("models/").takeIf {
                    it.isNotBlank() &&
                        (it.startsWith("gemini-") || it.startsWith("gemma-")) &&
                        !it.contains("embedding") &&
                        !it.contains("aqa") &&
                        !it.contains("tts")
                }
            }.distinct().sortedDescending()
        }
    }

    suspend fun testApiKey(apiKey: String, model: String = prefs.geminiModel): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val payload = buildJsonObject {
                    put(
                        "contents",
                        buildJsonArray {
                            add(
                                buildJsonObject {
                                    put(
                                        "parts",
                                        buildJsonArray {
                                            add(buildJsonObject { put("text", "Reply with OK.") })
                                        },
                                    )
                                },
                            )
                        },
                    )
                    put(
                        "generationConfig",
                        buildJsonObject {
                            put("maxOutputTokens", 16)
                        },
                    )
                }
                val text = executeRawRequest(apiKey.trim(), model.trim(), payload.toString())
                text.ifBlank { "Connected" }
            }
        }

    suspend fun analyzeItem(item: CollectionItem): Result<GeminiItemAnalysis> =
        withContext(Dispatchers.IO) {
            val parts = mutableListOf<JsonObject>()

            // Attach image bytes if screenshot/image
            if (item.type == ItemType.SCREENSHOT || item.type == ItemType.IMAGE) {
                loadResizedImageBase64(item)?.let { b64 ->
                    parts.add(
                        buildJsonObject {
                            put(
                                "inline_data",
                                buildJsonObject {
                                    put("mime_type", "image/jpeg")
                                    put("data", b64)
                                },
                            )
                        },
                    )
                }
            }

            // Attach audio bytes if voice note
            if (item.type == ItemType.VOICE) {
                loadAudioBase64(item)?.let { (mime, b64) ->
                    parts.add(
                        buildJsonObject {
                            put(
                                "inline_data",
                                buildJsonObject {
                                    put("mime_type", mime)
                                    put("data", b64)
                                },
                            )
                        },
                    )
                }
            }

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

            parts.add(buildJsonObject { put("text", prompt) })

            val model = prefs.geminiModel
            val thinking = prefs.getThinkingLevel(model)
            val payload = buildJsonObject {
                put(
                    "contents",
                    buildJsonArray {
                        add(
                            buildJsonObject {
                                put("parts", JsonArray(parts))
                            },
                        )
                    },
                )
                put(
                    "generationConfig",
                    buildGenerationConfig(
                        model = model,
                        thinking = thinking,
                        temperature = 0.2,
                        responseMimeType = "application/json",
                    ),
                )
            }

            executeWithKeyRotation(payload.toString()).mapCatching { rawText ->
                val cleaned = stripCodeFence(rawText)
                json.decodeFromString<GeminiItemAnalysis>(cleaned)
            }
        }

    suspend fun summarizeCollection(collectionName: String, items: List<CollectionItem>): Result<String> =
        withContext(Dispatchers.IO) {
            if (items.isEmpty()) return@withContext Result.success("Add items to generate an AI collection summary.")
            val contextBlock = items.take(25).joinToString("\n") { item ->
                "- [${item.type.label}] ${item.title}: ${item.aiSummary.ifBlank { item.bodyText.take(160) }} (tags: ${item.tags.joinToString(", ")})"
            }
            val prompt = """
                You are Samsung My Collection's AI summarizer.
                Write a concise, helpful 2-3 sentence summary synthesizing the "$collectionName" collection (${items.size} items).
                Highlight common themes, upcoming dates/events, or key references without markdown bullet noise.

                Items:
                $contextBlock
            """.trimIndent()

            val model = prefs.geminiModel
            val thinking = prefs.getThinkingLevel(model)
            val payload = buildJsonObject {
                put(
                    "contents",
                    buildJsonArray {
                        add(
                            buildJsonObject {
                                put(
                                    "parts",
                                    buildJsonArray {
                                        add(buildJsonObject { put("text", prompt) })
                                    },
                                )
                            },
                        )
                    },
                )
                put(
                    "generationConfig",
                    buildGenerationConfig(
                        model = model,
                        thinking = thinking,
                        temperature = 0.3,
                        maxOutputTokens = 280,
                    ),
                )
            }

            executeWithKeyRotation(payload.toString()).map { it.trim() }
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

        val model = prefs.geminiModel
        val thinking = prefs.getThinkingLevel(model)
        val payload = buildJsonObject {
            put(
                "contents",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put(
                                "parts",
                                buildJsonArray {
                                    add(buildJsonObject { put("text", prompt) })
                                },
                            )
                        },
                    )
                },
            )
            put(
                "generationConfig",
                buildGenerationConfig(
                    model = model,
                    thinking = thinking,
                    temperature = 0.25,
                    responseMimeType = "application/json",
                ),
            )
        }

        executeWithKeyRotation(payload.toString()).mapCatching { rawText ->
            val cleaned = stripCodeFence(rawText)
            json.decodeFromString<GeminiAskResponse>(cleaned)
        }
    }

    private fun buildGenerationConfig(
        model: String,
        thinking: ThinkingLevel,
        temperature: Double,
        responseMimeType: String? = null,
        maxOutputTokens: Int? = null,
    ): JsonObject = buildJsonObject {
        put("temperature", temperature)
        if (responseMimeType != null) put("responseMimeType", responseMimeType)
        if (maxOutputTokens != null) put("maxOutputTokens", maxOutputTokens)
        val apiThinking = thinking.apiValue
        val isGemma = model.startsWith("gemma-", ignoreCase = true)
        if (apiThinking != null && !isGemma) {
            put(
                "thinkingConfig",
                buildJsonObject {
                    put("thinkingLevel", apiThinking)
                },
            )
        }
    }

    private fun executeWithKeyRotation(requestBody: String): Result<String> {
        val allKeys = keyStore.loadKeys().toMutableList()
        val enabledIndices = allKeys.indices.filter { allKeys[it].enabled && allKeys[it].apiKey.isNotBlank() }
        if (enabledIndices.isEmpty()) {
            return Result.failure(IllegalStateException("No Gemini API key configured. Add one in Settings > Gemini API Keys."))
        }

        val model = prefs.geminiModel
        val startOffset = prefs.activeKeyCursor % enabledIndices.size
        var lastError: Throwable = IllegalStateException("Gemini request failed")

        for (step in enabledIndices.indices) {
            val listIdx = enabledIndices[(startOffset + step) % enabledIndices.size]
            val entry = allKeys[listIdx]
            try {
                val output = executeRawRequest(entry.apiKey.trim(), model, requestBody)
                allKeys[listIdx] = entry.copy(lastError = "", lastUsedMs = System.currentTimeMillis())
                keyStore.saveKeys(allKeys)
                prefs.activeKeyCursor = (startOffset + step + 1) % enabledIndices.size
                return Result.success(output)
            } catch (t: Throwable) {
                lastError = t
                allKeys[listIdx] = entry.copy(
                    lastError = (t.message ?: "Request failed").take(140),
                    lastUsedMs = System.currentTimeMillis(),
                )
                keyStore.saveKeys(allKeys)
            }
        }
        return Result.failure(lastError)
    }

    private fun executeRawRequest(apiKey: String, model: String, requestBody: String): String {
        val safeModel = URLEncoder.encode(model, "UTF-8")
        val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/$safeModel:generateContent"
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20_000
            readTimeout = 45_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("x-goog-api-key", apiKey)
        }

        conn.outputStream.use { it.write(requestBody.toByteArray(Charsets.UTF_8)) }

        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (code !in 200..299) {
            val apiMsg = runCatching {
                json.parseToJsonElement(body).jsonObject["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
            }.getOrNull()
            throw IllegalStateException(apiMsg ?: "Gemini HTTP $code")
        }

        val root = json.parseToJsonElement(body).jsonObject
        val candidates = root["candidates"]?.jsonArray
        val firstParts = candidates?.firstOrNull()?.jsonObject?.get("content")?.jsonObject?.get("parts")?.jsonArray
        val combinedText = firstParts?.mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull }?.joinToString("\n").orEmpty()
        if (combinedText.isBlank()) {
            throw IllegalStateException("Gemini returned an empty response")
        }
        return combinedText
    }

    private fun loadResizedImageBase64(item: CollectionItem): String? = runCatching {
        val bitmap: Bitmap? = when {
            item.localMediaPath.isNotBlank() && File(item.localMediaPath).exists() ->
                decodeSampledBitmap(File(item.localMediaPath))
            item.mediaUri.isNotBlank() ->
                context.contentResolver.openInputStream(Uri.parse(item.mediaUri))?.use { stream ->
                    BitmapFactory.decodeStream(stream)
                }
            else -> null
        }
        if (bitmap == null) return@runCatching null
        val maxSide = 1280
        val scaled = if (bitmap.width > maxSide || bitmap.height > maxSide) {
            val ratio = minOf(maxSide.toFloat() / bitmap.width, maxSide.toFloat() / bitmap.height)
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * ratio).toInt().coerceAtLeast(1),
                (bitmap.height * ratio).toInt().coerceAtLeast(1),
                true,
            )
        } else {
            bitmap
        }
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 82, out)
        if (scaled !== bitmap) scaled.recycle()
        bitmap.recycle()
        Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }.getOrNull()

    private fun decodeSampledBitmap(file: File): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opts)
        var sample = 1
        while (opts.outWidth / sample > 2048 || opts.outHeight / sample > 2048) {
            sample *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
    }

    private fun loadAudioBase64(item: CollectionItem): Pair<String, String>? = runCatching {
        val bytes = when {
            item.localMediaPath.isNotBlank() && File(item.localMediaPath).exists() ->
                File(item.localMediaPath).readBytes()
            item.mediaUri.isNotBlank() ->
                context.contentResolver.openInputStream(Uri.parse(item.mediaUri))?.use { it.readBytes() }
            else -> null
        } ?: return@runCatching null
        // Cap inline audio at 12 MB
        if (bytes.size > 12 * 1024 * 1024) return@runCatching null
        val mime = item.mimeType.ifBlank { "audio/mp4" }
        mime to Base64.encodeToString(bytes, Base64.NO_WRAP)
    }.getOrNull()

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
