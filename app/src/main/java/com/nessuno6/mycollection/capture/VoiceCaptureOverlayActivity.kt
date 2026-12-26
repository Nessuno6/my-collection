package com.nessuno6.mycollection.capture

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.work.Data
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.nessuno6.mycollection.R
import com.nessuno6.mycollection.ai.GeminiClient
import com.nessuno6.mycollection.data.AiStatus
import com.nessuno6.mycollection.data.CaptureAnalysisMode
import com.nessuno6.mycollection.data.CollectionDatabase
import com.nessuno6.mycollection.data.CollectionItem
import com.nessuno6.mycollection.data.CollectionPreferences
import com.nessuno6.mycollection.data.ItemType
import com.nessuno6.mycollection.oneui.OneUi
import com.nessuno6.mycollection.oneui.OneUiDuration
import com.nessuno6.mycollection.oneui.OneUiEasing
import com.nessuno6.mycollection.oneui.OneUiTheme
import com.nessuno6.mycollection.oneui.RecoilKind
import com.nessuno6.mycollection.oneui.recoilClickable
import com.nessuno6.mycollection.si.SystemIntelligenceClient
import com.nessuno6.mycollection.ui.AppLanguage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlin.math.sin

/**
 * Translucent Bixby-style floating bottom voice recorder overlay.
 *
 * - Simply records lightweight 16 kHz mono AAC (.m4a) audio (no SpeechRecognizer, zero ML models in My Collection).
 * - When you finish recording, saves the clip into My Collection and hands it to System Intelligence
 *   for on-phone Whisper transcription, then offloads analysis of the transcript to your charging paired
 *   device (or follows My Collection's explicit fallback rules if no peer is charging).
 */
class VoiceCaptureOverlayActivity : ComponentActivity() {

    private var recorder: MediaRecorder? = null
    private var outputFile: File? = null
    private var recordingStartedAtMs: Long = 0L
    private val mainHandler = Handler(Looper.getMainLooper())
    private var hasFinished = false

    private var elapsedSec by mutableLongStateOf(0L)
    private var rmsNormalized by mutableFloatStateOf(0.22f)
    private var isRecording by mutableStateOf(false)
    private var overlayVisible by mutableStateOf(false)
    private var appLanguage by mutableStateOf(AppLanguage.ENGLISH)

    private val ampTicker = object : Runnable {
        override fun run() {
            if (!isRecording || hasFinished) return
            val rec = recorder ?: return
            val amp = runCatching { rec.maxAmplitude }.getOrDefault(0)
            val norm = (amp / 14000f).coerceIn(0.20f, 1f)
            rmsNormalized = rmsNormalized * 0.45f + norm * 0.55f
            elapsedSec = ((SystemClock.elapsedRealtime() - recordingStartedAtMs) / 1000L).coerceAtLeast(0L)
            mainHandler.postDelayed(this, 70L)
        }
    }

