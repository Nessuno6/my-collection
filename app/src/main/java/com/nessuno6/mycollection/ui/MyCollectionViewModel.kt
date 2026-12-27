package com.nessuno6.mycollection.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.nessuno6.mycollection.ai.AnalysisEnginePreference
import com.nessuno6.mycollection.ai.GeminiClient
import com.nessuno6.mycollection.ai.PrivacyContextEngine
import com.nessuno6.mycollection.capture.CaptureHelper
import com.nessuno6.mycollection.capture.OvernightAnalysisScheduler
import com.nessuno6.mycollection.data.AiPrivacyMode
import com.nessuno6.mycollection.data.AiStatus
import com.nessuno6.mycollection.data.AnalysisPriorityStep
import com.nessuno6.mycollection.data.AskAiMessage
import com.nessuno6.mycollection.data.CaptureAnalysisMode
import com.nessuno6.mycollection.data.CollectionDatabase
import com.nessuno6.mycollection.data.CollectionItem
import com.nessuno6.mycollection.data.CollectionPreferences
import com.nessuno6.mycollection.data.ItemType
import com.nessuno6.mycollection.data.PendingCloudApproval
import com.nessuno6.mycollection.data.SiConnectionStatus
import com.nessuno6.mycollection.data.SiIndexedItem
import com.nessuno6.mycollection.data.SiStats
import com.nessuno6.mycollection.data.SmartCollection
import com.nessuno6.mycollection.si.PeerOffloadStatus
import com.nessuno6.mycollection.si.PeerOffloadUnavailableException
import com.nessuno6.mycollection.si.SiAiConfig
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
    COLLECTIONS_LIST,
    SEARCH,
    SETTINGS,
    PRIVATE_VAULT,
    RECYCLE_BIN,
    COLLECTION_DETAIL,
}

enum class SearchTimeFilter(val label: String) {
    TODAY("Today"),
    YESTERDAY("Yesterday"),
    LAST_7_DAYS("Last 7 days"),
    LAST_30_DAYS("Last 30 days"),
}

enum class HomeSortOrder {
    DATE_CREATED,
    TITLE_AZ,
}

