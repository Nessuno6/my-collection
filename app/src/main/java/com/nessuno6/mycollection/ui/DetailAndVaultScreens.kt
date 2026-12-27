package com.nessuno6.mycollection.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import android.provider.CalendarContract
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.nessuno6.mycollection.R
import com.nessuno6.mycollection.capture.CaptureHelper
import com.nessuno6.mycollection.data.AiStatus
import com.nessuno6.mycollection.data.CollectionItem
import com.nessuno6.mycollection.data.ContextualAction
import com.nessuno6.mycollection.data.ContextualActionType
import com.nessuno6.mycollection.si.SystemIntelligenceClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import com.nessuno6.mycollection.data.ItemType
import com.nessuno6.mycollection.data.SmartCollection
import com.nessuno6.mycollection.oneui.OneUi
import com.nessuno6.mycollection.oneui.OneUiCapsuleButton
import com.nessuno6.mycollection.oneui.OneUiCardGroup
import com.nessuno6.mycollection.oneui.OneUiDimens
import com.nessuno6.mycollection.oneui.OneUiDuration
import com.nessuno6.mycollection.oneui.OneUiEasing
import com.nessuno6.mycollection.oneui.OneUiListRow
import com.nessuno6.mycollection.oneui.OneUiSectionLabel
import com.nessuno6.mycollection.oneui.OneUiShapes
import com.nessuno6.mycollection.oneui.OneUiTextButton
import com.nessuno6.mycollection.oneui.RecoilKind
import com.nessuno6.mycollection.oneui.recoilClickable
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ItemDetailPane(
    item: CollectionItem,
    collectionName: String?,
    isAnalyzing: Boolean,
    showBackButton: Boolean,
    onBack: () -> Unit,
    onAnalyzeWithGemini: () -> Unit,
    onOpenOffloadChoice: () -> Unit = {},
    onToggleFavorite: () -> Unit,
    onMoveToCollection: () -> Unit,
    onTogglePrivate: () -> Unit,
    onMoveToTrash: () -> Unit,
    onSaveEdits: (title: String, summary: String, bodyText: String, tagsCsv: String) -> Unit,
    onShowMessage: (String) -> Unit,
) {
    val c = OneUi.colors
    val s = LocalMcStrings.current
    val context = LocalContext.current
    var isEditing by rememberSaveable(item.id) { mutableStateOf(false) }
    var showFullScreenPreview by rememberSaveable(item.id) { mutableStateOf(false) }
    var overflowExpanded by remember { mutableStateOf(false) }
    var editTitle by rememberSaveable(item.id, item.title) { mutableStateOf(item.title) }
    var editSummary by rememberSaveable(item.id, item.aiSummary) { mutableStateOf(item.aiSummary) }
    var editBody by rememberSaveable(item.id, item.bodyText) { mutableStateOf(item.bodyText) }
    var editTags by rememberSaveable(item.id, item.tags) { mutableStateOf(item.tags.joinToString(", ")) }

    val imageModel: Any? = when {
        item.localMediaPath.isNotBlank() && File(item.localMediaPath).exists() -> File(item.localMediaPath)
        item.mediaUri.isNotBlank() -> Uri.parse(item.mediaUri)
        else -> null
    }
    val hasVisualPreview = (item.type == ItemType.SCREENSHOT || item.type == ItemType.IMAGE) && imageModel != null
    val savedDateText = remember(item.createdAtMs) {
        SimpleDateFormat("d MMM, HH:mm", Locale.getDefault()).format(Date(item.createdAtMs))
    }
    val saveToGalleryAction: () -> Unit = {
        val file = item.localMediaPath.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.exists() }
        if (file != null) {
            CoroutineScope(Dispatchers.IO).launch {
                val saved = CaptureHelper.saveImageToGallery(
                    context = context.applicationContext,
                    sourceFile = file,
                    displayNameHint = item.title,
                    mimeType = item.mimeType.ifBlank { "image/png" },
                )
                kotlinx.coroutines.withContext(Dispatchers.Main) {
                    onShowMessage(if (saved != null) "Saved to Gallery" else "Could not save to Gallery")
                }
            }
        } else {
            onShowMessage("Image file not available locally")
        }
        Unit
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(c.background),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
        ) {
            // Top Stage: Centered elevated portrait preview card tucked slightly behind the white sheet
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(top = 66.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                if (hasVisualPreview) {
                    Box(
                        modifier = Modifier
                            .width(204.dp)
                            .height(266.dp)
                            .shadow(
                                elevation = 16.dp,
                                shape = OneUiShapes.TileSmall,
                                ambientColor = Color(0x28000000),
                                spotColor = Color(0x28000000),
                            )
                            .clip(OneUiShapes.TileSmall)
                            .background(c.surface)
                            .recoilClickable(RecoilKind.Card, OneUiShapes.TileSmall) {
                                showFullScreenPreview = true
                            },
                    ) {
                        AsyncImage(
                            model = imageModel,
                            contentDescription = item.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                } else {
                    Spacer(Modifier.height(12.dp))
                }
            }

            // Full-bleed rounded 28dp white sheet (matching Samsung One UI 9.5 detail sheet)
            val sheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 520.dp)
                    .shadow(
                        elevation = 12.dp,
                        shape = sheetShape,
                        ambientColor = Color(0x1A000000),
                        spotColor = Color(0x1A000000),
                    )
                    .clip(sheetShape)
                    .background(c.surface),
            ) {
                // Galaxy AI Aurora Shimmer wash smoothly blooming across the sheet while analysing
                androidx.compose.animation.AnimatedVisibility(
                    visible = isAnalyzing,
                    enter = fadeIn(tween(400, easing = OneUiEasing.Default)),
                    exit = fadeOut(tween(250, easing = OneUiEasing.Default)),
                    modifier = Modifier.matchParentSize(),
                ) {
                    GalaxyAiAuroraWash(Modifier.fillMaxSize())
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 22.dp, vertical = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    if (isEditing) {
                        OutlinedTextField(
                            value = editTitle,
                            onValueChange = { editTitle = it },
                            label = { Text("Title") },
                            shape = OneUiShapes.TileSmall,
                            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.divider),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = editSummary,
                            onValueChange = { editSummary = it },
                            label = { Text("Summary") },
                            minLines = 2,
                            shape = OneUiShapes.TileSmall,
                            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.divider),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (item.type != ItemType.SCREENSHOT && item.type != ItemType.IMAGE) {
                            OutlinedTextField(
                                value = editBody,
                                onValueChange = { editBody = it },
                                label = { Text(if (item.type == ItemType.VOICE) "Transcript" else "Notes / content") },
                                minLines = 3,
                                shape = OneUiShapes.TileSmall,
                                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.divider),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        OutlinedTextField(
                            value = editTags,
                            onValueChange = { editTags = it },
                            label = { Text("Tags (comma-separated)") },
                            singleLine = true,
                            shape = OneUiShapes.TileSmall,
                            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.divider),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            OneUiCapsuleButton(s.cancel) { isEditing = false }
                            Spacer(Modifier.width(10.dp))
                            OneUiCapsuleButton(s.save) {
                                onSaveEdits(editTitle, editSummary, editBody, editTags)
                                isEditing = false
                            }
                        }
                    } else {
                        // Title + Metadata row ("Gallery | Saved 26 Dec, 00:56" + (i) info icon)
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            AnimatedContent(
                                targetState = if (isAnalyzing) s.analysing else item.title,
                                transitionSpec = {
                                    fadeIn(tween(150, easing = OneUiEasing.Default)) togetherWith
                                        fadeOut(tween(100))
                                },
                                label = "detail_title_state",
                            ) { headerTitle ->
                                Text(
                                    text = headerTitle,
                                    style = OneUi.type.toolbarTitle.copy(fontWeight = FontWeight.Bold),
                                    color = c.onSurface,
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val srcLabel = item.sourceAppName.ifBlank { item.type.label }
                                Text(
                                    text = "$srcLabel | ${s.savedPrefix} $savedDateText",
                                    style = OneUi.type.listSecondary,
                                    color = c.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                )
                                Icon(
                                    painter = painterResource(R.drawable.oui_ic_info),
                                    contentDescription = "Details",
                                    tint = c.onSurfaceVariant,
                                    modifier = Modifier
                                        .size(18.dp)
                                        .recoilClickable(RecoilKind.Button, CircleShape) {
                                            val info = listOfNotNull(
                                                collectionName?.let { "Collection: $it" },
                                                if (item.isPrivate) "Private" else null,
                                                item.mimeType.takeIf { it.isNotBlank() },
                                            ).joinToString(" · ").ifBlank { srcLabel }
                                            onShowMessage(info)
                                        },
                                )
                            }
                        }

                        // Voice Memo Player (only when raw audio file exists locally)
                        if (item.type == ItemType.VOICE &&
                            item.localMediaPath.isNotBlank() &&
                            File(item.localMediaPath).exists()
                        ) {
                            VoicePlayerCard(item = item)
                        }

                        // Clickable Source URL Pill (Browser / YouTube / Reddit)
                        if (item.sourceUrl.isNotBlank()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(OneUiShapes.TileSmall)
                                    .background(c.background)
                                    .recoilClickable(RecoilKind.Button, OneUiShapes.TileSmall) {
                                        executeContextualAction(
                                            context,
                                            ContextualAction(ContextualActionType.OPEN_URL, "Open", item.sourceUrl),
                                            onShowMessage,
                                        )
                                    }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.mc_ic_link),
                                    contentDescription = null,
                                    tint = c.accent,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = item.sourceUrl,
                                    style = OneUi.type.listSecondary,
                                    color = c.accent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        // Choreographed Summary/Retry <-> Analysing transition (Samsung One UI 9.5):
                        // Card expands at top on finish, pushing the sparkle + label smoothly down as they fade out.
                        Column(modifier = Modifier.fillMaxWidth()) {
                            AnimatedVisibility(
                                visible = !isAnalyzing,
                                enter = fadeIn(tween(200, easing = OneUiEasing.Default)) +
                                    expandVertically(
                                        animationSpec = tween(250, easing = OneUiEasing.Default),
                                        expandFrom = Alignment.Top,
                                    ),
                                exit = fadeOut(tween(100)) +
                                    shrinkVertically(
                                        animationSpec = tween(200, easing = OneUiEasing.Default),
                                        shrinkTowards = Alignment.Top,
                                    ),
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                    // Summary or Error/Choice card
                                    if (item.aiSummary.isNotBlank()) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(OneUiShapes.TileSmall)
                                                .background(c.background)
                                                .padding(16.dp),
                                            verticalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            Text(
                                                text = item.aiSummary,
                                                style = OneUi.type.body,
                                                color = c.onSurface,
                                            )
                                            if (item.tags.isNotEmpty()) {
                                                FlowRow(
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                                ) {
                                                    item.tags.forEach { tag ->
                                                        Box(
                                                            modifier = Modifier
                                                                .clip(CircleShape)
                                                                .background(c.surface)
                                                                .padding(horizontal = 11.dp, vertical = 5.dp),
                                                        ) {
                                                            Text("#$tag", style = OneUi.type.caption, color = c.onSurfaceVariant)
                                                        }
                                                    }
                                                }
                                            }
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.End,
                                            ) {
                                                OneUiTextButton(s.refresh, onClick = onAnalyzeWithGemini)
                                            }
                                        }
                                    } else {
                                        // Clean One UI 9.5 status/retry card (exact match to reference screenshot!)
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(OneUiShapes.TileSmall)
                                                .background(c.background)
                                                .padding(16.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(
                                                    painter = painterResource(R.drawable.oui_ic_info),
                                                    contentDescription = null,
                                                    tint = c.onSurfaceVariant,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                                Spacer(Modifier.width(8.dp))
                                                Text(
                                                    text = when (item.aiStatus) {
                                                        AiStatus.NEEDS_CHOICE -> s.noChargingDevice
                                                        AiStatus.FAILED -> s.couldntAnalyse
                                                        else -> s.notAnalysedYet
                                                    },
                                                    style = OneUi.type.body.copy(fontWeight = FontWeight.SemiBold),
                                                    color = c.onSurface,
                                                )
                                            }
                                            Text(
                                                text = when (item.aiStatus) {
                                                    AiStatus.NEEDS_CHOICE -> s.noChargingDeviceDesc
                                                    AiStatus.FAILED -> s.couldntAnalyseDesc
                                                    else -> s.notAnalysedYetDesc
                                                },
                                                style = OneUi.type.listSecondary,
                                                color = c.onSurfaceVariant,
                                                modifier = Modifier.padding(start = 26.dp),
                                            )
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.End,
                                            ) {
                                                if (item.aiStatus == AiStatus.NEEDS_CHOICE) {
                                                    OneUiTextButton(s.choose, onClick = onOpenOffloadChoice)
                                                } else {
                                                    OneUiTextButton(
                                                        text = if (item.aiStatus == AiStatus.FAILED) s.retry else s.analyse,
                                                        onClick = onAnalyzeWithGemini,
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    // Contextual Actions extracted by Gemini or heuristics
                                    if (item.contextualActions.isNotEmpty()) {
                                        Row(
                                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            item.contextualActions.forEach { action ->
                                                val iconRes = when (action.type) {
                                                    ContextualActionType.CALENDAR_EVENT -> R.drawable.mc_ic_calendar
                                                    ContextualActionType.SAMSUNG_NOTES_LIST -> R.drawable.mc_ic_check
                                                    ContextualActionType.OPEN_URL -> R.drawable.mc_ic_link
                                                    ContextualActionType.COPY_CODE -> R.drawable.mc_ic_copy
                                                    else -> R.drawable.oui_tw_ic_ai_assistant
                                                }
                                                Row(
                                                    modifier = Modifier
                                                        .clip(CircleShape)
                                                        .background(c.background)
                                                        .recoilClickable(RecoilKind.Button, CircleShape) {
                                                            executeContextualAction(
                                                                context = context,
                                                                action = action,
                                                                sourceItemId = item.id,
                                                                itemTitle = item.title,
                                                                onShowMessage = onShowMessage,
                                                            )
                                                        }
                                                        .padding(horizontal = 14.dp, vertical = 9.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    Icon(
                                                        painter = painterResource(iconRes),
                                                        contentDescription = null,
                                                        tint = c.onSurface,
                                                        modifier = Modifier.size(16.dp),
                                                    )
                                                    Spacer(Modifier.width(6.dp))
                                                    Text(action.label, style = OneUi.type.chip, color = c.onSurface)
                                                }
                                            }
                                        }
                                    }

                                    // Transcript / Body for Voice / Notes / Links / Files
                                    val showBodyCard = item.bodyText.isNotBlank() &&
                                        item.type != ItemType.SCREENSHOT &&
                                        item.type != ItemType.IMAGE
                                    if (showBodyCard) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(OneUiShapes.TileSmall)
                                                .background(c.background)
                                                .padding(16.dp),
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(
                                                    text = if (item.type == ItemType.VOICE) "Transcript" else "Content",
                                                    style = OneUi.type.sectionLabel,
                                                    color = c.onSurfaceVariant,
                                                    modifier = Modifier.weight(1f),
                                                )
                                                OneUiTextButton(s.copy) {
                                                    copyToClipboard(context, item.bodyText)
                                                    onShowMessage("Copied text")
                                                }
                                            }
                                            Spacer(Modifier.height(6.dp))
                                            Text(item.bodyText, style = OneUi.type.body, color = c.onSurface)
                                        }
                                    }

                                    // Collection chip if assigned
                                    if (!collectionName.isNullOrBlank()) {
                                        Row(
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .background(c.background)
                                                .recoilClickable(RecoilKind.Button, CircleShape, onClick = onMoveToCollection)
                                                .padding(horizontal = 14.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Icon(
                                                painter = painterResource(R.drawable.mc_ic_collections),
                                                contentDescription = null,
                                                tint = c.onSurfaceVariant,
                                                modifier = Modifier.size(16.dp),
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text(collectionName, style = OneUi.type.listSecondary, color = c.onSurface)
                                        }
                                    }
                                }
                            }

                            AnimatedVisibility(
                                visible = isAnalyzing,
                                enter = fadeIn(tween(200, easing = OneUiEasing.Default)),
                                exit = fadeOut(tween(250, easing = OneUiEasing.Default)) +
                                    slideOutVertically(tween(250, easing = OneUiEasing.Default)) { it / 4 },
                            ) {
                                val labelAlpha = remember { Animatable(0f) }
                                LaunchedEffect(Unit) {
                                    delay(50)
                                    labelAlpha.animateTo(1f, tween(200, easing = OneUiEasing.Default))
                                }
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 112.dp, bottom = 56.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(14.dp),
                                ) {
                                    GalaxyAiSparkleIcon(size = 46.dp)
                                    Text(
                                        text = s.analysingMemory,
                                        style = OneUi.type.body,
                                        color = c.onSurfaceVariant,
                                        modifier = Modifier.graphicsLayer { alpha = labelAlpha.value },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Floating Top Bar: Circular Back pill (left) + Glass Star & Overflow pill (right)
        if (showBackButton) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .shadow(6.dp, CircleShape, ambientColor = Color(0x1E000000), spotColor = Color(0x1E000000))
                        .clip(CircleShape)
                        .background(c.glass)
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

                // Top-right Star + Overflow pill smoothly dissolves away during analysing (matching One UI 9.5)
                val pillIconAlpha by animateFloatAsState(
                    targetValue = if (isAnalyzing) 0f else 1f,
                    animationSpec = tween(100, easing = OneUiEasing.Default),
                    label = "detail_pill_icon_alpha",
                )
                AnimatedVisibility(
                    visible = !isAnalyzing,
                    enter = fadeIn(tween(200, easing = OneUiEasing.Default)),
                    exit = fadeOut(tween(150, easing = OneUiEasing.Default)),
                ) {
                    Box {
                        Row(
                            modifier = Modifier
                                .height(48.dp)
                                .shadow(6.dp, CircleShape, ambientColor = Color(0x1E000000), spotColor = Color(0x1E000000))
                                .clip(CircleShape)
                                .background(c.glass)
                                .padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .graphicsLayer { alpha = pillIconAlpha }
                                    .recoilClickable(RecoilKind.Button, CircleShape, onClick = onToggleFavorite),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    painter = painterResource(if (item.isFavorite) R.drawable.mc_ic_star_filled else R.drawable.mc_ic_star),
                                    contentDescription = "Favorite",
                                    tint = if (item.isFavorite) Color(0xFFF6B900) else c.onSurface, // ONEUI-OK: One UI yellow favourite star
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .graphicsLayer { alpha = pillIconAlpha }
                                    .recoilClickable(RecoilKind.Button, CircleShape) { overflowExpanded = true },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.mc_ic_more),
                                    contentDescription = "More options",
                                    tint = c.onSurface,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }

                        DropdownMenu(
                            expanded = overflowExpanded,
                            onDismissRequest = { overflowExpanded = false },
                            containerColor = c.surface,
                            shape = OneUiShapes.Card,
                        ) {
                            DropdownMenuItem(
                                text = { Text(s.edit, style = OneUi.type.listPrimary, color = c.onSurface) },
                                onClick = {
                                    overflowExpanded = false
                                    isEditing = !isEditing
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(s.share, style = OneUi.type.listPrimary, color = c.onSurface) },
                                onClick = {
                                    overflowExpanded = false
                                    shareItem(context, item)
                                },
                            )
                            if (hasVisualPreview && !item.isPrivate) {
                                DropdownMenuItem(
                                    text = { Text(s.saveToGallery, style = OneUi.type.listPrimary, color = c.onSurface) },
                                    onClick = {
                                        overflowExpanded = false
                                        saveToGalleryAction()
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(s.moveToCollection, style = OneUi.type.listPrimary, color = c.onSurface) },
                                onClick = {
                                    overflowExpanded = false
                                    onMoveToCollection()
                                },
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        if (item.isPrivate) s.moveOutOfPrivate else s.moveToPrivate,
                                        style = OneUi.type.listPrimary,
                                        color = c.onSurface,
                                    )
                                },
                                onClick = {
                                    overflowExpanded = false
                                    onTogglePrivate()
                                },
                            )
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                                thickness = 0.75.dp,
                                color = c.divider,
                            )
                            DropdownMenuItem(
                                text = { Text(s.delete, style = OneUi.type.listPrimary, color = c.negative) },
                                onClick = {
                                    overflowExpanded = false
                                    onMoveToTrash()
                                },
                            )
                        }
                    }
                }
            }
        }

        if (showFullScreenPreview && imageModel != null) {
            FullScreenMediaPreviewDialog(
                item = item,
                imageModel = imageModel,
                onDismiss = { showFullScreenPreview = false },
                onOpenUrl = { url ->
                    executeContextualAction(
                        context,
                        ContextualAction(ContextualActionType.OPEN_URL, "Open", url),
                        onShowMessage,
                    )
                },
                onSaveToGallery = saveToGalleryAction,
                onShare = { shareItem(context, item) },
            )
        }
    }
}

