package com.nessuno6.mycollection.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.unit.dp
import com.nessuno6.mycollection.BuildConfig
import com.nessuno6.mycollection.data.CaptureAnalysisMode
import com.nessuno6.mycollection.data.SiConnectionStatus
import com.nessuno6.mycollection.oneui.OneUi
import com.nessuno6.mycollection.oneui.OneUiCapsuleButton
import com.nessuno6.mycollection.oneui.OneUiCardGroup
import com.nessuno6.mycollection.oneui.OneUiDimens
import com.nessuno6.mycollection.oneui.OneUiListRow
import com.nessuno6.mycollection.oneui.OneUiSectionLabel
import com.nessuno6.mycollection.oneui.OneUiTextButton
import com.nessuno6.mycollection.oneui.RecoilKind
import com.nessuno6.mycollection.oneui.recoilClickable

enum class McSettingsSubMenu {
    NONE,
    AUTO_ANALYSIS,
    LANGUAGE,
    SYSTEM_INTELLIGENCE,
    DEVICE_SYNC,
    ABOUT,
    ;

    fun title(s: McStrings): String = when (this) {
        NONE -> s.settingsTitle
        AUTO_ANALYSIS -> s.autoAnalysis
        LANGUAGE -> s.language
        SYSTEM_INTELLIGENCE -> s.systemIntelligenceAi
        DEVICE_SYNC -> s.deviceSync
        ABOUT -> s.aboutMyCollection
    }
}

/**
 * Samsung One UI 9.5 My Collection Settings — matches the official layout with individual
 * switch cards + captions below each card, and clean monochrome sub-menu rows.
 */
