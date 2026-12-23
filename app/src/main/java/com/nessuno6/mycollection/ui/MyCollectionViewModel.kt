package com.nessuno6.mycollection.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.nessuno6.mycollection.ai.GeminiClient
import com.nessuno6.mycollection.ai.PrivacyContextEngine
import com.nessuno6.mycollection.capture.CaptureHelper
import com.nessuno6.mycollection.data.AiPrivacyMode
import com.nessuno6.mycollection.data.AiStatus
import com.nessuno6.mycollection.data.AskAiMessage
import com.nessuno6.mycollection.data.CollectionDatabase
import com.nessuno6.mycollection.data.CollectionItem
import com.nessuno6.mycollection.data.CollectionPreferences
import com.nessuno6.mycollection.data.EncryptedKeyStore
import com.nessuno6.mycollection.data.GeminiApiKeyEntry
import com.nessuno6.mycollection.data.ItemType
import com.nessuno6.mycollection.data.PendingCloudApproval
import com.nessuno6.mycollection.data.SiConnectionStatus
import com.nessuno6.mycollection.data.SiIndexedItem
import com.nessuno6.mycollection.data.SiStats
import com.nessuno6.mycollection.data.SmartCollection
import com.nessuno6.mycollection.data.ThinkingLevel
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
    SETTINGS("Settings"),
}

