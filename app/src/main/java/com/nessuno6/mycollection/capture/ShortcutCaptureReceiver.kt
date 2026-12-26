package com.nessuno6.mycollection.capture

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.util.Log
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.nessuno6.mycollection.MainActivity
import com.nessuno6.mycollection.R
import com.nessuno6.mycollection.ai.AnalysisEnginePreference
import com.nessuno6.mycollection.ai.GeminiClient
import com.nessuno6.mycollection.data.AiStatus
import com.nessuno6.mycollection.data.CaptureAnalysisMode
import com.nessuno6.mycollection.data.CollectionDatabase
import com.nessuno6.mycollection.data.CollectionItem
import com.nessuno6.mycollection.data.CollectionPreferences
import com.nessuno6.mycollection.data.ItemType
import com.nessuno6.mycollection.si.PeerOffloadUnavailableException
import com.nessuno6.mycollection.si.SystemIntelligenceClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Receives screenshots directly from the companion `Save to Collection` Home Up shortcut aid app
 * without pulling the user out of their current app, saves the image into My Collection,
 * and schedules immediate Gemini multimodal analysis ONLY for these shortcut captures.
 */
class ShortcutCaptureReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            ACTION_SAVE_VOICE_AUDIO -> {
                handleVoiceAudioRecording(context, intent)
                return
            }
            ACTION_SAVE_VOICE_NOTE -> {
                handleVoiceNoteTranscript(context, intent)
                return
            }
            ACTION_CAPTURE_AND_ANALYZE -> Unit
            else -> return
        }

        val uri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        } ?: intent.data
        if (uri == null) return

        val sourcePkg = intent.getStringExtra(EXTRA_SOURCE_PACKAGE).orEmpty()
        val sourceApp = intent.getStringExtra(EXTRA_SOURCE_APP).orEmpty()
            .ifBlank { CaptureHelper.resolveAppName(context, sourcePkg) }
        val incomingUrl = intent.getStringExtra(EXTRA_SOURCE_URL).orEmpty().trim()
        val mediaTitle = intent.getStringExtra(EXTRA_MEDIA_TITLE).orEmpty().trim()
        val mediaChannel = intent.getStringExtra(EXTRA_MEDIA_CHANNEL).orEmpty().trim()

        val pendingResult = goAsync()
        val appCtx = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val copied = CaptureHelper.copyUriToInternalMedia(appCtx, uri, "png")
                if (copied != null) {
                    val itemId = "item_${UUID.randomUUID().toString().take(12)}"
                    val prefs = CollectionPreferences(appCtx)
                    val mode = prefs.captureAnalysisMode
                    val gemini = GeminiClient(appCtx)
                    val canRunAi = gemini.canAnalyzeForMode(mode)
                    val resolvedMime = copied.second.ifBlank { "image/png" }

                    // Resolve URL from browser address bar, YouTube video, or Reddit post
                    val resolvedUrl = when {
                        incomingUrl.isNotBlank() -> CaptureHelper.normalizeUrl(incomingUrl)
                        (sourcePkg.contains("youtube", ignoreCase = true) ||
                            sourcePkg.contains("newpipe", ignoreCase = true) ||
                            sourcePkg.contains("libretube", ignoreCase = true)) && mediaTitle.isNotBlank() ->
                            CaptureHelper.resolveYouTubeWatchUrl(mediaTitle, mediaChannel)
                        sourcePkg.contains("reddit", ignoreCase = true) && mediaChannel.startsWith("r/", ignoreCase = true) ->
                            CaptureHelper.resolveRedditUrl(mediaChannel, mediaTitle)
                        else -> ""
                    }

                    // Also save screenshot to device Gallery (Pictures/My Collection) when enabled
                    val galleryUri = if (prefs.saveCapturesToGallery) {
                        CaptureHelper.saveImageToGallery(
                            context = appCtx,
                            sourceFile = java.io.File(copied.first),
                            displayNameHint = mediaTitle.ifBlank { sourceApp.ifBlank { "Screenshot" } },
                            mimeType = resolvedMime,
                        )?.toString().orEmpty()
                    } else {
                        ""
                    }

                    val initialTitle = when {
                        mediaTitle.isNotBlank() -> mediaTitle.take(80)
                        sourceApp.isNotBlank() -> "$sourceApp screenshot"
                        else -> "Screenshot"
                    }
                    val initialActions = if (resolvedUrl.isNotBlank()) {
                        CaptureHelper.extractHeuristicActions("", resolvedUrl)
                    } else {
                        emptyList()
                    }

                    val item = CollectionItem(
                        id = itemId,
                        type = ItemType.SCREENSHOT,
                        title = initialTitle,
                        sourceUrl = resolvedUrl,
                        sourceAppName = sourceApp.ifBlank { "Shortcut" },
                        sourceAppPackage = sourcePkg,
                        mediaUri = galleryUri,
                        localMediaPath = copied.first,
                        mimeType = resolvedMime,
                        contextualActions = initialActions,
                        aiStatus = if (canRunAi) AiStatus.PENDING else AiStatus.LOCAL_ONLY,
                    )
                    CollectionDatabase.getInstance(appCtx).upsertItem(item)

                    if (canRunAi) {
                        if (mode == CaptureAnalysisMode.OVERNIGHT) {
                            OvernightAnalysisScheduler.enqueuePendingOvernightBatch(appCtx)
                        } else {
                            val work = OneTimeWorkRequestBuilder<ShortcutAnalyzeWorker>()
                                .setInputData(
                                    Data.Builder()
                                        .putString(ShortcutAnalyzeWorker.KEY_ITEM_ID, itemId)
                                        .putString(ShortcutAnalyzeWorker.KEY_MODE, mode.key)
                                        .build(),
                                )
                                .build()
                            WorkManager.getInstance(appCtx).enqueue(work)
                        }
                    }

                    val toastText = when {
                        !canRunAi -> "Saved (connect System Intelligence to analyze)"
                        mode == CaptureAnalysisMode.OVERNIGHT -> "Saved · will analyze overnight"
                        mode == CaptureAnalysisMode.IMMEDIATE_PEER_OFFLOAD -> "Saved · offloading to charging device"
                        else -> "Saved to My Collection"
                    }
                    CoroutineScope(Dispatchers.Main).launch {
                        Toast.makeText(appCtx, toastText, Toast.LENGTH_SHORT).show()
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun handleVoiceAudioRecording(context: Context, intent: Intent) {
        val uri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        } ?: intent.data
        if (uri == null) return

        val durationMs = intent.getLongExtra(EXTRA_DURATION_MS, 0L)
        val pendingResult = goAsync()
        val appCtx = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val copied = CaptureHelper.copyUriToInternalMedia(appCtx, uri, "m4a")
                if (copied != null) {
                    val prefs = CollectionPreferences(appCtx)
                    val mode = prefs.captureAnalysisMode
                    val lang = com.nessuno6.mycollection.ui.AppLanguage.fromCode(
                        prefs.appLanguageCode.ifBlank { null },
                    )
                    val itemId = "item_${UUID.randomUUID().toString().take(12)}"
                    val gemini = GeminiClient(appCtx)
                    val canRunAi = gemini.canAnalyzeForMode(mode)
                    val siClient = SystemIntelligenceClient(appCtx)
                    val canTranscribeOnPhone = siClient.isInstalled() && siClient.hasRuntimePermission()
                    val label = if (lang == com.nessuno6.mycollection.ui.AppLanguage.ITALIAN) "Nota vocale" else "Voice note"

                    val item = CollectionItem(
                        id = itemId,
                        type = ItemType.VOICE,
                        title = label,
                        sourceAppName = label,
                        localMediaPath = copied.first,
                        mimeType = "audio/mp4",
                        audioDurationMs = durationMs,
                        aiStatus = if (canRunAi) AiStatus.PENDING else AiStatus.LOCAL_ONLY,
                    )
                    CollectionDatabase.getInstance(appCtx).upsertItem(item)

                    // Step 1: Always transcribe ON THE PHONE via System Intelligence's Whisper Base INT8 model.
                    // Step 2: Offload analysis of the transcript to the charging paired device (or follow
                    // My Collection's explicit Auto-analysis / fallback rules).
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

                    val toastText = if (lang == com.nessuno6.mycollection.ui.AppLanguage.ITALIAN) {
                        when {
                            !canRunAi && !canTranscribeOnPhone -> "Nota vocale salvata"
                            !canRunAi -> "Nota vocale salvata · Trascrizione in corso"
                            mode == CaptureAnalysisMode.IMMEDIATE_PEER_OFFLOAD -> "Nota vocale salvata · Trascrizione e invio all'altro dispositivo"
                            mode == CaptureAnalysisMode.OVERNIGHT -> "Nota vocale salvata · Analisi notturna"
                            else -> "Nota vocale salvata · Trascrizione in corso"
                        }
                    } else {
                        when {
                            !canRunAi && !canTranscribeOnPhone -> "Voice note saved"
                            !canRunAi -> "Voice note saved · Transcribing"
                            mode == CaptureAnalysisMode.IMMEDIATE_PEER_OFFLOAD -> "Voice note saved · Transcribing & offloading to other device"
                            mode == CaptureAnalysisMode.OVERNIGHT -> "Voice note saved · Will analyze overnight"
                            else -> "Voice note saved · Transcribing"
                        }
                    }
                    CoroutineScope(Dispatchers.Main).launch {
                        Toast.makeText(appCtx, toastText, Toast.LENGTH_SHORT).show()
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun handleVoiceNoteTranscript(context: Context, intent: Intent) {
        val transcript = intent.getStringExtra(EXTRA_TRANSCRIPT).orEmpty().trim()
        if (transcript.isBlank()) return
        val pendingResult = goAsync()
        val appCtx = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val prefs = CollectionPreferences(appCtx)
                val mode = prefs.captureAnalysisMode
                val lang = com.nessuno6.mycollection.ui.AppLanguage.fromCode(
                    prefs.appLanguageCode.ifBlank { null },
                )
                val itemId = "item_${UUID.randomUUID().toString().take(12)}"
                val cleanTitle = transcript.lines().firstOrNull()?.trim()?.take(64).orEmpty().ifBlank {
                    if (lang == com.nessuno6.mycollection.ui.AppLanguage.ITALIAN) "Nota vocale" else "Voice note"
                }
                val heuristicActions = CaptureHelper.extractHeuristicActions(transcript, "")
                val gemini = GeminiClient(appCtx)
                val canAnalyze = gemini.canAnalyzeForMode(mode)

                val item = CollectionItem(
                    id = itemId,
                    type = ItemType.VOICE,
                    title = cleanTitle,
                    bodyText = transcript,
                    sourceAppName = if (lang == com.nessuno6.mycollection.ui.AppLanguage.ITALIAN) "Nota vocale" else "Voice note",
                    contextualActions = heuristicActions,
                    aiStatus = if (canAnalyze) AiStatus.PENDING else AiStatus.LOCAL_ONLY,
                )
                CollectionDatabase.getInstance(appCtx).upsertItem(item)

                // On-device transcription already completed; analyze according to My Collection's configured mode
                if (canAnalyze) {
                    if (mode == CaptureAnalysisMode.OVERNIGHT) {
                        OvernightAnalysisScheduler.enqueuePendingOvernightBatch(appCtx)
                    } else {
                        val work = OneTimeWorkRequestBuilder<ShortcutAnalyzeWorker>()
                            .setInputData(
                                Data.Builder()
                                    .putString(ShortcutAnalyzeWorker.KEY_ITEM_ID, itemId)
                                    .putString(ShortcutAnalyzeWorker.KEY_MODE, mode.key)
                                    .build(),
                            )
                            .build()
                        WorkManager.getInstance(appCtx).enqueue(work)
                    }
                }

                val toastMsg = if (lang == com.nessuno6.mycollection.ui.AppLanguage.ITALIAN) {
                    if (canAnalyze) "Nota vocale salvata · Analisi in corso" else "Nota vocale salvata"
                } else {
                    if (canAnalyze) "Voice note saved · Analysing" else "Voice note saved"
                }
                CoroutineScope(Dispatchers.Main).launch {
                    Toast.makeText(appCtx, toastMsg, Toast.LENGTH_SHORT).show()
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_CAPTURE_AND_ANALYZE = "com.nessuno6.mycollection.ACTION_CAPTURE_AND_ANALYZE"
        const val ACTION_SAVE_VOICE_NOTE = "com.nessuno6.mycollection.ACTION_SAVE_VOICE_NOTE"
        const val ACTION_SAVE_VOICE_AUDIO = "com.nessuno6.mycollection.ACTION_SAVE_VOICE_AUDIO"
        const val EXTRA_TRANSCRIPT = "extra_transcript"
        const val EXTRA_DURATION_MS = "extra_duration_ms"
        const val EXTRA_SOURCE_PACKAGE = "extra_source_package"
        const val EXTRA_SOURCE_APP = "extra_source_app"
        const val EXTRA_SOURCE_URL = "extra_source_url"
        const val EXTRA_MEDIA_TITLE = "extra_media_title"
        const val EXTRA_MEDIA_CHANNEL = "extra_media_channel"
    }
}

class ShortcutAnalyzeWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val itemId = inputData.getString(KEY_ITEM_ID) ?: return Result.failure()
        val db = CollectionDatabase.getInstance(applicationContext)
        var item = db.getItemById(itemId) ?: return Result.success()
        val gemini = GeminiClient(applicationContext)
        val mode = CaptureAnalysisMode.fromKey(inputData.getString(KEY_MODE))
        val transcribeOnly = inputData.getBoolean(KEY_TRANSCRIBE_ONLY, false)

        // Step 1 for voice recordings: ALWAYS transcribe on-phone first via System Intelligence
        // Whisper and immediately persist the transcript to SQLite BEFORE any LLM / peer offload
        // analysis so the transcript is never lost if Step 2 fails, times out, or waits for a peer.
        if (item.type == ItemType.VOICE && item.bodyText.isBlank()) {
            val txRes = gemini.transcribeVoiceItemOnPhone(item)
            val transcript = txRes.getOrNull()?.trim().orEmpty()
            if (transcript.isNotBlank()) {
                val cleanTitle = transcript.lines().firstOrNull()?.trim()?.take(64).orEmpty().ifBlank { item.title }
                val heuristicActions = (CaptureHelper.extractHeuristicActions(transcript, item.sourceUrl) + item.contextualActions)
                    .distinctBy { it.type to it.value }
                item = item.copy(
                    title = cleanTitle,
                    bodyText = transcript,
                    contextualActions = heuristicActions,
                    updatedAtMs = System.currentTimeMillis(),
                )
                db.upsertItem(item)
                Log.i(TAG, "Persisted on-phone Whisper transcript for $itemId (${transcript.length} chars)")
            } else {
                val errMsg = txRes.exceptionOrNull()?.message ?: "Unable to transcribe voice recording"
                Log.e(TAG, "On-phone Whisper transcription failed for $itemId: $errMsg", txRes.exceptionOrNull())
                if (transcribeOnly) {
                    db.upsertItem(
                        item.copy(
                            aiStatus = if (mode == CaptureAnalysisMode.OVERNIGHT) AiStatus.PENDING else AiStatus.FAILED,
                            updatedAtMs = System.currentTimeMillis(),
                        ),
                    )
                    return Result.success()
                }
                db.upsertItem(item.copy(aiStatus = AiStatus.FAILED, updatedAtMs = System.currentTimeMillis()))
                postSavedNotification(applicationContext, item.title, errMsg)
                return Result.success()
            }
        }

        if (transcribeOnly) {
            return Result.success()
        }
        if (!gemini.canAnalyzeForMode(mode)) return Result.success()

        val enginePref = when (mode) {
            CaptureAnalysisMode.IMMEDIATE_ON_DEVICE -> AnalysisEnginePreference.ON_DEVICE_ONLY
            CaptureAnalysisMode.IMMEDIATE_PEER_OFFLOAD -> AnalysisEnginePreference.PEER_OFFLOAD_ONLY
            CaptureAnalysisMode.IMMEDIATE_API -> AnalysisEnginePreference.CLOUD_PREFERRED
            CaptureAnalysisMode.OVERNIGHT -> AnalysisEnginePreference.ON_DEVICE_ONLY
        }
        gemini.analyzeItem(item, enginePreference = enginePref).fold(
            onSuccess = { outcome ->
                val analysis = outcome.analysis
                val targetColId = if (item.collectionId == null && analysis.suggestedCollection.isNotBlank()) {
                    db.findOrCreateCollectionByName(analysis.suggestedCollection, isAuto = true).id
                } else {
                    item.collectionId
                }
                val mergedBody = when {
                    analysis.extractedText.isNotBlank() && item.bodyText.isBlank() -> analysis.extractedText
                    else -> item.bodyText
                }
                val mappedActions = (GeminiClient.mapRawActions(analysis.actions) + item.contextualActions)
                    .distinctBy { it.type to it.value }
                val mergedTags = (analysis.tags + item.tags)
                    .map { it.trim().removePrefix("#") }
                    .filter { it.isNotBlank() }
                    .distinctBy { it.lowercase() }
                    .take(8)
                val finalTitle = analysis.title.trim().ifBlank { item.title }
                val finalSourceUrl = CaptureHelper.extractBestUrl(
                    explicitUrl = item.sourceUrl,
                    text = mergedBody,
                    actions = mappedActions,
                )
                val updated = item.copy(
                    title = finalTitle,
                    aiSummary = analysis.summary.trim().ifBlank { item.aiSummary },
                    bodyText = mergedBody,
                    sourceUrl = finalSourceUrl,
                    tags = mergedTags,
                    contextualActions = mappedActions,
                    collectionId = targetColId,
                    aiStatus = AiStatus.ANALYZED,
                    updatedAtMs = System.currentTimeMillis(),
                )
                db.upsertItem(updated)
                val notifTitle = if (mode == CaptureAnalysisMode.IMMEDIATE_PEER_OFFLOAD && outcome.engineLabel.isNotBlank()) {
                    "$finalTitle · ${outcome.engineLabel}"
                } else {
                    finalTitle
                }
                postSavedNotification(applicationContext, notifTitle, updated.aiSummary)
                val proposalText = listOf(finalTitle, updated.aiSummary, mergedBody)
                    .filter { it.isNotBlank() }
                    .joinToString("\n")
                if (!outcome.isOffloaded && proposalText.length >= 24) {
                    runCatching {
                        SystemIntelligenceClient(applicationContext).proposeActions(proposalText, item.id, finalTitle)
                    }
                }
            },
            onFailure = { err ->
                Log.e(TAG, "ShortcutAnalyzeWorker analysis failed for $itemId (mode=$mode): ${err.message}", err)
                if (err is PeerOffloadUnavailableException) {
                    val mergedBody = if (err.extractedOcr.isNotBlank() && item.bodyText.isBlank()) {
                        err.extractedOcr
                    } else {
                        item.bodyText
                    }
                    db.upsertItem(
                        item.copy(
                            bodyText = mergedBody,
                            aiStatus = AiStatus.NEEDS_CHOICE,
                            updatedAtMs = System.currentTimeMillis(),
                        ),
                    )
                    postOffloadChoiceNotification(applicationContext, item.id, item.title)
                } else {
                    db.upsertItem(item.copy(aiStatus = AiStatus.FAILED, updatedAtMs = System.currentTimeMillis()))
                }
            },
        )
        return Result.success()
    }

    private fun postSavedNotification(context: Context, title: String, summary: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_CAPTURES, "Saved captures", NotificationManager.IMPORTANCE_LOW),
            )
        }
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            context,
            2001,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notif = NotificationCompat.Builder(context, CHANNEL_CAPTURES)
            .setSmallIcon(R.drawable.ic_launcher_mc_notif)
            .setContentTitle(title)
            .setContentText(summary.ifBlank { "Saved to My Collection" })
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(NOTIF_ID_CAPTURE, notif)
    }

    private fun postOffloadChoiceNotification(context: Context, itemId: String, title: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_CAPTURES, "Saved captures", NotificationManager.IMPORTANCE_DEFAULT),
            )
        }
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OFFLOAD_CHOICE_ITEM_ID, itemId)
        }
        val pi = PendingIntent.getActivity(
            context,
            2002,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notif = NotificationCompat.Builder(context, CHANNEL_CAPTURES)
            .setSmallIcon(R.drawable.ic_launcher_mc_notif)
            .setContentTitle("No charging device to offload")
            .setContentText("Tap to choose how to analyze \"$title\" in My Collection")
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(NOTIF_ID_OFFLOAD_CHOICE, notif)
    }

    companion object {
        private const val TAG = "ShortcutAnalyzeWorker"
        const val KEY_ITEM_ID = "item_id"
        const val KEY_MODE = "analysis_mode"
        const val KEY_TRANSCRIBE_ONLY = "transcribe_only"
        const val EXTRA_OFFLOAD_CHOICE_ITEM_ID = "extra_offload_choice_item_id"
        private const val CHANNEL_CAPTURES = "my_collection_captures"
        private const val NOTIF_ID_CAPTURE = 4310
        private const val NOTIF_ID_OFFLOAD_CHOICE = 4311
    }
}
