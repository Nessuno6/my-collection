package com.nessuno6.mycollection.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.nessuno6.mycollection.ai.GeminiClient
import com.nessuno6.mycollection.capture.CaptureHelper
import com.nessuno6.mycollection.data.AiStatus
import com.nessuno6.mycollection.data.AskAiMessage
import com.nessuno6.mycollection.data.CollectionDatabase
import com.nessuno6.mycollection.data.CollectionItem
import com.nessuno6.mycollection.data.CollectionPreferences
import com.nessuno6.mycollection.data.EncryptedKeyStore
import com.nessuno6.mycollection.data.GeminiApiKeyEntry
import com.nessuno6.mycollection.data.ItemType
import com.nessuno6.mycollection.data.SiConnectionStatus
import com.nessuno6.mycollection.data.SiIndexedItem
import com.nessuno6.mycollection.data.SiStats
import com.nessuno6.mycollection.data.SmartCollection
import com.nessuno6.mycollection.si.SystemIntelligenceClient
import com.nessuno6.mycollection.updater.GitHubUpdater
import com.nessuno6.mycollection.updater.UpdateInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

enum class MainTab(val label: String) {
    ALL("All"),
    COLLECTIONS("Collections"),
    ASK_AI("Ask AI"),
}

enum class SubPage {
    NONE,
    SETTINGS,
    PRIVATE_VAULT,
    RECYCLE_BIN,
    COLLECTION_DETAIL,
}

data class MyCollectionUiState(
    val selectedTab: MainTab = MainTab.ALL,
    val subPage: SubPage = SubPage.NONE,
    val items: List<CollectionItem> = emptyList(),
    val privateItems: List<CollectionItem> = emptyList(),
    val trashedItems: List<CollectionItem> = emptyList(),
    val collections: List<SmartCollection> = emptyList(),
    val selectedTypeFilter: ItemType? = null,
    val selectedSourceAppFilter: String? = null,
    val selectedItemId: String? = null,
    val selectedCollectionId: String? = null,
    val selectionMode: Boolean = false,
    val selectedIds: Set<String> = emptySet(),
    val privateVaultUnlocked: Boolean = false,
    val analyzingItemIds: Set<String> = emptySet(),
    val summarizingCollectionIds: Set<String> = emptySet(),
    val captureRippleTick: Int = 0,
    val toastMessage: String? = null,
    // Search & Ask AI
    val searchQuery: String = "",
    val searchLocalResults: List<CollectionItem> = emptyList(),
    val searchSiResults: List<SiIndexedItem> = emptyList(),
    val isSearching: Boolean = false,
    val askMessages: List<AskAiMessage> = emptyList(),
    val isAskingAi: Boolean = false,
    // System Intelligence
    val siStatus: SiConnectionStatus = SiConnectionStatus.NOT_INSTALLED,
    val siStats: SiStats? = null,
    val isSyncingSi: Boolean = false,
    val lastSiSyncMs: Long = 0L,
    // Gemini API Keys & Settings
    val geminiKeys: List<GeminiApiKeyEntry> = emptyList(),
    val geminiModel: String = CollectionPreferences.DEFAULT_GEMINI_MODEL,
    val deepGeminiModel: String = CollectionPreferences.DEFAULT_DEEP_MODEL,
    val availableModels: List<String> = CollectionPreferences.PRESET_MODELS,
    val isLoadingModels: Boolean = false,
    val testingKeyId: String? = null,
    val autoAnalyzeOnCapture: Boolean = false,
    val includeSiInAskAi: Boolean = true,
    val autoSyncSiScreenshots: Boolean = false,
    val screenPrivacyInPrivateVault: Boolean = true,
    val dismissedSetupBanner: Boolean = false,
    // Updates
    val updateInfo: UpdateInfo? = null,
    val isCheckingUpdate: Boolean = false,
    val isDownloadingUpdate: Boolean = false,
    val updateDownloadProgress: Float = 0f,
    val lastUpdateCheckMs: Long = 0L,
)

class MyCollectionViewModel(application: Application) : AndroidViewModel(application) {

    private val ctx = application.applicationContext
    private val db = CollectionDatabase.getInstance(ctx)
    private val prefs = CollectionPreferences(ctx)
    private val keyStore = EncryptedKeyStore(ctx)
    private val siClient = SystemIntelligenceClient(ctx)
    private val gemini = GeminiClient(ctx)

    private val _state = MutableStateFlow(MyCollectionUiState())
    val state: StateFlow<MyCollectionUiState> = _state.asStateFlow()