@Composable
internal fun GalaxyAiAuroraWash(modifier: Modifier = Modifier) {
    val c = OneUi.colors
    val infinite = rememberInfiniteTransition(label = "galaxy_ai_aurora")
    val auroraCycleMs = 2400
    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = auroraCycleMs, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "aurora_phase",
    )
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val angle = (2.0 * PI * phase).toFloat()
        val driftX = cos(angle)
        val driftY = sin(angle)

        // Airy pastel mint-green silk wash sweeping the left / lower-left (matching One UI 9.5)
        drawRect(
            brush = Brush.radialGradient(
                colors = if (c.isDark) {
                    listOf(
                        Color(0xFF32D8A8).copy(alpha = 0.24f), // ONEUI-OK: Galaxy AI aurora
                        Color(0xFF39C8E8).copy(alpha = 0.11f), // ONEUI-OK: Galaxy AI aurora
                        Color.Transparent,
                    )
                } else {
                    listOf(
                        Color(0xFF9DF2CE).copy(alpha = 0.42f), // ONEUI-OK: Galaxy AI aurora
                        Color(0xFFC5F9E2).copy(alpha = 0.24f), // ONEUI-OK: Galaxy AI aurora
                        Color.Transparent,
                    )
                },
                center = Offset(w * (0.14f + 0.14f * driftX), h * (0.50f + 0.12f * driftY)),
                radius = maxOf(w, h) * 0.88f,
            ),
        )
        // Soft periwinkle / sky-blue glow floating across the upper-right
        drawRect(
            brush = Brush.radialGradient(
                colors = if (c.isDark) {
                    listOf(
                        Color(0xFF528BFF).copy(alpha = 0.26f), // ONEUI-OK: Galaxy AI aurora
                        Color(0xFF7B88FF).copy(alpha = 0.12f), // ONEUI-OK: Galaxy AI aurora
                        Color.Transparent,
                    )
                } else {
                    listOf(
                        Color(0xFFAEC8FF).copy(alpha = 0.44f), // ONEUI-OK: Galaxy AI aurora
                        Color(0xFFD2E2FF).copy(alpha = 0.22f), // ONEUI-OK: Galaxy AI aurora
                        Color.Transparent,
                    )
                },
                center = Offset(w * (0.86f - 0.14f * driftX), h * (0.18f + 0.10f * driftY)),
                radius = maxOf(w, h) * 0.84f,
            ),
        )
        // Delicate cyan bridge drifting across the upper-center
        drawRect(
            brush = Brush.radialGradient(
                colors = if (c.isDark) {
                    listOf(
                        Color(0xFF39C8E8).copy(alpha = 0.14f), // ONEUI-OK: Galaxy AI aurora
                        Color.Transparent,
                    )
                } else {
                    listOf(
                        Color(0xFFB3EBFA).copy(alpha = 0.26f), // ONEUI-OK: Galaxy AI aurora
                        Color.Transparent,
                    )
                },
                center = Offset(w * (0.50f + 0.16f * driftY), h * (0.28f - 0.08f * driftX)),
                radius = maxOf(w, h) * 0.65f,
            ),
        )
        // Gentle melt into the sheet surface along the lower third so text & bottom remain airy
        drawRect(
            brush = Brush.verticalGradient(
                0f to Color.Transparent,
                0.68f to Color.Transparent,
                1f to c.surface.copy(alpha = 0.72f),
            ),
        )
    }
}

