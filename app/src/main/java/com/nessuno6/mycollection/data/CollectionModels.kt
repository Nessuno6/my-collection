package com.nessuno6.mycollection.data

import kotlinx.serialization.Serializable

enum class ItemType(val key: String, val label: String) {
    SCREENSHOT("SCREENSHOT", "Screenshots"),
    IMAGE("IMAGE", "Photos"),
    LINK("LINK", "Links"),
    VOICE("VOICE", "Voice"),
    NOTE("NOTE", "Notes"),
    FILE("FILE", "Files"),
    ;

    companion object {
        fun fromKey(raw: String?): ItemType =
            entries.firstOrNull { it.key.equals(raw, ignoreCase = true) } ?: NOTE
    }
}

enum class AiStatus(val key: String) {
    PENDING("PENDING"),
    ANALYZED("ANALYZED"),
    LOCAL_ONLY("LOCAL_ONLY"),
    NEEDS_CHOICE("NEEDS_CHOICE"),
    FAILED("FAILED"),
    ;

    companion object {
        fun fromKey(raw: String?): AiStatus =
            entries.firstOrNull { it.key.equals(raw, ignoreCase = true) } ?: LOCAL_ONLY
    }
}

@Serializable
enum class ContextualActionType {
    CALENDAR_EVENT,
    SAMSUNG_NOTES_LIST,
    OPEN_URL,
    OPEN_MAPS,
    CALL_PHONE,
    SEND_EMAIL,
    COPY_CODE,
}

@Serializable
data class ContextualAction(
    val type: ContextualActionType,
    val label: String,
    val value: String,
    val extra: String = "",
)

data class CollectionItem(
    val id: String,
    val type: ItemType,
    val title: String,
    val aiSummary: String = "",
    val bodyText: String = "",
    val sourceUrl: String = "",
    val sourceAppName: String = "",
    val sourceAppPackage: String = "",
    val mediaUri: String = "",
    val localMediaPath: String = "",
    val mimeType: String = "",
    val tags: List<String> = emptyList(),
    val contextualActions: List<ContextualAction> = emptyList(),
    val collectionId: String? = null,
    val isPrivate: Boolean = false,
    val isFavorite: Boolean = false,
    val isTrashed: Boolean = false,
    val trashedAtMs: Long = 0L,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis(),
    val siItemId: String = "",
    val aiStatus: AiStatus = AiStatus.LOCAL_ONLY,
    val audioDurationMs: Long = 0L,
)

data class SmartCollection(
    val id: String,
    val name: String,
    val description: String = "",
    val aiSummary: String = "",
    val colorIndex: Int = 0,
    val isAuto: Boolean = false,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis(),
)

@Serializable
data class GeminiApiKeyEntry(
    val id: String,
    val label: String,
    val apiKey: String,
    val enabled: Boolean = true,
    val lastError: String = "",
    val lastUsedMs: Long = 0L,
) {
    fun maskedKey(): String {
        val clean = apiKey.trim()
        if (clean.length <= 10) return "••••••"
        return "${clean.take(6)}••••${clean.takeLast(4)}"
    }
}

enum class AiPrivacyMode(val key: String, val label: String, val shortLabel: String, val summary: String) {
    ON_DEVICE_ONLY(
        key = "ON_DEVICE_ONLY",
        label = "On-device only",
        shortLabel = "On-device",
        summary = "Never sends questions or personal items to your Gemini API key",
    ),
    PRIVATE_HYBRID(
        key = "PRIVATE_HYBRID",
        label = "Private hybrid",
        shortLabel = "Private",
        summary = "Calendar, notifications & contacts stay strictly on-device; API key only sees minimal matched Collection items",
    ),
    CLOUD_SCOPED(
        key = "CLOUD_SCOPED",
        label = "Scoped cloud",
        shortLabel = "Scoped",
        summary = "Uses your Gemini API key with strict per-source allowlist and minimal matched snippets only",
    ),
    ;

    companion object {
        fun fromKey(raw: String?): AiPrivacyMode =
            entries.firstOrNull { it.key.equals(raw, ignoreCase = true) } ?: PRIVATE_HYBRID
    }
}

data class PendingCloudApproval(
    val id: String,
    val question: String,
    val localItems: List<CollectionItem>,
    val siItems: List<SiIndexedItem>,
    val selectedLocalIds: Set<String>,
    val selectedSiIds: Set<String>,
    val redactPii: Boolean,
)

data class AskAiMessage(
    val id: String,
    val isUser: Boolean,
    val text: String,
    val citedItemIds: List<String> = emptyList(),
    val siCitations: List<SiIndexedItem> = emptyList(),
    val privacyBadge: String = "",
    val isPrivateOnDevice: Boolean = false,
    val timestampMs: Long = System.currentTimeMillis(),
)

enum class SiConnectionStatus {
    CONNECTED,
    NOT_INSTALLED,
    PERMISSION_REQUIRED,
    LOCKED_IN_SI,
}

data class SiStats(
    val totalItems: Int = 0,
    val embeddedItems: Int = 0,
    val lastRunMs: Long = 0L,
    val lastRunSummary: String = "",
    val modelSignature: String = "",
)

data class SiIndexedItem(
    val id: String,
    val type: String,
    val title: String,
    val subtitle: String,
    val shortDescription: String,
    val bodyText: String,
    val tags: String,
    val uri: String,
    val mimeType: String,
    val path: String,
    val sizeBytes: Long,
    val timestampMs: Long,
    val score: Double,
    val matchSource: String,
) {
    fun isLikelyScreenshot(): Boolean {
        val hay = "$path $title $subtitle $tags".lowercase()
        return type.equals("PHOTO", ignoreCase = true) &&
            (hay.contains("screenshot") || hay.contains("screen_shot") || hay.contains("screen capture"))
    }
}
