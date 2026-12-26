package com.nessuno6.mycollection.capture

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.nessuno6.mycollection.MainActivity
import com.nessuno6.mycollection.R
import com.nessuno6.mycollection.ai.AnalysisEnginePreference
import com.nessuno6.mycollection.ai.GeminiClient
import com.nessuno6.mycollection.data.AiStatus
import com.nessuno6.mycollection.data.CollectionDatabase
import com.nessuno6.mycollection.si.SystemIntelligenceClient
import java.util.Calendar
import java.util.concurrent.TimeUnit

/**
 * Batch-analyzes saved items queued with [AiStatus.PENDING] while the device is charging overnight.
 * Runs on-device first (Qwen 3.5 / AICore) to avoid daytime battery drain and cloud token spend,
 * falling back to cloud only if no local model is ready.
 */
class OvernightAnalysisWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        if (!isCharging(applicationContext) || isDeviceInUse(applicationContext)) return Result.retry()

        val db = CollectionDatabase.getInstance(applicationContext)
        val pending = db.getPendingAnalysisItems(limit = 40)
        if (pending.isEmpty()) return Result.success()

        val gemini = GeminiClient(applicationContext)
        if (!gemini.canAnalyze()) return Result.success()

        val preferOnDevice = gemini.hasLocalModelReady()
        val enginePref = if (preferOnDevice) {
            AnalysisEnginePreference.ON_DEVICE_ONLY
        } else {
            AnalysisEnginePreference.CLOUD_PREFERRED
        }

        val siClient = SystemIntelligenceClient(applicationContext)
        var analyzedCount = 0

        for (rawItem in pending) {
            if (!isCharging(applicationContext) || isDeviceInUse(applicationContext)) break
            var item = rawItem
            if (item.type == com.nessuno6.mycollection.data.ItemType.VOICE && item.bodyText.isBlank()) {
                val tx = gemini.transcribeVoiceItemOnPhone(item).getOrNull()?.trim().orEmpty()
                if (tx.isNotBlank()) {
                    val cleanTitle = tx.lines().firstOrNull()?.trim()?.take(64).orEmpty().ifBlank { item.title }
                    item = item.copy(
                        title = cleanTitle,
                        bodyText = tx,
                        contextualActions = (CaptureHelper.extractHeuristicActions(tx, item.sourceUrl) + item.contextualActions)
                            .distinctBy { it.type to it.value },
                        updatedAtMs = System.currentTimeMillis(),
                    )
                    db.upsertItem(item)
                }
            }
            gemini.analyzeItem(item, enginePreference = enginePref).onSuccess { outcome ->
                val analysis = outcome.analysis
                val targetColId = if (item.collectionId == null && !item.isPrivate && analysis.suggestedCollection.isNotBlank()) {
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
                analyzedCount++

                if (!item.isPrivate) {
                    val proposalText = listOf(finalTitle, updated.aiSummary, mergedBody)
                        .filter { it.isNotBlank() }
                        .joinToString("\n")
                    if (proposalText.length >= 24) {
                        runCatching {
                            siClient.proposeActions(proposalText, item.id, finalTitle)
                        }
                    }
                }
            }
        }

        if (analyzedCount > 0) {
            postOvernightSummaryNotification(applicationContext, analyzedCount)
        }
        return Result.success()
    }

    private fun isCharging(context: Context): Boolean {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        return status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
    }

    private fun isDeviceInUse(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return pm.isInteractive
    }

    private fun postOvernightSummaryNotification(context: Context, count: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "Overnight analysis",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Summary when queued items finish analyzing overnight"
            },
        )
        val openIntent = PendingIntent.getActivity(
            context,
            4099,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val label = if (count == 1) "1 item analyzed overnight" else "$count items analyzed overnight"
        val notif = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_mc_notif)
            .setContentTitle("My Collection")
            .setContentText(label)
            .setContentIntent(openIntent)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(4099, notif)
    }

    companion object {
        private const val CHANNEL_ID = "mc_overnight_analysis"
    }
}

object OvernightAnalysisScheduler {
    private const val PERIODIC_WORK_NAME = "mc_overnight_analysis_periodic"
    private const val PENDING_BATCH_WORK_NAME = "mc_overnight_analysis_pending"

    fun schedulePeriodic(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiresCharging(true)
            .setRequiresDeviceIdle(true)
            .build()
        val request = PeriodicWorkRequestBuilder<OvernightAnalysisWorker>(24, TimeUnit.HOURS)
            .setConstraints(constraints)
            .setInitialDelay(delayUntilNightWindowMs(), TimeUnit.MILLISECONDS)
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
    }

    fun enqueuePendingOvernightBatch(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiresCharging(true)
            .setRequiresDeviceIdle(true)
            .build()
        val request = OneTimeWorkRequestBuilder<OvernightAnalysisWorker>()
            .setConstraints(constraints)
            .setInitialDelay(delayUntilNightWindowMs(), TimeUnit.MILLISECONDS)
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            PENDING_BATCH_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    private fun delayUntilNightWindowMs(): Long {
        val now = Calendar.getInstance()
        val hour = now.get(Calendar.HOUR_OF_DAY)
        // Already inside nighttime window (22:00 – 07:00): run as soon as charging starts
        if (hour >= 22 || hour < 7) return 0L
        val target = (now.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, 22)
            set(Calendar.MINUTE, 30)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return (target.timeInMillis - now.timeInMillis).coerceAtLeast(0L)
    }
}
