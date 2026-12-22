package com.nessuno6.mycollection.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.nessuno6.mycollection.BuildConfig
import com.nessuno6.mycollection.R
import com.nessuno6.mycollection.data.SiConnectionStatus
import com.nessuno6.mycollection.oneui.OneUi
import com.nessuno6.mycollection.oneui.OneUiBottomEdgeVeil
import com.nessuno6.mycollection.oneui.OneUiCapsuleButton
import com.nessuno6.mycollection.oneui.OneUiCardGroup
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

private enum class SettingsSheet {
    NONE,
    API_KEYS,
    ADD_KEY,
    MODEL_PICKER,
    CUSTOM_MODEL,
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
    onRefreshModels: () -> Unit,
    onRequestSiPermission: () -> Unit,
    onOpenSystemIntelligence: () -> Unit,
    onSetIncludeSiInAskAi: (Boolean) -> Unit,
    onSetScreenPrivacyInPrivateVault: (Boolean) -> Unit,
    onCheckUpdates: () -> Unit,
    onDownloadUpdate: () -> Unit,
) {
    val c = OneUi.colors
    val hazeState = remember { HazeState() }
    val listState = rememberLazyListState()
    var activeSheet by rememberSaveable { mutableStateOf(SettingsSheet.NONE) }

    // Predictive / system back gesture returns to main page (or closes open sheet first)
    BackHandler(enabled = true) {
        if (activeSheet != SettingsSheet.NONE) {
            activeSheet = when (activeSheet) {
                SettingsSheet.ADD_KEY -> SettingsSheet.API_KEYS
                SettingsSheet.CUSTOM_MODEL -> SettingsSheet.MODEL_PICKER
                else -> SettingsSheet.NONE
            }
        } else {
            onBack()
        }
    }

    val activeKeyCount = state.geminiKeys.count { it.enabled }
    val keysValue = when {
        state.geminiKeys.isEmpty() -> "None"
        activeKeyCount == 1 -> "1 active"
        else -> "$activeKeyCount active"
    }

    val (siValue, siAction) = when (state.siStatus) {
        SiConnectionStatus.CONNECTED -> "Connected" to onOpenSystemIntelligence
        SiConnectionStatus.PERMISSION_REQUIRED -> "Allow" to onRequestSiPermission
        SiConnectionStatus.LOCKED_IN_SI -> "Locked" to onOpenSystemIntelligence
        SiConnectionStatus.NOT_INSTALLED -> "Not installed" to onOpenSystemIntelligence
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(c.background),
    ) {
        val useHero = maxHeight >= 480.dp && maxWidth < 840.dp
        val heroHeight = if (useHero) maxHeight * 0.26f else 0.dp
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
                bottom = navBottom + 32.dp,
            ),
        ) {
            if (useHero) {
                item(key = "settings-hero") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(heroHeight),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "Settings",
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

            item(key = "sec-ai") {
                Column(Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
                    OneUiSectionLabel("AI")
                    OneUiCardGroup {
                        OneUiListRow(
                            title = "Gemini API keys",
                            value = keysValue,
                            showDivider = true,
                            onClick = { activeSheet = SettingsSheet.API_KEYS },
                        )
                        OneUiListRow(
                            title = "Model",
                            value = state.geminiModel,
                            showDivider = false,
                            onClick = { activeSheet = SettingsSheet.MODEL_PICKER },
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

        OneUiTopEdgeVeil(hazeState, Modifier.align(Alignment.TopCenter))
        OneUiBottomEdgeVeil(hazeState, Modifier.align(Alignment.BottomCenter))

        // Floating glass back button + collapsed toolbar title
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(start = 12.dp, top = OneUiDimens.TopPillTopOffset),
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
                    text = "Settings",
                    style = OneUi.type.toolbarTitle,
                    color = c.onSurface,
                    modifier = Modifier.graphicsLayer { alpha = titleAlpha },
                )
            }
        }
    }

    // ─── Drill-down Modal Sheets ─────────────────────────────────────────────────

    when (activeSheet) {
        SettingsSheet.NONE -> Unit

        SettingsSheet.API_KEYS -> {
            OneUiModalPanel(
                onDismiss = { activeSheet = SettingsSheet.NONE },
                title = "Gemini API keys",
            ) {
                Column(
                    modifier = Modifier
                        .heightIn(max = 320.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    if (state.geminiKeys.isEmpty()) {
                        Text("No keys added", style = OneUi.type.body, color = c.onSurfaceVariant)
                    } else {
                        OneUiCardGroup {
                            state.geminiKeys.forEachIndexed { idx, entry ->
                                val summaryText = when {
                                    state.testingKeyId == entry.id -> "Checking…"
                                    entry.lastError.isNotBlank() -> entry.lastError
                                    else -> entry.maskedKey()
                                }
                                OneUiListRow(
                                    title = entry.label,
                                    value = if (entry.enabled && entry.lastError.isBlank()) "Active" else null,
                                    summary = summaryText,
                                    showDivider = idx < state.geminiKeys.lastIndex,
                                    onClick = { onToggleGeminiKey(entry.id, !entry.enabled) },
                                    trailing = {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            if (state.testingKeyId == entry.id) {
                                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                            } else {
                                                OneUiTextButton("Test") { onTestGeminiKey(entry.id) }
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .size(34.dp)
                                                    .recoilClickable(RecoilKind.Button, CircleShape) { onDeleteGeminiKey(entry.id) },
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
                Spacer(Modifier.height(16.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    BrandGradientCapsuleButton(
                        text = "Add key",
                        onClick = { activeSheet = SettingsSheet.ADD_KEY },
                    )
                }
            }
        }

        SettingsSheet.ADD_KEY -> {
            var label by rememberSaveable { mutableStateOf("") }
            var apiKey by rememberSaveable { mutableStateOf("") }
            OneUiModalPanel(
                onDismiss = { activeSheet = SettingsSheet.API_KEYS },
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
                    OneUiCapsuleButton("Back") { activeSheet = SettingsSheet.API_KEYS }
                    Spacer(Modifier.width(10.dp))
                    BrandGradientCapsuleButton(
                        text = "Save",
                        enabled = apiKey.trim().length >= 16,
                        onClick = {
                            onAddGeminiKey(label, apiKey)
                            activeSheet = SettingsSheet.API_KEYS
                        },
                    )
                }
            }
        }

        SettingsSheet.MODEL_PICKER -> {
            OneUiModalPanel(
                onDismiss = { activeSheet = SettingsSheet.NONE },
                title = "Model",
            ) {
                Column(
                    modifier = Modifier
                        .heightIn(max = 320.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    OneUiCardGroup {
                        state.availableModels.forEachIndexed { idx, modelId ->
                            val selected = state.geminiModel == modelId
                            OneUiListRow(
                                title = modelId,
                                value = if (selected) "Selected" else null,
                                showDivider = idx < state.availableModels.lastIndex,
                                onClick = {
                                    onSetGeminiModel(modelId)
                                    activeSheet = SettingsSheet.NONE
                                },
                            )
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (state.isLoadingModels) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        OneUiTextButton("Refresh list", onClick = onRefreshModels)
                    }
                    OneUiCapsuleButton("Custom") { activeSheet = SettingsSheet.CUSTOM_MODEL }
                }
            }
        }

        SettingsSheet.CUSTOM_MODEL -> {
            var customModel by rememberSaveable { mutableStateOf(state.geminiModel) }
            OneUiModalPanel(
                onDismiss = { activeSheet = SettingsSheet.MODEL_PICKER },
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
                    OneUiCapsuleButton("Back") { activeSheet = SettingsSheet.MODEL_PICKER }
                    Spacer(Modifier.width(10.dp))
                    BrandGradientCapsuleButton(
                        text = "Apply",
                        enabled = customModel.isNotBlank(),
                        onClick = {
                            onSetGeminiModel(customModel)
                            activeSheet = SettingsSheet.NONE
                        },
                    )
                }
            }
        }
    }
}