enum class OffloadFallbackChoice {
    USE_API_KEY,
    QUEUE_OVERNIGHT,
    RUN_ON_THIS_PHONE,
    RETRY_OTHER_DEVICE,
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
    val searchTimeFilter: SearchTimeFilter? = null,
    val sortOrder: HomeSortOrder = HomeSortOrder.DATE_CREATED,
    val groupByDate: Boolean = false,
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
    // System Intelligence (single source of truth for AI keys, models & privacy)
    val siStatus: SiConnectionStatus = SiConnectionStatus.NOT_INSTALLED,
    val siStats: SiStats? = null,
    val siLocalLlmReady: Boolean = false,
    val siLocalLlmName: String = "",
    val siAiConfig: SiAiConfig? = null,
    val peerOffloadStatus: PeerOffloadStatus? = null,
    val offloadChoiceItemIds: List<String> = emptyList(),
    // Cross-device sync (Better Ecosystem Services)
    val besSyncSummary: String = "",
    val lastBesSyncMs: Long = 0L,
    val isSyncingCollection: Boolean = false,
    // App Settings
    val captureAnalysisMode: CaptureAnalysisMode = CaptureAnalysisMode.PRIORITY_LADDER,
    val analysisPriorityLadder: List<AnalysisPriorityStep> = emptyList(),
    val autoAnalyzeOnCapture: Boolean = true,
    val includeSiInAskAi: Boolean = true,
    val screenPrivacyInPrivateVault: Boolean = true,
    val saveCapturesToGallery: Boolean = true,
    val appLanguage: AppLanguage = AppLanguage.ENGLISH,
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
            refreshBesSyncStatus()
        }
        viewModelScope.launch {
            CollectionDatabase.syncChanges.collect {
                refreshAll()
                refreshBesSyncStatus()
            }
        }
        refreshSystemIntelligenceStatus()
        checkForUpdatesIfStale()
    }

    fun refreshBesSyncStatus() {
        viewModelScope.launch(Dispatchers.IO) {
            val besRes = runCatching {
                ctx.contentResolver.call(
                    android.net.Uri.parse("content://com.deangelis.betterecosystemservices.devices"),
                    "mc_sync_status",
                    null,
                    null,
                )
            }.getOrNull()
            val summary = besRes?.getString("summary").orEmpty().ifBlank { prefs.lastBesSyncSummary }
            val ts = besRes?.getLong("last_sync_ms", 0L)?.takeIf { it > 0L } ?: prefs.lastBesSyncMs
            _state.update {
                it.copy(
                    besSyncSummary = summary,
                    lastBesSyncMs = ts,
                )
            }
        }
    }

    fun syncCollectionNow() {
        if (_state.value.isSyncingCollection) return
        viewModelScope.launch(Dispatchers.IO) {
            _state.update { it.copy(isSyncingCollection = true) }
            try {
                val res = runCatching {
                    ctx.contentResolver.call(
                        android.net.Uri.parse("content://com.deangelis.betterecosystemservices.devices"),
                        "mc_sync_now",
                        null,
                        null,
                    )
                }.getOrNull()
                if (res?.getBoolean("ok", false) != true) {
                    CollectionDatabase.notifyBesCollectionChanged(ctx)
                }
                val summary = res?.getString("summary").orEmpty().ifBlank { "Syncing with paired devices…" }
                _state.update { it.copy(besSyncSummary = summary) }
                showToast(summary)
                refreshBesSyncStatus()
            } finally {
                _state.update { it.copy(isSyncingCollection = false) }
            }
        }
    }

    fun refreshAll() {
        viewModelScope.launch(Dispatchers.IO) {
            val active = db.getActiveItems(includePrivate = false)
            val priv = db.getPrivateItems()
            val trash = db.getTrashedItems()
            val cols = db.getAllCollections()
            val ladder = prefs.reconcilePriorityLadder(_state.value.peerOffloadStatus?.peers.orEmpty())
            _state.update {
                it.copy(
                    items = active,
                    privateItems = priv,
                    trashedItems = trash,
                    collections = cols,
                    captureAnalysisMode = prefs.captureAnalysisMode,
                    analysisPriorityLadder = ladder,
                    autoAnalyzeOnCapture = prefs.autoAnalyzeOnCapture,
                    includeSiInAskAi = prefs.includeSystemIntelligenceInAskAi,
                    screenPrivacyInPrivateVault = prefs.screenPrivacyInPrivateVault,
                    saveCapturesToGallery = prefs.saveCapturesToGallery,
                    appLanguage = AppLanguage.fromCode(prefs.appLanguageCode.ifBlank { null }),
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

    fun setSearchTimeFilter(filter: SearchTimeFilter?) {
        _state.update { it.copy(searchTimeFilter = if (it.searchTimeFilter == filter) null else filter) }
    }

    fun setSortOrder(order: HomeSortOrder) {
        _state.update { it.copy(sortOrder = order) }
    }

    fun toggleGroupByDate() {
        _state.update { it.copy(groupByDate = !it.groupByDate) }
    }

    fun toggleSelectionMode(enabled: Boolean) {
        _state.update { it.copy(selectionMode = enabled, selectedIds = if (enabled) it.selectedIds else emptySet()) }
    }

    fun enterSelectionModeWith(id: String) {
        _state.update { s ->
            s.copy(selectionMode = true, selectedIds = s.selectedIds + id)
        }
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
            val aiConfig = if (status == SiConnectionStatus.CONNECTED) {
                siClient.fetchAiConfig()
            } else {
                null
            }
            val (llmReady, llmName) = if (aiConfig != null) {
                aiConfig.localLlmReady to aiConfig.localLlmName
            } else if (status == SiConnectionStatus.CONNECTED) {
                siClient.probeLocalLlmStatus()
            } else {
                false to ""
            }
            val peerStatus = if (status == SiConnectionStatus.CONNECTED) {
                siClient.probePeerOffloadStatus(allowInternet = true, waitMs = 0L)
            } else {
                null
            }
            val ladder = prefs.reconcilePriorityLadder(peerStatus?.peers.orEmpty())
            _state.update {
                it.copy(
                    siStatus = status,
                    siStats = stats,
                    siLocalLlmReady = llmReady,
                    siLocalLlmName = llmName,
                    siAiConfig = aiConfig,
                    peerOffloadStatus = peerStatus,
                    analysisPriorityLadder = ladder,
                )
            }
        }
    }

    fun refreshPeerOffloadStatus(waitMs: Long = 1_500L) {
        viewModelScope.launch {
            if (_state.value.siStatus != SiConnectionStatus.CONNECTED) return@launch
            val peerStatus = siClient.probePeerOffloadStatus(allowInternet = true, waitMs = waitMs)
            val ladder = prefs.reconcilePriorityLadder(peerStatus.peers)
            _state.update {
                it.copy(
                    peerOffloadStatus = peerStatus,
                    analysisPriorityLadder = ladder,
                )
            }
        }
    }

    fun openOffloadChoiceFor(itemIds: List<String>) {
        val clean = itemIds.filter { it.isNotBlank() }.distinct()
        if (clean.isEmpty()) return
        _state.update { it.copy(offloadChoiceItemIds = clean) }
        refreshPeerOffloadStatus(waitMs = 1_500L)
    }

    fun dismissOffloadChoice() {
        _state.update { it.copy(offloadChoiceItemIds = emptyList()) }
    }

    fun resolveOffloadChoice(itemIds: List<String>, choice: OffloadFallbackChoice) {
        val ids = itemIds.filter { it.isNotBlank() }.distinct()
        _state.update { it.copy(offloadChoiceItemIds = emptyList()) }
        if (ids.isEmpty()) return
        when (choice) {
            OffloadFallbackChoice.USE_API_KEY -> {
                ids.forEach { id ->
                    analyzeItemWithGemini(id, quiet = ids.size > 1, engineOverride = AnalysisEnginePreference.CLOUD_PREFERRED)
                }
                if (ids.size > 1) showToast("Analyzing ${ids.size} items with Gemini API key…")
            }
            OffloadFallbackChoice.QUEUE_OVERNIGHT -> {
                viewModelScope.launch {
                    withContext(Dispatchers.IO) {
                        val now = System.currentTimeMillis()
                        ids.forEach { id ->
                            db.getItemById(id)?.let { item ->
                                db.upsertItem(item.copy(aiStatus = AiStatus.PENDING, updatedAtMs = now))
                            }
                        }
                    }
                    OvernightAnalysisScheduler.enqueuePendingOvernightBatch(ctx)
                    refreshAll()
                    showToast(
                        if (ids.size == 1) "Queued for overnight analysis"
                        else "Queued ${ids.size} items for overnight analysis",
                    )
                }
            }
            OffloadFallbackChoice.RUN_ON_THIS_PHONE -> {
                ids.forEach { id ->
                    analyzeItemWithGemini(id, quiet = ids.size > 1, engineOverride = AnalysisEnginePreference.ON_DEVICE_ONLY)
                }
                if (ids.size > 1) showToast("Analyzing ${ids.size} items on this phone…")
            }
            OffloadFallbackChoice.RETRY_OTHER_DEVICE -> {
                ids.forEach { id ->
                    analyzeItemWithGemini(id, quiet = ids.size > 1, engineOverride = AnalysisEnginePreference.PEER_OFFLOAD_ONLY)
                }
            }
        }
    }

    fun openSystemIntelligenceApp() {
        if (!siClient.openSystemIntelligenceApp()) {
            showToast("System Intelligence is not installed on this device.")
        }
    }

    fun openSystemIntelligenceAiSettings(section: String = "") {
        if (!siClient.openAiSettings(section)) {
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
            val mode = prefs.captureAnalysisMode
            val canAnalyze = gemini.canAnalyze()
            val item = mapSiItemToCollectionItem(si).copy(
                aiStatus = if (canAnalyze) AiStatus.PENDING else AiStatus.LOCAL_ONLY,
            )
            withContext(Dispatchers.IO) { db.upsertItem(item) }
            refreshAll()
            triggerCaptureRipple()
            if (canAnalyze) {
                if (mode == CaptureAnalysisMode.OVERNIGHT) {
                    OvernightAnalysisScheduler.enqueuePendingOvernightBatch(ctx)
                    showToast("Saved · will analyze overnight")
                } else {
                    showToast("Saved from System Intelligence")
                    analyzeItemWithGemini(item.id, quiet = true)
                }
            } else {
                showToast("Saved from System Intelligence")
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
            val mode = prefs.captureAnalysisMode
            val canAnalyze = gemini.canAnalyze()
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
                aiStatus = if (canAnalyze) AiStatus.PENDING else AiStatus.LOCAL_ONLY,
            )
            withContext(Dispatchers.IO) { db.upsertItem(item) }
            refreshAll()
            triggerCaptureRipple()
            if (canAnalyze && mode == CaptureAnalysisMode.OVERNIGHT) {
                OvernightAnalysisScheduler.enqueuePendingOvernightBatch(ctx)
                showToast("Saved · will analyze overnight")
            } else if (canAnalyze) {
                showToast("Saved & analyzing…")
                analyzeItemWithGemini(item.id, quiet = true)
            } else {
                showToast("Saved to My Collection")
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
            val mode = prefs.captureAnalysisMode
            val canAnalyze = gemini.canAnalyze()
            val runNow = (forceAnalyze || mode != CaptureAnalysisMode.OVERNIGHT) && canAnalyze
            val queueOvernight = !forceAnalyze && mode == CaptureAnalysisMode.OVERNIGHT && canAnalyze
            val localPath = copied?.first.orEmpty()
            val galleryUri = if (!isPrivate &&
                prefs.saveCapturesToGallery &&
                (type == ItemType.SCREENSHOT || type == ItemType.IMAGE) &&
                !sourceAppName.equals("Gallery", ignoreCase = true) &&
                localPath.isNotBlank()
            ) {
                withContext(Dispatchers.IO) {
                    CaptureHelper.saveImageToGallery(
                        context = ctx,
                        sourceFile = File(localPath),
                        displayNameHint = displayName.substringBeforeLast('.').ifBlank { sourceAppName.ifBlank { type.label } },
                        mimeType = mime.ifBlank { "image/png" },
                    )?.toString().orEmpty()
                }
            } else {
                ""
            }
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
                mediaUri = galleryUri.ifBlank { uri.toString() },
                localMediaPath = localPath,
                mimeType = mime,
                isPrivate = isPrivate,
                aiStatus = if (runNow || queueOvernight) AiStatus.PENDING else AiStatus.LOCAL_ONLY,
            )
            withContext(Dispatchers.IO) { db.upsertItem(item) }
            refreshAll()
            triggerCaptureRipple()
            when {
                runNow -> {
                    showToast("Saved & analyzing…")
                    analyzeItemWithGemini(item.id, quiet = true)
                }
                queueOvernight -> {
                    OvernightAnalysisScheduler.enqueuePendingOvernightBatch(ctx)
                    showToast("Saved · will analyze overnight")
                }
                else -> showToast("Saved")
            }
        }
    }

    fun saveRecordedVoiceMemo(file: File, durationMs: Long, isPrivate: Boolean = false) {
        viewModelScope.launch {
            val sec = (durationMs / 1000L).coerceAtLeast(1L)
            val mode = prefs.captureAnalysisMode
            val canAnalyze = gemini.canAnalyzeForMode(mode)
            val canTranscribe = siClient.isInstalled() && siClient.hasRuntimePermission()
            val item = CollectionItem(
                id = "item_${UUID.randomUUID().toString().take(12)}",
                type = ItemType.VOICE,
                title = "Voice memo (${sec}s)",
                sourceAppName = "My Collection Voice",
                localMediaPath = file.absolutePath,
                mimeType = "audio/mp4",
                audioDurationMs = durationMs,
                isPrivate = isPrivate,
                aiStatus = if (canAnalyze) AiStatus.PENDING else AiStatus.LOCAL_ONLY,
            )
            withContext(Dispatchers.IO) { db.upsertItem(item) }
            refreshAll()
            triggerCaptureRipple()
            if ((canAnalyze && mode == CaptureAnalysisMode.OVERNIGHT) || (!canAnalyze && canTranscribe)) {
                showToast(
                    if (canAnalyze) {
                        "Voice memo saved · transcribing on phone, analyzing overnight"
                    } else {
                        "Voice memo saved · transcribing on phone"
                    },
                )
                viewModelScope.launch(Dispatchers.IO) {
                    gemini.transcribeVoiceItemOnPhone(item).onSuccess { transcript ->
                        val cleanTitle = transcript.lines().firstOrNull()?.trim()?.take(64).orEmpty().ifBlank { item.title }
                        val heuristicActions = CaptureHelper.extractHeuristicActions(transcript, "")
                        db.upsertItem(
                            item.copy(
                                title = cleanTitle,
                                bodyText = transcript,
                                contextualActions = heuristicActions,
                                updatedAtMs = System.currentTimeMillis(),
                            ),
                        )
                        refreshAll()
                    }
                    if (canAnalyze) {
                        OvernightAnalysisScheduler.enqueuePendingOvernightBatch(ctx)
                    }
                }
            } else if (canAnalyze) {
                showToast(
                    if (mode == CaptureAnalysisMode.IMMEDIATE_PEER_OFFLOAD) {
                        "Voice memo saved · transcribing on phone & offloading analysis"
                    } else {
                        "Voice memo saved · transcribing on phone"
                    },
                )
                analyzeItemWithGemini(item.id, quiet = true)
            } else {
                showToast("Voice memo saved")
            }
        }
    }

    private fun triggerCaptureRipple() {
        _state.update { it.copy(captureRippleTick = it.captureRippleTick + 1) }
    }

    // ─── Gemini AI Analysis & Collection Summarization ───────────────────────────

    fun analyzeItemWithGemini(
        itemId: String,
        quiet: Boolean = false,
        engineOverride: AnalysisEnginePreference? = null,
    ) {
        viewModelScope.launch {
            val effectiveMode = when (engineOverride) {
                AnalysisEnginePreference.PEER_OFFLOAD_ONLY -> CaptureAnalysisMode.IMMEDIATE_PEER_OFFLOAD
                AnalysisEnginePreference.ON_DEVICE_ONLY -> CaptureAnalysisMode.IMMEDIATE_ON_DEVICE
                AnalysisEnginePreference.CLOUD_PREFERRED -> CaptureAnalysisMode.IMMEDIATE_API
                else -> prefs.captureAnalysisMode
            }
            if (!gemini.canAnalyzeForMode(effectiveMode)) {
                if (!quiet) showToast("Connect System Intelligence or enable a model in Settings first")
                return@launch
            }
            var item = withContext(Dispatchers.IO) { db.getItemById(itemId) } ?: return@launch
            _state.update { it.copy(analyzingItemIds = it.analyzingItemIds + itemId) }

            // Step 1 for voice items: always transcribe on-phone first and persist immediately
            // so the transcript is never discarded if Step 2 (offload/LLM) fails or needs a choice.
            if (item.type == ItemType.VOICE && item.bodyText.isBlank()) {
                val txRes = gemini.transcribeVoiceItemOnPhone(item)
                val transcript = txRes.getOrNull()?.trim().orEmpty()
                if (transcript.isNotBlank()) {
                    val cleanTitle = transcript.lines().firstOrNull()?.trim()?.take(64).orEmpty().ifBlank { item.title }
                    val heuristicActions = (CaptureHelper.extractHeuristicActions(transcript, item.sourceUrl) + item.contextualActions)
                        .distinctBy { it.type to it.value }
                    item = item.copy(
                        title = cleanTitle,
                        bodyText = transcript,
                        contextualActions = heuristicActions,
                        updatedAtMs = System.currentTimeMillis(),
                    )
                    withContext(Dispatchers.IO) { db.upsertItem(item) }
                    refreshAll()
                } else {
                    val errMsg = txRes.exceptionOrNull()?.message ?: "Voice transcription failed"
                    withContext(Dispatchers.IO) {
                        db.upsertItem(item.copy(aiStatus = AiStatus.FAILED, updatedAtMs = System.currentTimeMillis()))
                    }
                    refreshAll()
                    if (!quiet) showToast(errMsg)
                    _state.update { it.copy(analyzingItemIds = it.analyzingItemIds - itemId) }
                    return@launch
                }
            }

            val result = gemini.analyzeItem(
                item = item,
                enginePreference = engineOverride ?: AnalysisEnginePreference.AUTO,
            )
            result.fold(
                onSuccess = { outcome ->
                    val analysis = outcome.analysis
                    var finalTitle = item.title
                    var textForProposals = ""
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

                        finalTitle = analysis.title.trim().ifBlank { item.title }
                        val finalSourceUrl = CaptureHelper.extractBestUrl(
                            explicitUrl = item.sourceUrl,
                            text = mergedBody,
                            actions = mappedActions,
                        )
                        val updated = item.copy(
                            title = finalTitle,
                            aiSummary = analysis.summary.trim().ifBlank { item.aiSummary },
                            bodyText = mergedBody,
                            sourceUrl = finalSourceUrl,
                            tags = mergedTags,
                            contextualActions = mappedActions,
                            collectionId = targetCollectionId,
                            aiStatus = AiStatus.ANALYZED,
                            updatedAtMs = System.currentTimeMillis(),
                        )
                        db.upsertItem(updated)
                        textForProposals = listOf(finalTitle, updated.aiSummary, mergedBody)
                            .filter { it.isNotBlank() }
                            .joinToString("\n")
                    }
                    refreshAll()
                    if (!quiet) showToast("Analyzed · ${outcome.engineLabel}")
                    if (!item.isPrivate && !outcome.isOffloaded && textForProposals.length >= 24) {
                        viewModelScope.launch(Dispatchers.IO) {
                            siClient.proposeActions(textForProposals, item.id, finalTitle)
                        }
                    }
                },
                onFailure = { err ->
                    if (err is PeerOffloadUnavailableException) {
                        withContext(Dispatchers.IO) {
                            val mergedBody = if (err.extractedOcr.isNotBlank() && item.bodyText.isBlank()) {
                                err.extractedOcr
                            } else {
                                item.bodyText
                            }
                            db.upsertItem(
                                item.copy(
                                    bodyText = mergedBody,
                                    aiStatus = AiStatus.NEEDS_CHOICE,
                                    updatedAtMs = System.currentTimeMillis(),
                                ),
                            )
                        }
                        refreshAll()
                        _state.update { s ->
                            s.copy(offloadChoiceItemIds = (s.offloadChoiceItemIds + itemId).distinct())
                        }
                    } else {
                        withContext(Dispatchers.IO) {
                            db.upsertItem(item.copy(aiStatus = AiStatus.FAILED, updatedAtMs = System.currentTimeMillis()))
                        }
                        refreshAll()
                        if (!quiet) showToast(err.message ?: "Analysis failed")
                    }
                },
            )
            _state.update { it.copy(analyzingItemIds = it.analyzingItemIds - itemId) }
        }
    }

    fun summarizeCollectionWithGemini(collectionId: String) {
        viewModelScope.launch {
            if (!gemini.canAnalyze()) {
                showToast("Connect System Intelligence or enable a model in Settings first")
                return@launch
            }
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

    private suspend fun currentCloudDataPolicy(): PrivacyContextEngine.CloudDataPolicy {
        val fresh = siClient.fetchAiConfig()?.also { cfg ->
            _state.update { it.copy(siAiConfig = cfg, siLocalLlmReady = cfg.localLlmReady, siLocalLlmName = cfg.localLlmName) }
        } ?: _state.value.siAiConfig
        return PrivacyContextEngine.CloudDataPolicy(
            mode = fresh?.privacyMode ?: AiPrivacyMode.PRIVATE_HYBRID,
            allowCollectionItemsInCloud = fresh?.allowCollectionInCloud ?: true,
            allowCalendarInCloud = fresh?.allowCalendarInCloud ?: false,
            allowNotificationsContactsInCloud = fresh?.allowNotifContactsInCloud ?: false,
            allowPhotosFilesInCloud = fresh?.allowPhotosFilesInCloud ?: false,
            redactPiiBeforeCloud = fresh?.redactPii ?: true,
            confirmBeforeCloudSend = fresh?.confirmBeforeSend ?: false,
        )
    }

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

    fun setItemsFavorite(ids: Collection<String>, isFavorite: Boolean) {
        if (ids.isEmpty()) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) { db.setFavorite(ids, isFavorite) }
            _state.update { it.copy(selectionMode = false, selectedIds = emptySet()) }
            refreshAll()
            showToast(if (isFavorite) "Added to favourites" else "Removed from favourites")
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

    // ─── App Preferences (AI keys, models & privacy live in System Intelligence) ─

    fun setCaptureAnalysisMode(mode: CaptureAnalysisMode) {
        prefs.captureAnalysisMode = mode
        _state.update {
            it.copy(
                captureAnalysisMode = mode,
                autoAnalyzeOnCapture = mode != CaptureAnalysisMode.OVERNIGHT,
            )
        }
        if (mode == CaptureAnalysisMode.OVERNIGHT) {
            OvernightAnalysisScheduler.enqueuePendingOvernightBatch(ctx)
        } else if (mode == CaptureAnalysisMode.IMMEDIATE_PEER_OFFLOAD || mode == CaptureAnalysisMode.PRIORITY_LADDER) {
            refreshPeerOffloadStatus(waitMs = 1_500L)
        }
    }

    fun movePriorityStep(stepId: String, delta: Int) {
        val current = _state.value.analysisPriorityLadder.ifEmpty { prefs.analysisPriorityLadder }.toMutableList()
        val idx = current.indexOfFirst { it.id == stepId }
        if (idx < 0) return
        val target = (idx + delta).coerceIn(0, current.lastIndex)
        if (target == idx) return
        val moved = current.removeAt(idx)
        current.add(target, moved)
        prefs.analysisPriorityLadder = current
        _state.update { it.copy(analysisPriorityLadder = current) }
    }

    fun togglePriorityStepEnabled(stepId: String, enabled: Boolean) {
        val current = _state.value.analysisPriorityLadder.ifEmpty { prefs.analysisPriorityLadder }
        val updated = current.map { if (it.id == stepId) it.copy(enabled = enabled) else it }
        if (updated.none { it.enabled }) {
            showToast("Keep at least one priority step enabled")
            return
        }
        prefs.analysisPriorityLadder = updated
        _state.update { it.copy(analysisPriorityLadder = updated) }
    }

    fun togglePriorityStepRequireCharging(stepId: String, requireCharging: Boolean) {
        val current = _state.value.analysisPriorityLadder.ifEmpty { prefs.analysisPriorityLadder }
        val updated = current.map { if (it.id == stepId) it.copy(requireCharging = requireCharging) else it }
        prefs.analysisPriorityLadder = updated
        _state.update { it.copy(analysisPriorityLadder = updated) }
    }

    fun resetPriorityLadderOrder() {
        val fresh = prefs.resetPriorityLadder(_state.value.peerOffloadStatus?.peers.orEmpty())
        _state.update { it.copy(analysisPriorityLadder = fresh) }
        showToast("Reset priority order")
    }

    fun setAutoAnalyzeOnCapture(enabled: Boolean) {
        setCaptureAnalysisMode(if (enabled) CaptureAnalysisMode.PRIORITY_LADDER else CaptureAnalysisMode.OVERNIGHT)
    }

    fun setIncludeSiInAskAi(enabled: Boolean) {
        prefs.includeSystemIntelligenceInAskAi = enabled
        _state.update { it.copy(includeSiInAskAi = enabled) }
    }

    fun setScreenPrivacyInPrivateVault(enabled: Boolean) {
        prefs.screenPrivacyInPrivateVault = enabled
        _state.update { it.copy(screenPrivacyInPrivateVault = enabled) }
    }

    fun setSaveCapturesToGallery(enabled: Boolean) {
        prefs.saveCapturesToGallery = enabled
        _state.update { it.copy(saveCapturesToGallery = enabled) }
    }

    fun setAppLanguage(language: AppLanguage) {
        prefs.appLanguageCode = language.code
        _state.update { it.copy(appLanguage = language) }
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
