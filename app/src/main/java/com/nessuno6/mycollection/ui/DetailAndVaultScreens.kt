package com.nessuno6.mycollection.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import android.provider.CalendarContract
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.core.content.FileProvider
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.nessuno6.mycollection.R
import com.nessuno6.mycollection.data.CollectionItem
import com.nessuno6.mycollection.data.ContextualAction
import com.nessuno6.mycollection.data.ContextualActionType
import com.nessuno6.mycollection.si.SystemIntelligenceClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import com.nessuno6.mycollection.data.ItemType
import com.nessuno6.mycollection.data.SmartCollection
import com.nessuno6.mycollection.oneui.OneUi
import com.nessuno6.mycollection.oneui.OneUiCapsuleButton
import com.nessuno6.mycollection.oneui.OneUiCardGroup
import com.nessuno6.mycollection.oneui.OneUiDimens
import com.nessuno6.mycollection.oneui.OneUiListRow
import com.nessuno6.mycollection.oneui.OneUiSectionLabel
import com.nessuno6.mycollection.oneui.OneUiShapes
import com.nessuno6.mycollection.oneui.OneUiTextButton
import com.nessuno6.mycollection.oneui.RecoilKind
import com.nessuno6.mycollection.oneui.recoilClickable
import java.io.File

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
    val context = LocalContext.current
    var isEditing by rememberSaveable(item.id) { mutableStateOf(false) }
    var editTitle by rememberSaveable(item.id, item.title) { mutableStateOf(item.title) }
    var editSummary by rememberSaveable(item.id, item.aiSummary) { mutableStateOf(item.aiSummary) }
    var editBody by rememberSaveable(item.id, item.bodyText) { mutableStateOf(item.bodyText) }
    var editTags by rememberSaveable(item.id, item.tags) { mutableStateOf(item.tags.joinToString(", ")) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.background),
    ) {
        if (showBackButton) {
            OneUiSubpageHeader(
                title = item.type.label,
                subtitle = item.sourceAppName.ifBlank { formatRelativeTime(item.createdAtMs) },
                onBack = onBack,
                trailing = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .recoilClickable(RecoilKind.Button, CircleShape, onClick = onToggleFavorite),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(if (item.isFavorite) R.drawable.mc_ic_star_filled else R.drawable.mc_ic_star),
                                contentDescription = "Favorite",
                                tint = if (item.isFavorite) MyCollectionBrand.Orange else c.onSurface,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .recoilClickable(RecoilKind.Button, CircleShape) { isEditing = !isEditing },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.oui_tw_ic_ab_edit_mtrl),
                                contentDescription = "Edit",
                                tint = if (isEditing) c.accent else c.onSurface,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .recoilClickable(RecoilKind.Button, CircleShape) {
                                    shareItem(context, item)
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.mc_ic_share),
                                contentDescription = "Share",
                                tint = c.onSurface,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                },
            )
        } else {
            Spacer(Modifier.height(12.dp))
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = OneUiDimens.PageMargin)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Media Preview (Screenshot / Image)
            val imageModel: Any? = when {
                item.localMediaPath.isNotBlank() && File(item.localMediaPath).exists() -> File(item.localMediaPath)
                item.mediaUri.isNotBlank() -> Uri.parse(item.mediaUri)
                else -> null
            }
            if ((item.type == ItemType.SCREENSHOT || item.type == ItemType.IMAGE) && imageModel != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(OneUiShapes.Card)
                        .background(c.surface),
                ) {
                    AsyncImage(
                        model = imageModel,
                        contentDescription = item.title,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(340.dp),
                    )
                }
            }

            // Voice Memo Player
            if (item.type == ItemType.VOICE) {
                VoicePlayerCard(item = item)
            }

            // Main Title & Metadata Card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(OneUiShapes.Card)
                    .background(c.surface)
                    .padding(18.dp),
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
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = editSummary,
                        onValueChange = { editSummary = it },
                        label = { Text("AI Summary") },
                        minLines = 2,
                        shape = OneUiShapes.TileSmall,
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.divider),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (item.type != ItemType.SCREENSHOT && item.type != ItemType.IMAGE) {
                        Spacer(Modifier.height(10.dp))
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
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = editTags,
                        onValueChange = { editTags = it },
                        label = { Text("Tags (comma-separated)") },
                        singleLine = true,
                        shape = OneUiShapes.TileSmall,
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.divider),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        OneUiCapsuleButton("Cancel") { isEditing = false }
                        Spacer(Modifier.width(10.dp))
                        BrandGradientCapsuleButton(
                            text = "Save",
                            onClick = {
                                onSaveEdits(editTitle, editSummary, editBody, editTags)
                                isEditing = false
                            },
                        )
                    }
                } else {
                    Text(item.title, style = OneUi.type.sectionHeader, color = c.onSurface)
                    Spacer(Modifier.height(6.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (item.sourceAppName.isNotBlank()) {
                            MetaBadge(item.sourceAppName, c.accent)
                        }
                        if (!collectionName.isNullOrBlank()) {
                            MetaBadge(collectionName, MyCollectionBrand.Purple)
                        }
                        if (item.isPrivate) {
                            MetaBadge("Private", MyCollectionBrand.Pink)
                        }
                        Text(formatRelativeTime(item.createdAtMs), style = OneUi.type.caption, color = c.onSurfaceVariant)
                    }
                    if (item.sourceUrl.isNotBlank()) {
                        Spacer(Modifier.height(12.dp))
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
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.mc_ic_link),
                                contentDescription = null,
                                tint = c.accent,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = item.sourceUrl,
                                style = OneUi.type.listSecondary,
                                color = c.accent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            // Galaxy AI / Gemini Insights Card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(OneUiShapes.Card)
                    .background(c.surface)
                    .border(
                        width = 1.dp,
                        brush = MyCollectionBrand.GradientBrush,
                        shape = OneUiShapes.Card,
                    )
                    .padding(18.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.oui_tw_ic_ai_assistant),
                        contentDescription = null,
                        tint = MyCollectionBrand.Pink,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Summary",
                        style = OneUi.type.body.copy(fontWeight = FontWeight.Bold),
                        color = c.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    if (isAnalyzing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MyCollectionBrand.Pink,
                        )
                    } else {
                        OneUiTextButton(
                            text = if (item.aiSummary.isBlank()) "Analyze" else "Refresh",
                            onClick = onAnalyzeWithGemini,
                        )
                    }
                }
                if (item.aiSummary.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = item.aiSummary,
                        style = OneUi.type.body,
                        color = c.onSurface,
                    )
                } else if (item.aiStatus == com.nessuno6.mycollection.data.AiStatus.NEEDS_CHOICE && !isAnalyzing) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "No charging paired device was connected to offload this analysis.",
                        style = OneUi.type.listSecondary,
                        color = c.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    BrandGradientCapsuleButton(
                        text = "Choose how to analyze",
                        onClick = onOpenOffloadChoice,
                    )
                }

                if (item.tags.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        item.tags.forEach { tag ->
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(c.surfaceContainer)
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Text("#$tag", style = OneUi.type.caption, color = c.onSurface)
                            }
                        }
                    }
                }

                // Contextual Actions extracted by Gemini or heuristics
                if (item.contextualActions.isNotEmpty()) {
                    Spacer(Modifier.height(14.dp))
                    Text("Suggested actions", style = OneUi.type.sectionLabel, color = c.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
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
                                    tint = c.accent,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(action.label, style = OneUi.type.chip, color = c.onSurface)
                            }
                        }
                    }
                }
            }

            // Transcript / Body (OCR stays indexed in DB for search & AI, hidden on screenshot/image detail)
            val showBodyCard = item.bodyText.isNotBlank() &&
                !isEditing &&
                item.type != ItemType.SCREENSHOT &&
                item.type != ItemType.IMAGE
            if (showBodyCard) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(OneUiShapes.Card)
                        .background(c.surface)
                        .padding(18.dp),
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
                        OneUiTextButton("Copy") {
                            copyToClipboard(context, item.bodyText)
                            onShowMessage("Copied text")
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(item.bodyText, style = OneUi.type.body, color = c.onSurface)
                }
            }

            // Item management card
            OneUiCardGroup {
                OneUiListRow(
                    title = "Collection",
                    value = collectionName ?: "Uncategorized",
                    leadingIcon = painterResource(R.drawable.mc_ic_collections),
                    leadingCircleColor = MyCollectionBrand.Purple,
                    showDivider = true,
                    onClick = onMoveToCollection,
                )
                OneUiListRow(
                    title = if (item.isPrivate) "Move out of Private" else "Move to Private",
                    leadingIcon = painterResource(R.drawable.mc_ic_lock),
                    leadingCircleColor = MyCollectionBrand.Pink,
                    showDivider = true,
                    onClick = onTogglePrivate,
                )
                OneUiListRow(
                    title = "Delete",
                    leadingIcon = painterResource(R.drawable.mc_ic_trash),
                    leadingCircleColor = c.negative,
                    showDivider = false,
                    onClick = onMoveToTrash,
                )
            }
            Spacer(Modifier.height(24.dp))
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