/**
 * Samsung Galaxy AI upright morphing 4-star sparkle emblem matching One UI 9.5:
 * Stars remain strictly upright (0°) and smoothly exchange dominance in a continuous
 * breathing wave (Right-large ↔ Top-Left-large) while a tiny mint accent sparkle twinkles
 * alternately at bottom-right and upper-left, swept by Samsung's mint → cyan → royal-blue gradient.
 */
@Composable
internal fun GalaxyAiSparkleIcon(
    size: Dp = 20.dp,
    modifier: Modifier = Modifier,
) {
    val infinite = rememberInfiniteTransition(label = "galaxy_ai_sparkle")
    val sparkleCycleMs = 1500
    val p by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = sparkleCycleMs, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "galaxy_ai_phase",
    )

    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val twoPi = (2.0 * PI).toFloat()

        fun lerpF(a: Float, b: Float, t: Float): Float = a + (b - a) * t

        // Smooth complementary size-exchange waves (Right star dominant at p=0, Top-Left dominant at p=0.5)
        val wRight = 0.5f * (1f + cos(twoPi * p))
        val wTopLeft = 1f - wRight
        val wBottomLeft = 0.5f * (1f + cos(twoPi * (p - 0.18f)))
        val gradWave = 0.5f * (1f + sin(twoPi * p))

        // Diagonal mint-teal (top-left) -> cyan -> Galaxy AI royal blue (bottom-right)
        val brush = Brush.linearGradient(
            colors = listOf(
                Color(0xFF2AD2A2), // ONEUI-OK: Galaxy AI mint
                Color(0xFF2EA9EB), // ONEUI-OK: Galaxy AI cyan
                Color(0xFF3376FF), // ONEUI-OK: Galaxy AI blue
            ),
            start = Offset(w * (0.14f + 0.10f * gradWave), h * (0.10f + 0.08f * gradWave)),
            end = Offset(w * (0.86f - 0.08f * gradWave), h * (0.88f - 0.08f * gradWave)),
        )

        // Upright Samsung Galaxy AI 4-point star with smooth concave waist and slightly rounded tips
        fun drawUprightGalaxyStar(cx: Float, cy: Float, radius: Float) {
            if (radius <= 0.6f) return
            val waist = radius * 0.23f
            val tip = radius * 0.065f
            val path = Path().apply {
                moveTo(cx - tip, cy - radius + tip * 0.6f)
                quadraticTo(cx, cy - radius - tip * 0.25f, cx + tip, cy - radius + tip * 0.6f)
                quadraticTo(cx + waist, cy - waist, cx + radius - tip * 0.6f, cy - tip)
                quadraticTo(cx + radius + tip * 0.25f, cy, cx + radius - tip * 0.6f, cy + tip)
                quadraticTo(cx + waist, cy + waist, cx + tip, cy + radius - tip * 0.6f)
                quadraticTo(cx, cy + radius + tip * 0.25f, cx - tip, cy + radius - tip * 0.6f)
                quadraticTo(cx - waist, cy + waist, cx - radius + tip * 0.6f, cy + tip)
                quadraticTo(cx - radius - tip * 0.25f, cy, cx - radius + tip * 0.6f, cy - tip)
                quadraticTo(cx - waist, cy - waist, cx - tip, cy - radius + tip * 0.6f)
                close()
            }
            drawPath(path, brush)
        }

        // 1. Right star: large at p=0, shrinks to small accent at p=0.5
        drawUprightGalaxyStar(
            cx = w * lerpF(0.68f, 0.58f, wRight),
            cy = h * lerpF(0.56f, 0.52f, wRight),
            radius = w * lerpF(0.14f, 0.34f, wRight),
        )
        // 2. Top-Left star: small mint star at p=0, swells to dominant star at p=0.5
        drawUprightGalaxyStar(
            cx = w * lerpF(0.38f, 0.44f, wTopLeft),
            cy = h * lerpF(0.27f, 0.37f, wTopLeft),
            radius = w * lerpF(0.13f, 0.31f, wTopLeft),
        )
        // 3. Bottom-Left star: breathes gently as weight shifts between Right and Top-Left
        drawUprightGalaxyStar(
            cx = w * lerpF(0.47f, 0.31f, wRight),
            cy = h * lerpF(0.69f, 0.66f, wRight),
            radius = w * lerpF(0.17f, 0.23f, wBottomLeft),
        )
        // 4. Tiny alternating twinkle sparkles (bottom-right when Right dominates; upper-left when Top-Left dominates)
        val brStrength = ((wRight - 0.52f) / 0.48f).coerceIn(0f, 1f)
        if (brStrength > 0.02f) {
            drawUprightGalaxyStar(
                cx = w * 0.74f,
                cy = h * 0.72f,
                radius = w * 0.095f * brStrength,
            )
        }
        val ulStrength = ((wTopLeft - 0.52f) / 0.48f).coerceIn(0f, 1f)
        if (ulStrength > 0.02f) {
            drawUprightGalaxyStar(
                cx = w * 0.24f,
                cy = h * 0.25f,
                radius = w * 0.09f * ulStrength,
            )
        }
    }
}

