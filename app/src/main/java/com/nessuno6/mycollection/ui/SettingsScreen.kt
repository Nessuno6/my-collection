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
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nessuno6.mycollection.BuildConfig
import com.nessuno6.mycollection.R
import com.nessuno6.mycollection.data.AnalysisPriorityStep
import com.nessuno6.mycollection.data.AnalysisStepKind
import com.nessuno6.mycollection.data.CaptureAnalysisMode
import com.nessuno6.mycollection.data.SiConnectionStatus
import com.nessuno6.mycollection.si.PeerDeviceSnapshot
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
    onMovePriorityStep: (stepId: String, delta: Int) -> Unit,
    onTogglePriorityStepEnabled: (stepId: String, enabled: Boolean) -> Unit,
    onTogglePriorityStepRequireCharging: (stepId: String, requireCharging: Boolean) -> Unit,
    onResetPriorityLadder: () -> Unit,
    onRefreshPeers: () -> Unit,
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
                        LaunchedEffect(Unit) {
                            onRefreshPeers()
                        }
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
                                OneUiSectionLabel(s.chooseAutoAnalysis)
                                OneUiCardGroup {
                                    val modes = listOf(
                                        CaptureAnalysisMode.PRIORITY_LADDER,
                                        CaptureAnalysisMode.OVERNIGHT,
                                    )
                                    val effectiveMode = if (state.captureAnalysisMode == CaptureAnalysisMode.OVERNIGHT) {
                                        CaptureAnalysisMode.OVERNIGHT
                                    } else {
                                        CaptureAnalysisMode.PRIORITY_LADDER
                                    }
                                    modes.forEachIndexed { idx, opt ->
                                        OneUiRadioRow(
                                            title = opt.label,
                                            summary = opt.summary,
                                            selected = effectiveMode == opt,
                                            showDivider = idx < modes.lastIndex,
                                            onClick = { onSetCaptureAnalysisMode(opt) },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (state.captureAnalysisMode != CaptureAnalysisMode.OVERNIGHT) {
                        item(key = "sub-priority-ladder") {
                            val isIt = state.appLanguage == AppLanguage.ITALIAN
                            val livePeersById = state.peerOffloadStatus?.peers.orEmpty().associateBy { it.peerId }
                            val steps = state.analysisPriorityLadder
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                Column(Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = if (isIt) "Scala di priorità on-demand" else "On-demand priority ladder",
                                            style = OneUi.type.caption.copy(fontWeight = FontWeight.SemiBold),
                                            color = c.onSurfaceVariant,
                                            modifier = Modifier.weight(1f),
                                        )
                                        OneUiTextButton(
                                            text = if (isIt) "Aggiorna" else "Refresh",
                                            onClick = onRefreshPeers,
                                        )
                                        OneUiTextButton(
                                            text = if (isIt) "Ripristina" else "Reset",
                                            onClick = onResetPriorityLadder,
                                        )
                                    }

                                    OneUiCardGroup {
                                        steps.forEachIndexed { idx, step ->
                                            PriorityLadderStepRow(
                                                rank = idx + 1,
                                                step = step,
                                                livePeer = if (step.kind == AnalysisStepKind.PEER) livePeersById[step.peerId] else null,
                                                localLlmReady = state.siLocalLlmReady,
                                                localLlmName = state.siLocalLlmName,
                                                siConnected = state.siStatus == SiConnectionStatus.CONNECTED,
                                                apiKeyCount = siCfg?.activeKeyCount ?: 0,
                                                cloudModelSummary = siCfg?.modelSummary().orEmpty(),
                                                isItalian = isIt,
                                                canMoveUp = idx > 0,
                                                canMoveDown = idx < steps.lastIndex,
                                                showDivider = idx < steps.lastIndex,
                                                onMoveUp = { onMovePriorityStep(step.id, -1) },
                                                onMoveDown = { onMovePriorityStep(step.id, +1) },
                                                onToggleEnabled = { onTogglePriorityStepEnabled(step.id, it) },
                                                onToggleRequireCharging = { onTogglePriorityStepRequireCharging(step.id, it) },
                                            )
                                        }
                                    }

                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = if (isIt) {
                                            "My Collection prova dal numero 1 e passa automaticamente al gradino successivo se un dispositivo è offline, non in carica o non disponibile. Usata anche premendo Analizza manualmente."
                                        } else {
                                            "My Collection tries #1 first and automatically falls through to the next enabled step if a device is offline, not charging, or unavailable. Also used when you tap Analyse manually."
                                        },
                                        style = OneUi.type.listSecondary,
                                        color = c.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                    )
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

@Composable
private fun PriorityLadderStepRow(
    rank: Int,
    step: AnalysisPriorityStep,
    livePeer: PeerDeviceSnapshot?,
    localLlmReady: Boolean,
    localLlmName: String,
    siConnected: Boolean,
    apiKeyCount: Int,
    cloudModelSummary: String,
    isItalian: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    showDivider: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onToggleRequireCharging: (Boolean) -> Unit,
) {
    val c = OneUi.colors
    val title = when (step.kind) {
        AnalysisStepKind.PEER -> step.peerName.ifBlank { if (step.isPc) "Desktop PC" else "Paired device" }
        AnalysisStepKind.ON_DEVICE -> if (isItalian) "Questo dispositivo" else "This device"
        AnalysisStepKind.API_KEY -> if (isItalian) "Chiave API Gemini" else "Gemini API key"
    }
    val subtitle = when (step.kind) {
        AnalysisStepKind.PEER -> {
            when {
                livePeer == null || !livePeer.isOnline ->
                    if (isItalian) "Offline · verrà saltato" else "Offline · will skip"
                livePeer.isPc ->
                    if (isItalian) "PC desktop · ${livePeer.viaDisplay()} · Pronto" else "Desktop PC · ${livePeer.viaDisplay()} · Ready"
                livePeer.charging -> {
                    val pct = if (livePeer.batteryPct > 0) "${livePeer.batteryPct}% · " else ""
                    if (isItalian) "In carica ($pct${livePeer.viaDisplay()}) · Pronto" else "Charging ($pct${livePeer.viaDisplay()}) · Ready"
                }
                step.requireCharging -> {
                    val pct = if (livePeer.batteryPct > 0) "${livePeer.batteryPct}% · " else ""
                    if (isItalian) "A batteria ($pct${livePeer.viaDisplay()}) · Saltato se non in carica" else "On battery ($pct${livePeer.viaDisplay()}) · Skipped unless charging"
                }
                else -> {
                    val pct = if (livePeer.batteryPct > 0) "${livePeer.batteryPct}% · " else ""
                    if (isItalian) "A batteria ($pct${livePeer.viaDisplay()}) · Pronto" else "On battery ($pct${livePeer.viaDisplay()}) · Ready"
                }
            }
        }
        AnalysisStepKind.ON_DEVICE -> {
            if (localLlmReady) {
                val model = localLlmName.ifBlank { if (isItalian) "Modello locale" else "On-device model" }
                if (isItalian) "$model · Pronto" else "$model · Ready"
            } else {
                if (isItalian) "Configura in System Intelligence" else "Set up in System Intelligence"
            }
        }
        AnalysisStepKind.API_KEY -> {
            if (siConnected && apiKeyCount > 0) {
                val model = cloudModelSummary.ifBlank { "Gemini" }
                val keyLabel = if (isItalian) "$apiKeyCount attive" else "$apiKeyCount active"
                "$model · $keyLabel"
            } else {
                if (isItalian) "Aggiungi chiave in System Intelligence" else "Add API key in System Intelligence"
            }
        }
    }

    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = OneUiDimens.ListRowDouble)
                .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp)
                .alpha(if (step.enabled) 1f else 0.52f),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Rank circle badge (1, 2, 3, 4…)
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(if (step.enabled) c.accent else c.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = rank.toString(),
                    style = OneUi.type.caption.copy(fontWeight = FontWeight.Bold),
                    color = if (step.enabled) Color(0xFFFCFCFF) else c.onSurfaceVariant,
                )
            }

            Spacer(Modifier.width(12.dp))

            Column(Modifier.weight(1f)) {
                Text(title, style = OneUi.type.listPrimary, color = c.onSurface)
                Text(subtitle, style = OneUi.type.listSecondary, color = c.onSurfaceVariant)

                // Battery-powered peers (like Tab S12 Ultra) get an inline "Only while charging" pill
                if (step.kind == AnalysisStepKind.PEER && !step.isPc) {
                    Spacer(Modifier.height(6.dp))
                    val chipText = if (step.requireCharging) {
                        if (isItalian) "Solo se in carica" else "Only while charging"
                    } else {
                        if (isItalian) "Anche a batteria" else "Any battery level"
                    }
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(
                                if (step.requireCharging) c.accent.copy(alpha = 0.14f) else c.surfaceContainerHigh,
                            )
                            .recoilClickable(RecoilKind.Button, CircleShape) {
                                onToggleRequireCharging(!step.requireCharging)
                            }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = chipText,
                            style = OneUi.type.caption.copy(fontWeight = FontWeight.Medium),
                            color = if (step.requireCharging) c.accent else c.onSurfaceVariant,
                        )
                    }
                }
            }

            Spacer(Modifier.width(4.dp))

            // Compact Up / Down reorder buttons using bundled One UI chevron
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .alpha(if (canMoveUp) 1f else 0.28f)
                        .recoilClickable(RecoilKind.Button, CircleShape, enabled = canMoveUp, onClick = onMoveUp),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.mc_ic_chevron_up),
                        contentDescription = if (isItalian) "Sposta su" else "Move up",
                        tint = c.onSurface,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .alpha(if (canMoveDown) 1f else 0.28f)
                        .recoilClickable(RecoilKind.Button, CircleShape, enabled = canMoveDown, onClick = onMoveDown),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.mc_ic_chevron_up),
                        contentDescription = if (isItalian) "Sposta giù" else "Move down",
                        tint = c.onSurface,
                        modifier = Modifier
                            .size(16.dp)
                            .rotate(180f),
                    )
                }
            }

            Spacer(Modifier.width(4.dp))

            Switch(
                checked = step.enabled,
                onCheckedChange = onToggleEnabled,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color(0xFFFCFCFF),
                    checkedTrackColor = c.accent,
                    uncheckedThumbColor = Color(0xFFFCFCFF),
                    uncheckedTrackColor = c.surfaceContainerHigh,
                    uncheckedBorderColor = Color.Transparent,
                ),
            )
        }
        if (showDivider) {
            HorizontalDivider(
                modifier = Modifier.padding(start = 54.dp, end = 16.dp),
                thickness = 0.5.dp,
                color = c.divider,
            )
        }
    }
}
