package com.nessuno6.mycollection.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.nessuno6.mycollection.BuildConfig
import com.nessuno6.mycollection.data.CaptureAnalysisMode
import com.nessuno6.mycollection.data.SiConnectionStatus
import com.nessuno6.mycollection.oneui.OneUi
import com.nessuno6.mycollection.oneui.OneUiCardGroup
import com.nessuno6.mycollection.oneui.OneUiChip
import com.nessuno6.mycollection.oneui.OneUiListRow
import com.nessuno6.mycollection.oneui.OneUiSectionLabel
import com.nessuno6.mycollection.oneui.OneUiTextButton

/**
 * Main Settings sections rendered directly inside the Settings bottom-bar tab.
 * All AI API keys, cloud/on-device models, and AI privacy controls are managed centrally
 * inside System Intelligence so everything AI-related lives in one place.
 */
fun LazyListScope.settingsTabContent(
    state: MyCollectionUiState,
    onRequestSiPermission: () -> Unit,
    onOpenSystemIntelligence: () -> Unit,
    onOpenSiAiSettings: (section: String) -> Unit,
    onSetCaptureAnalysisMode: (CaptureAnalysisMode) -> Unit,
    onSetIncludeSiInAskAi: (Boolean) -> Unit,
    onSetScreenPrivacyInPrivateVault: (Boolean) -> Unit,
    onSyncCollectionNow: () -> Unit,
    onCheckUpdates: () -> Unit,
    onDownloadUpdate: () -> Unit,
) {
    val siCfg = state.siAiConfig
    val (siValue, siAction) = when (state.siStatus) {
        SiConnectionStatus.CONNECTED -> "Connected" to onOpenSystemIntelligence
        SiConnectionStatus.PERMISSION_REQUIRED -> "Allow" to onRequestSiPermission
        SiConnectionStatus.LOCKED_IN_SI -> "Locked" to onOpenSystemIntelligence
        SiConnectionStatus.NOT_INSTALLED -> "Not installed" to onOpenSystemIntelligence
    }

    val keysValue = when {
        state.siStatus != SiConnectionStatus.CONNECTED -> "Manage in System Intelligence"
        siCfg == null || siCfg.activeKeyCount == 0 -> "Add in System Intelligence"
        siCfg.activeKeyCount == 1 -> "1 active"
        else -> "${siCfg.activeKeyCount} active"
    }

    val cloudModelValue = if (state.siStatus == SiConnectionStatus.CONNECTED && siCfg != null) {
        siCfg.modelSummary()
    } else {
        "Manage in System Intelligence"
    }

    val onDeviceValue = if (state.siLocalLlmReady && state.siLocalLlmName.isNotBlank()) {
        state.siLocalLlmName
    } else {
        "Manage in System Intelligence"
    }

    val privacyValue = if (state.siStatus == SiConnectionStatus.CONNECTED && siCfg != null) {
        siCfg.privacyMode.label
    } else {
        "Private hybrid"
    }

    item(key = "sec-si-ai") {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
                OneUiSectionLabel("AI & System Intelligence")
                OneUiCardGroup {
                    val mode = state.captureAnalysisMode
                    OneUiListRow(
                        title = "Auto-analysis",
                        value = mode.label,
                        summary = mode.summary,
                        showDivider = false,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CaptureAnalysisMode.entries.forEach { opt ->
                            OneUiChip(
                                text = opt.shortLabel,
                                selected = mode == opt,
                                onClick = { onSetCaptureAnalysisMode(opt) },
                            )
                        }
                    }
                    if (mode == CaptureAnalysisMode.IMMEDIATE_PEER_OFFLOAD) {
                        val peerStatus = state.peerOffloadStatus
                        val statusColor = if (peerStatus?.hasChargingPeer == true) OneUi.colors.positive else OneUi.colors.onSurfaceVariant
                        Text(
                            text = peerStatus?.summaryLabel() ?: "Checking paired charging devices…",
                            style = OneUi.type.listSecondary,
                            color = statusColor,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                        )
                    }
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        thickness = 0.5.dp,
                        color = OneUi.colors.divider,
                    )
                    OneUiListRow(
                        title = "System Intelligence",
                        value = siValue,
                        showDivider = true,
                        onClick = siAction,
                    )
                    OneUiListRow(
                        title = "Gemini API keys",
                        value = keysValue,
                        summary = "Managed in System Intelligence",
                        showDivider = true,
                        onClick = { onOpenSiAiSettings("keys") },
                    )
                    OneUiListRow(
                        title = "Cloud model & thinking",
                        value = cloudModelValue,
                        summary = "Managed in System Intelligence",
                        showDivider = true,
                        onClick = { onOpenSiAiSettings("models") },
                    )
                    OneUiListRow(
                        title = "On-device model",
                        value = onDeviceValue,
                        showDivider = true,
                        onClick = { onOpenSiAiSettings("") },
                    )
                    OneUiListRow(
                        title = "AI privacy & API scope",
                        value = privacyValue,
                        summary = if (siCfg?.allowCalendarInCloud != true) "Calendar stays strictly on-device" else "Scoped calendar matching active",
                        showDivider = true,
                        onClick = { onOpenSiAiSettings("privacy") },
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

    item(key = "sec-sync") {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
                OneUiSectionLabel("Device sync")
                OneUiCardGroup {
                    val syncSummary = state.besSyncSummary.ifBlank {
                        "Every saved item, collection, and attachment syncs end-to-end encrypted via Better Ecosystem Services"
                    }
                    OneUiListRow(
                        title = "Sync across devices",
                        value = if (state.isSyncingCollection) "Syncing…" else null,
                        summary = syncSummary,
                        showDivider = false,
                        trailing = {
                            if (state.isSyncingCollection) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else {
                                OneUiTextButton("Sync now", onClick = onSyncCollectionNow)
                            }
                        },
                        onClick = onSyncCollectionNow,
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