    private var searchJob: Job? = null
    private var toastJob: Job? = null

    init {
        refreshAll()
        refreshSystemIntelligenceStatus(autoSyncIfEnabled = true)
        checkForUpdatesIfStale()
    }

    fun refreshAll() {
        viewModelScope.launch(Dispatchers.IO) {
            val active = db.getActiveItems(includePrivate = false)
            val priv = db.getPrivateItems()
            val trash = db.getTrashedItems()
            val cols = db.getAllCollections()
            val keys = keyStore.loadKeys()
            _state.update {
                it.copy(
                    items = active,
                    privateItems = priv,
                    trashedItems = trash,
                    collections = cols,
                    geminiKeys = keys,
                    geminiModel = prefs.geminiModel,
                    deepGeminiModel = prefs.deepGeminiModel,
                    autoAnalyzeOnCapture = prefs.autoAnalyzeOnCapture,
                    includeSiInAskAi = prefs.includeSystemIntelligenceInAskAi,
                    autoSyncSiScreenshots = prefs.autoSyncSiScreenshots,
                    screenPrivacyInPrivateVault = prefs.screenPrivacyInPrivateVault,
                    lastUpdateCheckMs = prefs.lastUpdateCheckMs,
                    lastSiSyncMs = prefs.lastSiSyncMs,
                )
            }
        }
    }

    fun selectTab(tab: MainTab) {
        _state.update { it.copy(selectedTab = tab, subPage = SubPage.NONE, selectionMode = false, selectedIds = emptySet()) }
    }

    fun openSubPage(page: SubPage, collectionId: String? = null) {
        _state.update {
            it.copy(
                subPage = page,
                selectedCollectionId = collectionId ?: it.selectedCollectionId,
                selectionMode = false,
                selectedIds = emptySet(),
            )
        }
    }

    fun closeSubPage() {
        _state.update { it.copy(subPage = SubPage.NONE, selectedItemId = null) }
    }

    fun setPrivateVaultUnlocked(unlocked: Boolean) {
        _state.update { it.copy(privateVaultUnlocked = unlocked) }
    }

    fun selectItem(itemId: String?) {
        _state.update { it.copy(selectedItemId = itemId) }
    }

    fun setTypeFilter(type: ItemType?) {
        _state.update { it.copy(selectedTypeFilter = if (it.selectedTypeFilter == type) null else type) }
    }

    fun setSourceAppFilter(appName: String?) {
        _state.update { it.copy(selectedSourceAppFilter = if (it.selectedSourceAppFilter == appName) null else appName) }
    }

    fun toggleSelectionMode(enabled: Boolean) {
        _state.update { it.copy(selectionMode = enabled, selectedIds = if (enabled) it.selectedIds else emptySet()) }
    }

    fun toggleSelectId(id: String) {
        _state.update { s ->
            val next = if (id in s.selectedIds) s.selectedIds - id else s.selectedIds + id
            s.copy(selectedIds = next, selectionMode = next.isNotEmpty() || s.selectionMode)
        }
    }

    fun selectAllVisible(visibleIds: List<String>) {
        _state.update { s ->
            val allSelected = visibleIds.isNotEmpty() && visibleIds.all { it in s.selectedIds }
            s.copy(selectedIds = if (allSelected) emptySet() else visibleIds.toSet())
        }
    }

    fun dismissSetupBanner() {
        _state.update { it.copy(dismissedSetupBanner = true) }
    }

    fun showToast(message: String) {
        toastJob?.cancel()
        _state.update { it.copy(toastMessage = message) }
        toastJob = viewModelScope.launch {
            delay(2_800)
            _state.update { it.copy(toastMessage = null) }
        }
    }

    // ─── System Intelligence Integration ─────────────────────────────────────────

    fun refreshSystemIntelligenceStatus(autoSyncIfEnabled: Boolean = false) {
        viewModelScope.launch {
            val (status, stats) = siClient.probeStatusAndStats()
            _state.update { it.copy(siStatus = status, siStats = stats) }
            if (status == SiConnectionStatus.CONNECTED && autoSyncIfEnabled && prefs.autoSyncSiScreenshots) {
                val sixHours = 6L * 60L * 60L * 1000L
                if (System.currentTimeMillis() - prefs.lastSiSyncMs > sixHours) {
                    syncScreenshotsFromSystemIntelligence(silent = true)
                }
            }
        }
    }

    fun openSystemIntelligenceApp() {
        if (!siClient.openSystemIntelligenceApp()) {
            showToast("System Intelligence is not installed on this device.")
        }
    }

