package com.nessuno6.mycollection.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.nessuno6.mycollection.R
import com.nessuno6.mycollection.oneui.OneUi
import com.nessuno6.mycollection.oneui.OneUiDimens
import com.nessuno6.mycollection.oneui.OneUiDuration
import com.nessuno6.mycollection.oneui.OneUiEasing
import com.nessuno6.mycollection.oneui.OneUiShapes
import com.nessuno6.mycollection.oneui.RecoilKind
import com.nessuno6.mycollection.oneui.recoilClickable
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * One UI 9.5 My Collection vibrant purple -> pink -> orange brand palette.
 */
object MyCollectionBrand {
    val Purple = Color(0xFF7C4DFF) // ONEUI-OK: My Collection brand gradient
    val Pink = Color(0xFFFF4D8D)   // ONEUI-OK: My Collection brand gradient
    val Orange = Color(0xFFFF8A3D) // ONEUI-OK: My Collection brand gradient

    val GradientBrush: Brush = Brush.linearGradient(listOf(Purple, Pink, Orange))

    val CollectionAccents = listOf(
        Purple,
        Pink,
        Orange,
        Color(0xFF387AFF),
        Color(0xFF25B871),
        Color(0xFF8A5CFF),
    )

    fun accentForIndex(index: Int): Color =
        CollectionAccents[Math.abs(index) % CollectionAccents.size]
}

fun formatRelativeTime(timestampMs: Long): String {
    if (timestampMs <= 0L) return "Never"
    val diff = System.currentTimeMillis() - timestampMs
    return when {
        diff < 60_000L -> "Just now"
        diff < 3_600_000L -> "${diff / 60_000L}m ago"
        diff < 86_400_000L -> "${diff / 3_600_000L}h ago"
        diff < 7 * 86_400_000L -> "${diff / 86_400_000L}d ago"
        else -> SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(timestampMs))
    }
}

fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return String.format(Locale.US, "%d:%02d", min, sec)
}

/**
 * Vibrant One UI 9.5 purple-pink-orange capture ripple border animation
 * triggered whenever a new screenshot, voice memo, link, or snippet is captured.
 */
@Composable
fun CaptureRippleOverlay(tick: Int, modifier: Modifier = Modifier) {
    val progress = remember { Animatable(1f) }
    LaunchedEffect(tick) {
        if (tick > 0) {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(durationMillis = 720, easing = OneUiEasing.Default))
        }
    }
    if (progress.value < 0.99f) {
        Canvas(modifier = modifier.fillMaxSize()) {
            val t = progress.value
            val alpha = (1f - t).coerceIn(0f, 1f)
            val strokePx = (18.dp.toPx() * (1f - t * 0.65f)).coerceAtLeast(2f)
            val inset = strokePx / 2f
            drawRoundRect(
                brush = Brush.linearGradient(
                    colors = listOf(
                        MyCollectionBrand.Purple.copy(alpha = alpha * 0.85f),
                        MyCollectionBrand.Pink.copy(alpha = alpha * 0.90f),
                        MyCollectionBrand.Orange.copy(alpha = alpha * 0.85f),
                    ),
                    start = Offset(0f, size.height * t),
                    end = Offset(size.width, size.height * (1f - t)),
                ),
                topLeft = Offset(inset, inset),
                size = Size(size.width - strokePx, size.height - strokePx),
                cornerRadius = CornerRadius(32.dp.toPx(), 32.dp.toPx()),
                style = Stroke(width = strokePx),
            )
        }
    }
}

/**
 * Compact subpage top bar: back chevron, title, optional trailing actions.
 */
@Composable
fun OneUiSubpageHeader(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val c = OneUi.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .height(OneUiDimens.ToolbarHeight)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .recoilClickable(RecoilKind.Button, CircleShape, onClick = onBack),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.mc_ic_back),
                contentDescription = "Back",
                tint = c.onSurface,
                modifier = Modifier.size(24.dp),
            )
        }
        Spacer(Modifier.width(4.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = OneUi.type.subpageTitle,
                color = c.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = OneUi.type.caption,
                    color = c.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (trailing != null) {
            trailing()
        }
    }
}

@Composable
fun OneUiSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    summary: String? = null,
    leadingIcon: Painter? = null,
    leadingCircleColor: Color? = null,
    showDivider: Boolean = true,
) {
    val c = OneUi.colors
    com.nessuno6.mycollection.oneui.OneUiListRow(
        title = title,
        summary = summary,
        leadingIcon = leadingIcon,
        leadingCircleColor = leadingCircleColor,
        showDivider = showDivider,
        onClick = { onCheckedChange(!checked) },
        trailing = {
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color(0xFFFCFCFF),
                    checkedTrackColor = c.accent,
                    uncheckedThumbColor = Color(0xFFFCFCFF),
                    uncheckedTrackColor = c.surfaceContainerHigh,
                    uncheckedBorderColor = Color.Transparent,
                ),
            )
        },
    )
}

/**
 * One UI bottom-anchored floating modal panel (28dp radius, max width 520dp on tablets).
 */
@Composable
fun OneUiModalPanel(
    onDismiss: () -> Unit,
    title: String,
    subtitle: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = OneUi.colors
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 16.dp)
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
                    .padding(20.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(title, style = OneUi.type.sectionHeader, color = c.onSurface)
                        if (!subtitle.isNullOrBlank()) {
                            Spacer(Modifier.height(2.dp))
                            Text(subtitle, style = OneUi.type.listSecondary, color = c.onSurfaceVariant)
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(c.surfaceContainer)
                            .recoilClickable(RecoilKind.Button, CircleShape, onClick = onDismiss),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.oui_fab_sys_close),
                            contentDescription = "Close",
                            tint = c.onSurface,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
                content()
            }
        }
    }
}

@Composable
fun OneUiToastBanner(message: String?, modifier: Modifier = Modifier) {
    val c = OneUi.colors
    AnimatedVisibility(
        visible = !message.isNullOrBlank(),
        modifier = modifier,
        enter = fadeIn(tween(OneUiDuration.Short, easing = OneUiEasing.Default)) +
            scaleIn(tween(OneUiDuration.Short, easing = OneUiEasing.Default), initialScale = 0.92f),
        exit = fadeOut(tween(OneUiDuration.Short)) + scaleOut(tween(OneUiDuration.Short), targetScale = 0.92f),
    ) {
        Box(
            modifier = Modifier
                .padding(horizontal = 24.dp)
                .clip(CircleShape)
                .background(c.toast)
                .padding(horizontal = 18.dp, vertical = 11.dp),
        ) {
            Text(
                text = message.orEmpty(),
                style = OneUi.type.body,
                color = c.onToast,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun BrandGradientCapsuleButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: Painter? = null,
) {
    Row(
        modifier = modifier
            .heightIn(min = 44.dp)
            .clip(CircleShape)
            .background(
                if (enabled) MyCollectionBrand.GradientBrush
                else Brush.linearGradient(listOf(OneUi.colors.surfaceContainer, OneUi.colors.surfaceContainer)),
            )
            .recoilClickable(RecoilKind.Button, CircleShape, enabled = enabled, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(
                painter = icon,
                contentDescription = null,
                tint = if (enabled) Color(0xFFFCFCFF) else OneUi.colors.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = text,
            style = OneUi.type.button.copy(fontWeight = FontWeight.SemiBold),
            color = if (enabled) Color(0xFFFCFCFF) else OneUi.colors.onSurfaceVariant,
            maxLines = 1,
        )
    }
}
