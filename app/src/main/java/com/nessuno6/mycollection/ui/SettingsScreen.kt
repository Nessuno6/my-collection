package com.nessuno6.mycollection.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.nessuno6.mycollection.BuildConfig
import com.nessuno6.mycollection.R
import com.nessuno6.mycollection.data.CollectionPreferences
import com.nessuno6.mycollection.data.GeminiModelOption
import com.nessuno6.mycollection.data.SiConnectionStatus
import com.nessuno6.mycollection.data.ThinkingLevel
import com.nessuno6.mycollection.oneui.OneUi
import com.nessuno6.mycollection.oneui.OneUiBottomEdgeVeil
import com.nessuno6.mycollection.oneui.OneUiCapsuleButton
import com.nessuno6.mycollection.oneui.OneUiCardGroup
import com.nessuno6.mycollection.oneui.OneUiChip
import com.nessuno6.mycollection.oneui.OneUiDimens
import com.nessuno6.mycollection.oneui.OneUiListRow
import com.nessuno6.mycollection.oneui.OneUiSectionLabel
import com.nessuno6.mycollection.oneui.OneUiShapes
import com.nessuno6.mycollection.oneui.OneUiTextButton
import com.nessuno6.mycollection.oneui.OneUiTopEdgeVeil
import com.nessuno6.mycollection.oneui.RecoilKind
import com.nessuno6.mycollection.oneui.oneUiGlass
import com.nessuno6.mycollection.oneui.recoilClickable
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource

private enum class SettingsPage {
    MAIN,
    API_KEYS,
    MODEL_PICKER,
}

@Composable
fun SettingsScreen(
    state: MyCollectionUiState,
    onBack: () -> Unit,
    onAddGeminiKey: (label: String, apiKey: String) -> Unit,
    onToggleGeminiKey: (id: String, enabled: Boolean) -> Unit,
    onTestGeminiKey: (id: String) -> Unit,
    onDeleteGeminiKey: (id: String) -> Unit,
    onSetGeminiModel: (String) -> Unit,
    onSetThinkingLevel: (modelId: String, level: ThinkingLevel) -> Unit,
    onRefreshModels: () -> Unit,
    onRequestSiPermission: () -> Unit,
    onOpenSystemIntelligence: () -> Unit,
    onSetIncludeSiInAskAi: (Boolean) -> Unit,
    onSetScreenPrivacyInPrivateVault: (Boolean) -> Unit,
    onCheckUpdates: () -> Unit,
    onDownloadUpdate: () -> Unit,
) {
    var page by rememberSaveable { mutableStateOf(SettingsPage.MAIN) }
    var showAddKeyModal by rememberSaveable { mutableStateOf(false) }
    var showCustomModelModal by rememberSaveable { mutableStateOf(false) }

    BackHandler(enabled = true) {
        when {
            showAddKeyModal -> showAddKeyModal = false
            showCustomModelModal -> showCustomModelModal = false
            page != SettingsPage.MAIN -> page = SettingsPage.MAIN
            else -> onBack()
        }
    }

    when (page) {
        SettingsPage.MAIN -> SettingsMainPage(
            state = state,
            onBack = onBack,
            onOpenKeys = { page = SettingsPage.API_KEYS },
            onOpenModels = { page = SettingsPage.MODEL_PICKER },
            onRequestSiPermission = onRequestSiPermission,
            onOpenSystemIntelligence = onOpenSystemIntelligence,
            onSetIncludeSiInAskAi = onSetIncludeSiInAskAi,
            onSetScreenPrivacyInPrivateVault = onSetScreenPrivacyInPrivateVault,
            onCheckUpdates = onCheckUpdates,
            onDownloadUpdate = onDownloadUpdate,
        )

        SettingsPage.API_KEYS -> ApiKeysSubpage(
            state = state,
            onBack = { page = SettingsPage.MAIN },
            onAddKeyClick = { showAddKeyModal = true },
            onToggleKey = onToggleGeminiKey,
            onTestKey = onTestGeminiKey,
            onDeleteKey = onDeleteGeminiKey,
        )

        SettingsPage.MODEL_PICKER -> ModelPickerSubpage(
            state = state,
            onBack = { page = SettingsPage.MAIN },
            onSelectModel = onSetGeminiModel,
            onSetThinkingLevel = onSetThinkingLevel,
            onRefreshModels = onRefreshModels,
            onCustomModelClick = { showCustomModelModal = true },
        )
    }

    if (showAddKeyModal) {
        val c = OneUi.colors
        var label by rememberSaveable { mutableStateOf("") }
        var apiKey by rememberSaveable { mutableStateOf("") }
        OneUiModalPanel(
            onDismiss = { showAddKeyModal = false },
            title = "Add API key",
        ) {
            OutlinedTextField(
                value = label,
                onValueChange = { label = it },
                label = { Text("Name") },
                singleLine = true,
                shape = OneUiShapes.TileSmall,
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.divider),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = apiKey,
                onValueChange = { apiKey = it },
                label = { Text("API key") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                shape = OneUiShapes.TileSmall,
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.divider),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                OneUiCapsuleButton("Cancel") { showAddKeyModal = false }
                Spacer(Modifier.width(10.dp))
                BrandGradientCapsuleButton(
                    text = "Save",
                    enabled = apiKey.trim().length >= 16,
                    onClick = {
                        onAddGeminiKey(label, apiKey)
                        showAddKeyModal = false
                    },
                )
            }
        }
    }

    if (showCustomModelModal) {
        val c = OneUi.colors
        var customModel by rememberSaveable { mutableStateOf(state.geminiModel) }
        OneUiModalPanel(
            onDismiss = { showCustomModelModal = false },
            title = "Custom model",
        ) {
            OutlinedTextField(
                value = customModel,
                onValueChange = { customModel = it },
                label = { Text("Model ID") },
                singleLine = true,
                shape = OneUiShapes.TileSmall,
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.divider),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                OneUiCapsuleButton("Cancel") { showCustomModelModal = false }
                Spacer(Modifier.width(10.dp))
                BrandGradientCapsuleButton(
                    text = "Apply",
                    enabled = customModel.isNotBlank(),
                    onClick = {
                        onSetGeminiModel(customModel)
                        showCustomModelModal = false
                    },
                )
            }
        }
    }
}

