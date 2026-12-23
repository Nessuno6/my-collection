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
        if (intent?.action != ACTION_CAPTURE_AND_ANALYZE) return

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

        val pendingResult = goAsync()
        val appCtx = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val copied = CaptureHelper.copyUriToInternalMedia(appCtx, uri, "png")
                if (copied != null) {
                    val itemId = "item_${UUID.randomUUID().toString().take(12)}"
                    val mode = CollectionPreferences(appCtx).captureAnalysisMode
                    val gemini = GeminiClient(appCtx)
                    val canRunAi = gemini.canAnalyze()
                    val item = CollectionItem(
                        id = itemId,
                        type = ItemType.SCREENSHOT,
                        title = if (sourceApp.isNotBlank()) "$sourceApp screenshot" else "Screenshot",
                        sourceAppName = sourceApp.ifBlank { "Shortcut" },
                        sourceAppPackage = sourcePkg,
                        mediaUri = "",
                        localMediaPath = copied.first,
                        mimeType = copied.second.ifBlank { "image/png" },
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

    companion object {
        const val ACTION_CAPTURE_AND_ANALYZE = "com.nessuno6.mycollection.ACTION_CAPTURE_AND_ANALYZE"
        const val EXTRA_SOURCE_PACKAGE = "extra_source_package"
        const val EXTRA_SOURCE_APP = "extra_source_app"
    }
}

class ShortcutAnalyzeWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val itemId = inputData.getString(KEY_ITEM_ID) ?: return Result.failure()
        val db = CollectionDatabase.getInstance(applicationContext)
        val item = db.getItemById(itemId) ?: return Result.success()
        val gemini = GeminiClient(applicationContext)
        if (!gemini.canAnalyze()) return Result.success()

        val mode = CaptureAnalysisMode.fromKey(inputData.getString(KEY_MODE))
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
                val updated = item.copy(
                    title = finalTitle,
                    aiSummary = analysis.summary.trim().ifBlank { item.aiSummary },
                    bodyText = mergedBody,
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
        const val KEY_ITEM_ID = "item_id"
        const val KEY_MODE = "analysis_mode"
        const val EXTRA_OFFLOAD_CHOICE_ITEM_ID = "extra_offload_choice_item_id"
        private const val CHANNEL_CAPTURES = "my_collection_captures"
        private const val NOTIF_ID_CAPTURE = 4310
        private const val NOTIF_ID_OFFLOAD_CHOICE = 4311
    }
}