@Composable
private fun VoicePlayerCard(item: CollectionItem) {
    val c = OneUi.colors
    var isPlaying by remember(item.id) { mutableStateOf(false) }
    val player = remember(item.id) { MediaPlayer() }

    DisposableEffect(item.id) {
        onDispose {
            runCatching {
                if (player.isPlaying) player.stop()
                player.release()
            }
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(OneUiShapes.Card)
            .background(c.surface)
            .padding(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(MyCollectionBrand.GradientBrush)
                .recoilClickable(RecoilKind.Button, CircleShape) {
                    if (isPlaying) {
                        runCatching { player.pause() }
                        isPlaying = false
                    } else {
                        runCatching {
                            player.reset()
                            if (item.localMediaPath.isNotBlank() && File(item.localMediaPath).exists()) {
                                player.setDataSource(item.localMediaPath)
                            }
                            player.setOnCompletionListener { isPlaying = false }
                            player.prepare()
                            player.start()
                            isPlaying = true
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(if (isPlaying) R.drawable.mc_ic_stop else R.drawable.mc_ic_play),
                contentDescription = if (isPlaying) "Stop" else "Play",
                tint = Color(0xFFFCFCFF),
                modifier = Modifier.size(24.dp),
            )
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = if (isPlaying) "Playing voice memo…" else "Voice recording",
                style = OneUi.type.body.copy(fontWeight = FontWeight.SemiBold),
                color = c.onSurface,
            )
            Text(
                text = if (item.audioDurationMs > 0L) formatDuration(item.audioDurationMs) else "Tap to play audio",
                style = OneUi.type.listSecondary,
                color = c.onSurfaceVariant,
            )
        }
        Icon(
            painter = painterResource(R.drawable.oui_ic_audio_media_note_solid),
            contentDescription = null,
            tint = MyCollectionBrand.Pink,
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
private fun MetaBadge(text: String, color: Color) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(text, style = OneUi.type.caption.copy(fontWeight = FontWeight.Medium), color = color, maxLines = 1)
    }
}

@Composable
fun CollectionDetailScreen(
    collection: SmartCollection,
    items: List<CollectionItem>,
    isSummarizing: Boolean,
    onBack: () -> Unit,
    onSummarize: () -> Unit,
    onDeleteCollection: () -> Unit,
    onOpenItem: (String) -> Unit,
) {
    val c = OneUi.colors
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.background),
    ) {
        OneUiSubpageHeader(
            title = collection.name,
            subtitle = "${items.size} items",
            onBack = onBack,
            trailing = {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .recoilClickable(RecoilKind.Button, CircleShape, onClick = onDeleteCollection),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.mc_ic_trash),
                        contentDescription = "Delete collection",
                        tint = c.onSurface,
                        modifier = Modifier.size(22.dp),
                    )
                }
            },
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = OneUiDimens.PageMargin, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(OneUiShapes.Card)
                        .background(c.surface)
                        .border(1.dp, MyCollectionBrand.GradientBrush, OneUiShapes.Card)
                        .padding(18.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Icon(
                            painter = painterResource(R.drawable.oui_ic_summarize_notification),
                            contentDescription = null,
                            tint = MyCollectionBrand.Purple,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Summary",
                            style = OneUi.type.body.copy(fontWeight = FontWeight.Bold),
                            color = c.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        if (isSummarizing) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            OneUiTextButton("Summarize", onClick = onSummarize)
                        }
                    }
                    if (collection.aiSummary.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = collection.aiSummary,
                            style = OneUi.type.body,
                            color = c.onSurface,
                        )
                    }
                }
            }
            if (items.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("No items in this collection yet.", style = OneUi.type.body, color = c.onSurfaceVariant)
                    }
                }
            } else {
                items(items, key = { it.id }) { item ->
                    CompactItemRowCard(item = item, onClick = { onOpenItem(item.id) })
                }
            }
            item { Spacer(Modifier.navigationBarsPadding().height(24.dp)) }
        }
    }
}