@Composable
private fun SettingsScaffold(
    title: String,
    onBack: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
    content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit,
) {
    val c = OneUi.colors
    val hazeState = remember { HazeState() }
    val listState = rememberLazyListState()

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(c.background),
    ) {
        val useHero = maxHeight >= 480.dp && maxWidth < 840.dp
        val heroHeight = if (useHero) maxHeight * 0.25f else 0.dp
        val heroPx = with(LocalDensity.current) { heroHeight.toPx() }
        val collapse by remember(useHero) {
            derivedStateOf {
                if (!useHero) 1f
                else if (listState.firstVisibleItemIndex > 0) 1f
                else (listState.firstVisibleItemScrollOffset / (heroPx - 64f).coerceAtLeast(1f)).coerceIn(0f, 1f)
            }
        }
        val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(hazeState),
            horizontalAlignment = Alignment.CenterHorizontally,
            contentPadding = PaddingValues(
                start = OneUiDimens.PageMargin,
                end = OneUiDimens.PageMargin,
                top = if (useHero) statusTop else statusTop + 68.dp,
                // Extra clearance so bottom card scrolls cleanly above edge veil & nav bar
                bottom = navBottom + 112.dp,
            ),
        ) {
            if (useHero) {
                item(key = "hero-$title") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(heroHeight),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = title,
                            style = OneUi.type.hero,
                            color = c.onSurface,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.graphicsLayer {
                                val s = 1f - 0.3f * collapse
                                scaleX = s
                                scaleY = s
                                alpha = (1f - collapse * 1.5f).coerceIn(0f, 1f)
                            },
                        )
                    }
                }
            }
            content()
        }

        OneUiTopEdgeVeil(hazeState, Modifier.align(Alignment.TopCenter))
        OneUiBottomEdgeVeil(hazeState, Modifier.align(Alignment.BottomCenter))

        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = OneUiDimens.TopPillTopOffset),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .oneUiGlass(hazeState, CircleShape)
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
            val titleAlpha = if (!useHero) 1f else ((collapse - 0.65f) / 0.35f).coerceIn(0f, 1f)
            if (titleAlpha > 0f) {
                Spacer(Modifier.width(12.dp))
                Text(
                    text = title,
                    style = OneUi.type.toolbarTitle,
                    color = c.onSurface,
                    modifier = Modifier.graphicsLayer { alpha = titleAlpha },
                )
            }
            Spacer(Modifier.weight(1f))
            if (trailing != null) {
                trailing()
            }
        }
    }
}