    fun syncScreenshotsFromSystemIntelligence(silent: Boolean = false) {
        viewModelScope.launch {
            _state.update { it.copy(isSyncingSi = true) }
            val result = siClient.fetchRecentScreenshots(limit = 40)
            result.fold(
                onSuccess = { siItems ->
                    var importedCount = 0
                    val newlyImported = mutableListOf<CollectionItem>()
                    withContext(Dispatchers.IO) {
                        for (si in siItems) {
                            if (db.findBySiItemId(si.id) != null) continue
                            val item = mapSiItemToCollectionItem(si)
                            db.upsertItem(item)
                            newlyImported.add(item)
                            importedCount++
                        }
                        prefs.lastSiSyncMs = System.currentTimeMillis()
                    }
                    refreshAll()
                    if (importedCount > 0) {
                        triggerCaptureRipple()
                        if (!silent) showToast("Synced $importedCount screenshots")
                    } else if (!silent) {
                        showToast("Up to date")
                    }
                },
                onFailure = { err ->
                    if (!silent) {
                        showToast(err.message ?: "Unable to sync from System Intelligence")
                    }
                    refreshSystemIntelligenceStatus(autoSyncIfEnabled = false)
                },
            )
            _state.update { it.copy(isSyncingSi = false) }
        }
    }

    fun importSingleSiItem(si: SiIndexedItem) {
        viewModelScope.launch {
            val existing = withContext(Dispatchers.IO) { db.findBySiItemId(si.id) }
            if (existing != null) {
                selectItem(existing.id)
                showToast("Already in My Collection")
                return@launch
            }
            val item = mapSiItemToCollectionItem(si)
            withContext(Dispatchers.IO) { db.upsertItem(item) }
            refreshAll()
            triggerCaptureRipple()
            showToast("Saved from System Intelligence")
            if (prefs.autoAnalyzeOnCapture && gemini.hasEnabledKeys()) {
                analyzeItemWithGemini(item.id, quiet = true)
            }
        }
    }

    private fun mapSiItemToCollectionItem(si: SiIndexedItem): CollectionItem {
        val type = when {
            si.isLikelyScreenshot() -> ItemType.SCREENSHOT
            si.type.equals("PHOTO", ignoreCase = true) -> ItemType.IMAGE
            else -> ItemType.FILE
        }
        val parsedTags = si.tags.split(',', ' ').map { it.trim() }.filter { it.length >= 2 }.distinct().take(6)
        val combinedText = listOf(si.bodyText, si.shortDescription, si.subtitle).filter { it.isNotBlank() }.joinToString("\n")
        return CollectionItem(
            id = "item_${UUID.randomUUID().toString().take(12)}",
            type = type,
            title = si.title.ifBlank { "Captured ${type.label}" },
            aiSummary = si.shortDescription,
            bodyText = si.bodyText,
            sourceUrl = CaptureHelper.extractFirstUrl(combinedText),
            sourceAppName = "System Intelligence",
            sourceAppPackage = SystemIntelligenceClient.PACKAGE_NAME,
            mediaUri = si.uri,
            mimeType = si.mimeType,
            tags = parsedTags,
            contextualActions = CaptureHelper.extractHeuristicActions(combinedText),
            createdAtMs = if (si.timestampMs > 0L) si.timestampMs else System.currentTimeMillis(),
            updatedAtMs = System.currentTimeMillis(),
            siItemId = si.id,
            aiStatus = AiStatus.LOCAL_ONLY,
        )
    }

    // ─── Capture Flows ───────────────────────────────────────────────────────────

