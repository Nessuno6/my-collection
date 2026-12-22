package com.nessuno6.mycollection.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nessuno6.mycollection.R
import com.nessuno6.mycollection.capture.VoiceRecorderManager
import com.nessuno6.mycollection.data.SmartCollection
import com.nessuno6.mycollection.oneui.OneUi
import com.nessuno6.mycollection.oneui.OneUiCapsuleButton
import com.nessuno6.mycollection.oneui.OneUiCardGroup
import com.nessuno6.mycollection.oneui.OneUiListRow
import com.nessuno6.mycollection.oneui.OneUiShapes
import com.nessuno6.mycollection.oneui.RecoilKind
import com.nessuno6.mycollection.oneui.recoilClickable
import kotlinx.coroutines.delay
import java.io.File

enum class CaptureModalMode {
    HUB,
    NOTE_OR_LINK,
    VOICE_RECORD,
}

@Composable
fun QuickCaptureModal(
    initialMode: CaptureModalMode,
    isPrivateTarget: Boolean,
    hasAudioPermission: Boolean,
    onRequestAudioPermission: () -> Unit,
    onPickImage: () -> Unit,
    onPickDocument: () -> Unit,
    onSyncSystemIntelligence: () -> Unit,
    onSaveTextOrLink: (title: String, text: String, isPrivate: Boolean) -> Unit,
    onSaveVoice: (file: File, durationMs: Long, isPrivate: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var mode by rememberSaveable { mutableStateOf(initialMode) }
    var saveAsPrivate by rememberSaveable { mutableStateOf(isPrivateTarget) }

    when (mode) {
        CaptureModalMode.HUB -> {
            OneUiModalPanel(
                onDismiss = onDismiss,
                title = "Add to My Collection",
                subtitle = if (saveAsPrivate) "Saving to Private Collection" else "Capture anything — Gemini organizes it automatically",
            ) {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CaptureActionTile(
                            title = "Screenshot / Photo",
                            subtitle = "OCR & AI tags",
                            iconRes = R.drawable.oui_ic_screen_capture,
                            accent = MyCollectionBrand.Purple,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                onDismiss()
                                onPickImage()
                            },
                        )
                        CaptureActionTile(
                            title = "Voice Memo",
                            subtitle = "Transcribe & summarize",
                            iconRes = R.drawable.oui_ic_foldable_voice,
                            accent = MyCollectionBrand.Pink,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                if (hasAudioPermission) {
                                    mode = CaptureModalMode.VOICE_RECORD
                                } else {
                                    onRequestAudioPermission()
                                }
                            },
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CaptureActionTile(
                            title = "Link or Note",
                            subtitle = "URL preview & text",
                            iconRes = R.drawable.mc_ic_link,
                            accent = MyCollectionBrand.Orange,
                            modifier = Modifier.weight(1f),
                            onClick = { mode = CaptureModalMode.NOTE_OR_LINK },
                        )
                        CaptureActionTile(
                            title = "File / PDF",
                            subtitle = "Docs & attachments",
                            iconRes = R.drawable.mc_ic_file,
                            accent = OneUi.colors.accent,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                onDismiss()
                                onPickDocument()
                            },
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    OneUiCardGroup {
                        OneUiListRow(
                            title = "Sync System Intelligence screenshots",
                            summary = "Pull recent screenshots & OCR from System Intelligence",
                            leadingIcon = painterResource(R.drawable.oui_ic_category_utilities),
                            leadingCircleColor = OneUi.colors.accent,
                            showDivider = true,
                            onClick = {
                                onDismiss()
                                onSyncSystemIntelligence()
                            },
                        )
                        OneUiSwitchRow(
                            title = "Save directly to Private Collection",
                            summary = "Hidden behind biometric lock",
                            checked = saveAsPrivate,
                            onCheckedChange = { saveAsPrivate = it },
                            leadingIcon = painterResource(R.drawable.mc_ic_lock),
                            leadingCircleColor = MyCollectionBrand.Purple,
                            showDivider = false,
                        )
                    }
                }
            }
        }

        CaptureModalMode.NOTE_OR_LINK -> {
            var title by rememberSaveable { mutableStateOf("") }
            var body by rememberSaveable { mutableStateOf("") }
            val c = OneUi.colors
            OneUiModalPanel(
                onDismiss = onDismiss,
                title = "Save link or note",
                subtitle = "Paste a URL, flight code, address, or snippet",
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title (optional — Gemini can generate)") },
                    singleLine = true,
                    shape = OneUiShapes.TileSmall,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = c.accent,
                        unfocusedBorderColor = c.divider,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = body,
                    onValueChange = { body = it },
                    label = { Text("URL, text snippet, or note") },
                    minLines = 4,
                    maxLines = 8,
                    shape = OneUiShapes.TileSmall,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = c.accent,
                        unfocusedBorderColor = c.divider,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OneUiCapsuleButton("Back", onClick = { mode = CaptureModalMode.HUB })
                    Spacer(Modifier.width(10.dp))
                    BrandGradientCapsuleButton(
                        text = "Save",
                        enabled = body.isNotBlank(),
                        onClick = {
                            onSaveTextOrLink(title, body, saveAsPrivate)
                            onDismiss()
                        },
                    )
                }
            }
        }

        CaptureModalMode.VOICE_RECORD -> {
            VoiceCapturePanel(
                saveAsPrivate = saveAsPrivate,
                onSaved = { file, durationMs ->
                    onSaveVoice(file, durationMs, saveAsPrivate)
                    onDismiss()
                },
                onCancel = onDismiss,
            )
        }
    }
}

