package com.nessuno6.mycollection.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.nessuno6.mycollection.R
import com.nessuno6.mycollection.data.CollectionPreferences
import com.nessuno6.mycollection.data.ThinkingLevel
import com.nessuno6.mycollection.oneui.OneUi
import com.nessuno6.mycollection.oneui.OneUiCapsuleButton
import com.nessuno6.mycollection.oneui.OneUiCardGroup
import com.nessuno6.mycollection.oneui.OneUiDuration
import com.nessuno6.mycollection.oneui.OneUiEasing
import com.nessuno6.mycollection.oneui.OneUiListRow
import com.nessuno6.mycollection.oneui.OneUiShapes
import com.nessuno6.mycollection.oneui.OneUiTextButton
import com.nessuno6.mycollection.oneui.RecoilKind
import com.nessuno6.mycollection.oneui.recoilClickable

private data class FeaturedModelCardSpec(
    val id: String,
    val title: String,
    val tier: String,
)

private val FEATURED_MODELS = listOf(
    FeaturedModelCardSpec("gemini-helium", "Helium", "Fast"),
    FeaturedModelCardSpec("gemini-4-neon", "Neon", "Balanced"),
    FeaturedModelCardSpec("gemini-4-carbon", "Carbon", "Deep"),
    FeaturedModelCardSpec("gemini-3.8-flash", "3.8 Flash", "Light"),
    FeaturedModelCardSpec("gemini-3.1-pro-preview", "3.1 Pro", "Pro"),
    FeaturedModelCardSpec("gemma-4-31b-it", "Gemma 4", "Open"),
)

/**
 * Modern consumer AI bottom-sheet model & thinking selector (inspired by Claude / ChatGPT / One UI 9):
 * - Clean 2-column selectable model cards with outcome-based tags (no raw ID walls, no radio clutter)
 * - Full-width animated segmented thinking-effort bar right below (zero horizontal clipping)
 * - Expandable "More models" drawer with live Google API refresh & custom model ID
 */
@Composable
fun ModelSelectorSheet(
    selectedModelId: String,
    thinkingLevels: Map<String, ThinkingLevel>,
    availableModels: List<String>,
    isLoadingModels: Boolean,
    onSelectModel: (String) -> Unit,
    onSetThinkingLevel: (String, ThinkingLevel) -> Unit,
    onRefreshModels: () -> Unit,
    onDismiss: () -> Unit,
) {
    val c = OneUi.colors
    var showAllModels by rememberSaveable { mutableStateOf(false) }
    var showCustomInput by rememberSaveable { mutableStateOf(false) }

    val catalogOpt = remember(selectedModelId) {
        CollectionPreferences.MODEL_CATALOG.firstOrNull { it.id == selectedModelId }
    }
    val supportsThinking = catalogOpt?.supportsThinking ?: !selectedModelId.startsWith("gemma-", ignoreCase = true)
    val supportsXHigh = catalogOpt?.supportsXHigh
        ?: (selectedModelId.contains("helium", true) || selectedModelId.contains("neon", true) || selectedModelId.contains("carbon", true))
    val thinkingOptions = remember(supportsXHigh) {
        if (supportsXHigh) ThinkingLevel.entries else ThinkingLevel.entries.filter { it != ThinkingLevel.XHIGH }
    }
    val currentThinking = thinkingLevels[selectedModelId] ?: catalogOpt?.defaultThinking ?: ThinkingLevel.AUTO

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp, vertical = 12.dp)
                .navigationBarsPadding(),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 520.dp)
                    .fillMaxWidth()
                    .clip(OneUiShapes.Panel)
                    .background(c.surface)
                    .border(1.dp, c.divider, OneUiShapes.Panel)
                    .padding(horizontal = 18.dp, vertical = 14.dp),
            ) {
                // Drag handle
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .width(36.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(c.surfaceContainerHigh),
                )
                Spacer(Modifier.height(14.dp))

                // Header row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (showAllModels) "All models" else "Model",
                        style = OneUi.type.sectionHeader,
                        color = c.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    if (showAllModels) {
                        if (isLoadingModels) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            OneUiTextButton("Refresh", onClick = onRefreshModels)
                        }
                        OneUiTextButton("Custom") { showCustomInput = true }
                    }
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(c.surfaceContainer)
                            .recoilClickable(RecoilKind.Button, CircleShape, onClick = onDismiss),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.mc_ic_close),
                            contentDescription = "Close",
                            tint = c.onSurface,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))

                if (showCustomInput) {
                    var draftId by rememberSaveable { mutableStateOf(selectedModelId) }
                    OutlinedTextField(
                        value = draftId,
                        onValueChange = { draftId = it },
                        label = { Text("Model ID") },
                        singleLine = true,
                        shape = OneUiShapes.TileSmall,
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.divider),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        OneUiCapsuleButton("Back") { showCustomInput = false }
                        Spacer(Modifier.width(8.dp))
                        BrandGradientCapsuleButton(
                            text = "Use",
                            enabled = draftId.isNotBlank(),
                            onClick = {
                                onSelectModel(draftId.trim())
                                showCustomInput = false
                            },
                        )
                    }
                } else if (showAllModels) {
                    val featuredIds = remember { FEATURED_MODELS.map { it.id }.toSet() }
                    val allIds = remember(availableModels) {
                        (FEATURED_MODELS.map { it.id } + availableModels).distinct()
                    }
                    Column(
                        modifier = Modifier
                            .heightIn(max = 300.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        OneUiCardGroup {
                            allIds.forEachIndexed { idx, id ->
                                val label = CollectionPreferences.MODEL_CATALOG.firstOrNull { it.id == id }?.displayName ?: id
                                val isSelected = selectedModelId == id
                                OneUiListRow(
                                    title = label,
                                    summary = if (label != id) id else null,
                                    value = if (isSelected) "Active" else null,
                                    showDivider = idx < allIds.lastIndex,
                                    onClick = {
                                        onSelectModel(id)
                                        if (id in featuredIds) showAllModels = false
                                    },
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
                        OneUiTextButton("Back") { showAllModels = false }
                    }
                } else {
                    // Clean 2-column selectable cards (6 core models, zero raw ID clutter)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        FEATURED_MODELS.chunked(2).forEach { rowModels ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                rowModels.forEach { m ->
                                    val selected = selectedModelId == m.id
                                    ModelTileCard(
                                        title = m.title,
                                        tier = m.tier,
                                        selected = selected,
                                        modifier = Modifier.weight(1f),
                                        onClick = { onSelectModel(m.id) },
                                    )
                                }
                            }
                        }
                    }

                    // Show active custom/other model pill if selected outside the 6 featured
                    if (FEATURED_MODELS.none { it.id == selectedModelId }) {
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(OneUiShapes.TileSmall)
                                .background(c.accent.copy(alpha = 0.12f))
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = selectedModelId,
                                style = OneUi.type.body.copy(fontWeight = FontWeight.SemiBold),
                                color = c.accent,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Icon(
                                painter = painterResource(R.drawable.mc_ic_check),
                                contentDescription = null,
                                tint = c.accent,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }

                // Full-width animated Segmented Thinking Bar (always fits cleanly without scrolling!)
                if (!showCustomInput && supportsThinking) {
                    Spacer(Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Thinking",
                            style = OneUi.type.sectionLabel,
                            color = c.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = currentThinking.label,
                            style = OneUi.type.sectionLabel,
                            color = c.accent,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    OneUiSegmentedThinkingBar(
                        levels = thinkingOptions,
                        selected = currentThinking,
                        onSelect = { lvl -> onSetThinkingLevel(selectedModelId, lvl) },
                    )
                }

                if (!showCustomInput && !showAllModels) {
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OneUiTextButton("More models") { showAllModels = true }
                        OneUiCapsuleButton("Done", onClick = onDismiss)
                    }
                }
            }
        }
    }
}