@Composable
fun MyCollectionSettingsScreen(
    state: MyCollectionUiState,
    onBack: () -> Unit,
    onRequestSiPermission: () -> Unit,
    onOpenSystemIntelligence: () -> Unit,
    onOpenSiAiSettings: (section: String) -> Unit,
    onSetCaptureAnalysisMode: (CaptureAnalysisMode) -> Unit,
    onSetAppLanguage: (AppLanguage) -> Unit,
    onSetIncludeSiInAskAi: (Boolean) -> Unit,
    onSetScreenPrivacyInPrivateVault: (Boolean) -> Unit,
    onSetSaveCapturesToGallery: (Boolean) -> Unit,
    onSyncCollectionNow: () -> Unit,
    onCheckUpdates: () -> Unit,
    onDownloadUpdate: () -> Unit,
) {
    val c = OneUi.colors
    val s = LocalMcStrings.current
    var subMenu by rememberSaveable { mutableStateOf(McSettingsSubMenu.NONE) }

    BackHandler(enabled = subMenu != McSettingsSubMenu.NONE) {
        subMenu = McSettingsSubMenu.NONE
    }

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
    val backupValue = when {
        state.siStatus != SiConnectionStatus.CONNECTED -> "Manage in System Intelligence"
        siCfg?.cloudBackupSignedIn == true && siCfg.cloudBackupEnabled -> "Auto · On"
        siCfg?.cloudBackupSignedIn == true -> "Connected"
        else -> "Set up in System Intelligence"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.background),
    ) {
        OneUiSubpageHeader(
            title = subMenu.title(s),
            onBack = {
                if (subMenu != McSettingsSubMenu.NONE) subMenu = McSettingsSubMenu.NONE else onBack()
            },
        )

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(
                start = OneUiDimens.PageMargin,
                end = OneUiDimens.PageMargin,
                top = 6.dp,
                bottom = 28.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            when (subMenu) {
                McSettingsSubMenu.NONE -> {
                    item(key = "intro") {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Text(
                                text = s.settingsIntro,
                                style = OneUi.type.body,
                                color = c.onSurface,
                                modifier = Modifier
                                    .widthIn(max = 640.dp)
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 4.dp),
                            )
                        }
                    }

                    item(key = "toggle-gallery") {
                        SettingsSwitchCardWithCaption(
                            title = s.saveCapturesToGallery,
                            caption = s.saveCapturesToGalleryCaption,
                            checked = state.saveCapturesToGallery,
                            onCheckedChange = onSetSaveCapturesToGallery,
                        )
                    }

                    item(key = "toggle-si-search") {
                        SettingsSwitchCardWithCaption(
                            title = s.searchDeviceIndex,
                            caption = s.searchDeviceIndexCaption,
                            checked = state.includeSiInAskAi,
                            onCheckedChange = onSetIncludeSiInAskAi,
                        )
                    }

                    item(key = "toggle-private-screen") {
                        SettingsSwitchCardWithCaption(
                            title = s.hideScreenInPrivate,
                            caption = s.hideScreenInPrivateCaption,
                            checked = state.screenPrivacyInPrivateVault,
                            onCheckedChange = onSetScreenPrivacyInPrivateVault,
                        )
                    }

                    item(key = "group-intelligence") {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
                                OneUiSectionLabel(s.sectionIntelligenceSync)
                                OneUiCardGroup {
                                    OneUiListRow(
                                        title = s.language,
                                        value = state.appLanguage.label,
                                        showDivider = true,
                                        onClick = { subMenu = McSettingsSubMenu.LANGUAGE },
                                    )
                                    OneUiListRow(
                                        title = s.autoAnalysis,
                                        value = state.captureAnalysisMode.label,
                                        showDivider = true,
                                        onClick = { subMenu = McSettingsSubMenu.AUTO_ANALYSIS },
                                    )
                                    OneUiListRow(
                                        title = s.systemIntelligenceAi,
                                        value = siValue,
                                        showDivider = true,
                                        onClick = { subMenu = McSettingsSubMenu.SYSTEM_INTELLIGENCE },
                                    )
                                    OneUiListRow(
                                        title = s.encryptedDriveBackup,
                                        value = backupValue,
                                        showDivider = true,
                                        onClick = { onOpenSiAiSettings("backup") },
                                    )
                                    OneUiListRow(
                                        title = s.deviceSync,
                                        value = if (state.isSyncingCollection) "Syncing…" else null,
                                        showDivider = false,
                                        onClick = { subMenu = McSettingsSubMenu.DEVICE_SYNC },
                                    )
                                }
                            }
                        }
                    }

                    item(key = "group-about") {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
                                OneUiCardGroup {
                                    OneUiListRow(
                                        title = s.aboutMyCollection,
                                        value = if (state.updateInfo?.hasUpdate == true) {
                                            "Update ${state.updateInfo.latestVersion}"
                                        } else {
                                            "Version ${BuildConfig.VERSION_NAME}"
                                        },
                                        showDivider = false,
                                        onClick = { subMenu = McSettingsSubMenu.ABOUT },
                                    )
                                }
                            }
                        }
                    }
                }

                McSettingsSubMenu.LANGUAGE -> {
                    item(key = "sub-language") {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
                                OneUiSectionLabel(s.chooseLanguage)
                                OneUiCardGroup {
                                    val langs = AppLanguage.entries
                                    langs.forEachIndexed { idx, lang ->
                                        OneUiRadioRow(
                                            title = lang.label,
                                            selected = state.appLanguage == lang,
                                            showDivider = idx < langs.lastIndex,
                                            onClick = { onSetAppLanguage(lang) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                McSettingsSubMenu.AUTO_ANALYSIS -> {
                    item(key = "sub-auto-analysis") {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
                                OneUiSectionLabel(s.chooseAutoAnalysis)
                                OneUiCardGroup {
                                    val modes = CaptureAnalysisMode.entries
                                    modes.forEachIndexed { idx, opt ->
                                        val isSelected = state.captureAnalysisMode == opt
                                        val extraStatus = if (isSelected && opt == CaptureAnalysisMode.IMMEDIATE_PEER_OFFLOAD) {
                                            state.peerOffloadStatus?.summaryLabel()
                                        } else {
                                            null
                                        }
                                        OneUiRadioRow(
                                            title = opt.label,
                                            summary = extraStatus ?: opt.summary,
                                            selected = isSelected,
                                            showDivider = idx < modes.lastIndex,
                                            onClick = { onSetCaptureAnalysisMode(opt) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                McSettingsSubMenu.SYSTEM_INTELLIGENCE -> {
                    item(key = "sub-si-group") {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
                                OneUiSectionLabel("Managed in System Intelligence")
                                OneUiCardGroup {
                                    OneUiListRow(
                                        title = "System Intelligence",
                                        value = siValue,
                                        showDivider = true,
                                        onClick = siAction,
                                    )
                                    OneUiListRow(
                                        title = "Gemini API keys",
                                        value = keysValue,
                                        showDivider = true,
                                        onClick = { onOpenSiAiSettings("keys") },
                                    )
                                    OneUiListRow(
                                        title = "Cloud model & thinking",
                                        value = cloudModelValue,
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
                                        showDivider = true,
                                        onClick = { onOpenSiAiSettings("privacy") },
                                    )
                                    OneUiListRow(
                                        title = "Encrypted Google Drive backup",
                                        value = backupValue,
                                        summary = siCfg?.cloudBackupSummary?.takeIf { it.isNotBlank() },
                                        showDivider = false,
                                        onClick = { onOpenSiAiSettings("backup") },
                                    )
                                }
                            }
                        }
                    }
                }

                McSettingsSubMenu.DEVICE_SYNC -> {
                    item(key = "sub-sync-group") {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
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
                }

                McSettingsSubMenu.ABOUT -> {
                    item(key = "sub-about-group") {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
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
                                                OneUiCapsuleButton(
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
            }
        }
    }
}

@Composable
private fun SettingsSwitchCardWithCaption(
    title: String,
    caption: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val c = OneUi.colors
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
            OneUiCardGroup {
                OneUiSwitchRow(
                    title = title,
                    checked = checked,
                    onCheckedChange = onCheckedChange,
                    showDivider = false,
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = caption,
                style = OneUi.type.listSecondary,
                color = c.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
    }
}

@Composable
private fun OneUiRadioRow(
    title: String,
    summary: String? = null,
    selected: Boolean,
    showDivider: Boolean = true,
    onClick: () -> Unit,
) {
    val c = OneUi.colors
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = if (summary != null) OneUiDimens.ListRowDouble else OneUiDimens.ListRowSingle)
                .recoilClickable(RecoilKind.List, RectangleShape, onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .border(
                        width = if (selected) 2.dp else 1.5.dp,
                        color = if (selected) c.accent else c.onSurfaceTertiary,
                        shape = CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (selected) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(c.accent),
                    )
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = OneUi.type.listPrimary, color = c.onSurface)
                if (!summary.isNullOrBlank()) {
                    Text(summary, style = OneUi.type.listSecondary, color = c.onSurfaceVariant)
                }
            }
        }
        if (showDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(start = 50.dp, end = 16.dp),
                thickness = 0.5.dp,
                color = c.divider,
            )
        }
    }
}
