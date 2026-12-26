package com.nessuno6.mycollection.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.nessuno6.mycollection.R
import com.nessuno6.mycollection.data.AiStatus
import com.nessuno6.mycollection.data.CollectionItem
import com.nessuno6.mycollection.data.ItemType
import com.nessuno6.mycollection.data.PendingCloudApproval
import com.nessuno6.mycollection.data.SiConnectionStatus
import com.nessuno6.mycollection.data.SiIndexedItem
import com.nessuno6.mycollection.data.SmartCollection
import com.nessuno6.mycollection.oneui.OneUi
import com.nessuno6.mycollection.oneui.OneUiBottomEdgeVeil
import com.nessuno6.mycollection.oneui.OneUiCapsuleButton
import com.nessuno6.mycollection.oneui.OneUiCardGroup
import com.nessuno6.mycollection.oneui.OneUiDimens
import com.nessuno6.mycollection.oneui.OneUiDuration
import com.nessuno6.mycollection.oneui.OneUiEasing
import com.nessuno6.mycollection.oneui.OneUiListRow
import com.nessuno6.mycollection.oneui.OneUiShapes
import com.nessuno6.mycollection.oneui.OneUiTextButton
import com.nessuno6.mycollection.oneui.RecoilKind
import com.nessuno6.mycollection.oneui.recoilClickable
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun MyCollectionRoot(
    vm: MyCollectionViewModel,
    externalCaptureRequest: CaptureModalMode?,
    onConsumeExternalCapture: () -> Unit,
    hasAudioPermission: Boolean,
    onRequestAudioPermission: () -> Unit,
    onRequestSiPermission: () -> Unit,
    onPickImage: () -> Unit,
    onPickDocument: () -> Unit,
    onRequestBiometricUnlock: () -> Unit,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val c = OneUi.colors

    var captureModalMode by rememberSaveable { mutableStateOf<CaptureModalMode?>(null) }
    var captureTargetPrivate by rememberSaveable { mutableStateOf(false) }
    var showCreateCollectionModal by rememberSaveable { mutableStateOf(false) }
    var assignCollectionTargetIds by remember { mutableStateOf<List<String>?>(null) }
    var contextMenuItem by remember { mutableStateOf<CollectionItem?>(null) }
    val androidContext = LocalContext.current

    if (externalCaptureRequest != null && captureModalMode == null) {
        captureModalMode = externalCaptureRequest
        captureTargetPrivate = false
        onConsumeExternalCapture()
    }

    val allKnownItems = remember(state.items, state.privateItems) {
        (state.items + state.privateItems).associateBy { it.id }
    }
    val collectionsById = remember(state.collections) { state.collections.associateBy { it.id } }
    val selectedDetailItem = state.selectedItemId?.let { allKnownItems[it] }

    BackHandler(
        enabled = state.selectedItemId != null ||
            state.subPage != SubPage.NONE ||
            state.selectionMode,
    ) {
        when {
            state.selectedItemId != null -> vm.selectItem(null)
            state.subPage != SubPage.NONE -> vm.closeSubPage()
            state.selectionMode -> vm.toggleSelectionMode(false)
        }
    }

    CompositionLocalProvider(LocalMcStrings provides stringsFor(state.appLanguage)) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(c.background),
    ) {
        val isExpandedPane = maxWidth >= 840.dp
        val gridCols = when {
            maxWidth >= 1100.dp -> 4
            maxWidth >= 840.dp -> 3
            else -> 2
        }

        val activeRouteKey = when {
            state.subPage == SubPage.SETTINGS -> "settings"
            state.subPage == SubPage.SEARCH && selectedDetailItem == null -> "search"
            state.subPage == SubPage.COLLECTIONS_LIST && selectedDetailItem == null -> "collections"
            state.subPage == SubPage.PRIVATE_VAULT && (selectedDetailItem == null || isExpandedPane) -> "private"
            state.subPage == SubPage.RECYCLE_BIN -> "trash"
            state.subPage == SubPage.COLLECTION_DETAIL && selectedDetailItem == null -> "col_detail_${state.selectedCollectionId}"
            selectedDetailItem != null && !isExpandedPane -> "item_detail_${selectedDetailItem.id}"
            else -> "home"
        }

        val pagePushEasing = remember { CubicBezierEasing(0.22f, 0.5f, 0f, 1f) }
        AnimatedContent(
            targetState = activeRouteKey,
            transitionSpec = {
                val isPop = targetState == "home" ||
                    (initialState.startsWith("item_detail_") && !targetState.startsWith("item_detail_"))
                if (isPop) {
                    (slideInHorizontally(
                        animationSpec = tween(450, easing = pagePushEasing),
                        initialOffsetX = { -it / 3 },
                    ) + fadeIn(tween(150))) togetherWith
                        slideOutHorizontally(
                            animationSpec = tween(450, easing = pagePushEasing),
                            targetOffsetX = { it },
                        )
                } else {
                    slideInHorizontally(
                        animationSpec = tween(450, easing = pagePushEasing),
                        initialOffsetX = { it },
                    ) togetherWith
                        (slideOutHorizontally(
                            animationSpec = tween(450, easing = pagePushEasing),
                            targetOffsetX = { -it / 3 },
                        ) + fadeOut(tween(150)))
                }
            },
            label = "oneui_page_transition",
        ) { route ->
            when {
                route == "settings" -> {
                    MyCollectionSettingsScreen(
                        state = state,
                        onBack = { vm.closeSubPage() },
                        onRequestSiPermission = onRequestSiPermission,
                        onOpenSystemIntelligence = vm::openSystemIntelligenceApp,
                        onOpenSiAiSettings = vm::openSystemIntelligenceAiSettings,
                        onSetCaptureAnalysisMode = vm::setCaptureAnalysisMode,
                        onSetAppLanguage = vm::setAppLanguage,
                        onSetIncludeSiInAskAi = vm::setIncludeSiInAskAi,
                        onSetScreenPrivacyInPrivateVault = vm::setScreenPrivacyInPrivateVault,
                        onSetSaveCapturesToGallery = vm::setSaveCapturesToGallery,
                        onSyncCollectionNow = vm::syncCollectionNow,
                        onCheckUpdates = { vm.checkForUpdates(manual = true) },
                        onDownloadUpdate = vm::downloadAndInstallUpdate,
                    )
                }

                route == "search" -> {
                    SearchAndAskScreen(
                        state = state,
                        vm = vm,
                        onBack = { vm.closeSubPage() },
                        onOpenItem = { vm.selectItem(it) },
                    )
                }

                route == "collections" -> {
                    CollectionsGridScreen(
                        collections = state.collections,
                        allItems = state.items,
                        gridCols = gridCols,
                        onBack = { vm.closeSubPage() },
                        onCreateCollection = { showCreateCollectionModal = true },
                        onOpenCollection = { vm.openSubPage(SubPage.COLLECTION_DETAIL, it) },
                    )
                }

                route == "private" -> {
                    PrivateCollectionScreen(
                        unlocked = state.privateVaultUnlocked,
                        privateItems = state.privateItems,
                        onRequestUnlock = onRequestBiometricUnlock,
                        onBack = { vm.closeSubPage() },
                        onQuickAddPrivate = {
                            captureTargetPrivate = true
                            captureModalMode = CaptureModalMode.HUB
                        },
                        onOpenItem = { vm.selectItem(it) },
                    )
                }

                route == "trash" -> {
                    RecycleBinScreen(
                        trashedItems = state.trashedItems,
                        onBack = { vm.closeSubPage() },
                        onRestore = { vm.restoreItemsFromTrash(listOf(it)) },
                        onDeletePermanently = { vm.deleteItemsPermanently(listOf(it)) },
                        onEmptyBin = vm::emptyRecycleBin,
                    )
                }

                route.startsWith("col_detail_") -> {
                    val activeCol = state.collections.firstOrNull { it.id == state.selectedCollectionId }
                    if (activeCol != null) {
                        CollectionDetailScreen(
                            collection = activeCol,
                            items = state.items.filter { it.collectionId == activeCol.id },
                            isSummarizing = activeCol.id in state.summarizingCollectionIds,
                            onBack = { vm.closeSubPage() },
                            onSummarize = { vm.summarizeCollectionWithGemini(activeCol.id) },
                            onDeleteCollection = { vm.deleteCollection(activeCol.id) },
                            onOpenItem = { vm.selectItem(it) },
                        )
                    } else {
                        vm.closeSubPage()
                    }
                }

                route.startsWith("item_detail_") && selectedDetailItem != null -> {
                    ItemDetailPane(
                        item = selectedDetailItem,
                        collectionName = selectedDetailItem.collectionId?.let { collectionsById[it]?.name },
                        isAnalyzing = selectedDetailItem.id in state.analyzingItemIds,
                        showBackButton = true,
                        onBack = { vm.selectItem(null) },
                        onAnalyzeWithGemini = { vm.analyzeItemWithGemini(selectedDetailItem.id) },
                        onOpenOffloadChoice = { vm.openOffloadChoiceFor(listOf(selectedDetailItem.id)) },
                        onToggleFavorite = { vm.toggleFavorite(selectedDetailItem.id) },
                        onMoveToCollection = { assignCollectionTargetIds = listOf(selectedDetailItem.id) },
                        onTogglePrivate = { vm.setItemsPrivate(listOf(selectedDetailItem.id), !selectedDetailItem.isPrivate) },
                        onMoveToTrash = { vm.moveItemsToTrash(listOf(selectedDetailItem.id)) },
                        onSaveEdits = { t, s, b, tags -> vm.updateItemEdits(selectedDetailItem.id, t, s, b, tags) },
                        onShowMessage = vm::showToast,
                    )
                }

                else -> {
                    Row(Modifier.fillMaxSize()) {
                        Box(
                            modifier = Modifier
                                .weight(if (isExpandedPane && selectedDetailItem != null) 0.56f else 1f)
                                .fillMaxHeight(),
                        ) {
                            MyCollectionHomeScreen(
                                state = state,
                                vm = vm,
                                onStartVoiceNote = {
                                    captureTargetPrivate = false
                                    if (hasAudioPermission) {
                                        captureModalMode = CaptureModalMode.VOICE_RECORD
                                    } else {
                                        onRequestAudioPermission()
                                    }
                                },
                                onStartTextNote = {
                                    captureTargetPrivate = false
                                    captureModalMode = CaptureModalMode.NOTE_OR_LINK
                                },
                                onPickImage = onPickImage,
                                onPickDocument = onPickDocument,
                                onOpenCollections = { vm.openSubPage(SubPage.COLLECTIONS_LIST) },
                                onOpenCollectionDetail = { vm.openSubPage(SubPage.COLLECTION_DETAIL, it) },
                                onOpenCreateCollection = { showCreateCollectionModal = true },
                                onOpenSearch = { vm.openSubPage(SubPage.SEARCH) },
                                onOpenPrivate = {
                                    vm.openSubPage(SubPage.PRIVATE_VAULT)
                                    if (!state.privateVaultUnlocked) onRequestBiometricUnlock()
                                },
                                onOpenRecycleBin = { vm.openSubPage(SubPage.RECYCLE_BIN) },
                                onOpenSettings = { vm.openSubPage(SubPage.SETTINGS) },
                                onAssignSelectedToCollection = { ids -> assignCollectionTargetIds = ids },
                                onLongPressItem = { item -> contextMenuItem = item },
                            )
                        }

                        if (isExpandedPane && selectedDetailItem != null) {
                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .fillMaxHeight()
                                    .background(c.divider),
                            )
                            Box(
                                modifier = Modifier
                                    .weight(0.44f)
                                    .fillMaxHeight(),
                            ) {
                                ItemDetailPane(
                                    item = selectedDetailItem,
                                    collectionName = selectedDetailItem.collectionId?.let { collectionsById[it]?.name },
                                    isAnalyzing = selectedDetailItem.id in state.analyzingItemIds,
                                    showBackButton = true,
                                    onBack = { vm.selectItem(null) },
                                    onAnalyzeWithGemini = { vm.analyzeItemWithGemini(selectedDetailItem.id) },
                                    onOpenOffloadChoice = { vm.openOffloadChoiceFor(listOf(selectedDetailItem.id)) },
                                    onToggleFavorite = { vm.toggleFavorite(selectedDetailItem.id) },
                                    onMoveToCollection = { assignCollectionTargetIds = listOf(selectedDetailItem.id) },
                                    onTogglePrivate = { vm.setItemsPrivate(listOf(selectedDetailItem.id), !selectedDetailItem.isPrivate) },
                                    onMoveToTrash = { vm.moveItemsToTrash(listOf(selectedDetailItem.id)) },
                                    onSaveEdits = { t, s, b, tags -> vm.updateItemEdits(selectedDetailItem.id, t, s, b, tags) },
                                    onShowMessage = vm::showToast,
                                )
                            }
                        }
                    }
                }
            }
        }

        CaptureRippleOverlay(tick = state.captureRippleTick)

        OneUiToastBanner(
            message = state.toastMessage,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 84.dp),
        )
    }

    // Modals
    captureModalMode?.let { initialMode ->
        QuickCaptureModal(
            initialMode = initialMode,
            isPrivateTarget = captureTargetPrivate,
            hasAudioPermission = hasAudioPermission,
            onRequestAudioPermission = onRequestAudioPermission,
            onPickImage = onPickImage,
            onPickDocument = onPickDocument,
            onSaveTextOrLink = { title, text, isPriv ->
                vm.saveSharedTextOrLink(rawText = text, subject = title, isPrivate = isPriv)
            },
            onSaveVoice = { file, dur, isPriv ->
                vm.saveRecordedVoiceMemo(file, dur, isPriv)
            },
            onDismiss = { captureModalMode = null },
        )
    }

    if (showCreateCollectionModal) {
        CreateCollectionModal(
            onCreate = vm::createCollection,
            onDismiss = { showCreateCollectionModal = false },
        )
    }

    assignCollectionTargetIds?.let { ids ->
        AssignCollectionModal(
            collections = state.collections,
            onSelectCollection = { colId -> vm.assignItemsToCollection(ids, colId) },
            onCreateNew = { showCreateCollectionModal = true },
            onDismiss = { assignCollectionTargetIds = null },
        )
    }

    contextMenuItem?.let { item ->
        OneUiModalPanel(
            onDismiss = { contextMenuItem = null },
            title = item.title,
        ) {
            OneUiCardGroup {
                OneUiListRow(
                    title = "Analyze now",
                    leadingIcon = painterResource(R.drawable.oui_tw_ic_ai_assistant),
                    showDivider = true,
                    onClick = {
                        contextMenuItem = null
                        vm.analyzeItemWithGemini(item.id)
                    },
                )
                OneUiListRow(
                    title = "Share",
                    leadingIcon = painterResource(R.drawable.mc_ic_share),
                    showDivider = true,
                    onClick = {
                        contextMenuItem = null
                        shareItem(androidContext, item)
                    },
                )
                OneUiListRow(
                    title = "Move to collection",
                    leadingIcon = painterResource(R.drawable.mc_ic_collections),
                    showDivider = true,
                    onClick = {
                        contextMenuItem = null
                        assignCollectionTargetIds = listOf(item.id)
                    },
                )
                OneUiListRow(
                    title = if (item.isPrivate) "Move out of Private" else "Move to Private",
                    leadingIcon = painterResource(R.drawable.mc_ic_lock),
                    showDivider = true,
                    onClick = {
                        contextMenuItem = null
                        vm.setItemsPrivate(listOf(item.id), !item.isPrivate)
                    },
                )
                OneUiListRow(
                    title = "Select",
                    leadingIcon = painterResource(R.drawable.mc_ic_check),
                    showDivider = true,
                    onClick = {
                        contextMenuItem = null
                        vm.toggleSelectionMode(true)
                        vm.toggleSelectId(item.id)
                    },
                )
                OneUiListRow(
                    title = "Delete",
                    leadingIcon = painterResource(R.drawable.mc_ic_trash),
                    showDivider = false,
                    onClick = {
                        contextMenuItem = null
                        vm.moveItemsToTrash(listOf(item.id))
                    },
                )
            }
        }
    }

    if (state.offloadChoiceItemIds.isNotEmpty()) {
        val ids = state.offloadChoiceItemIds
        val firstItem = ids.firstOrNull()?.let { allKnownItems[it] }
        val targetLabel = if (ids.size == 1) {
            firstItem?.title?.take(42)?.ifBlank { "this screenshot" } ?: "this item"
        } else {
            "${ids.size} saved items"
        }
        val hasApiKey = state.siAiConfig?.hasApiKeys == true
        val peerStatus = state.peerOffloadStatus
        OneUiModalPanel(
            onDismiss = vm::dismissOffloadChoice,
            title = "No charging device connected",
        ) {
            Text(
                text = "Choose how to analyze $targetLabel without slowing down your phone:",
                style = OneUi.type.listSecondary,
                color = c.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
            )
            Spacer(Modifier.height(10.dp))
            OneUiCardGroup {
                if (hasApiKey) {
                    OneUiListRow(
                        title = "Use Gemini API key",
                        summary = "Fast cloud analysis · zero phone memory load",
                        leadingIcon = painterResource(R.drawable.oui_tw_ic_ai_assistant),
                        showDivider = true,
                        onClick = { vm.resolveOffloadChoice(ids, OffloadFallbackChoice.USE_API_KEY) },
                    )
                }
                OneUiListRow(
                    title = "Analyze during the night",
                    summary = "Queue for overnight on-device analysis while charging",
                    leadingIcon = painterResource(R.drawable.mc_ic_calendar),
                    showDivider = true,
                    onClick = { vm.resolveOffloadChoice(ids, OffloadFallbackChoice.QUEUE_OVERNIGHT) },
                )
                OneUiListRow(
                    title = "Analyze on this phone now",
                    summary = "Run Qwen 3.5 / AICore locally on this phone",
                    leadingIcon = painterResource(R.drawable.mc_ic_all_grid),
                    showDivider = true,
                    onClick = { vm.resolveOffloadChoice(ids, OffloadFallbackChoice.RUN_ON_THIS_PHONE) },
                )
                OneUiListRow(
                    title = "Retry other device",
                    summary = if (peerStatus?.hasChargingPeer == true) {
                        "Send now to ${peerStatus.peerName}"
                    } else {
                        "Check again for a charging paired device (Wi-Fi or 5G)"
                    },
                    leadingIcon = painterResource(R.drawable.mc_ic_share),
                    showDivider = false,
                    onClick = { vm.resolveOffloadChoice(ids, OffloadFallbackChoice.RETRY_OTHER_DEVICE) },
                )
            }
        }
    }
    }
}

