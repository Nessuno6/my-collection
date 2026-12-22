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
    var showCustomModelModal by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.background),
    ) {
        OneUiSubpageHeader(
            title = "Settings",
            subtitle = "My Collection • Gemini AI & System Intelligence",
            onBack = onBack,
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = OneUiDimens.PageMargin, vertical = 4.dp),
        ) {
            // ─── Gemini API Keys ────────────────────────────────────────────────
            item { OneUiSectionLabel("Gemini API Keys (AES-256 Encrypted)") }
            item {
                OneUiCardGroup {
                    if (state.geminiKeys.isEmpty()) {
                        OneUiListRow(
                            title = "No Gemini API keys added",
                            summary = "Add one or more Gemini API keys from Google AI Studio. Multiple keys rotate automatically if one hits quota.",
                            leadingIcon = painterResource(R.drawable.mc_ic_key),
                            leadingCircleColor = MyCollectionBrand.Purple,
                            showDivider = true,
                            onClick = { showAddKeyModal = true },
                        )
                    } else {
                        state.geminiKeys.forEach { entry ->
                            val statusText = when {
                                state.testingKeyId == entry.id -> "Testing connection…"
                                entry.lastError.isNotBlank() -> "Error: ${entry.lastError}"
                                entry.lastUsedMs > 0L -> "${entry.maskedKey()} • Verified ${formatRelativeTime(entry.lastUsedMs)}"
                                else -> entry.maskedKey()
                            }
                            OneUiListRow(
                                title = entry.label,
                                value = if (entry.enabled && entry.lastError.isBlank()) "Active" else null,
                                summary = statusText,
                                leadingIcon = painterResource(R.drawable.mc_ic_key),
                                leadingCircleColor = if (entry.enabled) MyCollectionBrand.Purple else c.onSurfaceTertiary,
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
                                                tint = c.negative,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                },
                            )
                        }
                    }

                    OneUiListRow(
                        title = "Add Gemini API key",
                        summary = "Supports multi-key failover rotation",
                        leadingIcon = painterResource(R.drawable.mc_ic_add),
                        leadingCircleColor = MyCollectionBrand.Pink,
                        showDivider = true,
                        onClick = { showAddKeyModal = true },
                    )

                    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Gemini model: ${state.geminiModel}",
                                style = OneUi.type.listSecondary,
                                color = c.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            OneUiTextButton("Custom") { showCustomModelModal = true }
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            CollectionPreferences.PRESET_MODELS.forEach { preset ->
                                OneUiChip(
                                    text = preset,
                                    selected = state.geminiModel == preset,
                                    onClick = { onSetGeminiModel(preset) },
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
                        "Connected to System Intelligence",
                        "${state.siStats?.totalItems ?: 0} indexed items • ${state.siStats?.embeddedItems ?: 0} NPU embeddings",
                        if (state.isSyncingSi) "Syncing…" else "Sync now",
                        onSyncSiNow,
                    )
                    SiConnectionStatus.PERMISSION_REQUIRED -> Quad(
                        "Permission required",
                        "Grant 'Access indexed files' to connect My Collection to System Intelligence.",
                        "Grant",
                        onRequestSiPermission,
                    )
                    SiConnectionStatus.LOCKED_IN_SI -> Quad(
                        "Approval needed in System Intelligence",
                        "Open System Intelligence > Privacy & Connected Apps, disable Global Lock, and allow My Collection.",
                        "Open app",
                        onOpenSystemIntelligence,
                    )
                    SiConnectionStatus.NOT_INSTALLED -> Quad(
                        "System Intelligence not installed",
                        "Install your System Intelligence app for NPU on-device indexing and screenshot sync.",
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
                        leadingCircleColor = if (state.siStatus == SiConnectionStatus.CONNECTED) c.positive else c.warning,
                        showDivider = true,
                        trailing = {
                            OneUiTextButton(siActionLabel, onClick = siAction)
                        },
                        onClick = siAction,
                    )
                    OneUiSwitchRow(
                        title = "Include System Intelligence in Ask AI",
                        summary = "Search your on-device photos, docs, notifications, and calendar alongside My Collection",
                        checked = state.includeSiInAskAi,
                        onCheckedChange = onSetIncludeSiInAskAi,
                        showDivider = true,
                    )
                    OneUiSwitchRow(
                        title = "Auto-sync screenshots",
                        summary = if (state.lastSiSyncMs > 0L) "Last synced ${formatRelativeTime(state.lastSiSyncMs)}" else "Automatically pull new screenshots from System Intelligence",
                        checked = state.autoSyncSiScreenshots,
                        onCheckedChange = onSetAutoSyncSiScreenshots,
                        showDivider = false,
                    )
                }
            }

            // ─── Capture & Privacy ──────────────────────────────────────────────
            item { OneUiSectionLabel("Capture & Privacy") }
            item {
                OneUiCardGroup {
                    OneUiSwitchRow(
                        title = "Auto-analyze new captures",
                        summary = "Automatically generate titles, summaries, tags, and contextual actions with Gemini",
                        checked = state.autoAnalyzeOnCapture,
                        onCheckedChange = onSetAutoAnalyze,
                        leadingIcon = painterResource(R.drawable.oui_tw_ic_ai_assistant),
                        leadingCircleColor = MyCollectionBrand.Orange,
                        showDivider = true,
                    )
                    OneUiSwitchRow(
                        title = "Block screenshots in Private Collection",
                        summary = "Applies FLAG_SECURE whenever Private Collection is open",
                        checked = state.screenPrivacyInPrivateVault,
                        onCheckedChange = onSetScreenPrivacyInPrivateVault,
                        leadingIcon = painterResource(R.drawable.oui_ic_category_security_privacy),
                        leadingCircleColor = MyCollectionBrand.Pink,
                        showDivider = true,
                    )
                    OneUiListRow(
                        title = "Capture shortcuts",
                        summary = "Share from any app -> Save to My Collection • Add the Quick Settings tile • Long-press the app icon for Voice Memo, Quick Note, or Private Collection.",
                        leadingIcon = painterResource(R.drawable.oui_ic_category_capture),
                        leadingCircleColor = c.accent,
                        showDivider = false,
                    )
                }
            }

            // ─── In-App GitHub Auto-Updates ─────────────────────────────────────
            item { OneUiSectionLabel("About & Auto-Updates") }
            item {
                OneUiCardGroup {
                    OneUiListRow(
                        title = "My Collection v${BuildConfig.VERSION_NAME}",
                        value = if (state.updateInfo?.hasUpdate == true) "Update ${state.updateInfo.latestVersion} available" else "Checks GitHub every 24 hours",
                        summary = "Last checked: ${formatRelativeTime(state.lastUpdateCheckMs)} • github.com/${BuildConfig.GITHUB_OWNER}/${BuildConfig.GITHUB_REPO}",
                        leadingIcon = painterResource(R.drawable.oui_ic_info),
                        leadingCircleColor = c.accent,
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
                            Text(
                                text = "Release notes (${update.latestVersion})",
                                style = OneUi.type.sectionLabel,
                                color = c.onSurface,
                            )
                            Spacer(Modifier.height(4.dp))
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
                                    text = "Download & Install v${update.latestVersion}",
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
            title = "Add Gemini API Key",
            subtitle = "Stored locally with Android Keystore AES-256-GCM encryption",
        ) {
            OutlinedTextField(
                value = label,
                onValueChange = { label = it },
                label = { Text("Label (e.g. Primary Key, Backup Key)") },
                singleLine = true,
                shape = OneUiShapes.TileSmall,
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.divider),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = apiKey,
                onValueChange = { apiKey = it },
                label = { Text("Gemini API Key (AIza...)") },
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
                    text = "Save & Verify",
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
        var customModel by rememberSaveable { mutableStateOf(state.geminiModel) }
        OneUiModalPanel(
            onDismiss = { showCustomModelModal = false },
            title = "Custom Gemini Model ID",
            subtitle = "Enter any Gemini API model identifier",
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

private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)