@Composable
private fun SettingsMainPage(
    state: MyCollectionUiState,
    onBack: () -> Unit,
    onOpenKeys: () -> Unit,
    onOpenModels: () -> Unit,
    onRequestSiPermission: () -> Unit,
    onOpenSystemIntelligence: () -> Unit,
    onSetIncludeSiInAskAi: (Boolean) -> Unit,
    onSetScreenPrivacyInPrivateVault: (Boolean) -> Unit,
    onCheckUpdates: () -> Unit,
    onDownloadUpdate: () -> Unit,
) {
    val c = OneUi.colors
    val activeKeyCount = state.geminiKeys.count { it.enabled }
    val keysValue = when {
        state.geminiKeys.isEmpty() -> "Add key"
        activeKeyCount == 1 -> "1 active"
        else -> "$activeKeyCount active"
    }

    val activeModelDisplay = CollectionPreferences.MODEL_CATALOG
        .firstOrNull { it.id == state.geminiModel }?.displayName ?: state.geminiModel
    val activeThinking = state.thinkingLevels[state.geminiModel] ?: ThinkingLevel.AUTO
    val modelValue = if (activeThinking != ThinkingLevel.AUTO && !state.geminiModel.startsWith("gemma-")) {
        "$activeModelDisplay • ${activeThinking.label}"
    } else {
        activeModelDisplay
    }

    val (siValue, siAction) = when (state.siStatus) {
        SiConnectionStatus.CONNECTED -> "Connected" to onOpenSystemIntelligence
        SiConnectionStatus.PERMISSION_REQUIRED -> "Allow" to onRequestSiPermission
        SiConnectionStatus.LOCKED_IN_SI -> "Locked" to onOpenSystemIntelligence
        SiConnectionStatus.NOT_INSTALLED -> "Not installed" to onOpenSystemIntelligence
    }

    SettingsScaffold(title = "Settings", onBack = onBack) {
        item(key = "sec-ai") {
            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
                OneUiSectionLabel("AI")
                OneUiCardGroup {
                    OneUiListRow(
                        title = "Gemini API keys",
                        value = keysValue,
                        showDivider = true,
                        onClick = onOpenKeys,
                    )
                    OneUiListRow(
                        title = "Model & thinking",
                        value = modelValue,
                        showDivider = false,
                        onClick = onOpenModels,
                    )
                }
            }
        }

        item(key = "sec-si") {
            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
                OneUiSectionLabel("System Intelligence")
                OneUiCardGroup {
                    OneUiListRow(
                        title = "Connection",
                        value = siValue,
                        showDivider = true,
                        onClick = siAction,
                    )
                    OneUiListRow(
                        title = "On-device model",
                        value = if (state.siLocalLlmReady && state.siLocalLlmName.isNotBlank()) state.siLocalLlmName else "Manage in System Intelligence",
                        showDivider = true,
                        onClick = onOpenSystemIntelligence,
                    )
                    OneUiSwitchRow(
                        title = "Search device index",
                        checked = state.includeSiInAskAi,
                        onCheckedChange = onSetIncludeSiInAskAi,
                        showDivider = false,
                    )
                }
            }
        }

        item(key = "sec-privacy") {
            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
                OneUiSectionLabel("Privacy")
                OneUiCardGroup {
                    OneUiSwitchRow(
                        title = "Hide screen in Private",
                        checked = state.screenPrivacyInPrivateVault,
                        onCheckedChange = onSetScreenPrivacyInPrivateVault,
                        showDivider = false,
                    )
                }
            }
        }

        item(key = "sec-about") {
            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
                OneUiSectionLabel("About")
                OneUiCardGroup {
                    OneUiListRow(
                        title = "Version ${BuildConfig.VERSION_NAME}",
                        value = if (state.updateInfo?.hasUpdate == true) "Update ${state.updateInfo.latestVersion}" else null,
                        showDivider = state.updateInfo?.hasUpdate == true,
                        trailing = {
                            if (state.isCheckingUpdate) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else {
                                OneUiTextButton("Check", onClick = onCheckUpdates)
                            }
                        },
                        onClick = onCheckUpdates,
                    )
                    val update = state.updateInfo
                    if (update != null && update.hasUpdate) {
                        Column(Modifier.padding(16.dp)) {
                            if (update.releaseNotes.isNotBlank()) {
                                Text(update.releaseNotes, style = OneUi.type.listSecondary, color = c.onSurfaceVariant)
                                Spacer(Modifier.height(12.dp))
                            }
                            if (state.isDownloadingUpdate) {
                                LinearProgressIndicator(
                                    progress = { state.updateDownloadProgress },
                                    modifier = Modifier.fillMaxWidth().clip(CircleShape),
                                    color = c.accent,
                                )
                            } else if (update.apkDownloadUrl != null) {
                                BrandGradientCapsuleButton(
                                    text = "Install ${update.latestVersion}",
                                    onClick = onDownloadUpdate,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ApiKeysSubpage(
    state: MyCollectionUiState,
    onBack: () -> Unit,
    onAddKeyClick: () -> Unit,
    onToggleKey: (id: String, enabled: Boolean) -> Unit,
    onTestKey: (id: String) -> Unit,
    onDeleteKey: (id: String) -> Unit,
) {
    val c = OneUi.colors
    SettingsScaffold(
        title = "API keys",
        onBack = onBack,
        trailing = {
            OneUiTextButton("Add", onClick = onAddKeyClick)
        },
    ) {
        item(key = "keys-card") {
            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
                OneUiCardGroup {
                    if (state.geminiKeys.isEmpty()) {
                        OneUiListRow(
                            title = "No API keys",
                            value = "Tap to add",
                            showDivider = false,
                            onClick = onAddKeyClick,
                        )
                    } else {
                        state.geminiKeys.forEachIndexed { idx, entry ->
                            val summaryText = when {
                                state.testingKeyId == entry.id -> "Checking…"
                                entry.lastError.isNotBlank() -> entry.lastError
                                else -> entry.maskedKey()
                            }
                            OneUiListRow(
                                title = entry.label,
                                value = if (entry.enabled && entry.lastError.isBlank()) "Active" else "Off",
                                summary = summaryText,
                                showDivider = idx < state.geminiKeys.lastIndex,
                                onClick = { onToggleKey(entry.id, !entry.enabled) },
                                trailing = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (state.testingKeyId == entry.id) {
                                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                        } else {
                                            OneUiTextButton("Test") { onTestKey(entry.id) }
                                        }
                                        Box(
                                            modifier = Modifier
                                                .size(34.dp)
                                                .recoilClickable(RecoilKind.Button, CircleShape) { onDeleteKey(entry.id) },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                painter = painterResource(R.drawable.mc_ic_trash),
                                                contentDescription = "Delete",
                                                tint = c.onSurfaceVariant,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModelPickerSubpage(
    state: MyCollectionUiState,
    onBack: () -> Unit,
    onSelectModel: (String) -> Unit,
    onSetThinkingLevel: (modelId: String, level: ThinkingLevel) -> Unit,
    onRefreshModels: () -> Unit,
    onCustomModelClick: () -> Unit,
) {
    val c = OneUi.colors
    val catalogById = remember { CollectionPreferences.MODEL_CATALOG.associateBy { it.id } }
    val groups = remember(state.availableModels) {
        val grouped = LinkedHashMap<String, MutableList<GeminiModelOption>>()
        CollectionPreferences.MODEL_CATALOG.forEach { opt ->
            grouped.getOrPut(opt.group) { mutableListOf() }.add(opt)
        }
        val extra = state.availableModels.filter { it !in catalogById }
        if (extra.isNotEmpty()) {
            grouped["More"] = extra.map { id ->
                GeminiModelOption(
                    id = id,
                    displayName = id,
                    group = "More",
                    supportsThinking = !id.startsWith("gemma-", ignoreCase = true),
                    supportsXHigh = id.contains("helium", ignoreCase = true) ||
                        id.contains("neon", ignoreCase = true) ||
                        id.contains("carbon", ignoreCase = true),
                )
            }.toMutableList()
        }
        grouped.toList()
    }

    SettingsScaffold(
        title = "Model",
        onBack = onBack,
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (state.isLoadingModels) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    OneUiTextButton("Refresh", onClick = onRefreshModels)
                }
                OneUiTextButton("Custom", onClick = onCustomModelClick)
            }
        },
    ) {
        groups.forEach { (groupName, options) ->
            item(key = "grp-$groupName") {
                Column(Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
                    OneUiSectionLabel(groupName)
                    OneUiCardGroup {
                        options.forEachIndexed { idx, opt ->
                            val selected = state.geminiModel == opt.id
                            val level = state.thinkingLevels[opt.id] ?: opt.defaultThinking
                            val levels = if (opt.supportsXHigh) {
                                ThinkingLevel.entries
                            } else {
                                ThinkingLevel.entries.filter { it != ThinkingLevel.XHIGH }
                            }

                            Column(Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .recoilClickable(RecoilKind.List, androidx.compose.ui.graphics.RectangleShape) {
                                            onSelectModel(opt.id)
                                        }
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    // Clean One UI radio indicator
                                    Box(
                                        modifier = Modifier
                                            .size(20.dp)
                                            .clip(CircleShape)
                                            .border(
                                                width = if (selected) 6.dp else 1.8.dp,
                                                color = if (selected) c.accent else c.onSurfaceTertiary,
                                                shape = CircleShape,
                                            ),
                                    )
                                    Spacer(Modifier.width(14.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = opt.displayName,
                                            style = OneUi.type.listPrimary.copy(
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                            ),
                                            color = c.onSurface,
                                        )
                                        Text(
                                            text = opt.id,
                                            style = OneUi.type.caption,
                                            color = c.onSurfaceVariant,
                                        )
                                    }
                                    if (opt.supportsThinking) {
                                        Text(
                                            text = level.label,
                                            style = OneUi.type.caption.copy(fontWeight = FontWeight.Medium),
                                            color = if (selected) c.accent else c.onSurfaceVariant,
                                        )
                                    }
                                }

                                // Per-model Thinking level selector shown inline when selected
                                if (selected && opt.supportsThinking) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 50.dp, end = 16.dp, bottom = 14.dp),
                                    ) {
                                        Text(
                                            text = "Thinking",
                                            style = OneUi.type.caption,
                                            color = c.onSurfaceVariant,
                                        )
                                        Spacer(Modifier.height(6.dp))
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            levels.forEach { lvl ->
                                                OneUiChip(
                                                    text = lvl.label,
                                                    selected = level == lvl,
                                                    onClick = { onSetThinkingLevel(opt.id, lvl) },
                                                )
                                            }
                                        }
                                    }
                                }

                                if (idx < options.lastIndex) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(start = 50.dp, end = 16.dp),
                                        thickness = 0.5.dp,
                                        color = c.divider,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
