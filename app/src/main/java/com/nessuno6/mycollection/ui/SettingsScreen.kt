package com.nessuno6.mycollection.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.nessuno6.mycollection.BuildConfig
import com.nessuno6.mycollection.R
import com.nessuno6.mycollection.data.AiPrivacyMode
import com.nessuno6.mycollection.data.CollectionPreferences
import com.nessuno6.mycollection.data.SiConnectionStatus
import com.nessuno6.mycollection.data.ThinkingLevel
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

/**
 * Main Settings sections rendered directly inside the Settings bottom-bar tab so
 * users can switch smoothly via the floating bottom navigation capsule.
 */
fun LazyListScope.settingsTabContent(
    state: MyCollectionUiState,
    onOpenKeys: () -> Unit,
    onOpenModels: () -> Unit,
    onOpenAiPrivacy: () -> Unit,
    onRequestSiPermission: () -> Unit,
    onOpenSystemIntelligence: () -> Unit,
    onSetIncludeSiInAskAi: (Boolean) -> Unit,
    onSetScreenPrivacyInPrivateVault: (Boolean) -> Unit,
    onCheckUpdates: () -> Unit,
    onDownloadUpdate: () -> Unit,
) {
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
        "$activeModelDisplay · ${activeThinking.label}"
    } else {
        activeModelDisplay
    }

    val (siValue, siAction) = when (state.siStatus) {
        SiConnectionStatus.CONNECTED -> "Connected" to onOpenSystemIntelligence
        SiConnectionStatus.PERMISSION_REQUIRED -> "Allow" to onRequestSiPermission
        SiConnectionStatus.LOCKED_IN_SI -> "Locked" to onOpenSystemIntelligence
        SiConnectionStatus.NOT_INSTALLED -> "Not installed" to onOpenSystemIntelligence
    }

    item(key = "sec-ai") {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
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
                        showDivider = true,
                        onClick = onOpenModels,
                    )
                    OneUiListRow(
                        title = "AI privacy & API scope",
                        value = state.aiPrivacyMode.label,
                        summary = if (!state.allowCalendarInCloud) "Calendar stays strictly on-device" else "Scoped calendar matching active",
                        showDivider = false,
                        onClick = onOpenAiPrivacy,
                    )
                }
            }
        }
    }

    item(key = "sec-si") {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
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
    }

    item(key = "sec-privacy") {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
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
    }

    item(key = "sec-about") {
        val c = OneUi.colors
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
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
private fun SettingsSubpageScaffold(
    title: String,
    onBack: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
    content: LazyListScope.() -> Unit,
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
fun ApiKeysScreen(
    state: MyCollectionUiState,
    onBack: () -> Unit,
    onAddGeminiKey: (label: String, apiKey: String) -> Unit,
    onToggleGeminiKey: (id: String, enabled: Boolean) -> Unit,
    onTestGeminiKey: (id: String) -> Unit,
    onDeleteGeminiKey: (id: String) -> Unit,
) {
    val c = OneUi.colors
    var showAddKeyModal by rememberSaveable { mutableStateOf(false) }

    BackHandler(enabled = true) {
        if (showAddKeyModal) showAddKeyModal = false else onBack()
    }

    SettingsSubpageScaffold(
        title = "API keys",
        onBack = onBack,
        trailing = {
            OneUiTextButton("Add") { showAddKeyModal = true }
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
                            onClick = { showAddKeyModal = true },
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
        }
    }

    if (showAddKeyModal) {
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
}

@Composable
fun AiPrivacyScreen(
    state: MyCollectionUiState,
    onBack: () -> Unit,
    onSetPrivacyMode: (AiPrivacyMode) -> Unit,
    onSetAllowCollectionInCloud: (Boolean) -> Unit,
    onSetAllowCalendarInCloud: (Boolean) -> Unit,
    onSetAllowNotifContactsInCloud: (Boolean) -> Unit,
    onSetAllowPhotosFilesInCloud: (Boolean) -> Unit,
    onSetRedactPii: (Boolean) -> Unit,
    onSetConfirmBeforeSend: (Boolean) -> Unit,
) {
    val c = OneUi.colors

    BackHandler(enabled = true) { onBack() }

    SettingsSubpageScaffold(
        title = "AI privacy",
        onBack = onBack,
    ) {
        item(key = "sec-privacy-mode") {
            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
                OneUiSectionLabel("Assistant mode")
                OneUiCardGroup {
                    AiPrivacyMode.entries.forEachIndexed { idx, mode ->
                        val selected = state.aiPrivacyMode == mode
                        Column(Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .recoilClickable(RecoilKind.List, RectangleShape) { onSetPrivacyMode(mode) }
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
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
                                        text = mode.label,
                                        style = OneUi.type.listPrimary.copy(
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        ),
                                        color = c.onSurface,
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = mode.summary,
                                        style = OneUi.type.listSecondary,
                                        color = c.onSurfaceVariant,
                                    )
                                }
                            }
                            if (idx < AiPrivacyMode.entries.lastIndex) {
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

        if (state.aiPrivacyMode != AiPrivacyMode.ON_DEVICE_ONLY) {
            item(key = "sec-api-scope") {
                Column(Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
                    OneUiSectionLabel("Allowed for Gemini API key")
                    OneUiCardGroup {
                        OneUiSwitchRow(
                            title = "My Collection items",
                            summary = "Only matched notes, links & screenshots — never unrelated recent items",
                            checked = state.allowCollectionItemsInCloud,
                            onCheckedChange = onSetAllowCollectionInCloud,
                            showDivider = true,
                        )
                        OneUiSwitchRow(
                            title = "Calendar events",
                            summary = "Keep off so event questions stay 100% on-device and never scan your whole calendar",
                            checked = state.allowCalendarInCloud,
                            onCheckedChange = onSetAllowCalendarInCloud,
                            showDivider = true,
                        )
                        OneUiSwitchRow(
                            title = "Notifications & contacts",
                            summary = "Keep off so device messages and contacts never leave your phone",
                            checked = state.allowNotificationsContactsInCloud,
                            onCheckedChange = onSetAllowNotifContactsInCloud,
                            showDivider = true,
                        )
                        OneUiSwitchRow(
                            title = "Device photos & files",
                            summary = "Allow matched System Intelligence photo and file snippets",
                            checked = state.allowPhotosFilesInCloud,
                            onCheckedChange = onSetAllowPhotosFilesInCloud,
                            showDivider = false,
                        )
                    }
                }
            }

            item(key = "sec-cloud-safeguards") {
                Column(Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
                    OneUiSectionLabel("Cloud safeguards")
                    OneUiCardGroup {
                        OneUiSwitchRow(
                            title = "Redact personal details",
                            summary = "Masks emails, phone numbers, long IDs, and local paths before sending to Gemini",
                            checked = state.redactPiiBeforeCloud,
                            onCheckedChange = onSetRedactPii,
                            showDivider = true,
                        )
                        OneUiSwitchRow(
                            title = "Ask before sending items",
                            summary = "Preview and toggle exact matched items before calling your API key",
                            checked = state.confirmBeforeCloudSend,
                            onCheckedChange = onSetConfirmBeforeSend,
                            showDivider = false,
                        )
                    }
                }
            }
        }

        item(key = "sec-privacy-guarantee") {
            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
                OneUiSectionLabel("How event lookups work")
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(OneUiShapes.Card)
                        .background(c.surface)
                        .padding(16.dp),
                ) {
                    Text(
                        text = "Narrow on-device scoping",
                        style = OneUi.type.body.copy(fontWeight = FontWeight.SemiBold),
                        color = c.onSurface,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "When you ask about an event, My Collection extracts your date window and keywords locally first and only inspects matching events (up to 5) — never your entire calendar. Private on-device answers are also excluded from future cloud chat history.",
                        style = OneUi.type.listSecondary,
                        color = c.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