    private val audioPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            startAudioRecording()
        } else {
            val msg = if (appLanguage == AppLanguage.ITALIAN) {
                "Serve il permesso microfono per le note vocali"
            } else {
                "Microphone permission is required for voice notes"
            }
            Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show()
            dismissSmoothly()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        appLanguage = AppLanguage.fromCode(CollectionPreferences(this).appLanguageCode.ifBlank { null })

        setContent {
            OneUiTheme {
                LaunchedEffect(Unit) { overlayVisible = true }
                BixbyStyleVoiceRecorderOverlay(
                    visible = overlayVisible,
                    language = appLanguage,
                    elapsedSec = elapsedSec,
                    rmsLevel = rmsNormalized,
                    isRecording = isRecording,
                    onSaveNow = { finishAndSaveRecording() },
                    onCancel = { cancelAndDismiss() },
                )
            }
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            startAudioRecording()
        } else {
            audioPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // Pressing Side + Volume up a second time while recording stops and saves immediately.
        if (isRecording && !hasFinished) {
            finishAndSaveRecording()
        }
    }

    private fun startAudioRecording() {
        stopAndReleaseRecorder(deleteFile = true)
        val started = runCatching {
            val dir = File(filesDir, "media").apply { mkdirs() }
            val out = File(dir, "voice_${UUID.randomUUID().toString().take(12)}.m4a")
            val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(this)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            mr.setAudioSource(MediaRecorder.AudioSource.MIC)
            mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            mr.setAudioChannels(1)
            mr.setAudioSamplingRate(16_000)
            mr.setAudioEncodingBitRate(64_000)
            mr.setOutputFile(out.absolutePath)
            mr.prepare()
            mr.start()

            recorder = mr
            outputFile = out
            recordingStartedAtMs = SystemClock.elapsedRealtime()
            elapsedSec = 0L
            isRecording = true
            mainHandler.post(ampTicker)
            Log.i(TAG, "Started voice recording -> ${out.absolutePath}")
            true
        }.onFailure { err ->
            Log.e(TAG, "Failed to start MediaRecorder", err)
        }.getOrDefault(false)

        if (!started) {
            stopAndReleaseRecorder(deleteFile = true)
            val msg = if (appLanguage == AppLanguage.ITALIAN) {
                "Impossibile avviare il microfono"
            } else {
                "Unable to start microphone"
            }
            Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show()
            dismissSmoothly()
        }
    }

    private fun finishAndSaveRecording() {
        if (hasFinished) return
        hasFinished = true
        isRecording = false
        mainHandler.removeCallbacks(ampTicker)

        val elapsedMs = (SystemClock.elapsedRealtime() - recordingStartedAtMs).coerceAtLeast(0L)
        val file = outputFile
        val rec = recorder
        recorder = null
        outputFile = null

        val stoppedOk = runCatching {
            rec?.stop()
            rec?.release()
            true
        }.getOrElse {
            runCatching { rec?.release() }
            false
        }

        if (!stoppedOk || file == null || !file.exists() || file.length() <= 1024L || elapsedMs < 350L) {
            runCatching { file?.delete() }
            val msg = if (appLanguage == AppLanguage.ITALIAN) {
                "Registrazione troppo breve"
            } else {
                "Recording too short"
            }
            Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show()
            dismissSmoothly()
            return
        }

        val appCtx = applicationContext
        val lang = appLanguage
        CoroutineScope(Dispatchers.IO).launch {
            val prefs = CollectionPreferences(appCtx)
            val mode = prefs.captureAnalysisMode
            val itemId = "item_${UUID.randomUUID().toString().take(12)}"
            val gemini = GeminiClient(appCtx)
            val canRunAi = gemini.canAnalyzeForMode(mode)
            val siClient = SystemIntelligenceClient(appCtx)
            val canTranscribeOnPhone = siClient.isInstalled() && siClient.hasRuntimePermission()
            val label = if (lang == AppLanguage.ITALIAN) "Nota vocale" else "Voice note"

            val item = CollectionItem(
                id = itemId,
                type = ItemType.VOICE,
                title = label,
                sourceAppName = label,
                localMediaPath = file.absolutePath,
                mimeType = "audio/mp4",
                audioDurationMs = elapsedMs,
                aiStatus = if (canRunAi) AiStatus.PENDING else AiStatus.LOCAL_ONLY,
            )
            CollectionDatabase.getInstance(appCtx).upsertItem(item)
            Log.i(TAG, "Saved voice audio $itemId (${file.length()} bytes, ${elapsedMs}ms), canRunAi=$canRunAi, canTranscribe=$canTranscribeOnPhone, mode=$mode")

            if (canRunAi || canTranscribeOnPhone) {
                val transcribeOnly = !canRunAi || mode == CaptureAnalysisMode.OVERNIGHT
                val work = OneTimeWorkRequestBuilder<ShortcutAnalyzeWorker>()
                    .setInputData(
                        Data.Builder()
                            .putString(ShortcutAnalyzeWorker.KEY_ITEM_ID, itemId)
                            .putString(ShortcutAnalyzeWorker.KEY_MODE, mode.key)
                            .putBoolean(ShortcutAnalyzeWorker.KEY_TRANSCRIBE_ONLY, transcribeOnly)
                            .build(),
                    )
                    .build()
                WorkManager.getInstance(appCtx).enqueue(work)
                if (canRunAi && mode == CaptureAnalysisMode.OVERNIGHT) {
                    OvernightAnalysisScheduler.enqueuePendingOvernightBatch(appCtx)
                }
            }

            val toastMsg = if (lang == AppLanguage.ITALIAN) {
                when {
                    !canRunAi && !canTranscribeOnPhone -> "Nota vocale salvata"
                    !canRunAi -> "Nota vocale salvata · Trascrizione in corso"
                    mode == CaptureAnalysisMode.IMMEDIATE_PEER_OFFLOAD -> "Nota vocale salvata · Trascrizione sul telefono e analisi sull'altro dispositivo"
                    mode == CaptureAnalysisMode.OVERNIGHT -> "Nota vocale salvata · Trascrizione sul telefono, analisi notturna"
                    else -> "Nota vocale salvata · Trascrizione in corso"
                }
            } else {
                when {
                    !canRunAi && !canTranscribeOnPhone -> "Voice note saved"
                    !canRunAi -> "Voice note saved · Transcribing on phone"
                    mode == CaptureAnalysisMode.IMMEDIATE_PEER_OFFLOAD -> "Voice note saved · Transcribing on phone & offloading analysis"
                    mode == CaptureAnalysisMode.OVERNIGHT -> "Voice note saved · Transcribing on phone, analyzing overnight"
                    else -> "Voice note saved · Transcribing on phone"
                }
            }
            mainHandler.post {
                Toast.makeText(appCtx, toastMsg, Toast.LENGTH_SHORT).show()
            }
        }
        dismissSmoothly()
    }

    private fun cancelAndDismiss() {
        if (hasFinished) return
        hasFinished = true
        isRecording = false
        mainHandler.removeCallbacks(ampTicker)
        stopAndReleaseRecorder(deleteFile = true)
        dismissSmoothly()
    }

    private fun stopAndReleaseRecorder(deleteFile: Boolean) {
        val rec = recorder
        recorder = null
        if (rec != null) {
            runCatching { rec.stop() }
            runCatching { rec.release() }
        }
        if (deleteFile) {
            runCatching { outputFile?.delete() }
            outputFile = null
        }
    }

    private fun dismissSmoothly() {
        overlayVisible = false
        mainHandler.postDelayed({
            if (!isFinishing) {
                finish()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
                } else {
                    @Suppress("DEPRECATION")
                    overridePendingTransition(0, 0)
                }
            }
        }, 180L)
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        if (!hasFinished) {
            stopAndReleaseRecorder(deleteFile = true)
        }
        super.onDestroy()
    }

    companion object {
        private const val TAG = "VoiceCaptureOverlay"
        const val ACTION_VOICE_OVERLAY = "com.nessuno6.mycollection.ACTION_VOICE_OVERLAY"
    }
}