    fun saveSharedTextOrLink(
        rawText: String,
        subject: String = "",
        sourceAppName: String = "",
        sourceAppPackage: String = "",
        isPrivate: Boolean = false,
    ) {
        val trimmed = rawText.trim()
        if (trimmed.isBlank()) return
        viewModelScope.launch {
            val extractedUrl = CaptureHelper.extractFirstUrl(trimmed)
            val isLink = extractedUrl.isNotBlank()
            val preview = if (isLink) CaptureHelper.fetchLinkPreview(extractedUrl) else null
            val title = when {
                subject.isNotBlank() -> subject.trim()
                preview != null && preview.title.isNotBlank() -> preview.title
                else -> trimmed.lineSequence().firstOrNull()?.take(64).orEmpty().ifBlank { "Saved Note" }
            }
            val body = buildString {
                append(trimmed)
                if (preview != null && preview.description.isNotBlank() && !trimmed.contains(preview.description)) {
                    append("\n\n").append(preview.description)
                }
            }
            val item = CollectionItem(
                id = "item_${UUID.randomUUID().toString().take(12)}",
                type = if (isLink) ItemType.LINK else ItemType.NOTE,
                title = title,
                aiSummary = preview?.description.orEmpty(),
                bodyText = body,
                sourceUrl = preview?.url ?: extractedUrl,
                sourceAppName = sourceAppName.ifBlank { if (isLink) preview?.domain.orEmpty() else "Quick Note" },
                sourceAppPackage = sourceAppPackage,
                tags = if (preview != null) listOf(preview.domain) else emptyList(),
                contextualActions = CaptureHelper.extractHeuristicActions(body, preview?.url ?: extractedUrl),
                isPrivate = isPrivate,
                aiStatus = if (prefs.autoAnalyzeOnCapture && gemini.hasEnabledKeys()) AiStatus.PENDING else AiStatus.LOCAL_ONLY,
            )
            withContext(Dispatchers.IO) { db.upsertItem(item) }
            refreshAll()
            triggerCaptureRipple()
            showToast("Saved to My Collection")
            if (prefs.autoAnalyzeOnCapture && gemini.hasEnabledKeys()) {
                analyzeItemWithGemini(item.id, quiet = true)
            }
        }
    }

    fun saveMediaUri(
        uri: Uri,
        isScreenshotHint: Boolean = false,
        sourceAppName: String = "",
        sourceAppPackage: String = "",
        isPrivate: Boolean = false,
        forceAnalyze: Boolean = false,
    ) {
        viewModelScope.launch {
            val copied = withContext(Dispatchers.IO) {
                CaptureHelper.copyUriToInternalMedia(ctx, uri, if (isScreenshotHint) "png" else "jpg")
            }
            val displayName = withContext(Dispatchers.IO) { CaptureHelper.queryDisplayName(ctx, uri) }
            val mime = copied?.second.orEmpty().ifBlank { ctx.contentResolver.getType(uri).orEmpty() }
            val type = when {
                mime.startsWith("audio/") -> ItemType.VOICE
                mime.startsWith("image/") && (isScreenshotHint || displayName.contains("screenshot", ignoreCase = true)) ->
                    ItemType.SCREENSHOT
                mime.startsWith("image/") -> ItemType.IMAGE
                else -> ItemType.FILE
            }
            val shouldAnalyze = (forceAnalyze || prefs.autoAnalyzeOnCapture) && gemini.hasEnabledKeys()
            val item = CollectionItem(
                id = "item_${UUID.randomUUID().toString().take(12)}",
                type = type,
                title = displayName.substringBeforeLast('.').ifBlank {
                    when (type) {
                        ItemType.SCREENSHOT -> "Screenshot"
                        ItemType.IMAGE -> "Photo"
                        ItemType.VOICE -> "Voice"
                        else -> "File"
                    }
                },
                sourceAppName = sourceAppName.ifBlank {
                    when (type) {
                        ItemType.SCREENSHOT -> "Shortcut"
                        ItemType.VOICE -> "Voice"
                        else -> "Files"
                    }
                },
                sourceAppPackage = sourceAppPackage,
                mediaUri = uri.toString(),
                localMediaPath = copied?.first.orEmpty(),
                mimeType = mime,
                isPrivate = isPrivate,
                aiStatus = if (shouldAnalyze) AiStatus.PENDING else AiStatus.LOCAL_ONLY,
            )
            withContext(Dispatchers.IO) { db.upsertItem(item) }
            refreshAll()
            triggerCaptureRipple()
            showToast(if (shouldAnalyze) "Saved & analyzing…" else "Saved")
            if (shouldAnalyze) {
                analyzeItemWithGemini(item.id, quiet = true)
            }
        }
    }

    fun saveRecordedVoiceMemo(file: File, durationMs: Long, isPrivate: Boolean = false) {
        viewModelScope.launch {
            val sec = (durationMs / 1000L).coerceAtLeast(1L)
            val item = CollectionItem(
                id = "item_${UUID.randomUUID().toString().take(12)}",
                type = ItemType.VOICE,
                title = "Voice memo (${sec}s)",
                sourceAppName = "My Collection Voice",
                localMediaPath = file.absolutePath,
                mimeType = "audio/mp4",
                audioDurationMs = durationMs,
                isPrivate = isPrivate,
                aiStatus = if (prefs.autoAnalyzeOnCapture && gemini.hasEnabledKeys()) AiStatus.PENDING else AiStatus.LOCAL_ONLY,
            )
            withContext(Dispatchers.IO) { db.upsertItem(item) }
            refreshAll()
            triggerCaptureRipple()
            showToast("Voice memo saved")
            if (prefs.autoAnalyzeOnCapture && gemini.hasEnabledKeys()) {
                analyzeItemWithGemini(item.id, quiet = true)
            }
        }
    }

