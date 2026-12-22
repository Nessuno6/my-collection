package com.nessuno6.mycollection.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.nessuno6.mycollection.BuildConfig
import com.nessuno6.mycollection.R
import com.nessuno6.mycollection.data.CollectionPreferences
import com.nessuno6.mycollection.data.SiConnectionStatus
import com.nessuno6.mycollection.oneui.OneUi
import com.nessuno6.mycollection.oneui.OneUiCapsuleButton
import com.nessuno6.mycollection.oneui.OneUiCardGroup
import com.nessuno6.mycollection.oneui.OneUiChip
import com.nessuno6.mycollection.oneui.OneUiDimens
import com.nessuno6.mycollection.oneui.OneUiListRow
import com.nessuno6.mycollection.oneui.OneUiSectionLabel
import com.nessuno6.mycollection.oneui.OneUiShapes
import com.nessuno6.mycollection.oneui.OneUiTextButton
import com.nessuno6.mycollection.oneui.RecoilKind
import com.nessuno6.mycollection.oneui.recoilClickable

@Composable
fun SettingsScreen(
    state: MyCollectionUiState,
    onBack: () -> Unit,
    onAddGeminiKey: (label: String, apiKey: String) -> Unit,
    onToggleGeminiKey: (id: String, enabled: Boolean) -> Unit,
    onTestGeminiKey: (id: String) -> Unit,
    onDeleteGeminiKey: (id: String) -> Unit,
    onSetGeminiModel: (String) -> Unit,
    onSetDeepGeminiModel: (String) -> Unit,
    onRefreshModels: () -> Unit,
    onRequestSiPermission: () -> Unit,
    onOpenSystemIntelligence: () -> Unit,
    onSyncSiNow: () -> Unit,
    onSetAutoAnalyze: (Boolean) -> Unit,
    onSetIncludeSiInAskAi: (Boolean) -> Unit,
    onSetAutoSyncSiScreenshots: (Boolean) -> Unit,
    onSetScreenPrivacyInPrivateVault: (Boolean) -> Unit,
    onCheckUpdates: () -> Unit,
    onDownloadUpdate: () -> Unit,
) {
    val c = OneUi.colors
    var showAddKeyModal by rememberSaveable { mutableStateOf(false) }
    var customModelTarget by rememberSaveable { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.background),
    ) {
        OneUiSubpageHeader(
            title = "Settings",
            onBack = onBack,
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = OneUiDimens.PageMargin, vertical = 4.dp),
        ) {
            // ─── Gemini API Keys ────────────────────────────────────────────────
            item { OneUiSectionLabel("Gemini") }
            item {
                OneUiCardGroup {
                    if (state.geminiKeys.isEmpty()) {
                        OneUiListRow(
                            title = "API keys",
                            summary = "None added",
                            leadingIcon = painterResource(R.drawable.mc_ic_key),
                            showDivider = true,
                            onClick = { showAddKeyModal = true },
                        )
                    } else {
                        state.geminiKeys.forEach { entry ->
                            val statusText = when {
                                state.testingKeyId == entry.id -> "Checking…"
                                entry.lastError.isNotBlank() -> entry.lastError
                                else -> entry.maskedKey()
                            }
                            OneUiListRow(
                                title = entry.label,
                                value = if (entry.enabled && entry.lastError.isBlank()) "Active" else null,
                                summary = statusText,
                                leadingIcon = painterResource(R.drawable.mc_ic_key),
                                showDivider = true,
                                onClick = { onToggleGeminiKey(entry.id, !entry.enabled) },
                                trailing = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (state.testingKeyId == entry.id) {
                                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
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
                                                contentDescription = "Delete key",
                                                tint = c.onSurfaceVariant,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                },
                            )
                        }
                    }

                    OneUiListRow(
                        title = "Add API key",
                        leadingIcon = painterResource(R.drawable.mc_ic_add),
                        showDivider = true,
                        onClick = { showAddKeyModal = true },
                    )

                    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Fast model",
                                style = OneUi.type.listSecondary,
                                color = c.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            if (state.isLoadingModels) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            } else {
                                OneUiTextButton("Refresh", onClick = onRefreshModels)
                            }
                            OneUiTextButton("Custom") { customModelTarget = "fast" }
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            state.availableModels.forEach { preset ->
                                OneUiChip(
                                    text = preset,
                                    selected = state.geminiModel == preset,
                                    onClick = { onSetGeminiModel(preset) },
                                )
                            }
                        }

                        Spacer(Modifier.height(14.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Deep model",
                                style = OneUi.type.listSecondary,
                                color = c.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            OneUiTextButton("Custom") { customModelTarget = "deep" }
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            state.availableModels.forEach { preset ->
                                OneUiChip(
                                    text = preset,
                                    selected = state.deepGeminiModel == preset,
                                    onClick = { onSetDeepGeminiModel(preset) },
                                )
                            }
                        }
                    }
                }
            }

            // ─── System Intelligence Integration ────────────────────────────────
            item { OneUiSectionLabel("System Intelligence") }
            item {
                val (siTitle, siSummary, siActionLabel, siAction) = when (state.siStatus) {
                    SiConnectionStatus.CONNECTED -> Quad(
                        "Connected",
                        "${state.siStats?.totalItems ?: 0} items",
                        if (state.isSyncingSi) "Syncing…" else "Sync",
                        onSyncSiNow,
                    )
                    SiConnectionStatus.PERMISSION_REQUIRED -> Quad(
                        "Permission needed",
                        "Access indexed files",
                        "Allow",
                        onRequestSiPermission,
                    )
                    SiConnectionStatus.LOCKED_IN_SI -> Quad(
                        "Locked",
                        "Allow in System Intelligence",
                        "Open",
                        onOpenSystemIntelligence,
                    )
                    SiConnectionStatus.NOT_INSTALLED -> Quad(
                        "Not installed",
                        null,
                        "Retry",
                        onSyncSiNow,
                    )
                }

                OneUiCardGroup {
                    OneUiListRow(
                        title = siTitle,
                        value = if (state.siStatus == SiConnectionStatus.CONNECTED) "Active" else null,
                        summary = siSummary,
                        leadingIcon = painterResource(R.drawable.oui_ic_category_utilities),
                        showDivider = true,
                        trailing = {
                            OneUiTextButton(siActionLabel, onClick = siAction)
                        },
                        onClick = siAction,
                    )
                    OneUiSwitchRow(
                        title = "Include in Ask AI",
                        checked = state.includeSiInAskAi,
                        onCheckedChange = onSetIncludeSiInAskAi,
                        showDivider = true,
                    )
                    OneUiSwitchRow(
                        title = "Auto-sync screenshots",
                        summary = if (state.lastSiSyncMs > 0L) "Synced ${formatRelativeTime(state.lastSiSyncMs)}" else null,
                        checked = state.autoSyncSiScreenshots,
                        onCheckedChange = onSetAutoSyncSiScreenshots,
                        showDivider = false,
                    )
                }
            }

            // ─── Capture & Privacy ──────────────────────────────────────────────
            item { OneUiSectionLabel("General") }
            item {
                OneUiCardGroup {
                    OneUiSwitchRow(
                        title = "Auto-analyze captures",
                        checked = state.autoAnalyzeOnCapture,
                        onCheckedChange = onSetAutoAnalyze,
                        leadingIcon = painterResource(R.drawable.oui_tw_ic_ai_assistant),
                        showDivider = true,
                    )
                    OneUiSwitchRow(
                        title = "Block screenshots in Private",
                        checked = state.screenPrivacyInPrivateVault,
                        onCheckedChange = onSetScreenPrivacyInPrivateVault,
                        leadingIcon = painterResource(R.drawable.oui_ic_category_security_privacy),
                        showDivider = false,
                    )
                }
            }

            // ─── In-App GitHub Auto-Updates ─────────────────────────────────────
            item { OneUiSectionLabel("About") }
            item {
                OneUiCardGroup {
                    OneUiListRow(
                        title = "Version ${BuildConfig.VERSION_NAME}",
                        value = if (state.updateInfo?.hasUpdate == true) "Update ${state.updateInfo.latestVersion} available" else null,
                        summary = if (state.lastUpdateCheckMs > 0L) "Checked ${formatRelativeTime(state.lastUpdateCheckMs)}" else null,
                        leadingIcon = painterResource(R.drawable.oui_ic_info),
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
                            Text(update.releaseNotes, style = OneUi.type.listSecondary, color = c.onSurfaceVariant)
                            Spacer(Modifier.height(12.dp))
                            if (state.isDownloadingUpdate) {
                                LinearProgressIndicator(
                                    progress = { state.updateDownloadProgress },
                                    modifier = Modifier.fillMaxWidth().clip(CircleShape),
                                    color = c.accent,
                                )
                            } else if (update.apkDownloadUrl != null) {
                                BrandGradientCapsuleButton(
                                    text = "Update to ${update.latestVersion}",
                                    icon = painterResource(R.drawable.mc_ic_download),
                                    onClick = onDownloadUpdate,
                                )
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.navigationBarsPadding().height(28.dp)) }
        }
    }

    if (showAddKeyModal) {
        var label by rememberSaveable { mutableStateOf("") }
        var apiKey by rememberSaveable { mutableStateOf("") }
        OneUiModalPanel(
            onDismiss = { showAddKeyModal = false },
            title = "Add API Key",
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

    customModelTarget?.let { target ->
        val currentVal = if (target == "deep") state.deepGeminiModel else state.geminiModel
        var customModel by rememberSaveable(target) { mutableStateOf(currentVal) }
        OneUiModalPanel(
            onDismiss = { customModelTarget = null },
            title = if (target == "deep") "Deep model" else "Fast model",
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
                OneUiCapsuleButton("Cancel") { customModelTarget = null }
                Spacer(Modifier.width(10.dp))
                BrandGradientCapsuleButton(
                    text = "Apply",
                    enabled = customModel.isNotBlank(),
                    onClick = {
                        if (target == "deep") onSetDeepGeminiModel(customModel) else onSetGeminiModel(customModel)
                        customModelTarget = null
                    },
                )
            }
        }
    }
}

private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)