@Composable
private fun ModelTileCard(
    title: String,
    tier: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val c = OneUi.colors
    val bg by animateColorAsState(
        targetValue = if (selected) c.accent.copy(alpha = 0.13f) else c.background,
        animationSpec = tween(OneUiDuration.Short, easing = OneUiEasing.Default),
        label = "model_tile_bg",
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) c.accent else Color.Transparent,
        animationSpec = tween(OneUiDuration.Short, easing = OneUiEasing.Default),
        label = "model_tile_border",
    )
    Row(
        modifier = modifier
            .clip(OneUiShapes.TileSmall)
            .background(bg)
            .border(1.5.dp, borderColor, OneUiShapes.TileSmall)
            .recoilClickable(RecoilKind.Card, OneUiShapes.TileSmall, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = OneUi.type.body.copy(fontWeight = FontWeight.SemiBold),
                color = if (selected) c.accent else c.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = tier,
                style = OneUi.type.caption,
                color = c.onSurfaceVariant,
                maxLines = 1,
            )
        }
        if (selected) {
            Icon(
                painter = painterResource(R.drawable.mc_ic_check),
                contentDescription = "Selected",
                tint = c.accent,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/**
 * Full-width One UI segmented capsule track with smooth sliding pill for thinking level.
 */
@Composable
private fun OneUiSegmentedThinkingBar(
    levels: List<ThinkingLevel>,
    selected: ThinkingLevel,
    onSelect: (ThinkingLevel) -> Unit,
) {
    val c = OneUi.colors
    val selectedIndex = levels.indexOf(selected).coerceAtLeast(0)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(CircleShape)
            .background(c.background)
            .padding(4.dp),
    ) {
        val segWidth = maxWidth / levels.size
        val indicatorOffset by animateDpAsState(
            targetValue = segWidth * selectedIndex,
            animationSpec = tween(OneUiDuration.Default, easing = OneUiEasing.Default),
            label = "thinking_seg_offset",
        )

        Box(
            modifier = Modifier
                .offset(x = indicatorOffset)
                .width(segWidth)
                .fillMaxHeight()
                .clip(CircleShape)
                .background(c.surface)
                .border(0.5.dp, c.divider, CircleShape),
        )

        Row(Modifier.fillMaxSize()) {
            levels.forEach { lvl ->
                val isSel = lvl == selected
                val shortLabel = when (lvl) {
                    ThinkingLevel.AUTO -> "Auto"
                    ThinkingLevel.MINIMAL -> "Min"
                    ThinkingLevel.LOW -> "Low"
                    ThinkingLevel.MEDIUM -> "Med"
                    ThinkingLevel.HIGH -> "High"
                    ThinkingLevel.XHIGH -> "Max"
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .recoilClickable(RecoilKind.Button, CircleShape) { onSelect(lvl) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = shortLabel,
                        style = OneUi.type.caption.copy(
                            fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                        ),
                        color = if (isSel) c.accent else c.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