@Composable
fun PrivateCollectionScreen(
    unlocked: Boolean,
    privateItems: List<CollectionItem>,
    onRequestUnlock: () -> Unit,
    onBack: () -> Unit,
    onQuickAddPrivate: () -> Unit,
    onOpenItem: (String) -> Unit,
) {
    val c = OneUi.colors
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.background),
    ) {
        OneUiSubpageHeader(
            title = "Private Collection",
            subtitle = if (unlocked) "${privateItems.size} items" else null,
            onBack = onBack,
            trailing = if (unlocked) {
                {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .recoilClickable(RecoilKind.Button, CircleShape, onClick = onQuickAddPrivate),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.mc_ic_add),
                            contentDescription = "Add private item",
                            tint = c.onSurface,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            } else {
                null
            },
        )

        if (!unlocked) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(MyCollectionBrand.GradientBrush),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.mc_ic_lock),
                            contentDescription = null,
                            tint = Color(0xFFFCFCFF),
                            modifier = Modifier.size(32.dp),
                        )
                    }
                    Spacer(Modifier.height(18.dp))
                    Text("Locked", style = OneUi.type.toolbarTitle, color = c.onSurface)
                    Spacer(Modifier.height(18.dp))
                    BrandGradientCapsuleButton("Unlock", onClick = onRequestUnlock)
                }
            }
        } else if (privateItems.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        painter = painterResource(R.drawable.oui_ic_category_security_privacy),
                        contentDescription = null,
                        tint = c.onSurfaceTertiary,
                        modifier = Modifier.size(64.dp),
                    )
                    Spacer(Modifier.height(14.dp))
                    Text("No private items", style = OneUi.type.sectionHeader, color = c.onSurface)
                    Spacer(Modifier.height(16.dp))
                    OneUiCapsuleButton("Add", onClick = onQuickAddPrivate)
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = OneUiDimens.PageMargin, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(privateItems, key = { it.id }) { item ->
                    CompactItemRowCard(item = item, onClick = { onOpenItem(item.id) })
                }
                item { Spacer(Modifier.navigationBarsPadding().height(24.dp)) }
            }
        }
    }
}