@Composable
private fun CaptureActionTile(
    title: String,
    subtitle: String,
    iconRes: Int,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val c = OneUi.colors
    Column(
        modifier = modifier
            .clip(OneUiShapes.TileSmall)
            .background(c.background)
            .recoilClickable(RecoilKind.Card, OneUiShapes.TileSmall, onClick = onClick)
            .padding(14.dp),
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(accent.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(20.dp),
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(title, style = OneUi.type.body.copy(fontWeight = FontWeight.SemiBold), color = c.onSurface, maxLines = 1)
        Text(subtitle, style = OneUi.type.caption, color = c.onSurfaceVariant, maxLines = 1)
    }
}

@Composable
private fun VoiceCapturePanel(
    saveAsPrivate: Boolean,
    onSaved: (File, Long) -> Unit,
    onCancel: () -> Unit,
) {
    val context = LocalContext.current
    val recorder = remember { VoiceRecorderManager(context) }
    var isRecording by remember { mutableStateOf(false) }
    var elapsedMs by remember { mutableLongStateOf(0L) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    val bars = remember { mutableStateListOf<Float>().apply { repeat(24) { add(0.12f) } } }
    var latestAmp by remember { mutableFloatStateOf(0.12f) }

    LaunchedEffect(Unit) {
        recorder.startRecording().fold(
            onSuccess = { isRecording = true },
            onFailure = { err -> errorMsg = err.message ?: "Unable to access microphone" },
        )
    }

    LaunchedEffect(isRecording) {
        while (isRecording) {
            delay(100)
            elapsedMs += 100
            latestAmp = recorder.currentAmplitudeNormalized()
            bars.removeAt(0)
            bars.add(latestAmp)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (isRecording) recorder.stopAndDiscard()
        }
    }

    val c = OneUi.colors
    OneUiModalPanel(
        onDismiss = {
            isRecording = false
            recorder.stopAndDiscard()
            onCancel()
        },
        title = "Voice Memo",
        subtitle = if (saveAsPrivate) "Recording into Private Collection" else "Gemini will transcribe & summarize when saved",
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (errorMsg != null) {
                Text(errorMsg.orEmpty(), style = OneUi.type.body, color = c.negative)
                Spacer(Modifier.height(14.dp))
                OneUiCapsuleButton("Close", onClick = onCancel)
            } else {
                Text(
                    text = formatDuration(elapsedMs),
                    style = OneUi.type.displayLight,
                    color = c.onSurface,
                )
                Spacer(Modifier.height(16.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    bars.forEachIndexed { idx, amp ->
                        val frac = idx / bars.size.toFloat()
                        val barColor = when {
                            frac < 0.33f -> MyCollectionBrand.Purple
                            frac < 0.66f -> MyCollectionBrand.Pink
                            else -> MyCollectionBrand.Orange
                        }
                        Box(
                            modifier = Modifier
                                .width(5.dp)
                                .height((8 + amp * 44).dp)
                                .clip(CircleShape)
                                .background(barColor),
                        )
                    }
                }
                Spacer(Modifier.height(20.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                ) {
                    OneUiCapsuleButton("Discard") {
                        isRecording = false
                        recorder.stopAndDiscard()
                        onCancel()
                    }
                    BrandGradientCapsuleButton(
                        text = "Save Memo",
                        icon = painterResource(R.drawable.mc_ic_stop),
                        onClick = {
                            isRecording = false
                            val result = recorder.stopAndSave()
                            if (result != null) {
                                onSaved(result.first, result.second)
                            } else {
                                onCancel()
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
fun CreateCollectionModal(
    onCreate: (name: String, description: String, colorIndex: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }
    var colorIndex by rememberSaveable { mutableStateOf(0) }
    val c = OneUi.colors

    OneUiModalPanel(
        onDismiss = onDismiss,
        title = "New Collection",
        subtitle = "Group screenshots, links, voice memos, and notes",
    ) {
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("Collection name") },
            singleLine = true,
            shape = OneUiShapes.TileSmall,
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.divider),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = description,
            onValueChange = { description = it },
            label = { Text("Description (optional)") },
            singleLine = true,
            shape = OneUiShapes.TileSmall,
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.accent, unfocusedBorderColor = c.divider),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MyCollectionBrand.CollectionAccents.forEachIndexed { idx, swatch ->
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(swatch)
                        .then(
                            if (idx == colorIndex) Modifier.border(2.5.dp, c.onSurface, CircleShape)
                            else Modifier,
                        )
                        .recoilClickable(RecoilKind.Button, CircleShape) { colorIndex = idx },
                    contentAlignment = Alignment.Center,
                ) {
                    if (idx == colorIndex) {
                        Icon(
                            painter = painterResource(R.drawable.mc_ic_check),
                            contentDescription = "Selected",
                            tint = Color(0xFFFCFCFF),
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            OneUiCapsuleButton("Cancel", onClick = onDismiss)
            Spacer(Modifier.width(10.dp))
            BrandGradientCapsuleButton(
                text = "Create",
                enabled = name.isNotBlank(),
                onClick = {
                    onCreate(name, description, colorIndex)
                    onDismiss()
                },
            )
        }
    }
}

@Composable
fun AssignCollectionModal(
    collections: List<SmartCollection>,
    onSelectCollection: (String?) -> Unit,
    onCreateNew: () -> Unit,
    onDismiss: () -> Unit,
) {
    OneUiModalPanel(
        onDismiss = onDismiss,
        title = "Move to Collection",
        subtitle = "Choose a destination or remove from collection",
    ) {
        Column(
            modifier = Modifier
                .heightIn(max = 320.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            OneUiCardGroup {
                OneUiListRow(
                    title = "Uncategorized (All)",
                    leadingIcon = painterResource(R.drawable.mc_ic_all_grid),
                    showDivider = collections.isNotEmpty(),
                    onClick = {
                        onSelectCollection(null)
                        onDismiss()
                    },
                )
                collections.forEachIndexed { idx, col ->
                    OneUiListRow(
                        title = col.name,
                        summary = col.description.ifBlank { if (col.isAuto) "AI Smart Collection" else null },
                        leadingIcon = painterResource(R.drawable.mc_ic_collections),
                        leadingCircleColor = MyCollectionBrand.accentForIndex(col.colorIndex),
                        showDivider = idx < collections.lastIndex,
                        onClick = {
                            onSelectCollection(col.id)
                            onDismiss()
                        },
                    )
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            OneUiCapsuleButton("+ New Collection", onClick = {
                onDismiss()
                onCreateNew()
            })
        }
    }
}
