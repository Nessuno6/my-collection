package com.nessuno6.mycollection.capture

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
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
import com.nessuno6.mycollection.ui.AppLanguage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.math.sin

/**
 * Translucent Bixby-style floating bottom voice capture overlay.
 * - Transcribes speech strictly ON-DEVICE via Android's on-device SpeechRecognizer
 * - Saves the transcribed voice note to My Collection
 * - Schedules OFF-DEVICE Cloud Gemini analysis (title, summary, tags, collection, actions)
 */
class VoiceCaptureOverlayActivity : ComponentActivity() {

    private var speechRecognizer: SpeechRecognizer? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var hasFinished = false

    private var liveTranscript by mutableStateOf("")
    private var rmsNormalized by mutableFloatStateOf(0.12f)
    private var isListening by mutableStateOf(false)
    private var overlayVisible by mutableStateOf(false)
    private var appLanguage by mutableStateOf(AppLanguage.ENGLISH)

    private val audioPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            startOnDeviceRecognition()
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
                BixbyStyleVoiceOverlay(
                    visible = overlayVisible,
                    language = appLanguage,
                    transcript = liveTranscript,
                    rmsLevel = rmsNormalized,
                    isListening = isListening,
                    onSaveNow = { finishAndSaveTranscript() },
                    onCancel = { cancelAndDismiss() },
                )
            }
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            startOnDeviceRecognition()
        } else {
            audioPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun startOnDeviceRecognition(tier: Int = 0) {
        releaseRecognizer()
        val useOnDeviceApi = tier <= 1 &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(this)
        val recognizer = runCatching {
            if (useOnDeviceApi) {
                SpeechRecognizer.createOnDeviceSpeechRecognizer(this)
            } else {
                SpeechRecognizer.createSpeechRecognizer(this)
            }
        }.getOrNull()

        if (recognizer == null) {
            if (tier < 2) {
                mainHandler.post { startOnDeviceRecognition(tier + 1) }
            } else {
                val msg = if (appLanguage == AppLanguage.ITALIAN) {
                    "Riconoscimento vocale sul dispositivo non disponibile"
                } else {
                    "On-device speech recognition is unavailable"
                }
                Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show()
                dismissSmoothly()
            }
            return
        }

        speechRecognizer = recognizer
        recognizer.setRecognitionListener(
            object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    isListening = true
                }

                override fun onBeginningOfSpeech() {
                    isListening = true
                }

                override fun onRmsChanged(rmsdB: Float) {
                    val norm = ((rmsdB + 2f) / 12f).coerceIn(0.18f, 1f)
                    rmsNormalized = rmsNormalized * 0.45f + norm * 0.55f
                }

                override fun onBufferReceived(buffer: ByteArray?) = Unit

                override fun onEndOfSpeech() {
                    isListening = false
                    rmsNormalized = 0.2f
                }

                override fun onError(error: Int) {
                    isListening = false
                    rmsNormalized = 0.15f
                    if (hasFinished) return
                    val retryable = error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ||
                        error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ||
                        error == SpeechRecognizer.ERROR_SERVER_DISCONNECTED ||
                        error == SpeechRecognizer.ERROR_CLIENT ||
                        error == SpeechRecognizer.ERROR_AUDIO
                    if (retryable && tier < 2) {
                        mainHandler.post { startOnDeviceRecognition(tier + 1) }
                        return
                    }
                    val partial = liveTranscript.trim()
                    if (partial.isNotBlank()) {
                        persistAndAnalyzeOffDevice(partial)
                    } else if (error == SpeechRecognizer.ERROR_NO_MATCH ||
                        error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                    ) {
                        val msg = if (appLanguage == AppLanguage.ITALIAN) {
                            "Nessuna voce rilevata"
                        } else {
                            "Didn't catch anything"
                        }
                        Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show()
                        dismissSmoothly()
                    } else {
                        dismissSmoothly()
                    }
                }

                override fun onResults(results: Bundle?) {
                    isListening = false
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                    val finalText = matches.firstOrNull()?.trim().orEmpty().ifBlank { liveTranscript.trim() }
                    if (finalText.isNotBlank()) {
                        liveTranscript = finalText
                        persistAndAnalyzeOffDevice(finalText)
                    } else {
                        dismissSmoothly()
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                        .orEmpty()
                    if (partial.isNotBlank()) {
                        liveTranscript = partial
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            },
        )

        val defaultLocaleTag = java.util.Locale.getDefault().toLanguageTag()
        val localeTag = when {
            appLanguage == AppLanguage.ITALIAN -> "it-IT"
            defaultLocaleTag.startsWith("en", ignoreCase = true) -> defaultLocaleTag
            else -> "en-GB"
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            if (tier != 1) {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeTag)
            }
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            if (tier <= 1) {
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            }
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2200L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1800L)
        }
        runCatching {
            recognizer.startListening(intent)
            isListening = true
        }.onFailure {
            if (tier < 2) {
                startOnDeviceRecognition(tier + 1)
            } else {
                dismissSmoothly()
            }
        }
    }

    private fun finishAndSaveTranscript() {
        if (hasFinished) return
        val current = liveTranscript.trim()
        if (current.isNotBlank()) {
            persistAndAnalyzeOffDevice(current)
        } else {
            runCatching { speechRecognizer?.stopListening() }
            mainHandler.postDelayed({
                if (!hasFinished) {
                    val latest = liveTranscript.trim()
                    if (latest.isNotBlank()) {
                        persistAndAnalyzeOffDevice(latest)
                    } else {
                        dismissSmoothly()
                    }
                }
            }, 350L)
        }
    }

    private fun persistAndAnalyzeOffDevice(transcript: String) {
        if (hasFinished) return
        hasFinished = true
        releaseRecognizer()

        val appCtx = applicationContext
        val lang = appLanguage
        CoroutineScope(Dispatchers.IO).launch {
            val itemId = "item_${UUID.randomUUID().toString().take(12)}"
            val cleanTitle = transcript.lines().firstOrNull()?.trim()?.take(64).orEmpty().ifBlank {
                if (lang == AppLanguage.ITALIAN) "Nota vocale" else "Voice note"
            }
            val heuristicActions = CaptureHelper.extractHeuristicActions(transcript, "")
            val gemini = GeminiClient(appCtx)
            val canAnalyze = gemini.canAnalyze()

            val item = CollectionItem(
                id = itemId,
                type = ItemType.VOICE,
                title = cleanTitle,
                bodyText = transcript,
                sourceAppName = if (lang == AppLanguage.ITALIAN) "Nota vocale" else "Voice note",
                contextualActions = heuristicActions,
                aiStatus = if (canAnalyze) AiStatus.PENDING else AiStatus.LOCAL_ONLY,
            )
            CollectionDatabase.getInstance(appCtx).upsertItem(item)

            // Transcription ran ON-DEVICE; schedule OFF-DEVICE Cloud Gemini analysis
            if (canAnalyze) {
                val work = OneTimeWorkRequestBuilder<ShortcutAnalyzeWorker>()
                    .setInputData(
                        Data.Builder()
                            .putString(ShortcutAnalyzeWorker.KEY_ITEM_ID, itemId)
                            .putString(ShortcutAnalyzeWorker.KEY_MODE, CaptureAnalysisMode.IMMEDIATE_API.key)
                            .build(),
                    )
                    .build()
                WorkManager.getInstance(appCtx).enqueue(work)
            }

            val toastMsg = if (lang == AppLanguage.ITALIAN) {
                if (canAnalyze) "Nota vocale salvata · Analisi in corso" else "Nota vocale salvata"
            } else {
                if (canAnalyze) "Voice note saved · Analysing" else "Voice note saved"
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
        releaseRecognizer()
        dismissSmoothly()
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

    private fun releaseRecognizer() {
        runCatching {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        }
        speechRecognizer = null
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        releaseRecognizer()
        super.onDestroy()
    }

    companion object {
        const val ACTION_VOICE_OVERLAY = "com.nessuno6.mycollection.ACTION_VOICE_OVERLAY"
    }
}

@Composable
private fun BixbyStyleVoiceOverlay(
    visible: Boolean,
    language: AppLanguage,
    transcript: String,
    rmsLevel: Float,
    isListening: Boolean,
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
        initialValue = 0.85f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = OneUiEasing.Default),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "glow_pulse",
    )
    val slideEasing = remember { CubicBezierEasing(0.22f, 0.5f, 0f, 1f) }
    val pillBg = if (c.isDark) Color(0xF01C2029) else Color(0xF5FCFDFF) // ONEUI-OK: floating frosted voice pill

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
        // Soft Bixby-style luminous aurora wash rising from the bottom edge of the screen
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(OneUiDuration.Default)),
            exit = fadeOut(tween(150)),
            modifier = Modifier
                .fillMaxWidth()
                .height(260.dp)
                .align(Alignment.BottomCenter),
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val intensity = (0.38f + rmsLevel * 0.24f) * glowPulse
                // Left sky-blue luminous mist
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFF4C9BFF).copy(alpha = intensity.coerceIn(0f, 0.65f)), // ONEUI-OK: voice overlay aurora
                            Color(0xFF6B8BFF).copy(alpha = (intensity * 0.48f).coerceIn(0f, 0.35f)), // ONEUI-OK: voice overlay aurora
                            Color.Transparent,
                        ),
                        center = Offset(w * 0.22f, h * 0.96f),
                        radius = w * 0.78f,
                    ),
                )
                // Right lavender-blue luminous mist (matches Bixby screenshot bottom aura)
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFFA68BFF).copy(alpha = (intensity * 0.85f).coerceIn(0f, 0.55f)), // ONEUI-OK: voice overlay aurora
                            Color(0xFFE09BFF).copy(alpha = (intensity * 0.36f).coerceIn(0f, 0.28f)), // ONEUI-OK: voice overlay aurora
                            Color.Transparent,
                        ),
                        center = Offset(w * 0.80f, h * 0.96f),
                        radius = w * 0.74f,
                    ),
                )
            }
        }

        // Floating Bixby-style bottom capsule pill
        AnimatedVisibility(
            visible = visible,
            enter = slideInVertically(tween(300, easing = slideEasing)) { it / 2 } + fadeIn(tween(200)),
            exit = slideOutVertically(tween(150)) { it / 2 } + fadeOut(tween(150)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 22.dp, vertical = 18.dp),
        ) {
            val pillShape = RoundedCornerShape(32.dp)
            Column(
                modifier = Modifier
                    .widthIn(max = 520.dp)
                    .fillMaxWidth()
                    .shadow(
                        elevation = 14.dp,
                        shape = pillShape,
                        ambientColor = Color(0x2A1846B8),
                        spotColor = Color(0x2A1846B8),
                    )
                    .clip(pillShape)
                    .background(pillBg)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}, // consume clicks inside pill
                    )
                    .padding(top = 6.dp, bottom = 12.dp, start = 16.dp, end = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Subtle top grab-handle bar (matching Bixby screenshot)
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
                    // Left: New My Collection 3D blue cube icon
                    Image(
                        painter = painterResource(R.drawable.ic_launcher_mc_badge),
                        contentDescription = "My Collection",
                        modifier = Modifier.size(32.dp),
                    )

                    Spacer(Modifier.width(12.dp))

                    // Center: Live on-device transcript or "Listening..." prompt
                    val placeholder = if (language == AppLanguage.ITALIAN) {
                        "In ascolto..."
                    } else {
                        "Listening..."
                    }
                    Text(
                        text = transcript.ifBlank { placeholder },
                        style = OneUi.type.listPrimary.copy(
                            fontWeight = if (transcript.isNotBlank()) FontWeight.Medium else FontWeight.Normal,
                        ),
                        color = if (transcript.isNotBlank()) c.onSurface else c.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )

                    Spacer(Modifier.width(10.dp))

                    // Right action: Check/Save (when text exists) or Cancel
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .recoilClickable(RecoilKind.Button, CircleShape) {
                                if (transcript.isNotBlank()) onSaveNow() else onCancel()
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(
                                if (transcript.isNotBlank()) R.drawable.mc_ic_check else R.drawable.mc_ic_close,
                            ),
                            contentDescription = if (transcript.isNotBlank()) "Save" else "Cancel",
                            tint = if (transcript.isNotBlank()) c.accent else c.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }

                    Spacer(Modifier.width(4.dp))

                    // Right: 4 animated blue Bixby equalizer bars (tap to finish & save)
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .recoilClickable(RecoilKind.Button, CircleShape, onClick = onSaveNow)
                            .padding(horizontal = 6.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(3.5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val barColors = listOf(
                            Color(0xFF4B9BFF), // ONEUI-OK: Bixby blue equalizer
                            Color(0xFF2B74F6), // ONEUI-OK: Bixby blue equalizer
                            Color(0xFF3E68F5), // ONEUI-OK: Bixby blue equalizer
                            Color(0xFF5BA8FF), // ONEUI-OK: Bixby blue equalizer
                        )
                        val barOffsets = listOf(0f, 1.3f, 2.6f, 3.9f)
                        val barWeights = listOf(0.68f, 1.0f, 0.88f, 0.62f)
                        barColors.forEachIndexed { idx, color ->
                            val oscillation = if (isListening) {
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
                                    .background(color),
                            )
                        }
                    }
                }
            }
        }
    }
}
