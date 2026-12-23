package com.nessuno6.mycollection.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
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
import com.nessuno6.mycollection.data.AiPrivacyMode
import com.nessuno6.mycollection.data.AiStatus
import com.nessuno6.mycollection.data.CollectionItem
import com.nessuno6.mycollection.data.ItemType
import com.nessuno6.mycollection.data.PendingCloudApproval
import com.nessuno6.mycollection.data.SiConnectionStatus
import com.nessuno6.mycollection.data.SiIndexedItem
import com.nessuno6.mycollection.data.SmartCollection
import com.nessuno6.mycollection.oneui.OneUi
import com.nessuno6.mycollection.oneui.OneUiAction
import com.nessuno6.mycollection.oneui.OneUiBottomEdgeVeil
import com.nessuno6.mycollection.oneui.OneUiCapsuleButton
import com.nessuno6.mycollection.oneui.OneUiChip
import com.nessuno6.mycollection.oneui.OneUiDimens
import com.nessuno6.mycollection.oneui.OneUiFloatingBottomBar
import com.nessuno6.mycollection.oneui.OneUiGoToTop
import com.nessuno6.mycollection.oneui.OneUiNavIconMotion
import com.nessuno6.mycollection.oneui.OneUiNavItem
import com.nessuno6.mycollection.oneui.OneUiShapes
import com.nessuno6.mycollection.oneui.OneUiSuggestionCard
import com.nessuno6.mycollection.oneui.OneUiTextButton
import com.nessuno6.mycollection.oneui.OneUiTopActionPill
import com.nessuno6.mycollection.oneui.OneUiTopEdgeVeil
import com.nessuno6.mycollection.oneui.RecoilKind
import com.nessuno6.mycollection.oneui.oneUiGlass
import com.nessuno6.mycollection.oneui.recoilClickable
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.launch
import java.io.File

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
    var overflowExpanded by remember { mutableStateOf(false) }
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

    // System back gesture / button navigation across all subpages, detail view, selection mode, and tabs
    BackHandler(
        enabled = state.selectedItemId != null ||
            state.subPage != SubPage.NONE ||
            state.selectionMode ||
            state.selectedTab != MainTab.ALL,
    ) {
        when {
            state.selectedItemId != null -> vm.selectItem(null)
            state.subPage != SubPage.NONE -> vm.closeSubPage()
            state.selectionMode -> vm.toggleSelectionMode(false)
            state.selectedTab != MainTab.ALL -> vm.selectTab(MainTab.ALL)
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(c.background),
    ) {
        val isLargeScreen = maxWidth >= 600.dp
        val isExpandedPane = maxWidth >= 840.dp
        val isShortHeight = maxHeight < 480.dp
        val gridCols = when {
            maxWidth >= 1100.dp -> 4
            maxWidth >= 840.dp -> 3
            maxWidth >= 600.dp -> 2
            else -> 2
        }

        // Full-screen subpages (Private Vault, Recycle Bin, Collection Detail, or compact Item Detail)
        when {
            state.subPage == SubPage.PRIVATE_VAULT && (selectedDetailItem == null || isExpandedPane) -> {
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

            state.subPage == SubPage.RECYCLE_BIN -> {
                RecycleBinScreen(
                    trashedItems = state.trashedItems,
                    onBack = { vm.closeSubPage() },
                    onRestore = { vm.restoreItemsFromTrash(listOf(it)) },
                    onDeletePermanently = { vm.deleteItemsPermanently(listOf(it)) },
                    onEmptyBin = vm::emptyRecycleBin,
                )
            }

            state.subPage == SubPage.COLLECTION_DETAIL && selectedDetailItem == null -> {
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

            selectedDetailItem != null && !isExpandedPane -> {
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
                // Main adaptive shell (Compact floating pill vs Large-screen left rail/drawer + optional split detail pane)
                val navItems = listOf(
                    OneUiNavItem(
                        label = MainTab.ALL.label,
                        icon = painterResource(R.drawable.mc_ic_all_grid),
                        iconMotion = OneUiNavIconMotion.Pop,
                    ),
                    OneUiNavItem(
                        label = MainTab.COLLECTIONS.label,
                        icon = painterResource(R.drawable.mc_ic_collections),
                        iconMotion = OneUiNavIconMotion.DirectionalNudge,
                    ),
                    OneUiNavItem(
                        label = MainTab.ASK_AI.label,
                        icon = painterResource(R.drawable.oui_tw_ic_ai_assistant),
                        iconMotion = OneUiNavIconMotion.Tilt,
                    ),
                    OneUiNavItem(
                        label = MainTab.SETTINGS.label,
                        icon = painterResource(R.drawable.oui_tw_ic_ab_setting_mtrl),
                        iconMotion = OneUiNavIconMotion.Rotate,
                    ),
                )

                val topActions = listOf(
                    OneUiAction(
                        icon = painterResource(R.drawable.mc_ic_add),
                        label = "Capture",
                        onClick = {
                            captureTargetPrivate = false
                            captureModalMode = CaptureModalMode.HUB
                        },
                    ),
                    OneUiAction(
                        icon = painterResource(R.drawable.mc_ic_more),
                        label = "More options",
                        onClick = { overflowExpanded = true },
                    ),
                )

                Row(Modifier.fillMaxSize()) {
                    if (isLargeScreen) {
                        OneUiAdaptiveNavRail(
                            items = navItems,
                            selectedIndex = state.selectedTab.ordinal,
                            expanded = isExpandedPane,
                            onSelect = { vm.selectTab(MainTab.entries[it]) },
                            onOpenPrivate = {
                                vm.openSubPage(SubPage.PRIVATE_VAULT)
                                if (!state.privateVaultUnlocked) onRequestBiometricUnlock()
                            },
                            onOpenRecycleBin = { vm.openSubPage(SubPage.RECYCLE_BIN) },
                        )
                    }

                    Box(
                        modifier = Modifier
                            .weight(if (isExpandedPane && selectedDetailItem != null) 0.56f else 1f)
                            .fillMaxHeight(),
                    ) {
                        MainTabContentShell(
                            state = state,
                            vm = vm,
                            navItems = navItems,
                            topActions = topActions,
                            isLargeScreen = isLargeScreen,
                            isShortHeight = isShortHeight,
                            gridCols = if (isExpandedPane && selectedDetailItem != null) 2 else gridCols,
                            collectionsById = collectionsById,
                            overflowExpanded = overflowExpanded,
                            onDismissOverflow = { overflowExpanded = false },
                            onOpenCapture = { mode ->
                                captureTargetPrivate = false
                                captureModalMode = mode
                            },
                            onOpenPrivate = {
                                overflowExpanded = false
                                vm.openSubPage(SubPage.PRIVATE_VAULT)
                                if (!state.privateVaultUnlocked) onRequestBiometricUnlock()
                            },
                            onOpenRecycleBin = {
                                overflowExpanded = false
                                vm.openSubPage(SubPage.RECYCLE_BIN)
                            },
                            onOpenSettings = {
                                overflowExpanded = false
                                vm.selectTab(MainTab.SETTINGS)
                            },
                            onOpenSiAiSettings = { section -> vm.openSystemIntelligenceAiSettings(section) },
                            onOpenCreateCollection = { showCreateCollectionModal = true },
                            onAssignSelectedToCollection = { ids -> assignCollectionTargetIds = ids },
                            onRequestSiPermission = onRequestSiPermission,
                            onLongPressItem = { item -> contextMenuItem = item },
                        )
                    }

                    // Expanded list-detail side pane on tablets / unfolded foldables / DeX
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

        // Capture purple-pink-orange fluid edge ripple
        CaptureRippleOverlay(tick = state.captureRippleTick)

        // One UI floating toast pill
        OneUiToastBanner(
            message = state.toastMessage,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 86.dp),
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
            com.nessuno6.mycollection.oneui.OneUiCardGroup {
                com.nessuno6.mycollection.oneui.OneUiListRow(
                    title = "Analyze now",
                    leadingIcon = painterResource(R.drawable.oui_tw_ic_ai_assistant),
                    showDivider = true,
                    onClick = {
                        contextMenuItem = null
                        vm.analyzeItemWithGemini(item.id)
                    },
                )
                com.nessuno6.mycollection.oneui.OneUiListRow(
                    title = "Share",
                    leadingIcon = painterResource(R.drawable.mc_ic_share),
                    showDivider = true,
                    onClick = {
                        contextMenuItem = null
                        shareItem(androidContext, item)
                    },
                )
                com.nessuno6.mycollection.oneui.OneUiListRow(
                    title = "Move to collection",
                    leadingIcon = painterResource(R.drawable.mc_ic_collections),
                    showDivider = true,
                    onClick = {
                        contextMenuItem = null
                        assignCollectionTargetIds = listOf(item.id)
                    },
                )
                com.nessuno6.mycollection.oneui.OneUiListRow(
                    title = if (item.isPrivate) "Move out of Private" else "Move to Private",
                    leadingIcon = painterResource(R.drawable.mc_ic_lock),
                    showDivider = true,
                    onClick = {
                        contextMenuItem = null
                        vm.setItemsPrivate(listOf(item.id), !item.isPrivate)
                    },
                )
                com.nessuno6.mycollection.oneui.OneUiListRow(
                    title = "Select",
                    leadingIcon = painterResource(R.drawable.mc_ic_check),
                    showDivider = true,
                    onClick = {
                        contextMenuItem = null
                        vm.toggleSelectionMode(true)
                        vm.toggleSelectId(item.id)
                    },
                )
                com.nessuno6.mycollection.oneui.OneUiListRow(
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
            if (peerStatus != null && peerStatus.hasChargingPeer) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = peerStatus.summaryLabel(),
                    style = OneUi.type.caption,
                    color = c.positive,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            Spacer(Modifier.height(10.dp))
            com.nessuno6.mycollection.oneui.OneUiCardGroup {
                if (hasApiKey) {
                    com.nessuno6.mycollection.oneui.OneUiListRow(
                        title = "Use Gemini API key",
                        summary = "Fast cloud analysis · zero phone memory load",
                        leadingIcon = painterResource(R.drawable.oui_tw_ic_ai_assistant),
                        showDivider = true,
                        onClick = {
                            vm.resolveOffloadChoice(ids, OffloadFallbackChoice.USE_API_KEY)
                        },
                    )
                }
                com.nessuno6.mycollection.oneui.OneUiListRow(
                    title = "Analyze during the night",
                    summary = "Queue for overnight on-device analysis while charging",
                    leadingIcon = painterResource(R.drawable.mc_ic_calendar),
                    showDivider = true,
                    onClick = {
                        vm.resolveOffloadChoice(ids, OffloadFallbackChoice.QUEUE_OVERNIGHT)
                    },
                )
                com.nessuno6.mycollection.oneui.OneUiListRow(
                    title = "Analyze on this phone now",
                    summary = "Run Qwen 3.5 / AICore locally on this phone",
                    leadingIcon = painterResource(R.drawable.mc_ic_all_grid),
                    showDivider = true,
                    onClick = {
                        vm.resolveOffloadChoice(ids, OffloadFallbackChoice.RUN_ON_THIS_PHONE)
                    },
                )
                com.nessuno6.mycollection.oneui.OneUiListRow(
                    title = "Retry other device",
                    summary = if (peerStatus?.hasChargingPeer == true) {
                        "Send now to ${peerStatus.peerName}"
                    } else {
                        "Check again for a charging paired device (Wi-Fi or 5G)"
                    },
                    leadingIcon = painterResource(R.drawable.mc_ic_share),
                    showDivider = false,
                    onClick = {
                        vm.resolveOffloadChoice(ids, OffloadFallbackChoice.RETRY_OTHER_DEVICE)
                    },
                )
            }
        }
    }
}

@Composable
private fun OneUiAdaptiveNavRail(
    items: List<OneUiNavItem>,
    selectedIndex: Int,
    expanded: Boolean,
    onSelect: (Int) -> Unit,
    onOpenPrivate: () -> Unit,
    onOpenRecycleBin: () -> Unit,
) {
    val c = OneUi.colors
    Column(
        modifier = Modifier
            .width(if (expanded) 248.dp else 76.dp)
            .fillMaxHeight()
            .background(c.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 8.dp, vertical = 14.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (expanded) Arrangement.Start else Arrangement.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(OneUiShapes.Thumb)
                    .background(MyCollectionBrand.GradientBrush),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.oui_tw_ic_ai_assistant),
                    contentDescription = null,
                    tint = Color(0xFFFCFCFF),
                    modifier = Modifier.size(18.dp),
                )
            }
            if (expanded) {
                Spacer(Modifier.width(10.dp))
                Text("My Collection", style = OneUi.type.toolbarTitle, color = c.onSurface)
            }
        }
        Spacer(Modifier.height(14.dp))
        items.forEachIndexed { idx, item ->
            val selected = idx == selectedIndex
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(OneUiShapes.TileSmall)
                    .background(if (selected) c.selectedCapsule else Color.Transparent)
                    .recoilClickable(RecoilKind.Button, OneUiShapes.TileSmall) { onSelect(idx) }
                    .padding(horizontal = if (expanded) 14.dp else 0.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (expanded) Arrangement.Start else Arrangement.Center,
            ) {
                Icon(
                    painter = item.icon,
                    contentDescription = item.label,
                    tint = if (selected) c.accent else c.onSurface,
                    modifier = Modifier.size(22.dp),
                )
                if (expanded) {
                    Spacer(Modifier.width(12.dp))
                    Text(
                        item.label,
                        style = OneUi.type.body.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal),
                        color = if (selected) c.accent else c.onSurface,
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
        }
        Spacer(Modifier.weight(1f))
        val utilityItems = listOf(
            Triple("Private Collection", R.drawable.mc_ic_lock, onOpenPrivate),
            Triple("Recycle bin", R.drawable.mc_ic_trash, onOpenRecycleBin),
        )
        utilityItems.forEach { (label, iconRes, action) ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .clip(OneUiShapes.TileSmall)
                    .recoilClickable(RecoilKind.Button, OneUiShapes.TileSmall, onClick = action)
                    .padding(horizontal = if (expanded) 14.dp else 0.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (expanded) Arrangement.Start else Arrangement.Center,
            ) {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = label,
                    tint = c.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
                if (expanded) {
                    Spacer(Modifier.width(12.dp))
                    Text(label, style = OneUi.type.body, color = c.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun MainTabContentShell(
    state: MyCollectionUiState,
    vm: MyCollectionViewModel,
    navItems: List<OneUiNavItem>,
    topActions: List<OneUiAction>,
    isLargeScreen: Boolean,
    isShortHeight: Boolean,
    gridCols: Int,
    collectionsById: Map<String, SmartCollection>,
    overflowExpanded: Boolean,
    onDismissOverflow: () -> Unit,
    onOpenCapture: (CaptureModalMode) -> Unit,
    onOpenPrivate: () -> Unit,
    onOpenRecycleBin: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSiAiSettings: (String) -> Unit,
    onOpenCreateCollection: () -> Unit,
    onAssignSelectedToCollection: (List<String>) -> Unit,
    onRequestSiPermission: () -> Unit,
    onLongPressItem: (CollectionItem) -> Unit,
) {
    val c = OneUi.colors
    val hazeState = remember { HazeState() }
    val allListState = rememberLazyListState()
    val colListState = rememberLazyListState()
    val askListState = rememberLazyListState()
    val settingsListState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    val activeListState: LazyListState = when (state.selectedTab) {
        MainTab.ALL -> allListState
        MainTab.COLLECTIONS -> colListState
        MainTab.ASK_AI -> askListState
        MainTab.SETTINGS -> settingsListState
    }

    val filteredItems = remember(state.items, state.selectedTypeFilter, state.selectedSourceAppFilter) {
        state.items.filter { item ->
            val matchType = state.selectedTypeFilter == null || item.type == state.selectedTypeFilter
            val matchApp = state.selectedSourceAppFilter == null ||
                item.sourceAppName.equals(state.selectedSourceAppFilter, ignoreCase = true)
            matchType && matchApp
        }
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

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val useExpandedHero = !isShortHeight && !isLargeScreen && state.selectedTab != MainTab.ASK_AI
        val heroHeight = if (useExpandedHero) maxHeight * OneUiDimens.HeroFraction else 0.dp
        val heroPx = with(LocalDensity.current) { heroHeight.toPx() }
        val collapse by remember(useExpandedHero, activeListState) {
            derivedStateOf {
                if (!useExpandedHero) 1f
                else if (activeListState.firstVisibleItemIndex > 0) 1f
                else (activeListState.firstVisibleItemScrollOffset / (heroPx - 64f).coerceAtLeast(1f)).coerceIn(0f, 1f)
            }
        }
        val showGoTop by remember(activeListState) {
            derivedStateOf { activeListState.firstVisibleItemIndex > 4 }
        }
        val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val bottomClear = when {
            state.selectedTab == MainTab.ASK_AI -> if (isLargeScreen) 92.dp else 156.dp
            !isLargeScreen -> OneUiDimens.BottomNavHeight + OneUiDimens.BottomNavOffset + 24.dp
            else -> 28.dp
        }

        val heroTitle = when (state.selectedTab) {
            MainTab.ALL -> if (state.selectionMode) "${state.selectedIds.size} selected" else "My Collection"
            MainTab.COLLECTIONS -> "Collections"
            MainTab.ASK_AI -> "Ask AI"
            MainTab.SETTINGS -> "Settings"
        }
        val heroSubtitle = when (state.selectedTab) {
            MainTab.ALL -> if (state.items.isEmpty()) null else "${state.items.size} items"
            MainTab.COLLECTIONS -> if (state.collections.isEmpty()) null else "${state.collections.size} collections"
            MainTab.ASK_AI -> null
            MainTab.SETTINGS -> null
        }
        val showTopActions = state.selectedTab != MainTab.SETTINGS

        LazyColumn(
            state = activeListState,
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(hazeState),
            contentPadding = PaddingValues(
                start = OneUiDimens.PageMargin,
                end = OneUiDimens.PageMargin,
                top = if (useExpandedHero) 0.dp else statusTop + 68.dp,
                bottom = navBottom + bottomClear,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (useExpandedHero) {
                item(key = "oneui-hero") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(heroHeight),
                    ) {
                        Column(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .graphicsLayer {
                                    val s = 1f - 0.35f * collapse
                                    scaleX = s
                                    scaleY = s
                                    alpha = (1f - collapse * 1.6f).coerceIn(0f, 1f)
                                },
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(heroTitle, style = OneUi.type.hero, color = c.onSurface, textAlign = TextAlign.Center)
                            if (heroSubtitle != null) {
                                Spacer(Modifier.height(6.dp))
                                Text(heroSubtitle, style = OneUi.type.heroSubtitle, color = c.onSurfaceVariant)
                            }
                        }
                        if (showTopActions) {
                            Row(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .height(OneUiDimens.ToolbarHeight)
                                    .padding(end = 2.dp)
                                    .graphicsLayer { alpha = 1f - collapse },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                topActions.forEach { a ->
                                    Box(
                                        modifier = Modifier
                                            .size(OneUiDimens.ActionSlot)
                                            .recoilClickable(RecoilKind.Button, CircleShape, onClick = a.onClick),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(a.icon, a.label, tint = c.onSurface, modifier = Modifier.size(OneUiDimens.IconSize))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            when (state.selectedTab) {
                MainTab.ALL -> {
                    // In-app update banner if newer GitHub release detected
                    if (state.updateInfo?.hasUpdate == true) {
                        item(key = "update-banner") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(OneUiShapes.Card)
                                    .background(c.surface)
                                    .border(1.dp, c.accent.copy(alpha = 0.4f), OneUiShapes.Card)
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        "Update v${state.updateInfo.latestVersion} available",
                                        style = OneUi.type.body.copy(fontWeight = FontWeight.Bold),
                                        color = c.onSurface,
                                    )
                                    Text(
                                        state.updateInfo.releaseNotes.lineSequence().firstOrNull().orEmpty(),
                                        style = OneUi.type.listSecondary,
                                        color = c.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                OneUiTextButton("Update") { onOpenSettings() }
                            }
                        }
                    }

                    // Banner for captures waiting on a choice because no charging peer was connected
                    val waitingOffloadChoice = state.items.filter { it.aiStatus == AiStatus.NEEDS_CHOICE }
                    if (waitingOffloadChoice.isNotEmpty()) {
                        item(key = "offload-choice-banner") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(OneUiShapes.Card)
                                    .background(c.surface)
                                    .border(1.dp, MyCollectionBrand.GradientBrush, OneUiShapes.Card)
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = if (waitingOffloadChoice.size == 1) {
                                            "1 capture waiting for analysis"
                                        } else {
                                            "${waitingOffloadChoice.size} captures waiting for analysis"
                                        },
                                        style = OneUi.type.body.copy(fontWeight = FontWeight.Bold),
                                        color = c.onSurface,
                                    )
                                    Text(
                                        text = "No charging paired device was connected to offload",
                                        style = OneUi.type.listSecondary,
                                        color = c.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                OneUiTextButton("Choose") {
                                    vm.openOffloadChoiceFor(waitingOffloadChoice.map { it.id })
                                }
                            }
                        }
                    }

                    // Compact setup prompt only when needed
                    val needsSi = state.siStatus != SiConnectionStatus.CONNECTED
                    val needsGeminiKey = !needsSi && state.siAiConfig?.hasApiKeys != true
                    if (!state.dismissedSetupBanner && (needsGeminiKey || needsSi)) {
                        item(key = "setup-suggestion") {
                            val title = when {
                                state.siStatus == SiConnectionStatus.PERMISSION_REQUIRED -> "Connect System Intelligence"
                                state.siStatus == SiConnectionStatus.LOCKED_IN_SI -> "Allow in System Intelligence"
                                needsSi -> "System Intelligence"
                                else -> "Add Gemini API key in System Intelligence"
                            }
                            val cta = when {
                                state.siStatus == SiConnectionStatus.PERMISSION_REQUIRED -> "Allow"
                                needsSi -> "Open"
                                else -> "Open"
                            }
                            OneUiSuggestionCard(
                                title = title,
                                body = null,
                                cta = cta,
                                closeIcon = painterResource(R.drawable.mc_ic_close),
                                onCta = {
                                    when {
                                        state.siStatus == SiConnectionStatus.PERMISSION_REQUIRED -> onRequestSiPermission()
                                        needsSi -> vm.openSystemIntelligenceApp()
                                        else -> onOpenSiAiSettings("keys")
                                    }
                                },
                                onDismiss = vm::dismissSetupBanner,
                            )
                        }
                    }

                    // Originating App & Content Type Filter Strip (Samsung My Collection signature!)
                    item(key = "filter-strip") {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                OneUiChip(
                                    text = "All (${state.items.size})",
                                    selected = state.selectedTypeFilter == null && state.selectedSourceAppFilter == null,
                                    onClick = {
                                        vm.setTypeFilter(null)
                                        vm.setSourceAppFilter(null)
                                    },
                                )
                                ItemType.entries.forEach { t ->
                                    val count = state.items.count { it.type == t }
                                    if (count > 0 || state.selectedTypeFilter == t) {
                                        OneUiChip(
                                            text = "${t.label} ($count)",
                                            selected = state.selectedTypeFilter == t,
                                            onClick = { vm.setTypeFilter(t) },
                                        )
                                    }
                                }
                            }

                            if (sourceApps.size >= 2) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    sourceApps.forEach { appName ->
                                        OneUiChip(
                                            text = appName,
                                            selected = state.selectedSourceAppFilter == appName,
                                            onClick = { vm.setSourceAppFilter(appName) },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Multi-select header bar if in Select mode
                    if (state.selectionMode) {
                        item(key = "selection-bar") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(OneUiShapes.Card)
                                    .background(c.surface)
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                OneUiTextButton("Select all") {
                                    vm.selectAllVisible(filteredItems.map { it.id })
                                }
                                Spacer(Modifier.weight(1f))
                                OneUiTextButton("Done") { vm.toggleSelectionMode(false) }
                            }
                        }
                    }

                    // Empty state or adaptive multi-column visual cards
                    if (filteredItems.isEmpty()) {
                        item(key = "empty-all") {
                            EmptyCollectionState(
                                onCapture = { onOpenCapture(CaptureModalMode.HUB) },
                                onVoice = { onOpenCapture(CaptureModalMode.VOICE_RECORD) },
                            )
                        }
                    } else {
                        val rows = filteredItems.chunked(gridCols)
                        items(rows, key = { row -> row.joinToString("_") { it.id } }) { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                rowItems.forEach { item ->
                                    CollectionGridCard(
                                        item = item,
                                        collectionName = item.collectionId?.let { collectionsById[it]?.name },
                                        isAnalyzing = item.id in state.analyzingItemIds,
                                        selectionMode = state.selectionMode,
                                        isSelected = item.id in state.selectedIds,
                                        modifier = Modifier.weight(1f),
                                        onClick = {
                                            if (state.selectionMode) vm.toggleSelectId(item.id)
                                            else vm.selectItem(item.id)
                                        },
                                        onLongClick = { onLongPressItem(item) },
                                    )
                                }
                                repeat(gridCols - rowItems.size) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }

                MainTab.COLLECTIONS -> {
                    item(key = "new-collection-row") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "Collections",
                                style = OneUi.type.sectionLabel,
                                color = c.onSurfaceVariant,
                                modifier = Modifier.padding(start = 10.dp),
                            )
                            OneUiCapsuleButton("New", onClick = onOpenCreateCollection)
                        }
                    }

                    if (state.collections.isEmpty()) {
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
                                    tint = MyCollectionBrand.Purple,
                                    modifier = Modifier.size(52.dp),
                                )
                                Spacer(Modifier.height(12.dp))
                                Text("No collections", style = OneUi.type.sectionHeader, color = c.onSurface)
                                Spacer(Modifier.height(14.dp))
                                BrandGradientCapsuleButton("New collection", onClick = onOpenCreateCollection)
                            }
                        }
                    } else {
                        val colCols = if (gridCols >= 3) 3 else 2
                        val colRows = state.collections.chunked(colCols)
                        items(colRows, key = { r -> r.joinToString("_") { it.id } }) { rowCols ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                rowCols.forEach { col ->
                                    val colItems = state.items.filter { it.collectionId == col.id }
                                    CollectionFolderCard(
                                        collection = col,
                                        items = colItems,
                                        modifier = Modifier.weight(1f),
                                        onClick = { vm.openSubPage(SubPage.COLLECTION_DETAIL, col.id) },
                                    )
                                }
                                repeat(colCols - rowCols.size) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }

                MainTab.ASK_AI -> {
                    // Instant hybrid search results while typing
                    if (state.searchQuery.isNotBlank()) {
                        item(key = "search-header") {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "Instant results for \"${state.searchQuery}\"",
                                    style = OneUi.type.sectionLabel,
                                    color = c.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                )
                                if (state.isSearching) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                }
                            }
                        }

                        if (state.searchLocalResults.isNotEmpty()) {
                            items(state.searchLocalResults, key = { "loc_${it.id}" }) { item ->
                                CompactItemRowCard(item = item, onClick = { vm.selectItem(item.id) })
                            }
                        }

                        if (state.searchSiResults.isNotEmpty()) {
                            item(key = "si-search-hdr") {
                                Text(
                                    "System Intelligence",
                                    style = OneUi.type.sectionLabel,
                                    color = c.accent,
                                    modifier = Modifier.padding(start = 10.dp, top = 6.dp),
                                )
                            }
                            items(state.searchSiResults, key = { "si_${it.id}" }) { si ->
                                SystemIntelligenceHitCard(
                                    si = si,
                                    onImport = { vm.importSingleSiItem(si) },
                                )
                            }
                        }
                    }

                    // Ask AI conversation or starter suggestions
                    if (state.askMessages.isEmpty() && state.searchQuery.isBlank()) {
                        item(key = "ask-welcome") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(OneUiShapes.Card)
                                    .background(c.surface)
                                    .padding(22.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(CircleShape)
                                        .background(MyCollectionBrand.GradientBrush),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.oui_tw_ic_ai_assistant),
                                        contentDescription = null,
                                        tint = Color(0xFFFCFCFF),
                                        modifier = Modifier.size(26.dp),
                                    )
                                }
                                Spacer(Modifier.height(14.dp))
                                Text("Ask AI", style = OneUi.type.sectionHeader, color = c.onSurface)
                                Spacer(Modifier.height(14.dp))
                                val prompts = listOf(
                                    "Summarize recent screenshots",
                                    "Find saved links",
                                    "Upcoming dates or codes",
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    prompts.forEach { p ->
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(OneUiShapes.TileSmall)
                                                .background(c.background)
                                                .recoilClickable(RecoilKind.Button, OneUiShapes.TileSmall) { vm.askAi(p) }
                                                .padding(horizontal = 14.dp, vertical = 11.dp),
                                        ) {
                                            Text(p, style = OneUi.type.body, color = c.onSurface)
                                        }
                                    }
                                }
                            }
                        }
                    } else if (state.askMessages.isNotEmpty()) {
                        item(key = "clear-chat") {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                OneUiTextButton("Clear chat", onClick = vm::clearAskHistory)
                            }
                        }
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
                                    Spacer(Modifier.height(4.dp))
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        modifier = Modifier.padding(start = 6.dp),
                                    ) {
                                        Icon(
                                            painter = painterResource(
                                                if (msg.isPrivateOnDevice) R.drawable.oui_ic_category_security_privacy
                                                else R.drawable.oui_tw_ic_ai_assistant,
                                            ),
                                            contentDescription = null,
                                            tint = if (msg.isPrivateOnDevice) c.positive else c.onSurfaceTertiary,
                                            modifier = Modifier.size(12.dp),
                                        )
                                        Text(
                                            text = msg.privacyBadge,
                                            style = OneUi.type.caption,
                                            color = if (msg.isPrivateOnDevice) c.positive else c.onSurfaceTertiary,
                                        )
                                    }
                                }
                                if (msg.citedItemIds.isNotEmpty()) {
                                    Spacer(Modifier.height(6.dp))
                                    Row(
                                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        msg.citedItemIds.mapNotNull { id -> state.items.firstOrNull { it.id == id } }.forEach { cited ->
                                            Row(
                                                modifier = Modifier
                                                    .clip(CircleShape)
                                                    .background(c.surface)
                                                    .border(1.dp, c.divider, CircleShape)
                                                    .recoilClickable(RecoilKind.Button, CircleShape) { vm.selectItem(cited.id) }
                                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(
                                                    cited.title,
                                                    style = OneUi.type.caption.copy(fontWeight = FontWeight.Medium),
                                                    color = c.accent,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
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
                        if (state.isAskingAi) {
                            item(key = "asking-indicator") {
                                Row(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(c.surface)
                                        .padding(horizontal = 16.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MyCollectionBrand.Pink)
                                    Spacer(Modifier.width(10.dp))
                                    Text("Searching…", style = OneUi.type.listSecondary, color = c.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }

                MainTab.SETTINGS -> {
                    settingsTabContent(
                        state = state,
                        onRequestSiPermission = onRequestSiPermission,
                        onOpenSystemIntelligence = vm::openSystemIntelligenceApp,
                        onOpenSiAiSettings = onOpenSiAiSettings,
                        onSetCaptureAnalysisMode = vm::setCaptureAnalysisMode,
                        onSetIncludeSiInAskAi = vm::setIncludeSiInAskAi,
                        onSetScreenPrivacyInPrivateVault = vm::setScreenPrivacyInPrivateVault,
                        onSyncCollectionNow = vm::syncCollectionNow,
                        onCheckUpdates = { vm.checkForUpdates(manual = true) },
                        onDownloadUpdate = vm::downloadAndInstallUpdate,
                    )
                }
            }
        }

        // Top & Bottom Progressive Haze Edge Veils (Rule 7)
        OneUiTopEdgeVeil(hazeState, Modifier.align(Alignment.TopCenter))
        OneUiBottomEdgeVeil(hazeState, Modifier.align(Alignment.BottomCenter))

        // Compact Top Title on collapsed / short / large screens
        if (!useExpandedHero) {
            Text(
                text = heroTitle,
                style = OneUi.type.toolbarTitle,
                color = c.onSurface,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(start = 18.dp, top = 18.dp),
            )
        }

        // Top-Right Glass Action Pill + Overflow Menu (Rule 3)
        val pillAlpha = if (!useExpandedHero) 1f else ((collapse - 0.7f) / 0.3f).coerceIn(0f, 1f)
        if (showTopActions) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = OneUiDimens.TopPillTopOffset, end = OneUiDimens.TopPillEndMargin),
            ) {
                if (pillAlpha > 0f) {
                    OneUiTopActionPill(
                        actions = topActions,
                        hazeState = hazeState,
                        modifier = Modifier.graphicsLayer { alpha = pillAlpha },
                    )
                }
                DropdownMenu(
                    expanded = overflowExpanded,
                    onDismissRequest = onDismissOverflow,
                    containerColor = c.surface,
                    shape = OneUiShapes.Card,
                ) {
                    DropdownMenuItem(
                        text = { Text("Select", style = OneUi.type.listPrimary, color = c.onSurface) },
                        leadingIcon = {
                            Icon(painterResource(R.drawable.mc_ic_check), null, tint = c.onSurface, modifier = Modifier.size(20.dp))
                        },
                        onClick = {
                            onDismissOverflow()
                            vm.selectTab(MainTab.ALL)
                            vm.toggleSelectionMode(true)
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Private collection", style = OneUi.type.listPrimary, color = c.onSurface) },
                        leadingIcon = {
                            Icon(painterResource(R.drawable.mc_ic_lock), null, tint = MyCollectionBrand.Pink, modifier = Modifier.size(20.dp))
                        },
                        onClick = onOpenPrivate,
                    )
                    DropdownMenuItem(
                        text = { Text("Recycle bin (${state.trashedItems.size})", style = OneUi.type.listPrimary, color = c.onSurface) },
                        leadingIcon = {
                            Icon(painterResource(R.drawable.mc_ic_trash), null, tint = c.onSurface, modifier = Modifier.size(20.dp))
                        },
                        onClick = onOpenRecycleBin,
                    )
                }
            }
        }

        // Bottom Floating Chrome (Thumb-zone Ask/Search Pill + Go-to-Top + Multi-select bar or Floating Bottom Nav Pill)
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .imePadding()
                .padding(bottom = OneUiDimens.BottomNavOffset),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (state.selectedTab == MainTab.ASK_AI) {
                // One-tap Model & Privacy glass pills (deep-linking straight to System Intelligence's AI & Models)
                val siCfg = state.siAiConfig
                val activePrivacyMode = siCfg?.privacyMode ?: AiPrivacyMode.PRIVATE_HYBRID
                val pillText = siCfg?.modelSummary() ?: "AI & Models"
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (activePrivacyMode != AiPrivacyMode.ON_DEVICE_ONLY) {
                        Row(
                            modifier = Modifier
                                .height(34.dp)
                                .oneUiGlass(hazeState, CircleShape)
                                .recoilClickable(RecoilKind.Button, CircleShape) { onOpenSiAiSettings("models") }
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.oui_tw_ic_ai_assistant),
                                contentDescription = null,
                                tint = c.accent,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = pillText,
                                style = OneUi.type.caption.copy(fontWeight = FontWeight.SemiBold),
                                color = c.onSurface,
                                maxLines = 1,
                            )
                        }
                    }
                    Row(
                        modifier = Modifier
                            .height(34.dp)
                            .oneUiGlass(hazeState, CircleShape)
                            .recoilClickable(RecoilKind.Button, CircleShape) { onOpenSiAiSettings("privacy") }
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.oui_ic_category_security_privacy),
                            contentDescription = "AI privacy",
                            tint = if (activePrivacyMode == AiPrivacyMode.CLOUD_SCOPED) c.onSurfaceVariant else c.positive,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = activePrivacyMode.shortLabel,
                            style = OneUi.type.caption.copy(fontWeight = FontWeight.SemiBold),
                            color = c.onSurface,
                            maxLines = 1,
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))

                // Rule 11: Thumb-zone floating glass input pill at the bottom
                Row(
                    modifier = Modifier
                        .padding(horizontal = 14.dp)
                        .widthIn(max = 560.dp)
                        .fillMaxWidth()
                        .height(52.dp)
                        .oneUiGlass(hazeState, CircleShape)
                        .padding(start = 18.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.mc_ic_search),
                        contentDescription = null,
                        tint = c.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (state.searchQuery.isEmpty()) {
                            Text(
                                "Search or ask…",
                                style = OneUi.type.body,
                                color = c.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        BasicTextField(
                            value = state.searchQuery,
                            onValueChange = vm::updateSearchQuery,
                            singleLine = true,
                            textStyle = OneUi.type.body.copy(color = c.onSurface),
                            cursorBrush = SolidColor(c.accent),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = { vm.askAi(state.searchQuery) }),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(if (state.searchQuery.isNotBlank()) MyCollectionBrand.GradientBrush else SolidColor(c.surfaceContainer))
                            .recoilClickable(RecoilKind.Button, CircleShape, enabled = state.searchQuery.isNotBlank()) {
                                vm.askAi(state.searchQuery)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.oui_ic_foldable_send),
                            contentDescription = "Ask Gemini",
                            tint = if (state.searchQuery.isNotBlank()) Color(0xFFFCFCFF) else c.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
            } else {
                OneUiGoToTop(
                    visible = showGoTop,
                    icon = painterResource(R.drawable.mc_ic_chevron_up),
                    hazeState = hazeState,
                ) {
                    scope.launch { activeListState.animateScrollToItem(0) }
                }
                Spacer(Modifier.height(8.dp))
            }

            if (state.selectionMode && state.selectedIds.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .height(56.dp)
                        .oneUiGlass(hazeState, CircleShape)
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    OneUiTextButton("Move") { onAssignSelectedToCollection(state.selectedIds.toList()) }
                    OneUiTextButton("Private") { vm.setItemsPrivate(state.selectedIds, true) }
                    OneUiTextButton("Delete") { vm.moveItemsToTrash(state.selectedIds) }
                }
            } else if (!isLargeScreen) {
                OneUiFloatingBottomBar(
                    items = navItems,
                    selectedIndex = state.selectedTab.ordinal,
                    onSelect = { vm.selectTab(MainTab.entries[it]) },
                    hazeState = hazeState,
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CollectionGridCard(
    item: CollectionItem,
    collectionName: String?,
    isAnalyzing: Boolean,
    selectionMode: Boolean,
    isSelected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val c = OneUi.colors
    val haptic = LocalHapticFeedback.current
    val imageModel: Any? = when {
        item.localMediaPath.isNotBlank() && File(item.localMediaPath).exists() &&
            (item.type == ItemType.SCREENSHOT || item.type == ItemType.IMAGE) -> File(item.localMediaPath)
        item.mediaUri.isNotBlank() &&
            (item.type == ItemType.SCREENSHOT || item.type == ItemType.IMAGE) -> Uri.parse(item.mediaUri)
        else -> null
    }

    Column(
        modifier = modifier
            .clip(OneUiShapes.Card)
            .background(c.surface)
            .then(
                if (isSelected) Modifier.border(2.dp, c.accent, OneUiShapes.Card)
                else Modifier,
            )
            .combinedClickable(
                onClick = onClick,
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLongClick()
                },
            ),
    ) {
        if (imageModel != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(152.dp)
                    .background(c.surfaceContainer),
            ) {
                AsyncImage(
                    model = imageModel,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                if (item.isFavorite) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp)
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(Color(0x99010102)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.mc_ic_star_filled),
                            contentDescription = null,
                            tint = MyCollectionBrand.Orange,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
                if (selectionMode) {
                    SelectionCheckBadge(
                        selected = isSelected,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp),
                    )
                }
            }
        } else {
            val (accentColor, iconRes) = when (item.type) {
                ItemType.VOICE -> MyCollectionBrand.Pink to R.drawable.oui_ic_foldable_voice
                ItemType.LINK -> MyCollectionBrand.Orange to R.drawable.mc_ic_link
                ItemType.FILE -> c.accent to R.drawable.mc_ic_file
                else -> MyCollectionBrand.Purple to R.drawable.oui_tw_ic_ab_edit_mtrl
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 14.dp, top = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(accentColor.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(iconRes),
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Spacer(Modifier.weight(1f))
                if (item.type == ItemType.VOICE && item.audioDurationMs > 0L) {
                    Text(formatDuration(item.audioDurationMs), style = OneUi.type.caption, color = MyCollectionBrand.Pink)
                }
                if (selectionMode) {
                    Spacer(Modifier.width(6.dp))
                    SelectionCheckBadge(selected = isSelected)
                }
            }
        }

        Column(Modifier.padding(14.dp)) {
            Text(
                text = item.title,
                style = OneUi.type.body.copy(fontWeight = FontWeight.SemiBold),
                color = c.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val snippet = item.aiSummary.ifBlank {
                if (item.type == ItemType.SCREENSHOT || item.type == ItemType.IMAGE) item.sourceUrl
                else item.bodyText.ifBlank { item.sourceUrl }
            }
            if (snippet.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = snippet,
                    style = OneUi.type.caption,
                    color = c.onSurfaceVariant,
                    maxLines = if (imageModel != null) 2 else 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = (collectionName ?: item.sourceAppName).ifBlank { item.type.label },
                    style = OneUi.type.caption,
                    color = c.onSurfaceTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (isAnalyzing) {
                    CircularProgressIndicator(modifier = Modifier.size(13.dp), strokeWidth = 1.8.dp, color = MyCollectionBrand.Pink)
                } else if (item.aiStatus == AiStatus.ANALYZED) {
                    Icon(
                        painter = painterResource(R.drawable.oui_tw_ic_ai_assistant),
                        contentDescription = "AI analyzed",
                        tint = MyCollectionBrand.Pink,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SelectionCheckBadge(selected: Boolean, modifier: Modifier = Modifier) {
    val c = OneUi.colors
    Box(
        modifier = modifier
            .size(24.dp)
            .clip(CircleShape)
            .background(if (selected) c.accent else c.surface.copy(alpha = 0.85f))
            .border(1.5.dp, if (selected) c.accent else c.onSurfaceVariant, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Icon(
                painter = painterResource(R.drawable.mc_ic_check),
                contentDescription = "Selected",
                tint = Color(0xFFFCFCFF),
                modifier = Modifier.size(14.dp),
            )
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
    val accent = MyCollectionBrand.accentForIndex(collection.colorIndex)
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
            .clip(OneUiShapes.Card)
            .background(c.surface)
            .recoilClickable(RecoilKind.Card, OneUiShapes.Card, onClick = onClick)
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.mc_ic_collections),
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(18.dp),
                )
            }
            Spacer(Modifier.weight(1f))
            Text("${items.size}", style = OneUi.type.sectionLabel, color = c.onSurfaceVariant)
        }
        if (thumbModels.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                thumbModels.forEach { model ->
                    AsyncImage(
                        model = model,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .weight(1f)
                            .height(64.dp)
                            .clip(OneUiShapes.Thumb),
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            collection.name,
            style = OneUi.type.body.copy(fontWeight = FontWeight.Bold),
            color = c.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val subtitle = collection.aiSummary.ifBlank { collection.description }
        if (subtitle.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                subtitle,
                style = OneUi.type.caption,
                color = c.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SystemIntelligenceHitCard(si: SiIndexedItem, onImport: () -> Unit) {
    val c = OneUi.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(OneUiShapes.Card)
            .background(c.surface)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(OneUiShapes.Thumb)
                .background(c.accent.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.oui_ic_category_utilities),
                contentDescription = null,
                tint = c.accent,
                modifier = Modifier.size(22.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(si.title.ifBlank { si.type }, style = OneUi.type.body.copy(fontWeight = FontWeight.SemiBold), color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                si.shortDescription.ifBlank { si.subtitle.ifBlank { si.tags } },
                style = OneUi.type.caption,
                color = c.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        OneUiTextButton("Save", onClick = onImport)
    }
}

@Composable
private fun EmptyCollectionState(
    onCapture: () -> Unit,
    onVoice: () -> Unit,
) {
    val c = OneUi.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(OneUiShapes.Card)
            .background(c.surface)
            .padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(OneUiShapes.Card)
                .background(MyCollectionBrand.GradientBrush),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.oui_tw_ic_ai_assistant),
                contentDescription = null,
                tint = Color(0xFFFCFCFF),
                modifier = Modifier.size(30.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
        Text("Nothing saved yet", style = OneUi.type.sectionHeader, color = c.onSurface)
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BrandGradientCapsuleButton("Add", icon = painterResource(R.drawable.mc_ic_add), onClick = onCapture)
            OneUiCapsuleButton("Voice", onClick = onVoice)
        }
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
    val selectedTotal = pending.selectedLocalIds.size + pending.selectedSiIds.size

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(OneUiShapes.Card)
            .background(c.surface)
            .border(1.dp, c.divider, OneUiShapes.Card)
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                painter = painterResource(R.drawable.oui_ic_category_security_privacy),
                contentDescription = null,
                tint = c.positive,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "Review items for Gemini",
                style = OneUi.type.body.copy(fontWeight = FontWeight.Bold),
                color = c.onSurface,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = if (pending.redactPii) {
                "Only checked items are shared (emails, phone numbers & IDs redacted)."
            } else {
                "Only checked items will be sent using your Gemini API key."
            },
            style = OneUi.type.caption,
            color = c.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            pending.localItems.forEach { item ->
                val checked = item.id in pending.selectedLocalIds
                CloudApprovalItemRow(
                    title = item.title,
                    meta = item.type.label,
                    checked = checked,
                    onClick = { onToggleLocal(item.id) },
                )
            }
            pending.siItems.forEach { si ->
                val checked = si.id in pending.selectedSiIds
                CloudApprovalItemRow(
                    title = si.title.ifBlank { si.type },
                    meta = si.type.lowercase().replaceFirstChar { it.uppercase() },
                    checked = checked,
                    onClick = { onToggleSi(si.id) },
                )
            }
        }

        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OneUiCapsuleButton(
                text = "Keep on-device",
                onClick = onAnswerOnDevice,
            )
            BrandGradientCapsuleButton(
                text = if (selectedTotal == 0) "Ask without items" else "Send ($selectedTotal)",
                onClick = onSendToGemini,
            )
        }
    }
}

@Composable
private fun CloudApprovalItemRow(
    title: String,
    meta: String,
    checked: Boolean,
    onClick: () -> Unit,
) {
    val c = OneUi.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(OneUiShapes.TileSmall)
            .background(if (checked) c.accent.copy(alpha = 0.10f) else c.background)
            .recoilClickable(RecoilKind.Button, OneUiShapes.TileSmall, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SelectionCheckBadge(selected = checked)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = OneUi.type.body.copy(fontWeight = FontWeight.Medium),
                color = c.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = meta,
                style = OneUi.type.caption,
                color = c.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}