    private fun triggerCaptureRipple() {
        _state.update { it.copy(captureRippleTick = it.captureRippleTick + 1) }
    }

    // ─── Gemini AI Analysis & Collection Summarization ───────────────────────────

    fun analyzeItemWithGemini(itemId: String, quiet: Boolean = false) {
        if (!gemini.hasEnabledKeys()) {
            if (!quiet) showToast("Add a Gemini API key in Settings first")
            return
        }
        viewModelScope.launch {
            val item = withContext(Dispatchers.IO) { db.getItemById(itemId) } ?: return@launch
            _state.update { it.copy(analyzingItemIds = it.analyzingItemIds + itemId) }
            val result = gemini.analyzeItem(item)
            result.fold(
                onSuccess = { analysis ->
                    withContext(Dispatchers.IO) {
                        val targetCollectionId = if (item.collectionId == null && !item.isPrivate && analysis.suggestedCollection.isNotBlank()) {
                            db.findOrCreateCollectionByName(analysis.suggestedCollection, isAuto = true).id
                        } else {
                            item.collectionId
                        }
                        val mergedBody = when {
                            analysis.extractedText.isNotBlank() && item.bodyText.isBlank() -> analysis.extractedText
                            analysis.extractedText.isNotBlank() && !item.bodyText.contains(analysis.extractedText.take(40)) ->
                                "${item.bodyText}\n\n${analysis.extractedText}".trim()
                            else -> item.bodyText
                        }
                        val mappedActions = (GeminiClient.mapRawActions(analysis.actions) + item.contextualActions)
                            .distinctBy { it.type to it.value }
                        val mergedTags = (analysis.tags + item.tags)
                            .map { it.trim().removePrefix("#") }
                            .filter { it.isNotBlank() }
                            .distinctBy { it.lowercase() }
                            .take(8)

                        val updated = item.copy(
                            title = analysis.title.trim().ifBlank { item.title },
                            aiSummary = analysis.summary.trim().ifBlank { item.aiSummary },
                            bodyText = mergedBody,
                            tags = mergedTags,
                            contextualActions = mappedActions,
                            collectionId = targetCollectionId,
                            aiStatus = AiStatus.ANALYZED,
                            updatedAtMs = System.currentTimeMillis(),
                        )
                        db.upsertItem(updated)
                    }
                    refreshAll()
                    if (!quiet) showToast("Analyzed with Gemini")
                },
                onFailure = { err ->
                    withContext(Dispatchers.IO) {
                        db.upsertItem(item.copy(aiStatus = AiStatus.FAILED, updatedAtMs = System.currentTimeMillis()))
                    }
                    refreshAll()
                    if (!quiet) showToast(err.message ?: "Gemini analysis failed")
                },
            )
            _state.update { it.copy(analyzingItemIds = it.analyzingItemIds - itemId) }
        }
    }

    fun summarizeCollectionWithGemini(collectionId: String) {
        if (!gemini.hasEnabledKeys()) {
            showToast("Add a Gemini API key in Settings first")
            return
        }
        viewModelScope.launch {
            val col = _state.value.collections.firstOrNull { it.id == collectionId } ?: return@launch
            val items = withContext(Dispatchers.IO) { db.getItemsInCollection(collectionId) }
            _state.update { it.copy(summarizingCollectionIds = it.summarizingCollectionIds + collectionId) }
            gemini.summarizeCollection(col.name, items).fold(
                onSuccess = { summary ->
                    withContext(Dispatchers.IO) {
                        db.upsertCollection(col.copy(aiSummary = summary, updatedAtMs = System.currentTimeMillis()))
                    }
                    refreshAll()
                    showToast("Collection summary updated")
                },
                onFailure = { err ->
                    showToast(err.message ?: "Unable to summarize collection")
                },
            )
            _state.update { it.copy(summarizingCollectionIds = it.summarizingCollectionIds - collectionId) }
        }
    }

    // ─── Search & Ask AI ─────────────────────────────────────────────────────────