@Composable
fun RecycleBinScreen(
    trashedItems: List<CollectionItem>,
    onBack: () -> Unit,
    onRestore: (String) -> Unit,
    onDeletePermanently: (String) -> Unit,
    onEmptyBin: () -> Unit,
) {
    val c = OneUi.colors
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.background),
    ) {
        OneUiSubpageHeader(
            title = "Recycle bin",
            subtitle = "Deleted after 30 days",
            onBack = onBack,
            trailing = if (trashedItems.isNotEmpty()) {
                { OneUiTextButton("Empty", onClick = onEmptyBin) }
            } else {
                null
            },
        )
        if (trashedItems.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        painter = painterResource(R.drawable.mc_ic_trash),
                        contentDescription = null,
                        tint = c.onSurfaceTertiary,
                        modifier = Modifier.size(60.dp),
                    )
                    Spacer(Modifier.height(12.dp))
                    Text("Recycle bin is empty", style = OneUi.type.sectionHeader, color = c.onSurface)
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = OneUiDimens.PageMargin, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(trashedItems, key = { it.id }) { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(OneUiShapes.Card)
                            .background(c.surface)
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(item.title, style = OneUi.type.listPrimary, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "Deleted ${formatRelativeTime(item.trashedAtMs)}",
                                style = OneUi.type.listSecondary,
                                color = c.onSurfaceVariant,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .recoilClickable(RecoilKind.Button, CircleShape) { onRestore(item.id) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.mc_ic_restore),
                                contentDescription = "Restore",
                                tint = c.accent,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .recoilClickable(RecoilKind.Button, CircleShape) { onDeletePermanently(item.id) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.mc_ic_trash),
                                contentDescription = "Delete permanently",
                                tint = c.negative,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
                item { Spacer(Modifier.navigationBarsPadding().height(24.dp)) }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CompactItemRowCard(
    item: CollectionItem,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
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
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(OneUiShapes.Card)
            .background(c.surface)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick?.let { cb ->
                    {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        cb()
                    }
                },
            )
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (imageModel != null) {
            AsyncImage(
                model = imageModel,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(56.dp)
                    .clip(OneUiShapes.Thumb),
            )
        } else {
            val iconRes = when (item.type) {
                ItemType.VOICE -> R.drawable.oui_ic_foldable_voice
                ItemType.LINK -> R.drawable.mc_ic_link
                ItemType.FILE -> R.drawable.mc_ic_file
                else -> R.drawable.oui_tw_ic_ab_edit_mtrl
            }
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(OneUiShapes.Thumb)
                    .background(c.background),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = null,
                    tint = MyCollectionBrand.Purple,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = OneUi.type.listPrimary.copy(fontWeight = FontWeight.Medium),
                color = c.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val snippet = item.aiSummary.ifBlank {
                if (item.type == ItemType.SCREENSHOT || item.type == ItemType.IMAGE) item.sourceUrl
                else item.bodyText.ifBlank { item.sourceUrl }
            }
            if (snippet.isNotBlank()) {
                Text(
                    text = snippet,
                    style = OneUi.type.listSecondary,
                    color = c.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = listOfNotNull(
                    item.sourceAppName.takeIf { it.isNotBlank() },
                    formatRelativeTime(item.createdAtMs),
                ).joinToString(" • "),
                style = OneUi.type.caption,
                color = c.onSurfaceTertiary,
            )
        }
    }
}

private fun executeContextualAction(
    context: Context,
    action: ContextualAction,
    onShowMessage: (String) -> Unit,
    sourceItemId: String = "",
    itemTitle: String = "",
) {
    when (action.type) {
        ContextualActionType.OPEN_URL -> {
            val url = if (action.value.startsWith("http")) action.value else "https://${action.value}"
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }.onFailure { onShowMessage("Unable to open link") }
        }
        ContextualActionType.CALENDAR_EVENT -> {
            val opened = runCatching {
                val intent = Intent(Intent.ACTION_INSERT).apply {
                    data = CalendarContract.Events.CONTENT_URI
                    putExtra(CalendarContract.Events.TITLE, action.value)
                    if (action.extra.isNotBlank()) {
                        putExtra(CalendarContract.Events.DESCRIPTION, action.extra)
                    }
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                true
            }.onFailure { onShowMessage("No calendar app found") }.getOrDefault(false)
            if (opened) {
                syncCompletedActionToSystemIntelligence(
                    context = context,
                    sourceItemId = sourceItemId,
                    kind = "CALENDAR",
                    title = action.value.ifBlank { itemTitle },
                )
            }
        }
        ContextualActionType.SAMSUNG_NOTES_LIST -> {
            val opened = openInSamsungNotes(
                context = context,
                title = action.value.ifBlank { itemTitle.ifBlank { "List" } },
                rawList = action.extra.ifBlank { action.value },
                onShowMessage = onShowMessage,
            )
            if (opened) {
                syncCompletedActionToSystemIntelligence(
                    context = context,
                    sourceItemId = sourceItemId,
                    kind = "NOTES_LIST",
                    title = action.value.ifBlank { itemTitle },
                )
            }
        }
        ContextualActionType.OPEN_MAPS -> {
            runCatching {
                val uri = Uri.parse("geo:0,0?q=${Uri.encode(action.value)}")
                context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }.onFailure { onShowMessage("Unable to open Maps") }
        }
        ContextualActionType.CALL_PHONE -> {
            runCatching {
                context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${action.value}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
        ContextualActionType.SEND_EMAIL -> {
            runCatching {
                context.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${action.value}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
        ContextualActionType.COPY_CODE -> {
            copyToClipboard(context, action.value)
            onShowMessage("Copied: ${action.value}")
        }
    }
}

private fun formatChecklistBody(raw: String): String {
    val leadingBullet = Regex("^[\\-*•☐☑✓✔]+\\s*|^\\[\\s*[xX]?\\s*]\\s*")
    val lines = raw.lineSequence()
        .map { it.trim().replace(leadingBullet, "").trim() }
        .filter { it.isNotBlank() }
        .toList()
    if (lines.isEmpty()) return raw.trim()
    return lines.joinToString("\n") { "☐ $it" }
}

private fun syncCompletedActionToSystemIntelligence(
    context: Context,
    sourceItemId: String,
    kind: String,
    title: String,
) {
    val appCtx = context.applicationContext
    CoroutineScope(Dispatchers.IO).launch {
        SystemIntelligenceClient(appCtx).markProposalCompleted(
            sourceItemId = sourceItemId,
            kind = kind,
            title = title,
        )
    }
}

private fun openInSamsungNotes(
    context: Context,
    title: String,
    rawList: String,
    onShowMessage: (String) -> Unit,
): Boolean {
    val body = formatChecklistBody(rawList)
    val directNewNote = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        component = ComponentName(
            "com.samsung.android.app.notes",
            "com.samsung.android.app.notes.nativecomposer.NativeComposerActionNewActivity",
        )
        putExtra(Intent.EXTRA_SUBJECT, title)
        putExtra(Intent.EXTRA_TEXT, body)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    if (runCatching { context.startActivity(directNewNote); true }.getOrDefault(false)) return true

    val pkgFallback = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        setPackage("com.samsung.android.app.notes")
        putExtra(Intent.EXTRA_SUBJECT, title)
        putExtra(Intent.EXTRA_TEXT, body)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    if (runCatching { context.startActivity(pkgFallback); true }.getOrDefault(false)) return true

    return runCatching {
        val share = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TEXT, "$title\n\n$body")
        }
        context.startActivity(
            Intent.createChooser(share, "Save list to Notes").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        true
    }.onFailure { onShowMessage("Samsung Notes not available") }.getOrDefault(false)
}

private fun copyToClipboard(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("My Collection", text))
}

fun shareItem(context: Context, item: CollectionItem) {
    val text = buildString {
        appendLine(item.title)
        if (item.aiSummary.isNotBlank()) appendLine(item.aiSummary)
        if (item.sourceUrl.isNotBlank()) appendLine(item.sourceUrl)
        if (item.bodyText.isNotBlank()) appendLine(item.bodyText)
    }.trim()

    val mediaFile = item.localMediaPath.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.exists() }
    val intent = if (mediaFile != null) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", mediaFile)
        Intent(Intent.ACTION_SEND).apply {
            type = item.mimeType.ifBlank { "image/*" }
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, item.title)
            if (text.isNotBlank()) putExtra(Intent.EXTRA_TEXT, text)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    } else {
        Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, item.title)
            putExtra(Intent.EXTRA_TEXT, text)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
    context.startActivity(Intent.createChooser(intent, "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

@Composable
private fun FullScreenMediaPreviewDialog(
    item: CollectionItem,
    imageModel: Any,
    onDismiss: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onSaveToGallery: () -> Unit,
    onShare: () -> Unit,
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var showChrome by remember { mutableStateOf(true) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF010102)),
        ) {
            AsyncImage(
                model = imageModel,
                contentDescription = item.title,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val nextScale = (scale * zoom).coerceIn(1f, 4f)
                            scale = nextScale
                            offset = if (nextScale > 1f) {
                                offset + pan
                            } else {
                                Offset.Zero
                            }
                        }
                    }
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = { showChrome = !showChrome },
                            onDoubleTap = {
                                if (scale > 1.2f) {
                                    scale = 1f
                                    offset = Offset.Zero
                                } else {
                                    scale = 2.5f
                                }
                            },
                        )
                    }
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    },
            )

            if (showChrome) {
                val glassBg = Color(0xCC3A3A3D)
                val iconTint = Color(0xFFFCFCFF)

                // Floating One UI glass top bar
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(glassBg)
                            .recoilClickable(RecoilKind.Button, CircleShape, onClick = onDismiss),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.mc_ic_back),
                            contentDescription = "Close preview",
                            tint = iconTint,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Row(
                        modifier = Modifier
                            .height(48.dp)
                            .clip(CircleShape)
                            .background(glassBg)
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (item.sourceUrl.isNotBlank()) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .recoilClickable(RecoilKind.Button, CircleShape) { onOpenUrl(item.sourceUrl) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.mc_ic_link),
                                    contentDescription = "Open link",
                                    tint = iconTint,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        if (!item.isPrivate) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .recoilClickable(RecoilKind.Button, CircleShape, onClick = onSaveToGallery),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.mc_ic_download),
                                    contentDescription = "Save to Gallery",
                                    tint = iconTint,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .recoilClickable(RecoilKind.Button, CircleShape, onClick = onShare),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.mc_ic_share),
                                contentDescription = "Share",
                                tint = iconTint,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }

                // Bottom glass caption & clickable source URL pill
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 16.dp)
                        .clip(OneUiShapes.Card)
                        .background(glassBg)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    Text(
                        text = item.title,
                        style = OneUi.type.body.copy(fontWeight = FontWeight.SemiBold),
                        color = iconTint,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (item.sourceUrl.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(CircleShape)
                                .background(Color(0x33FFFFFF))
                                .recoilClickable(RecoilKind.Button, CircleShape) { onOpenUrl(item.sourceUrl) }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.mc_ic_link),
                                contentDescription = null,
                                tint = iconTint,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = item.sourceUrl,
                                style = OneUi.type.listSecondary,
                                color = iconTint,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}