@Composable
private fun BixbyStyleVoiceRecorderOverlay(
    visible: Boolean,
    language: AppLanguage,
    elapsedSec: Long,
    rmsLevel: Float,
    isRecording: Boolean,
    onSaveNow: () -> Unit,
    onCancel: () -> Unit,
) {
    val c = OneUi.colors
    val infinite = rememberInfiniteTransition(label = "voice_aurora")
    val wavePhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * Math.PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "wave_phase",
    )
    val glowPulse by infinite.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = OneUiEasing.Default),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "glow_pulse",
    )
    val slideEasing = remember { CubicBezierEasing(0.22f, 0.5f, 0f, 1f) }
    val pillBg = if (c.isDark) Color(0xEB1C2029) else Color(0xEBFCFDFF) // ONEUI-OK: floating frosted voice pill
    val scrimColor = if (c.isDark) Color(0x52000000) else Color(0x2810141E) // ONEUI-OK: Bixby full-screen cool gray dim scrim

    val timerText = remember(elapsedSec, language) {
        val mm = elapsedSec / 60L
        val ss = elapsedSec % 60L
        val prefix = if (language == AppLanguage.ITALIAN) "Registrazione" else "Recording"
        String.format(Locale.US, "%s · %02d:%02d", prefix, mm, ss)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onCancel,
            ),
        contentAlignment = Alignment.BottomCenter,
    ) {
        // Full-screen dim scrim + U-shaped ambient bottom/edge Bixby aura drawn on fillMaxSize()
        // so the gradient feathers seamlessly into the scrim with ZERO hard horizontal cutoff.
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(OneUiDuration.PushEnter, easing = OneUiEasing.Default)),
            exit = fadeOut(tween(OneUiDuration.PopupExit)),
            modifier = Modifier.fillMaxSize(),
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val calmIntensity = ((0.30f + rmsLevel * 0.14f) * glowPulse).coerceIn(0.24f, 0.48f)

                // 1. Uniform full-screen cool-gray dimming scrim (~15-18% darkening on light mode)
                drawRect(color = scrimColor)

                // 2. Soft vertical bottom wash sweeping smoothly into the lower ~35-40% of viewport
                drawRect(
                    brush = Brush.verticalGradient(
                        0.00f to Color.Transparent,
                        0.56f to Color.Transparent,
                        0.76f to Color(0xFF8FA8FF).copy(alpha = (calmIntensity * 0.22f)), // ONEUI-OK: Bixby ambient aura
                        0.90f to Color(0xFFA894FF).copy(alpha = (calmIntensity * 0.46f)), // ONEUI-OK: Bixby ambient aura
                        1.00f to Color(0xFF9AB4FF).copy(alpha = (calmIntensity * 0.62f)), // ONEUI-OK: Bixby ambient aura
                        startY = 0f,
                        endY = h,
                    ),
                )

                // 3. Left & bottom-left periwinkle / sky-blue lobe (curves higher up the left edge)
                drawRect(
                    brush = Brush.radialGradient(
                        0.00f to Color(0xFF5C9EFF).copy(alpha = (calmIntensity * 0.95f).coerceIn(0f, 0.56f)), // ONEUI-OK: Bixby periwinkle blue
                        0.45f to Color(0xFF7AAEFF).copy(alpha = (calmIntensity * 0.48f).coerceIn(0f, 0.30f)), // ONEUI-OK: Bixby periwinkle blue
                        0.80f to Color(0xFF7AAEFF).copy(alpha = (calmIntensity * 0.12f).coerceIn(0f, 0.10f)), // ONEUI-OK: Bixby periwinkle blue
                        1.00f to Color.Transparent,
                        center = Offset(w * 0.08f, h * 0.93f),
                        radius = (h * 0.38f).coerceAtLeast(w * 0.65f),
                    ),
                )

                // 4. Center soft violet / lavender blend behind the pill
                drawRect(
                    brush = Brush.radialGradient(
                        0.00f to Color(0xFFA68CFF).copy(alpha = (calmIntensity * 0.80f).coerceIn(0f, 0.46f)), // ONEUI-OK: Bixby lavender
                        0.50f to Color(0xFFB69BFF).copy(alpha = (calmIntensity * 0.34f).coerceIn(0f, 0.22f)), // ONEUI-OK: Bixby lavender
                        1.00f to Color.Transparent,
                        center = Offset(w * 0.50f, h * 0.97f),
                        radius = (h * 0.32f).coerceAtLeast(w * 0.58f),
                    ),
                )

                // 5. Lower-right & right-edge warm peach / pale coral lobe (curves higher up the right edge)
                drawRect(
                    brush = Brush.radialGradient(
                        0.00f to Color(0xFFF5A6B8).copy(alpha = (calmIntensity * 0.85f).coerceIn(0f, 0.48f)), // ONEUI-OK: Bixby warm peach/coral
                        0.45f to Color(0xFFF8B9A6).copy(alpha = (calmIntensity * 0.42f).coerceIn(0f, 0.26f)), // ONEUI-OK: Bixby warm peach/coral
                        0.80f to Color(0xFFE6A8D7).copy(alpha = (calmIntensity * 0.10f).coerceIn(0f, 0.09f)), // ONEUI-OK: Bixby warm peach/coral
                        1.00f to Color.Transparent,
                        center = Offset(w * 0.92f, h * 0.93f),
                        radius = (h * 0.38f).coerceAtLeast(w * 0.65f),
                    ),
                )
            }
        }

        AnimatedVisibility(
            visible = visible,
            enter = slideInVertically(tween(OneUiDuration.Dialog, easing = slideEasing)) { it / 2 } + fadeIn(tween(OneUiDuration.PopupAlpha)),
            exit = slideOutVertically(tween(OneUiDuration.PopupExit)) { it / 2 } + fadeOut(tween(OneUiDuration.PopupExit)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 18.dp),
        ) {
            val pillShape = CircleShape
            Column(
                modifier = Modifier
                    .widthIn(max = 520.dp)
                    .fillMaxWidth()
                    .shadow(
                        elevation = 12.dp,
                        shape = pillShape,
                        ambientColor = Color(0x221846B8),
                        spotColor = Color(0x221846B8),
                    )
                    .clip(pillShape)
                    .background(pillBg)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    )
                    .padding(top = 6.dp, bottom = 12.dp, start = 16.dp, end = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .width(28.dp)
                        .height(3.dp)
                        .clip(CircleShape)
                        .background(c.divider),
                )
                Spacer(Modifier.height(6.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_launcher_mc_badge),
                        contentDescription = "My Collection",
                        modifier = Modifier.size(32.dp),
                    )

                    Spacer(Modifier.width(12.dp))

                    Text(
                        text = timerText,
                        style = OneUi.type.listPrimary.copy(fontWeight = FontWeight.Medium),
                        color = c.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )

                    Spacer(Modifier.width(8.dp))

                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .recoilClickable(RecoilKind.Button, CircleShape, onClick = onCancel),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.mc_ic_close),
                            contentDescription = "Cancel",
                            tint = c.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }

                    Spacer(Modifier.width(2.dp))

                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .recoilClickable(RecoilKind.Button, CircleShape, onClick = onSaveNow),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.mc_ic_check),
                            contentDescription = "Save",
                            tint = c.accent,
                            modifier = Modifier.size(20.dp),
                        )
                    }

                    Spacer(Modifier.width(4.dp))

                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .recoilClickable(RecoilKind.Button, CircleShape, onClick = onSaveNow)
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(3.5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val barGradients = listOf(
                            Brush.verticalGradient(listOf(Color(0xFF66B3FF), Color(0xFF3E78F6))), // ONEUI-OK: Bixby blue-periwinkle equalizer
                            Brush.verticalGradient(listOf(Color(0xFF5AA6FF), Color(0xFF2B6CF6))), // ONEUI-OK: Bixby blue-periwinkle equalizer
                            Brush.verticalGradient(listOf(Color(0xFF6A9EFF), Color(0xFF476DF5))), // ONEUI-OK: Bixby blue-periwinkle equalizer
                            Brush.verticalGradient(listOf(Color(0xFF7EB5FF), Color(0xFF567DF6))), // ONEUI-OK: Bixby blue-periwinkle equalizer
                        )
                        val barOffsets = listOf(0f, 1.3f, 2.6f, 3.9f)
                        val barWeights = listOf(0.68f, 1.0f, 0.88f, 0.62f)
                        barGradients.forEachIndexed { idx, brush ->
                            val oscillation = if (isRecording) {
                                (0.5f + 0.5f * sin(wavePhase + barOffsets[idx])).toFloat()
                            } else {
                                0.2f
                            }
                            val targetHeight = (7f + (rmsLevel * 18f * barWeights[idx] * (0.45f + 0.55f * oscillation)))
                                .coerceIn(7f, 26f).dp
                            val animatedHeight by animateDpAsState(
                                targetValue = targetHeight,
                                animationSpec = tween(durationMillis = 100),
                                label = "eq_bar_$idx",
                            )
                            Box(
                                modifier = Modifier
                                    .width(3.5.dp)
                                    .height(animatedHeight)
                                    .clip(CircleShape)
                                    .background(brush),
                            )
                        }
                    }
                }
            }
        }
    }
}