    fun updateSearchQuery(query: String) {
        _state.update { it.copy(searchQuery = query) }
        searchJob?.cancel()
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            _state.update { it.copy(searchLocalResults = emptyList(), searchSiResults = emptyList(), isSearching = false) }
            return
        }
        searchJob = viewModelScope.launch {
            delay(200)
            _state.update { it.copy(isSearching = true) }
            val local = withContext(Dispatchers.IO) { db.searchItems(trimmed, includePrivate = false, limit = 30) }
            val si = if (prefs.includeSystemIntelligenceInAskAi && _state.value.siStatus == SiConnectionStatus.CONNECTED) {
                siClient.search(trimmed, semantic = true, limit = 20).getOrDefault(emptyList())
            } else {
                emptyList()
            }
            _state.update {
                it.copy(
                    searchLocalResults = local,
                    searchSiResults = si,
                    isSearching = false,
                )
            }
        }
    }

    fun askAi(question: String) {
        val clean = question.trim()
        if (clean.isBlank()) return
        val userMsg = AskAiMessage(id = "msg_${UUID.randomUUID().toString().take(8)}", isUser = true, text = clean)
        _state.update { it.copy(askMessages = it.askMessages + userMsg, isAskingAi = true, searchQuery = "") }

        viewModelScope.launch {
            // Gather local candidates (FTS search + recent context) + System Intelligence semantic hits
            val localHits = withContext(Dispatchers.IO) {
                val matched = db.searchItems(clean, includePrivate = false, limit = 14)
                val recent = db.getActiveItems(includePrivate = false).take(10)
                (matched + recent).distinctBy { it.id }.take(20)
            }
            val siHits = if (prefs.includeSystemIntelligenceInAskAi && _state.value.siStatus == SiConnectionStatus.CONNECTED) {
                siClient.search(clean, semantic = true, limit = 12).getOrDefault(emptyList())
            } else {
                emptyList()
            }

            if (!gemini.hasEnabledKeys()) {
                val fallbackText = buildString {
                    appendLine("No Gemini API key is configured yet. Showing instant on-device matches:")
                    appendLine("• ${localHits.size} items in My Collection")
                    if (siHits.isNotEmpty()) appendLine("• ${siHits.size} semantic hits from System Intelligence")
                    append("Add your Gemini API key in Settings for full AI answers and summaries.")
                }
                val reply = AskAiMessage(
                    id = "msg_${UUID.randomUUID().toString().take(8)}",
                    isUser = false,
                    text = fallbackText,
                    citedItemIds = localHits.take(4).map { it.id },
                    siCitations = siHits.take(4),
                )
                _state.update { it.copy(askMessages = it.askMessages + reply, isAskingAi = false) }
                return@launch
            }

            gemini.askCollection(clean, localHits, siHits, _state.value.askMessages).fold(
                onSuccess = { response ->
                    val validLocalIds = localHits.map { it.id }.toSet()
                    val cited = response.citedIds.filter { it in validLocalIds }
                    val reply = AskAiMessage(
                        id = "msg_${UUID.randomUUID().toString().take(8)}",
                        isUser = false,
                        text = response.answer.ifBlank { "I couldn't find a matching answer in your collection." },
                        citedItemIds = cited,
                        siCitations = siHits.take(4),
                    )
                    _state.update { it.copy(askMessages = it.askMessages + reply, isAskingAi = false) }
                },
                onFailure = { err ->
                    val reply = AskAiMessage(
                        id = "msg_${UUID.randomUUID().toString().take(8)}",
                        isUser = false,
                        text = "Gemini couldn't answer right now: ${err.message ?: "Unknown error"}",
                    )
                    _state.update { it.copy(askMessages = it.askMessages + reply, isAskingAi = false) }
                },
            )
        }
    }

    fun clearAskHistory() {
        _state.update { it.copy(askMessages = emptyList()) }
    }

    // ─── Item & Collection Mutations ─────────────────────────────────────────────

    fun updateItemEdits(itemId: String, title: String, summary: String, bodyText: String, tagsCsv: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val existing = db.getItemById(itemId) ?: return@withContext
                val tags = tagsCsv.split(',').map { it.trim().removePrefix("#") }.filter { it.isNotBlank() }.distinct()
                db.upsertItem(
                    existing.copy(
                        title = title.trim().ifBlank { existing.title },
                        aiSummary = summary.trim(),
                        bodyText = bodyText.trim(),
                        tags = tags,
                        updatedAtMs = System.currentTimeMillis(),
                    ),
                )
            }
            refreshAll()
            showToast("Changes saved")
        }
    }

    fun toggleFavorite(itemId: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val existing = db.getItemById(itemId) ?: return@withContext
                db.upsertItem(existing.copy(isFavorite = !existing.isFavorite, updatedAtMs = System.currentTimeMillis()))
            }
            refreshAll()
        }
    }

    fun moveItemsToTrash(ids: Collection<String>) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { db.moveToTrash(ids) }
            _state.update {
                it.copy(
                    selectionMode = false,
                    selectedIds = emptySet(),
                    selectedItemId = if (it.selectedItemId in ids) null else it.selectedItemId,
                )
            }
            refreshAll()
            showToast(if (ids.size == 1) "Moved to Recycle bin" else "Moved ${ids.size} items to Recycle bin")
        }
    }

    fun restoreItemsFromTrash(ids: Collection<String>) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { db.restoreFromTrash(ids) }
            refreshAll()
            showToast("Restored")
        }
    }

    fun deleteItemsPermanently(ids: Collection<String>) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                ids.forEach { id ->
                    db.getItemById(id)?.localMediaPath?.takeIf { it.isNotBlank() }?.let { path ->
                        runCatching { File(path).delete() }
                    }
                }
                db.deletePermanently(ids)
            }
            refreshAll()
            showToast("Deleted permanently")
        }
    }

    fun emptyRecycleBin() {
        val ids = _state.value.trashedItems.map { it.id }
        if (ids.isEmpty()) return
        deleteItemsPermanently(ids)
    }

    fun setItemsPrivate(ids: Collection<String>, isPrivate: Boolean) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { db.setPrivate(ids, isPrivate) }
            _state.update {
                it.copy(
                    selectionMode = false,
                    selectedIds = emptySet(),
                    selectedItemId = if (it.selectedItemId in ids) null else it.selectedItemId,
                )
            }
            refreshAll()
            showToast(if (isPrivate) "Moved to Private Collection" else "Removed from Private Collection")
        }
    }

    fun assignItemsToCollection(ids: Collection<String>, collectionId: String?) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { db.assignCollection(ids, collectionId) }
            _state.update { it.copy(selectionMode = false, selectedIds = emptySet()) }
            refreshAll()
            showToast("Collection updated")
        }
    }

    fun createCollection(name: String, description: String = "", colorIndex: Int = 0) {
        val trimmed = name.trim()
        if (trimmed.isBlank()) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val now = System.currentTimeMillis()
                db.upsertCollection(
                    SmartCollection(
                        id = "col_${UUID.randomUUID().toString().take(12)}",
                        name = trimmed,
                        description = description.trim(),
                        colorIndex = colorIndex,
                        isAuto = false,
                        createdAtMs = now,
                        updatedAtMs = now,
                    ),
                )
            }
            refreshAll()
            showToast("Created \"$trimmed\"")
        }
    }

    fun deleteCollection(collectionId: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { db.deleteCollection(collectionId) }
            _state.update {
                if (it.selectedCollectionId == collectionId) it.copy(subPage = SubPage.NONE, selectedCollectionId = null) else it
            }
            refreshAll()
            showToast("Collection removed")
        }
    }

    // ─── Gemini API Key Vault Management ─────────────────────────────────────────

    fun addGeminiApiKey(label: String, apiKey: String) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            val current = keyStore.loadKeys().toMutableList()
            val entry = GeminiApiKeyEntry(
                id = "key_${UUID.randomUUID().toString().take(8)}",
                label = label.trim().ifBlank { "Gemini Key ${current.size + 1}" },
                apiKey = cleanKey,
                enabled = true,
            )
            current.add(entry)
            keyStore.saveKeys(current)
            refreshAll()
            withContext(Dispatchers.Main) {
                showToast("Saved ${entry.label}")
                testGeminiApiKey(entry.id)
                refreshAvailableModels(silent = true)
            }
        }
    }

    fun toggleGeminiApiKey(keyId: String, enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            val updated = keyStore.loadKeys().map { if (it.id == keyId) it.copy(enabled = enabled) else it }
            keyStore.saveKeys(updated)
            refreshAll()
        }
    }

    fun deleteGeminiApiKey(keyId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val updated = keyStore.loadKeys().filterNot { it.id == keyId }
            keyStore.saveKeys(updated)
            refreshAll()
            withContext(Dispatchers.Main) { showToast("API key removed") }
        }
    }

    fun testGeminiApiKey(keyId: String) {
        val entry = _state.value.geminiKeys.firstOrNull { it.id == keyId } ?: return
        viewModelScope.launch {
            _state.update { it.copy(testingKeyId = keyId) }
            val result = gemini.testApiKey(entry.apiKey, _state.value.geminiModel)
            withContext(Dispatchers.IO) {
                val updated = keyStore.loadKeys().map {
                    if (it.id == keyId) {
                        it.copy(
                            lastError = result.exceptionOrNull()?.message.orEmpty().take(140),
                            lastUsedMs = System.currentTimeMillis(),
                        )
                    } else {
                        it
                    }
                }
                keyStore.saveKeys(updated)
            }
            refreshAll()
            _state.update { it.copy(testingKeyId = null) }
            result.fold(
                onSuccess = { showToast("${entry.label} verified (${_state.value.geminiModel})") },
                onFailure = { showToast("Key error: ${it.message ?: "Failed"}") },
            )
        }
    }

    fun setGeminiModel(model: String) {
        prefs.geminiModel = model
        _state.update { it.copy(geminiModel = prefs.geminiModel) }
        showToast("Fast model: ${prefs.geminiModel}")
    }

    fun setDeepGeminiModel(model: String) {
        prefs.deepGeminiModel = model
        _state.update { it.copy(deepGeminiModel = prefs.deepGeminiModel) }
        showToast("Deep model: ${prefs.deepGeminiModel}")
    }

    fun refreshAvailableModels(silent: Boolean = false) {
        viewModelScope.launch {
            _state.update { it.copy(isLoadingModels = true) }
            gemini.fetchAvailableModels().fold(
                onSuccess = { fetched ->
                    val merged = (fetched + CollectionPreferences.PRESET_MODELS).distinct()
                    _state.update { it.copy(availableModels = merged, isLoadingModels = false) }
                    if (!silent) showToast("${fetched.size} models loaded")
                },
                onFailure = { err ->
                    _state.update { it.copy(isLoadingModels = false) }
                    if (!silent) showToast(err.message ?: "Failed to load models")
                },
            )
        }
    }

    fun setAutoAnalyzeOnCapture(enabled: Boolean) {
        prefs.autoAnalyzeOnCapture = enabled
        _state.update { it.copy(autoAnalyzeOnCapture = enabled) }
    }

    fun setIncludeSiInAskAi(enabled: Boolean) {
        prefs.includeSystemIntelligenceInAskAi = enabled
        _state.update { it.copy(includeSiInAskAi = enabled) }
    }

    fun setAutoSyncSiScreenshots(enabled: Boolean) {
        prefs.autoSyncSiScreenshots = enabled
        _state.update { it.copy(autoSyncSiScreenshots = enabled) }
    }

    fun setScreenPrivacyInPrivateVault(enabled: Boolean) {
        prefs.screenPrivacyInPrivateVault = enabled
        _state.update { it.copy(screenPrivacyInPrivateVault = enabled) }
    }

    // ─── Auto-Updates ────────────────────────────────────────────────────────────

    private fun checkForUpdatesIfStale() {
        val oneDayMs = 24L * 60L * 60L * 1000L
        if (System.currentTimeMillis() - prefs.lastUpdateCheckMs >= oneDayMs) {
            checkForUpdates(manual = false)
        }
    }

    fun checkForUpdates(manual: Boolean = true) {
        viewModelScope.launch {
            _state.update { it.copy(isCheckingUpdate = true) }
            GitHubUpdater.checkForUpdate(ctx).fold(
                onSuccess = { info ->
                    _state.update {
                        it.copy(
                            updateInfo = info,
                            isCheckingUpdate = false,
                            lastUpdateCheckMs = prefs.lastUpdateCheckMs,
                        )
                    }
                    if (manual) {
                        showToast(if (info.hasUpdate) "Version ${info.latestVersion} available" else "You're on the latest version")
                    }
                },
                onFailure = { err ->
                    _state.update { it.copy(isCheckingUpdate = false) }
                    if (manual) showToast(err.message ?: "Update check failed")
                },
            )
        }
    }

    fun downloadAndInstallUpdate() {
        val url = _state.value.updateInfo?.apkDownloadUrl ?: return
        viewModelScope.launch {
            _state.update { it.copy(isDownloadingUpdate = true, updateDownloadProgress = 0f) }
            val result = GitHubUpdater.downloadAndInstallApk(ctx, url) { progress ->
                _state.update { it.copy(updateDownloadProgress = progress) }
            }
            _state.update { it.copy(isDownloadingUpdate = false) }
            result.onFailure { err ->
                showToast(err.message ?: "Download failed")
            }
        }
    }
}