// ─── Unified Samsung One UI 9.5 Home Screen (No Bottom Navigation Bar) ────────

@Composable
private fun MyCollectionHomeScreen(
    state: MyCollectionUiState,
    vm: MyCollectionViewModel,
    onStartVoiceNote: () -> Unit,
    onStartTextNote: () -> Unit,
    onPickImage: () -> Unit,
    onPickDocument: () -> Unit,
    onOpenCollections: () -> Unit,
    onOpenCollectionDetail: (String) -> Unit,
    onOpenCreateCollection: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenPrivate: () -> Unit,
    onOpenRecycleBin: () -> Unit,
    onOpenSettings: () -> Unit,
    onAssignSelectedToCollection: (List<String>) -> Unit,
    onLongPressItem: (CollectionItem) -> Unit,
) {
    val c = OneUi.colors
    val s = LocalMcStrings.current
    val hazeState = remember { HazeState() }
    val listState = rememberLazyListState()
    var addMenuExpanded by remember { mutableStateOf(false) }
    var overflowExpanded by remember { mutableStateOf(false) }
    var sortMenuExpanded by remember { mutableStateOf(false) }

    // Empty collections must never appear on Home or Collections grid
    val nonEmptyCollections = remember(state.collections, state.items) {
        state.collections.filter { col -> state.items.any { it.collectionId == col.id } }
    }

    val sourceApps = remember(state.items) {
        state.items.map { it.sourceAppName.trim() }
            .filter { it.isNotBlank() }
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .map { it.key }
            .take(8)
    }

    val filteredItems = remember(state.items, state.selectedSourceAppFilter, state.sortOrder) {
        val base = state.items.filter { item ->
            state.selectedSourceAppFilter == null ||
                item.sourceAppName.equals(state.selectedSourceAppFilter, ignoreCase = true)
        }
        when (state.sortOrder) {
            HomeSortOrder.DATE_CREATED -> base.sortedByDescending { it.createdAtMs }
            HomeSortOrder.TITLE_AZ -> base.sortedBy { it.title.lowercase(Locale.getDefault()) }
        }
    }

    val groupedByDateItems = remember(filteredItems, state.groupByDate, s) {
        if (!state.groupByDate) {
            emptyList()
        } else {
            val calToday = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }
            val startOfToday = calToday.timeInMillis
            val startOfYesterday = startOfToday - 24L * 3600L * 1000L
            val currentYear = calToday.get(Calendar.YEAR)
            val sameYearFmt = SimpleDateFormat("d MMM", Locale.getDefault())
            val otherYearFmt = SimpleDateFormat("d MMM yyyy", Locale.getDefault())

            filteredItems
                .sortedByDescending { it.createdAtMs }
                .groupBy { item ->
                    when {
                        item.createdAtMs >= startOfToday -> s.timeToday
                        item.createdAtMs >= startOfYesterday -> s.timeYesterday
                        else -> {
                            val itemCal = Calendar.getInstance().apply { timeInMillis = item.createdAtMs }
                            if (itemCal.get(Calendar.YEAR) == currentYear) {
                                sameYearFmt.format(Date(item.createdAtMs))
                            } else {
                                otherYearFmt.format(Date(item.createdAtMs))
                            }
                        }
                    }
                }
                .entries
                .map { (label, groupItems) ->
                    val ordered = if (state.sortOrder == HomeSortOrder.TITLE_AZ) {
                        groupItems.sortedBy { it.title.lowercase(Locale.getDefault()) }
                    } else {
                        groupItems
                    }
                    label to ordered
                }
        }
    }

    val isTotallyEmpty = state.items.isEmpty() && nonEmptyCollections.isEmpty()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(c.background),
    ) {
        // Subtle soft pastel bottom glow ONLY on the empty welcome screen (matching reference 005623)
        if (isTotallyEmpty) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.55f)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = if (c.isDark) {
                                listOf(
                                    Color.Transparent,
                                    Color(0x227C4DFF), // ONEUI-OK: welcome atmosphere
                                    Color(0x28528BFF), // ONEUI-OK: welcome atmosphere
                                )
                            } else {
                                listOf(
                                    Color.Transparent,
                                    Color(0x33FF9EC7), // ONEUI-OK: welcome atmosphere
                                    Color(0x38B99AFF), // ONEUI-OK: welcome atmosphere
                                    Color(0x389CC4FF), // ONEUI-OK: welcome atmosphere
                                )
                            },
                        ),
                    ),
            )
        }

        Column(modifier = Modifier.fillMaxSize()) {
            // Compact 64dp Top Header: "My Collection" on left, "+" and "⋮" on right
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .height(64.dp)
                    .padding(start = 20.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (state.selectionMode) "${state.selectedIds.size} ${s.selectedSuffix}" else s.appName,
                    style = OneUi.type.toolbarTitle.copy(fontWeight = FontWeight.Bold),
                    color = c.onSurface,
                    modifier = Modifier.weight(1f),
                )

                if (state.selectionMode) {
                    OneUiTextButton(s.done) { vm.toggleSelectionMode(false) }
                } else {
                    // "+" Add Dropdown Menu (Voice note / Text / Image / File)
                    Box {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .recoilClickable(RecoilKind.Button, CircleShape) { addMenuExpanded = true },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.mc_ic_add),
                                contentDescription = "Add",
                                tint = c.onSurface,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                        DropdownMenu(
                            expanded = addMenuExpanded,
                            onDismissRequest = { addMenuExpanded = false },
                            containerColor = c.surface,
                            shape = OneUiShapes.Card,
                        ) {
                            DropdownMenuItem(
                                text = { Text(s.menuVoiceNote, style = OneUi.type.listPrimary, color = c.onSurface) },
                                leadingIcon = {
                                    Icon(painterResource(R.drawable.oui_ic_foldable_voice), null, tint = c.onSurface, modifier = Modifier.size(20.dp))
                                },
                                onClick = {
                                    addMenuExpanded = false
                                    onStartVoiceNote()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(s.menuText, style = OneUi.type.listPrimary, color = c.onSurface) },
                                leadingIcon = {
                                    Icon(painterResource(R.drawable.oui_tw_ic_ab_edit_mtrl), null, tint = c.onSurface, modifier = Modifier.size(20.dp))
                                },
                                onClick = {
                                    addMenuExpanded = false
                                    onStartTextNote()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(s.menuImage, style = OneUi.type.listPrimary, color = c.onSurface) },
                                leadingIcon = {
                                    Icon(painterResource(R.drawable.oui_ic_screen_capture), null, tint = c.onSurface, modifier = Modifier.size(20.dp))
                                },
                                onClick = {
                                    addMenuExpanded = false
                                    onPickImage()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(s.menuFile, style = OneUi.type.listPrimary, color = c.onSurface) },
                                leadingIcon = {
                                    Icon(painterResource(R.drawable.mc_ic_file), null, tint = c.onSurface, modifier = Modifier.size(20.dp))
                                },
                                onClick = {
                                    addMenuExpanded = false
                                    onPickDocument()
                                },
                            )
                        }
                    }

                    // "⋮" Overflow Menu (Select / Private collection / divider / Recycle bin / Settings)
                    Box {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .recoilClickable(RecoilKind.Button, CircleShape) { overflowExpanded = true },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.mc_ic_more),
                                contentDescription = "More options",
                                tint = c.onSurface,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                        DropdownMenu(
                            expanded = overflowExpanded,
                            onDismissRequest = { overflowExpanded = false },
                            containerColor = c.surface,
                            shape = OneUiShapes.Card,
                        ) {
                            DropdownMenuItem(
                                text = { Text(s.menuSelect, style = OneUi.type.listPrimary, color = c.onSurface) },
                                onClick = {
                                    overflowExpanded = false
                                    vm.toggleSelectionMode(true)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(s.menuPrivateCollection, style = OneUi.type.listPrimary, color = c.onSurface) },
                                onClick = {
                                    overflowExpanded = false
                                    onOpenPrivate()
                                },
                            )
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                                thickness = 0.75.dp,
                                color = c.divider,
                            )
                            DropdownMenuItem(
                                text = { Text(s.menuRecycleBin, style = OneUi.type.listPrimary, color = c.onSurface) },
                                onClick = {
                                    overflowExpanded = false
                                    onOpenRecycleBin()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(s.menuSettings, style = OneUi.type.listPrimary, color = c.onSurface) },
                                onClick = {
                                    overflowExpanded = false
                                    onOpenSettings()
                                },
                            )
                        }
                    }
                }
            }

            if (isTotallyEmpty) {
                // Exact empty welcome state (reference 005623)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 36.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = s.welcomeTitle,
                        style = OneUi.type.hero.copy(fontWeight = FontWeight.Bold),
                        color = c.onSurface,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(28.dp))
                    Text(
                        text = s.welcomeBody,
                        style = OneUi.type.body,
                        color = c.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(96.dp))
                }
            } else {
                val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .hazeSource(hazeState),
                    contentPadding = PaddingValues(
                        start = OneUiDimens.PageMargin,
                        end = OneUiDimens.PageMargin,
                        top = 4.dp,
                        bottom = navBottom + 96.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // Pending peer offload choice banner if any
                    val waitingOffloadChoice = state.items.filter { it.aiStatus == AiStatus.NEEDS_CHOICE }
                    if (waitingOffloadChoice.isNotEmpty()) {
                        item(key = "offload-choice-banner") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(OneUiShapes.Card)
                                    .background(c.surface)
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = if (waitingOffloadChoice.size == 1) "1 capture waiting for analysis"
                                        else "${waitingOffloadChoice.size} captures waiting for analysis",
                                        style = OneUi.type.body.copy(fontWeight = FontWeight.SemiBold),
                                        color = c.onSurface,
                                    )
                                    Text(
                                        text = "No charging paired device was connected",
                                        style = OneUi.type.listSecondary,
                                        color = c.onSurfaceVariant,
                                    )
                                }
                                OneUiTextButton("Choose") {
                                    vm.openOffloadChoiceFor(waitingOffloadChoice.map { it.id })
                                }
                            }
                        }
                    }

                    // Collections Section Header ("Collections" + ">")
                    item(key = "collections-header") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(OneUiShapes.TileSmall)
                                .recoilClickable(RecoilKind.List, OneUiShapes.TileSmall, onClick = onOpenCollections)
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = s.collections,
                                style = OneUi.type.sectionHeader.copy(fontWeight = FontWeight.Bold),
                                color = c.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "›",
                                style = OneUi.type.sectionHeader,
                                color = c.onSurfaceVariant,
                            )
                        }
                    }

                    // Collections Strip or "Create your first collection" card (empty collections hidden!)
                    if (nonEmptyCollections.isEmpty()) {
                        item(key = "create-first-col") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(148.dp)
                                    .clip(OneUiShapes.Card)
                                    .background(c.surface)
                                    .background(
                                        Brush.linearGradient(
                                            colors = if (c.isDark) {
                                                listOf(Color.Transparent, Color(0x33FFFFFF))
                                            } else {
                                                listOf(Color.Transparent, Color(0x18000000))
                                            },
                                        ),
                                    )
                                    .recoilClickable(RecoilKind.Card, OneUiShapes.Card, onClick = onOpenCreateCollection)
                                    .padding(20.dp),
                            ) {
                                Column(Modifier.align(Alignment.TopStart)) {
                                    Text(
                                        text = s.createFirstCollection,
                                        style = OneUi.type.sectionHeader.copy(fontWeight = FontWeight.Bold),
                                        color = c.onSurface,
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = s.createFirstCollectionDesc,
                                        style = OneUi.type.listSecondary,
                                        color = c.onSurfaceVariant,
                                    )
                                }
                                Text(
                                    text = s.create,
                                    style = OneUi.type.body.copy(fontWeight = FontWeight.Bold),
                                    color = c.onSurface,
                                    modifier = Modifier.align(Alignment.BottomEnd),
                                )
                            }
                        }
                    } else {
                        item(key = "collections-row") {
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                items(nonEmptyCollections, key = { it.id }) { col ->
                                    val colItems = state.items.filter { it.collectionId == col.id }
                                    CollectionFolderCard(
                                        collection = col,
                                        items = colItems,
                                        modifier = Modifier.width(164.dp),
                                        onClick = { onOpenCollectionDetail(col.id) },
                                    )
                                }
                            }
                        }
                    }

                    // Source Filter Row ("All" solid dark + source apps white) + Sort Icon (reference 005646)
                    item(key = "source-filter-row") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                HomeFilterChip(
                                    label = s.all,
                                    selected = state.selectedSourceAppFilter == null,
                                    onClick = { vm.setSourceAppFilter(null) },
                                )
                                sourceApps.forEach { app ->
                                    HomeFilterChip(
                                        label = app,
                                        selected = state.selectedSourceAppFilter.equals(app, ignoreCase = true),
                                        onClick = { vm.setSourceAppFilter(app) },
                                    )
                                }
                            }
                            Spacer(Modifier.width(8.dp))
                            Box {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .recoilClickable(RecoilKind.Button, CircleShape) { sortMenuExpanded = true },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = "↓≡",
                                        style = OneUi.type.body.copy(fontWeight = FontWeight.Medium),
                                        color = c.onSurface,
                                    )
                                }

                                DropdownMenu(
                                    expanded = sortMenuExpanded,
                                    onDismissRequest = { sortMenuExpanded = false },
                                    containerColor = c.surface,
                                    shape = OneUiShapes.Card,
                                    shadowElevation = 10.dp,
                                    modifier = Modifier.widthIn(min = 216.dp),
                                ) {
                                    val isDateSelected = state.sortOrder == HomeSortOrder.DATE_CREATED
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = s.sortDateCreated,
                                                style = OneUi.type.listPrimary.copy(
                                                    fontWeight = if (isDateSelected) FontWeight.SemiBold else FontWeight.Normal,
                                                ),
                                                color = if (isDateSelected) c.accent else c.onSurface,
                                            )
                                        },
                                        trailingIcon = if (isDateSelected) {
                                            {
                                                Icon(
                                                    painter = painterResource(R.drawable.mc_ic_check),
                                                    contentDescription = null,
                                                    tint = c.accent,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            }
                                        } else {
                                            null
                                        },
                                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                                        onClick = {
                                            sortMenuExpanded = false
                                            vm.setSortOrder(HomeSortOrder.DATE_CREATED)
                                        },
                                    )

                                    val isTitleSelected = state.sortOrder == HomeSortOrder.TITLE_AZ
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = s.sortTitleAz,
                                                style = OneUi.type.listPrimary.copy(
                                                    fontWeight = if (isTitleSelected) FontWeight.SemiBold else FontWeight.Normal,
                                                ),
                                                color = if (isTitleSelected) c.accent else c.onSurface,
                                            )
                                        },
                                        trailingIcon = if (isTitleSelected) {
                                            {
                                                Icon(
                                                    painter = painterResource(R.drawable.mc_ic_check),
                                                    contentDescription = null,
                                                    tint = c.accent,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            }
                                        } else {
                                            null
                                        },
                                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                                        onClick = {
                                            sortMenuExpanded = false
                                            vm.setSortOrder(HomeSortOrder.TITLE_AZ)
                                        },
                                    )

                                    // Samsung One UI 9.5 dotted dropdown divider
                                    val dotColor = c.divider
                                    Canvas(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 20.dp, vertical = 6.dp)
                                            .height(1.5.dp),
                                    ) {
                                        drawLine(
                                            color = dotColor,
                                            start = Offset(0f, size.height / 2f),
                                            end = Offset(size.width, size.height / 2f),
                                            strokeWidth = 3f,
                                            cap = StrokeCap.Round,
                                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(1f, 11f), 0f),
                                        )
                                    }

                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = s.groupByDate,
                                                style = OneUi.type.listPrimary.copy(
                                                    fontWeight = if (state.groupByDate) FontWeight.SemiBold else FontWeight.Normal,
                                                ),
                                                color = if (state.groupByDate) c.accent else c.onSurface,
                                            )
                                        },
                                        trailingIcon = if (state.groupByDate) {
                                            {
                                                Icon(
                                                    painter = painterResource(R.drawable.mc_ic_check),
                                                    contentDescription = null,
                                                    tint = c.accent,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            }
                                        } else {
                                            null
                                        },
                                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                                        onClick = {
                                            sortMenuExpanded = false
                                            vm.toggleGroupByDate()
                                        },
                                    )
                                }
                            }
                        }
                    }

                    // Full-width Horizontal Memory Cards (flat or grouped by date)
                    if (state.groupByDate) {
                        groupedByDateItems.forEach { (dateLabel, groupItems) ->
                            item(key = "date-hdr-$dateLabel") {
                                Text(
                                    text = dateLabel,
                                    style = OneUi.type.sectionLabel,
                                    color = c.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 10.dp, top = 4.dp),
                                )
                            }
                            items(groupItems, key = { it.id }) { item ->
                                val isSelected = item.id in state.selectedIds
                                MemoryListCard(
                                    item = item,
                                    isAnalyzing = item.id in state.analyzingItemIds,
                                    selectionMode = state.selectionMode,
                                    selected = isSelected,
                                    onClick = {
                                        if (state.selectionMode) vm.toggleSelectId(item.id) else vm.selectItem(item.id)
                                    },
                                    onLongClick = { onLongPressItem(item) },
                                )
                            }
                        }
                    } else {
                        items(filteredItems, key = { it.id }) { item ->
                            val isSelected = item.id in state.selectedIds
                            MemoryListCard(
                                item = item,
                                isAnalyzing = item.id in state.analyzingItemIds,
                                selectionMode = state.selectionMode,
                                selected = isSelected,
                                onClick = {
                                    if (state.selectionMode) vm.toggleSelectId(item.id) else vm.selectItem(item.id)
                                },
                                onLongClick = { onLongPressItem(item) },
                            )
                        }
                    }
                }
            }
        }

        // Bottom Progressive Edge Veil
        if (!isTotallyEmpty) {
            OneUiBottomEdgeVeil(hazeState, Modifier.align(Alignment.BottomCenter))
        }

        // Bottom Chrome: Multi-select action pill OR Floating "Search" pill (reference 005646)
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 14.dp, start = 24.dp, end = 24.dp),
        ) {
            if (state.selectionMode) {
                Row(
                    modifier = Modifier
                        .shadow(6.dp, CircleShape)
                        .clip(CircleShape)
                        .background(c.surface)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OneUiTextButton(s.move) {
                        if (state.selectedIds.isNotEmpty()) onAssignSelectedToCollection(state.selectedIds.toList())
                    }
                    OneUiTextButton(s.privateShort) {
                        if (state.selectedIds.isNotEmpty()) vm.setItemsPrivate(state.selectedIds, true)
                    }
                    OneUiTextButton(s.delete) {
                        if (state.selectedIds.isNotEmpty()) vm.moveItemsToTrash(state.selectedIds)
                    }
                }
            } else if (!isTotallyEmpty) {
                Row(
                    modifier = Modifier
                        .widthIn(min = 240.dp, max = 300.dp)
                        .fillMaxWidth(0.74f)
                        .height(54.dp)
                        .shadow(8.dp, CircleShape, ambientColor = Color(0x22000000), spotColor = Color(0x22000000))
                        .clip(CircleShape)
                        .background(c.surface)
                        .recoilClickable(RecoilKind.Button, CircleShape, onClick = onOpenSearch)
                        .padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.mc_ic_search),
                        contentDescription = s.search,
                        tint = c.onSurfaceVariant,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = s.search,
                        style = OneUi.type.listPrimary,
                        color = c.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        painter = painterResource(R.drawable.oui_ic_foldable_voice),
                        contentDescription = "Voice search",
                        tint = c.onSurface,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val c = OneUi.colors
    val shape = RoundedCornerShape(10.dp)
    val bg = if (selected) c.onSurface else c.surface
    val fg = if (selected) c.surface else c.onSurface
    Box(
        modifier = Modifier
            .clip(shape)
            .background(bg)
            .recoilClickable(RecoilKind.Button, shape, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = OneUi.type.body.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal),
            color = fg,
            maxLines = 1,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MemoryListCard(
    item: CollectionItem,
    isAnalyzing: Boolean = false,
    selectionMode: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val c = OneUi.colors
    val s = LocalMcStrings.current
    val haptic = LocalHapticFeedback.current
    val imageModel: Any? = when {
        item.localMediaPath.isNotBlank() && File(item.localMediaPath).exists() &&
            (item.type == ItemType.SCREENSHOT || item.type == ItemType.IMAGE) -> File(item.localMediaPath)
        item.mediaUri.isNotBlank() &&
            (item.type == ItemType.SCREENSHOT || item.type == ItemType.IMAGE) -> Uri.parse(item.mediaUri)
        else -> null
    }
    val timeLabel = remember(item.createdAtMs) {
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(item.createdAtMs))
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(OneUiShapes.Card)
            .background(c.surface)
            .then(if (selected) Modifier.border(2.dp, c.accent, OneUiShapes.Card) else Modifier)
            .combinedClickable(
                onClick = onClick,
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLongClick()
                },
            )
            .padding(14.dp),
        verticalAlignment = Alignment.Top,
    ) {
        // Left portrait thumbnail + Galaxy AI shimmer overlay while analysing (reference 00:06.500)
        Box(
            modifier = Modifier
                .width(84.dp)
                .height(114.dp)
                .clip(OneUiShapes.Thumb)
                .background(c.background)
                .border(0.5.dp, c.divider, OneUiShapes.Thumb),
            contentAlignment = Alignment.Center,
        ) {
            if (imageModel != null) {
                AsyncImage(
                    model = imageModel,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                val iconRes = when (item.type) {
                    ItemType.VOICE -> R.drawable.oui_ic_foldable_voice
                    ItemType.LINK -> R.drawable.mc_ic_link
                    ItemType.FILE -> R.drawable.mc_ic_file
                    else -> R.drawable.oui_tw_ic_ab_edit_mtrl
                }
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = null,
                    tint = c.onSurfaceVariant,
                    modifier = Modifier.size(28.dp),
                )
            }
            if (isAnalyzing) {
                GalaxyAiAuroraWash(Modifier.fillMaxSize())
            }
        }

        Spacer(Modifier.width(14.dp))

        // Right column: Title (or animated sparkle "Analysing...") + Summary + "Source | HH:mm"
        Column(
            modifier = Modifier
                .weight(1f)
                .height(114.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                if (isAnalyzing) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        GalaxyAiSparkleIcon(size = 20.dp)
                        Text(
                            text = s.analysing,
                            style = OneUi.type.listPrimary.copy(fontWeight = FontWeight.Medium),
                            color = c.onSurfaceVariant,
                        )
                    }
                } else {
                    Text(
                        text = item.title,
                        style = OneUi.type.listPrimary.copy(fontWeight = FontWeight.Bold),
                        color = c.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val subtitle = item.aiSummary.ifBlank {
                        if (item.type == ItemType.SCREENSHOT || item.type == ItemType.IMAGE) item.sourceUrl
                        else item.bodyText.ifBlank { item.sourceUrl }
                    }
                    if (subtitle.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = subtitle,
                            style = OneUi.type.listSecondary,
                            color = c.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val src = item.sourceAppName.ifBlank { item.type.label }
                Text(
                    text = "$src | $timeLabel",
                    style = OneUi.type.caption,
                    color = c.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (selectionMode) {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(if (selected) c.accent else Color.Transparent)
                            .border(1.5.dp, if (selected) c.accent else c.onSurfaceTertiary, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (selected) {
                            Icon(
                                painter = painterResource(R.drawable.mc_ic_check),
                                contentDescription = null,
                                tint = Color(0xFFFCFCFF),
                                modifier = Modifier.size(12.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

// ─── Search & Ask AI Screen (Reference 005656 / 005651) ───────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchAndAskScreen(
    state: MyCollectionUiState,
    vm: MyCollectionViewModel,
    onBack: () -> Unit,
    onOpenItem: (String) -> Unit,
) {
    val c = OneUi.colors
    val s = LocalMcStrings.current
    var filtersExpanded by rememberSaveable { mutableStateOf(true) }
    var draftQuery by rememberSaveable { mutableStateOf(state.searchQuery) }

    val sourceApps = remember(state.items) {
        state.items.map { it.sourceAppName.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .take(8)
    }

    val filteredByFacets = remember(
        state.items,
        state.searchLocalResults,
        draftQuery,
        state.selectedTypeFilter,
        state.searchTimeFilter,
        state.selectedSourceAppFilter,
    ) {
        val base = if (draftQuery.isNotBlank()) state.searchLocalResults else state.items
        val now = System.currentTimeMillis()
        val startOfToday = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val startOfYesterday = startOfToday - 24L * 3600L * 1000L

        base.filter { item ->
            val matchType = when (state.selectedTypeFilter) {
                null -> true
                ItemType.IMAGE -> item.type == ItemType.IMAGE || item.type == ItemType.SCREENSHOT
                else -> item.type == state.selectedTypeFilter
            }
            val matchSource = state.selectedSourceAppFilter == null ||
                item.sourceAppName.equals(state.selectedSourceAppFilter, ignoreCase = true)
            val matchTime = when (state.searchTimeFilter) {
                null -> true
                SearchTimeFilter.TODAY -> item.createdAtMs >= startOfToday
                SearchTimeFilter.YESTERDAY -> item.createdAtMs in startOfYesterday until startOfToday
                SearchTimeFilter.LAST_7_DAYS -> item.createdAtMs >= now - 7L * 24L * 3600L * 1000L
                SearchTimeFilter.LAST_30_DAYS -> item.createdAtMs >= now - 30L * 24L * 3600L * 1000L
            }
            matchType && matchSource && matchTime
        }
    }

    val hasActiveFilter = state.selectedTypeFilter != null ||
        state.searchTimeFilter != null ||
        state.selectedSourceAppFilter != null ||
        draftQuery.isNotBlank()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.background)
            .imePadding(),
    ) {
        // Top-left Back arrow (reference 005656)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .height(56.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .recoilClickable(RecoilKind.Button, CircleShape, onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.mc_ic_back),
                    contentDescription = "Back",
                    tint = c.onSurface,
                    modifier = Modifier.size(22.dp),
                )
            }
            Spacer(Modifier.weight(1f))
            if (state.askMessages.isNotEmpty()) {
                OneUiTextButton(s.clear) { vm.clearAskHistory() }
            }
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = OneUiDimens.PageMargin, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Collapsible "Filters" Header + Card (reference 005656)
            item(key = "filters-header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(OneUiShapes.TileSmall)
                        .recoilClickable(RecoilKind.List, OneUiShapes.TileSmall) { filtersExpanded = !filtersExpanded }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = s.filters,
                        style = OneUi.type.body.copy(fontWeight = FontWeight.Medium),
                        color = c.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = if (filtersExpanded) "⌃" else "⌄",
                        style = OneUi.type.body,
                        color = c.onSurfaceVariant,
                    )
                }
            }

            if (filtersExpanded) {
                item(key = "filters-card") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(OneUiShapes.Card)
                            .background(c.surface)
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        // Type
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(s.type, style = OneUi.type.listSecondary.copy(fontWeight = FontWeight.Medium), color = c.onSurfaceVariant)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedFilterPill(
                                    label = s.typeImage,
                                    iconRes = R.drawable.oui_ic_screen_capture,
                                    selected = state.selectedTypeFilter == ItemType.IMAGE,
                                    onClick = { vm.setTypeFilter(ItemType.IMAGE) },
                                )
                                OutlinedFilterPill(
                                    label = s.typeText,
                                    iconRes = R.drawable.oui_tw_ic_ab_edit_mtrl,
                                    selected = state.selectedTypeFilter == ItemType.NOTE,
                                    onClick = { vm.setTypeFilter(ItemType.NOTE) },
                                )
                                OutlinedFilterPill(
                                    label = s.typeVoiceNote,
                                    iconRes = R.drawable.oui_ic_foldable_voice,
                                    selected = state.selectedTypeFilter == ItemType.VOICE,
                                    onClick = { vm.setTypeFilter(ItemType.VOICE) },
                                )
                                OutlinedFilterPill(
                                    label = s.typeLink,
                                    iconRes = R.drawable.mc_ic_link,
                                    selected = state.selectedTypeFilter == ItemType.LINK,
                                    onClick = { vm.setTypeFilter(ItemType.LINK) },
                                )
                            }
                        }

                        // Time
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(s.time, style = OneUi.type.listSecondary.copy(fontWeight = FontWeight.Medium), color = c.onSurfaceVariant)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                SearchTimeFilter.entries.forEach { tf ->
                                    val tfLabel = when (tf) {
                                        SearchTimeFilter.TODAY -> s.timeToday
                                        SearchTimeFilter.YESTERDAY -> s.timeYesterday
                                        SearchTimeFilter.LAST_7_DAYS -> s.timeLast7Days
                                        SearchTimeFilter.LAST_30_DAYS -> s.timeLast30Days
                                    }
                                    OutlinedFilterPill(
                                        label = tfLabel,
                                        selected = state.searchTimeFilter == tf,
                                        onClick = { vm.setSearchTimeFilter(tf) },
                                    )
                                }
                            }
                        }

                        // Sources
                        if (sourceApps.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(s.sources, style = OneUi.type.listSecondary.copy(fontWeight = FontWeight.Medium), color = c.onSurfaceVariant)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    sourceApps.forEach { app ->
                                        OutlinedFilterPill(
                                            label = app,
                                            selected = state.selectedSourceAppFilter.equals(app, ignoreCase = true),
                                            onClick = { vm.setSourceAppFilter(app) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Ask AI messages
            if (state.askMessages.isNotEmpty()) {
                items(state.askMessages, key = { it.id }) { msg ->
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = if (msg.isUser) Alignment.End else Alignment.Start,
                    ) {
                        Box(
                            modifier = Modifier
                                .widthIn(max = 560.dp)
                                .clip(OneUiShapes.Card)
                                .background(if (msg.isUser) c.accent else c.surface)
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                        ) {
                            Text(
                                text = msg.text,
                                style = OneUi.type.body,
                                color = if (msg.isUser) Color(0xFFFCFCFF) else c.onSurface,
                            )
                        }
                        if (!msg.isUser && msg.privacyBadge.isNotBlank()) {
                            Text(
                                text = msg.privacyBadge,
                                style = OneUi.type.caption,
                                color = c.onSurfaceTertiary,
                                modifier = Modifier.padding(start = 8.dp, top = 4.dp),
                            )
                        }
                    }
                }
            }

            state.pendingCloudApproval?.let { pending ->
                item(key = "cloud-approval-${pending.id}") {
                    CloudApprovalCard(
                        pending = pending,
                        onToggleLocal = vm::togglePendingCloudLocalItem,
                        onToggleSi = vm::togglePendingCloudSiItem,
                        onAnswerOnDevice = vm::answerPendingOnDevice,
                        onSendToGemini = vm::approvePendingCloudSend,
                    )
                }
            }

            if (state.isAskingAi || state.isSearching) {
                item(key = "search-loading") {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = c.accent)
                        Spacer(Modifier.width(10.dp))
                        Text(s.searching, style = OneUi.type.listSecondary, color = c.onSurfaceVariant)
                    }
                }
            }

            if (hasActiveFilter) {
                items(filteredByFacets, key = { "res_${it.id}" }) { item ->
                    MemoryListCard(
                        item = item,
                        selectionMode = false,
                        selected = false,
                        onClick = { onOpenItem(item.id) },
                        onLongClick = {},
                    )
                }
                if (state.searchSiResults.isNotEmpty()) {
                    item(key = "si-hdr") {
                        Text(
                            "System Intelligence",
                            style = OneUi.type.sectionLabel,
                            color = c.onSurfaceVariant,
                            modifier = Modifier.padding(start = 12.dp, top = 4.dp),
                        )
                    }
                    items(state.searchSiResults, key = { "si_${it.id}" }) { si ->
                        SystemIntelligenceHitCard(si = si, onImport = { vm.importSingleSiItem(si) })
                    }
                }
            } else if (state.askMessages.isEmpty()) {
                item(key = "no-recent") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 56.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(s.noRecentSearches, style = OneUi.type.body, color = c.onSurfaceVariant)
                    }
                }
            }
        }

        // Bottom Floating Search / Ask AI Capsule (reference 005656)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 14.dp)
                .height(54.dp)
                .shadow(8.dp, CircleShape, ambientColor = Color(0x22000000), spotColor = Color(0x22000000))
                .clip(CircleShape)
                .background(c.surface)
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicTextField(
                value = draftQuery,
                onValueChange = {
                    draftQuery = it
                    vm.updateSearchQuery(it)
                },
                singleLine = true,
                textStyle = OneUi.type.listPrimary.copy(color = c.onSurface),
                cursorBrush = SolidColor(c.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = {
                        if (draftQuery.isNotBlank()) {
                            vm.askAi(draftQuery)
                            draftQuery = ""
                        }
                    },
                ),
                decorationBox = { inner ->
                    Box(Modifier.fillMaxWidth()) {
                        if (draftQuery.isEmpty()) {
                            Text(
                                text = s.askAiOrSearch,
                                style = OneUi.type.listPrimary.copy(
                                    brush = Brush.horizontalGradient(
                                        listOf(Color(0xFF5B63F6), Color(0xFF4BA3FF)), // ONEUI-OK: search prompt accent
                                    ),
                                ),
                            )
                        }
                        inner()
                    }
                },
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            if (draftQuery.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .recoilClickable(RecoilKind.Button, CircleShape) {
                            vm.askAi(draftQuery)
                            draftQuery = ""
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.oui_ic_foldable_send),
                        contentDescription = "Ask AI",
                        tint = c.accent,
                        modifier = Modifier.size(20.dp),
                    )
                }
            } else {
                Icon(
                    painter = painterResource(R.drawable.oui_ic_foldable_voice),
                    contentDescription = "Voice",
                    tint = c.onSurface,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun OutlinedFilterPill(
    label: String,
    iconRes: Int? = null,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val c = OneUi.colors
    val bg = if (selected) c.onSurface else Color.Transparent
    val fg = if (selected) c.surface else c.onSurface
    val borderColor = if (selected) c.onSurface else c.divider
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, borderColor, CircleShape)
            .recoilClickable(RecoilKind.Button, CircleShape, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (iconRes != null) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(6.dp))
        }
        Text(label, style = OneUi.type.listSecondary, color = fg, maxLines = 1)
    }
}

// ─── Full Collections Sub-Page (Uniform Height, Neutral Colors) ───────────────

@Composable
private fun CollectionsGridScreen(
    collections: List<SmartCollection>,
    allItems: List<CollectionItem>,
    gridCols: Int,
    onBack: () -> Unit,
    onCreateCollection: () -> Unit,
    onOpenCollection: (String) -> Unit,
) {
    val c = OneUi.colors
    val s = LocalMcStrings.current
    // Empty collections must not appear on the Collections grid
    val nonEmptyCollections = remember(collections, allItems) {
        collections.filter { col -> allItems.any { it.collectionId == col.id } }
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.background),
    ) {
        OneUiSubpageHeader(
            title = s.collections,
            subtitle = if (nonEmptyCollections.isEmpty()) null else "${nonEmptyCollections.size} ${s.collections.lowercase()}",
            onBack = onBack,
            trailing = {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .recoilClickable(RecoilKind.Button, CircleShape, onClick = onCreateCollection),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.mc_ic_add),
                        contentDescription = s.createCollectionTitle,
                        tint = c.onSurface,
                        modifier = Modifier.size(22.dp),
                    )
                }
            },
        )

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(horizontal = OneUiDimens.PageMargin, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (nonEmptyCollections.isEmpty()) {
                item(key = "empty-cols") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(OneUiShapes.Card)
                            .background(c.surface)
                            .padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.mc_ic_collections),
                            contentDescription = null,
                            tint = c.onSurfaceVariant,
                            modifier = Modifier.size(48.dp),
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(s.noCollections, style = OneUi.type.sectionHeader, color = c.onSurface)
                        Spacer(Modifier.height(14.dp))
                        OneUiCapsuleButton(s.create, onClick = onCreateCollection)
                    }
                }
            } else {
                val rows = nonEmptyCollections.chunked(gridCols)
                items(rows, key = { r -> r.joinToString("_") { it.id } }) { rowCols ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        rowCols.forEach { col ->
                            val colItems = allItems.filter { it.collectionId == col.id }
                            CollectionFolderCard(
                                collection = col,
                                items = colItems,
                                modifier = Modifier.weight(1f),
                                onClick = { onOpenCollection(col.id) },
                            )
                        }
                        repeat(gridCols - rowCols.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CollectionFolderCard(
    collection: SmartCollection,
    items: List<CollectionItem>,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val c = OneUi.colors
    val s = LocalMcStrings.current
    val thumbModels = remember(items) {
        items.mapNotNull { item ->
            when {
                item.localMediaPath.isNotBlank() && File(item.localMediaPath).exists() &&
                    (item.type == ItemType.SCREENSHOT || item.type == ItemType.IMAGE) -> File(item.localMediaPath)
                item.mediaUri.isNotBlank() &&
                    (item.type == ItemType.SCREENSHOT || item.type == ItemType.IMAGE) -> Uri.parse(item.mediaUri)
                else -> null
            }
        }.take(2)
    }

    Column(
        modifier = modifier
            .height(176.dp)
            .clip(OneUiShapes.Card)
            .background(c.surface)
            .recoilClickable(RecoilKind.Card, OneUiShapes.Card, onClick = onClick)
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                painter = painterResource(R.drawable.mc_ic_collections),
                contentDescription = null,
                tint = c.onSurface,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.weight(1f))
            Text("${items.size}", style = OneUi.type.sectionLabel, color = c.onSurfaceVariant)
        }
        Spacer(Modifier.height(10.dp))
        if (thumbModels.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(76.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                thumbModels.forEach { model ->
                    AsyncImage(
                        model = model,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(OneUiShapes.Thumb),
                    )
                }
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(76.dp)
                    .clip(OneUiShapes.Thumb)
                    .background(c.background),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.mc_ic_collections),
                    contentDescription = null,
                    tint = c.onSurfaceTertiary,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
        Spacer(Modifier.weight(1f))
        Text(
            collection.name,
            style = OneUi.type.body.copy(fontWeight = FontWeight.SemiBold),
            color = c.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = if (items.isEmpty()) s.noItems else "${items.size} ${if (items.size == 1) s.itemSingular else s.itemPlural}",
            style = OneUi.type.caption,
            color = c.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun SystemIntelligenceHitCard(
    si: SiIndexedItem,
    onImport: () -> Unit,
) {
    val c = OneUi.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(OneUiShapes.Card)
            .background(c.surface)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(si.title, style = OneUi.type.listPrimary, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = si.shortDescription.ifBlank { si.subtitle.ifBlank { si.bodyText.take(80) } }
            if (sub.isNotBlank()) {
                Text(sub, style = OneUi.type.listSecondary, color = c.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.width(8.dp))
        OneUiTextButton("Save", onClick = onImport)
    }
}

@Composable
private fun CloudApprovalCard(
    pending: PendingCloudApproval,
    onToggleLocal: (String) -> Unit,
    onToggleSi: (String) -> Unit,
    onAnswerOnDevice: () -> Unit,
    onSendToGemini: () -> Unit,
) {
    val c = OneUi.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(OneUiShapes.Card)
            .background(c.surface)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Review items before sending to Gemini", style = OneUi.type.body.copy(fontWeight = FontWeight.Bold), color = c.onSurface)
        pending.localItems.forEach { item ->
            val checked = item.id in pending.selectedLocalIds
            OneUiListRow(
                title = item.title,
                value = if (checked) "Included" else "Excluded",
                showDivider = true,
                onClick = { onToggleLocal(item.id) },
            )
        }
        pending.siItems.forEach { si ->
            val checked = si.id in pending.selectedSiIds
            OneUiListRow(
                title = si.title,
                value = if (checked) "Included" else "Excluded",
                showDivider = true,
                onClick = { onToggleSi(si.id) },
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            OneUiCapsuleButton("On-device", onClick = onAnswerOnDevice)
            Spacer(Modifier.width(8.dp))
            OneUiCapsuleButton("Send", onClick = onSendToGemini)
        }
    }
}