enum class SubPage {
    NONE,
    API_KEYS,
    AI_PRIVACY,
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
    val pendingCloudApproval: PendingCloudApproval? = null,
    // System Intelligence
    val siStatus: SiConnectionStatus = SiConnectionStatus.NOT_INSTALLED,
    val siStats: SiStats? = null,
    val siLocalLlmReady: Boolean = false,
    val siLocalLlmName: String = "",
    // Gemini API Keys & Settings
    val geminiKeys: List<GeminiApiKeyEntry> = emptyList(),
    val geminiModel: String = CollectionPreferences.DEFAULT_GEMINI_MODEL,
    val thinkingLevels: Map<String, ThinkingLevel> = emptyMap(),
    val availableModels: List<String> = CollectionPreferences.PRESET_MODELS,
    val isLoadingModels: Boolean = false,
    val testingKeyId: String? = null,
    val autoAnalyzeOnCapture: Boolean = false,
    val includeSiInAskAi: Boolean = true,
    val screenPrivacyInPrivateVault: Boolean = true,
    val aiPrivacyMode: AiPrivacyMode = AiPrivacyMode.PRIVATE_HYBRID,
    val allowCollectionItemsInCloud: Boolean = true,
    val allowCalendarInCloud: Boolean = false,
    val allowNotificationsContactsInCloud: Boolean = false,
    val allowPhotosFilesInCloud: Boolean = false,
    val redactPiiBeforeCloud: Boolean = true,
    val confirmBeforeCloudSend: Boolean = false,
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
        viewModelScope.launch(Dispatchers.IO) {
            db.deleteAutoSyncedSiItems()
            refreshAll()
        }
        refreshSystemIntelligenceStatus()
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
                    thinkingLevels = prefs.getAllThinkingLevels((it.availableModels + prefs.geminiModel).distinct()),
                    autoAnalyzeOnCapture = prefs.autoAnalyzeOnCapture,
                    includeSiInAskAi = prefs.includeSystemIntelligenceInAskAi,
                    screenPrivacyInPrivateVault = prefs.screenPrivacyInPrivateVault,
                    aiPrivacyMode = prefs.aiPrivacyMode,
                    allowCollectionItemsInCloud = prefs.allowCollectionItemsInCloud,
                    allowCalendarInCloud = prefs.allowCalendarInCloud,
                    allowNotificationsContactsInCloud = prefs.allowNotificationsContactsInCloud,
                    allowPhotosFilesInCloud = prefs.allowPhotosFilesInCloud,
                    redactPiiBeforeCloud = prefs.redactPiiBeforeCloud,
                    confirmBeforeCloudSend = prefs.confirmBeforeCloudSend,
                    lastUpdateCheckMs = prefs.lastUpdateCheckMs,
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
            val (llmReady, llmName) = if (status == SiConnectionStatus.CONNECTED) {
                siClient.probeLocalLlmStatus()
            } else {
                false to ""
            }
            _state.update {
                it.copy(
                    siStatus = status,
                    siStats = stats,
                    siLocalLlmReady = llmReady,
                    siLocalLlmName = llmName,
                )
            }
        }
    }

    fun openSystemIntelligenceApp() {
        if (!siClient.openSystemIntelligenceApp()) {
            showToast("System Intelligence is not installed on this device.")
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
        _state.update {
            it.copy(
                askMessages = it.askMessages + userMsg,
                isAskingAi = true,
                searchQuery = "",
                pendingCloudApproval = null,
            )
        }

        viewModelScope.launch {
            val scope = PrivacyContextEngine.analyzeQuery(clean)

            // 1. Narrow local Collection retrieval (zero blind recent-item dumping)
            val localHits = withContext(Dispatchers.IO) {
                val fts = db.searchItems(scope.narrowSearchQuery, includePrivate = false, limit = 10)
                val allActive = if (fts.isEmpty()) db.getActiveItems(includePrivate = false) else emptyList()
                PrivacyContextEngine.selectLocalItems(
                    ftsMatched = fts,
                    allActiveItems = allActive,
                    scope = scope,
                    maxItems = 6,
                )
            }

            // 2. Narrow on-device System Intelligence retrieval (never scans/dumps the whole calendar)
            val rawSiHits = if (prefs.includeSystemIntelligenceInAskAi && _state.value.siStatus == SiConnectionStatus.CONNECTED) {
                if (scope.isCalendarIntent) {
                    val calHits = if (scope.keywords.isNotEmpty() || scope.dateHintToken != null) {
                        siClient.search(
                            query = scope.narrowSearchQuery,
                            type = "CALENDAR",
                            semantic = true,
                            limit = 6,
                        ).getOrDefault(emptyList())
                    } else {
                        // Broad date window (e.g. "this week" / "next week") without scanning entire calendar history
                        siClient.fetchRecentItems(type = "CALENDAR", limit = 12).getOrDefault(emptyList())
                    }
                    // Also check if the user saved an event note/screenshot in SI only when topic keywords exist
                    val extraHits = if (scope.keywords.isNotEmpty()) {
                        siClient.search(query = scope.narrowSearchQuery, semantic = true, limit = 4)
                            .getOrDefault(emptyList())
                            .filterNot { it.type.equals("CALENDAR", ignoreCase = true) }
                    } else {
                        emptyList()
                    }
                    (calHits + extraHits).distinctBy { it.id }
                } else {
                    siClient.search(query = scope.narrowSearchQuery, semantic = true, limit = 6)
                        .getOrDefault(emptyList())
                }
            } else {
                emptyList()
            }

            val siHits = PrivacyContextEngine.filterSiHits(
                hits = rawSiHits,
                scope = scope,
                maxCalendarHits = 5,
                maxOtherHits = 5,
            )

            // 3. Apply Privacy Policy (Calendar/Notifications/Contacts stay strictly on-device by default)
            val policy = currentCloudDataPolicy()
            val plan = PrivacyContextEngine.buildContextPlan(
                scope = scope,
                matchedLocal = localHits,
                matchedSi = siHits,
                policy = policy,
                hasCloudApiKey = gemini.hasEnabledKeys(),
            )

            if (plan.shouldAnswerStrictlyOnDevice) {
                answerOnDevice(clean, plan.scope, plan.matchedLocalItems, plan.matchedSiItems)
                return@launch
            }

            // 4. Optional explicit user approval before sharing matched personal snippets with Cloud API
            if (policy.confirmBeforeCloudSend && (plan.cloudLocalItems.isNotEmpty() || plan.cloudSiItems.isNotEmpty())) {
                _state.update {
                    it.copy(
                        isAskingAi = false,
                        pendingCloudApproval = PendingCloudApproval(
                            id = "approval_${UUID.randomUUID().toString().take(8)}",
                            question = clean,
                            localItems = plan.cloudLocalItems,
                            siItems = plan.cloudSiItems,
                            selectedLocalIds = plan.cloudLocalItems.map { item -> item.id }.toSet(),
                            selectedSiIds = plan.cloudSiItems.map { si -> si.id }.toSet(),
                            redactPii = policy.redactPiiBeforeCloud,
                        ),
                    )
                }
                return@launch
            }

            sendScopedToGemini(
                question = clean,
                localItems = plan.cloudLocalItems,
                siItems = plan.cloudSiItems,
                redactPii = policy.redactPiiBeforeCloud,
            )
        }
    }

    fun togglePendingCloudLocalItem(itemId: String) {
        _state.update { s ->
            val p = s.pendingCloudApproval ?: return@update s
            val next = if (itemId in p.selectedLocalIds) p.selectedLocalIds - itemId else p.selectedLocalIds + itemId
            s.copy(pendingCloudApproval = p.copy(selectedLocalIds = next))
        }
    }

    fun togglePendingCloudSiItem(siId: String) {
        _state.update { s ->
            val p = s.pendingCloudApproval ?: return@update s
            val next = if (siId in p.selectedSiIds) p.selectedSiIds - siId else p.selectedSiIds + siId
            s.copy(pendingCloudApproval = p.copy(selectedSiIds = next))
        }
    }

    fun approvePendingCloudSend() {
        val pending = _state.value.pendingCloudApproval ?: return
        _state.update { it.copy(pendingCloudApproval = null, isAskingAi = true) }
        val chosenLocal = pending.localItems.filter { it.id in pending.selectedLocalIds }
        val chosenSi = pending.siItems.filter { it.id in pending.selectedSiIds }
        viewModelScope.launch {
            sendScopedToGemini(
                question = pending.question,
                localItems = chosenLocal,
                siItems = chosenSi,
                redactPii = pending.redactPii,
            )
        }
    }

    fun answerPendingOnDevice() {
        val pending = _state.value.pendingCloudApproval ?: return
        _state.update { it.copy(pendingCloudApproval = null, isAskingAi = true) }
        viewModelScope.launch {
            val scope = PrivacyContextEngine.analyzeQuery(pending.question)
            answerOnDevice(pending.question, scope, pending.localItems, pending.siItems)
        }
    }

    fun dismissPendingCloudApproval() {
        _state.update { it.copy(pendingCloudApproval = null) }
    }

    private suspend fun answerOnDevice(
        question: String,
        scope: PrivacyContextEngine.QueryScope,
        localItems: List<CollectionItem>,
        siItems: List<SiIndexedItem>,
    ) {
        val hasAnyContext = localItems.isNotEmpty() || siItems.isNotEmpty()
        var answerText = ""
        var badge = "On-device · Private"

        // Try System Intelligence's on-device LLM (Gemini Nano / Qwen) if ready and we have context or general question
        if (_state.value.siStatus == SiConnectionStatus.CONNECTED && _state.value.siLocalLlmReady && hasAnyContext) {
            val contextLines = buildString {
                if (siItems.isNotEmpty()) {
                    appendLine("Matched device items:")
                    siItems.take(5).forEach { si ->
                        appendLine("- [${si.type}] ${si.title} (${si.subtitle}) ${si.bodyText.take(160)}".trim())
                    }
                }
                if (localItems.isNotEmpty()) {
                    appendLine("Matched My Collection items:")
                    localItems.take(5).forEach { item ->
                        val snip = item.aiSummary.ifBlank { item.bodyText.take(160) }
                        appendLine("- [${item.type.label}] ${item.title}: $snip")
                    }
                }
            }
            val systemPrompt = "You are a private on-device assistant. Answer concisely using ONLY the provided items. Do not invent details."
            val userPrompt = "$contextLines\nQuestion: $question"
            siClient.runLocalLlm(systemPrompt, userPrompt).onSuccess { (reply, modelName) ->
                if (reply.isNotBlank()) {
                    answerText = reply.replace(Regex("<think>[\\s\\S]*?</think>"), "").trim()
                    badge = "On-device · $modelName"
                }
            }
        }

        if (answerText.isBlank()) {
            answerText = PrivacyContextEngine.buildDeterministicOnDeviceAnswer(scope, localItems, siItems)
        }

        val reply = AskAiMessage(
            id = "msg_${UUID.randomUUID().toString().take(8)}",
            isUser = false,
            text = answerText,
            citedItemIds = localItems.take(4).map { it.id },
            siCitations = siItems.take(4),
            privacyBadge = badge,
            isPrivateOnDevice = true,
        )
        _state.update { it.copy(askMessages = it.askMessages + reply, isAskingAi = false) }
    }

    private suspend fun sendScopedToGemini(
        question: String,
        localItems: List<CollectionItem>,
        siItems: List<SiIndexedItem>,
        redactPii: Boolean,
    ) {
        val totalShared = localItems.size + siItems.size
        val badge = buildString {
            append("Gemini · ")
            when (totalShared) {
                0 -> append("No personal items")
                1 -> append("1 item shared")
                else -> append("$totalShared items shared")
            }
            if (redactPii && totalShared > 0) append(" · Redacted")
        }

        gemini.askCollection(
            question = question,
            localItems = localItems,
            siItems = siItems,
            history = _state.value.askMessages,
            redactPii = redactPii,
        ).fold(
            onSuccess = { response ->
                val validLocalIds = localItems.map { it.id }.toSet()
                val cited = response.citedIds.filter { it in validLocalIds }
                val reply = AskAiMessage(
                    id = "msg_${UUID.randomUUID().toString().take(8)}",
                    isUser = false,
                    text = response.answer.ifBlank { "I couldn't find a matching answer in the shared items." },
                    citedItemIds = cited,
                    siCitations = siItems.take(4),
                    privacyBadge = badge,
                    isPrivateOnDevice = false,
                )
                _state.update { it.copy(askMessages = it.askMessages + reply, isAskingAi = false) }
            },
            onFailure = { err ->
                val reply = AskAiMessage(
                    id = "msg_${UUID.randomUUID().toString().take(8)}",
                    isUser = false,
                    text = "Gemini couldn't answer right now: ${err.message ?: "Unknown error"}",
                    privacyBadge = "Cloud error",
                    isPrivateOnDevice = false,
                )
                _state.update { it.copy(askMessages = it.askMessages + reply, isAskingAi = false) }
            },
        )
    }

    private fun currentCloudDataPolicy(): PrivacyContextEngine.CloudDataPolicy =
        PrivacyContextEngine.CloudDataPolicy(
            mode = prefs.aiPrivacyMode,
            allowCollectionItemsInCloud = prefs.allowCollectionItemsInCloud,
            allowCalendarInCloud = prefs.allowCalendarInCloud,
            allowNotificationsContactsInCloud = prefs.allowNotificationsContactsInCloud,
            allowPhotosFilesInCloud = prefs.allowPhotosFilesInCloud,
            redactPiiBeforeCloud = prefs.redactPiiBeforeCloud,
            confirmBeforeCloudSend = prefs.confirmBeforeCloudSend,
        )

    fun clearAskHistory() {
        _state.update { it.copy(askMessages = emptyList(), pendingCloudApproval = null) }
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
        _state.update { s ->
            val models = (s.availableModels + prefs.geminiModel).distinct()
            s.copy(
                geminiModel = prefs.geminiModel,
                availableModels = models,
                thinkingLevels = prefs.getAllThinkingLevels(models),
            )
        }
        showToast("Model: ${prefs.geminiModel}")
    }

    fun setThinkingLevel(modelId: String, level: ThinkingLevel) {
        prefs.setThinkingLevel(modelId, level)
        _state.update { s ->
            s.copy(thinkingLevels = s.thinkingLevels + (modelId to level))
        }
    }

    fun refreshAvailableModels(silent: Boolean = false) {
        viewModelScope.launch {
            _state.update { it.copy(isLoadingModels = true) }
            gemini.fetchAvailableModels().fold(
                onSuccess = { fetched ->
                    val merged = (CollectionPreferences.PRESET_MODELS + fetched).distinct()
                    _state.update {
                        it.copy(
                            availableModels = merged,
                            thinkingLevels = prefs.getAllThinkingLevels(merged),
                            isLoadingModels = false,
                        )
                    }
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

    fun setScreenPrivacyInPrivateVault(enabled: Boolean) {
        prefs.screenPrivacyInPrivateVault = enabled
        _state.update { it.copy(screenPrivacyInPrivateVault = enabled) }
    }

    fun setAiPrivacyMode(mode: AiPrivacyMode) {
        prefs.aiPrivacyMode = mode
        _state.update { it.copy(aiPrivacyMode = mode) }
    }

    fun setAllowCollectionItemsInCloud(enabled: Boolean) {
        prefs.allowCollectionItemsInCloud = enabled
        _state.update { it.copy(allowCollectionItemsInCloud = enabled) }
    }

    fun setAllowCalendarInCloud(enabled: Boolean) {
        prefs.allowCalendarInCloud = enabled
        _state.update { it.copy(allowCalendarInCloud = enabled) }
    }

    fun setAllowNotificationsContactsInCloud(enabled: Boolean) {
        prefs.allowNotificationsContactsInCloud = enabled
        _state.update { it.copy(allowNotificationsContactsInCloud = enabled) }
    }

    fun setAllowPhotosFilesInCloud(enabled: Boolean) {
        prefs.allowPhotosFilesInCloud = enabled
        _state.update { it.copy(allowPhotosFilesInCloud = enabled) }
    }

    fun setRedactPiiBeforeCloud(enabled: Boolean) {
        prefs.redactPiiBeforeCloud = enabled
        _state.update { it.copy(redactPiiBeforeCloud = enabled) }
    }

    fun setConfirmBeforeCloudSend(enabled: Boolean) {
        prefs.confirmBeforeCloudSend = enabled
        _state.update { it.copy(confirmBeforeCloudSend = enabled) }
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
