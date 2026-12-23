package com.nessuno6.mycollection.si

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import androidx.core.content.ContextCompat
import com.nessuno6.mycollection.data.SiConnectionStatus
import com.nessuno6.mycollection.data.SiIndexedItem
import com.nessuno6.mycollection.data.SiStats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Client bridge into the user's System Intelligence app (`com.nessuno6.systemintelligence`).
 * Uses the `com.nessuno6.systemintelligence.provider` ContentProvider guarded by
 * `com.nessuno6.systemintelligence.permission.ACCESS_INDEXED_FILES` and respects
 * System Intelligence's Zero-Trust Privacy allowlist.
 */
class SystemIntelligenceClient(private val context: Context) {

    fun isInstalled(): Boolean = runCatching {
        context.packageManager.getPackageInfo(PACKAGE_NAME, 0)
        true
    }.getOrDefault(false)

    fun hasRuntimePermission(): Boolean =
        ContextCompat.checkSelfPermission(context, PERMISSION_ACCESS_INDEXED_FILES) ==
            PackageManager.PERMISSION_GRANTED

    fun openSystemIntelligenceApp(): Boolean = runCatching {
        val intent = context.packageManager.getLaunchIntentForPackage(PACKAGE_NAME)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } ?: return false
        context.startActivity(intent)
        true
    }.getOrDefault(false)

    suspend fun probeStatusAndStats(): Pair<SiConnectionStatus, SiStats?> = withContext(Dispatchers.IO) {
        if (!isInstalled()) return@withContext SiConnectionStatus.NOT_INSTALLED to null
        if (!hasRuntimePermission()) return@withContext SiConnectionStatus.PERMISSION_REQUIRED to null

        try {
            val uri = Uri.parse("content://$AUTHORITY/stats")
            context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val stats = SiStats(
                        totalItems = c.getIntOrDefault("total_items", 0),
                        embeddedItems = c.getIntOrDefault("embedded_items", 0),
                        lastRunMs = c.getLongOrDefault("last_run_ms", 0L),
                        lastRunSummary = c.getStringOrEmpty("last_run_summary"),
                        modelSignature = c.getStringOrEmpty("model_signature"),
                    )
                    return@withContext SiConnectionStatus.CONNECTED to stats
                }
            }
            SiConnectionStatus.CONNECTED to SiStats()
        } catch (_: SecurityException) {
            SiConnectionStatus.LOCKED_IN_SI to null
        } catch (_: Exception) {
            SiConnectionStatus.LOCKED_IN_SI to null
        }
    }

    suspend fun fetchRecentItems(type: String? = null, limit: Int = 80): Result<List<SiIndexedItem>> =
        withContext(Dispatchers.IO) {
            if (!isInstalled()) return@withContext Result.failure(IllegalStateException("System Intelligence is not installed"))
            if (!hasRuntimePermission()) return@withContext Result.failure(SecurityException("Permission required"))

            runCatching {
                val builder = Uri.parse("content://$AUTHORITY/items").buildUpon()
                    .appendQueryParameter("limit", limit.coerceIn(1, 300).toString())
                if (!type.isNullOrBlank()) {
                    builder.appendQueryParameter("type", type)
                }
                queryItemsCursor(builder.build())
            }
        }

    suspend fun fetchRecentScreenshots(limit: Int = 60): Result<List<SiIndexedItem>> =
        withContext(Dispatchers.IO) {
            if (!isInstalled()) return@withContext Result.failure(IllegalStateException("System Intelligence is not installed"))
            if (!hasRuntimePermission()) return@withContext Result.failure(SecurityException("Permission required"))

            runCatching {
                // First fetch recent photos and pick screenshots; also try keyword search "screenshot"
                val recentPhotos = queryItemsCursor(
                    Uri.parse("content://$AUTHORITY/photos").buildUpon()
                        .appendQueryParameter("limit", (limit * 2).coerceIn(20, 300).toString())
                        .build(),
                )
                val screenshots = recentPhotos.filter { it.isLikelyScreenshot() }
                if (screenshots.size >= 8) {
                    screenshots.take(limit)
                } else {
                    val searched = queryItemsCursor(
                        Uri.parse("content://$AUTHORITY/search").buildUpon()
                            .appendQueryParameter("q", "screenshot")
                            .appendQueryParameter("type", "PHOTO")
                            .appendQueryParameter("semantic", "false")
                            .appendQueryParameter("limit", limit.toString())
                            .build(),
                    )
                    (screenshots + searched).distinctBy { it.id }.take(limit)
                }
            }
        }

    suspend fun search(query: String, type: String? = null, semantic: Boolean = true, limit: Int = 25): Result<List<SiIndexedItem>> =
        withContext(Dispatchers.IO) {
            val clean = query.trim()
            if (clean.length < 2) return@withContext Result.success(emptyList())
            if (!isInstalled() || !hasRuntimePermission()) return@withContext Result.success(emptyList())

            runCatching {
                val builder = Uri.parse("content://$AUTHORITY/search").buildUpon()
                    .appendQueryParameter("q", clean)
                    .appendQueryParameter("semantic", if (semantic) "true" else "false")
                    .appendQueryParameter("limit", limit.coerceIn(1, 100).toString())
                if (!type.isNullOrBlank()) {
                    builder.appendQueryParameter("type", type)
                }
                queryItemsCursor(builder.build())
            }
        }

    private fun queryItemsCursor(uri: Uri): List<SiIndexedItem> {
        val list = mutableListOf<SiIndexedItem>()
        context.contentResolver.query(uri, null, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val id = c.getStringOrEmpty("id")
                if (id.isBlank()) continue
                list.add(
                    SiIndexedItem(
                        id = id,
                        type = c.getStringOrEmpty("type").ifBlank { "FILE" },
                        title = c.getStringOrEmpty("title"),
                        subtitle = c.getStringOrEmpty("subtitle"),
                        shortDescription = c.getStringOrEmpty("short_description"),
                        bodyText = c.getStringOrEmpty("body_text"),
                        tags = c.getStringOrEmpty("tags"),
                        uri = c.getStringOrEmpty("uri"),
                        mimeType = c.getStringOrEmpty("mime_type"),
                        path = c.getStringOrEmpty("path"),
                        sizeBytes = c.getLongOrDefault("size_bytes", 0L),
                        timestampMs = c.getLongOrDefault("timestamp_ms", 0L),
                        score = c.getDoubleOrDefault("score", 0.5),
                        matchSource = c.getStringOrEmpty("match_source"),
                    ),
                )
            }
        }
        return list
    }

    private fun Cursor.getStringOrEmpty(col: String): String {
        val idx = getColumnIndex(col)
        return if (idx >= 0 && !isNull(idx)) getString(idx).orEmpty() else ""
    }

    private fun Cursor.getIntOrDefault(col: String, fallback: Int): Int {
        val idx = getColumnIndex(col)
        return if (idx >= 0 && !isNull(idx)) getInt(idx) else fallback
    }

    private fun Cursor.getLongOrDefault(col: String, fallback: Long): Long {
        val idx = getColumnIndex(col)
        return if (idx >= 0 && !isNull(idx)) getLong(idx) else fallback
    }

    private fun Cursor.getDoubleOrDefault(col: String, fallback: Double): Double {
        val idx = getColumnIndex(col)
        return if (idx >= 0 && !isNull(idx)) getDouble(idx) else fallback
    }

    suspend fun probeLocalLlmStatus(): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        if (!isInstalled() || !hasRuntimePermission()) return@withContext false to ""
        runCatching {
            val bundle = context.contentResolver.call(
                Uri.parse("content://$AUTHORITY"),
                METHOD_LOCAL_LLM_STATUS,
                null,
                null,
            )
            val ready = bundle?.getBoolean("ready", false) == true
            val modelName = bundle?.getString("model_name").orEmpty()
            ready to modelName
        }.getOrDefault(false to "")
    }

    /**
     * Runs an on-device prompt through System Intelligence's local LLM (Gemini Nano via AICore
     * or Qwen 3.5 via LiteRT-LM) so sensitive data like calendar events never leaves the device.
     */
    suspend fun runLocalLlm(system: String, prompt: String): Result<Pair<String, String>> = withContext(Dispatchers.IO) {
        if (!isInstalled()) return@withContext Result.failure(IllegalStateException("System Intelligence is not installed"))
        if (!hasRuntimePermission()) return@withContext Result.failure(SecurityException("Permission required"))
        runCatching {
            val extras = android.os.Bundle().apply {
                putString("system", system)
                putString("prompt", prompt)
                putBoolean("prefer_overnight", false)
            }
            val bundle = context.contentResolver.call(
                Uri.parse("content://$AUTHORITY"),
                METHOD_RUN_LOCAL_LLM,
                prompt,
                extras,
            ) ?: throw IllegalStateException("No response from on-device model")
            val ok = bundle.getBoolean("ok", false)
            val reply = bundle.getString("reply").orEmpty().trim()
            val modelName = bundle.getString("model_name").orEmpty().ifBlank { "On-device" }
            if (!ok || reply.isBlank()) {
                val err = bundle.getString("error").orEmpty().ifBlank { "On-device model unavailable" }
                throw IllegalStateException(err)
            }
            reply to modelName
        }
    }

    companion object {
        const val PACKAGE_NAME = "com.nessuno6.systemintelligence"
        const val AUTHORITY = "com.nessuno6.systemintelligence.provider"
        const val PERMISSION_ACCESS_INDEXED_FILES =
            "com.nessuno6.systemintelligence.permission.ACCESS_INDEXED_FILES"
        const val METHOD_LOCAL_LLM_STATUS = "local_llm_status"
        const val METHOD_RUN_LOCAL_LLM = "run_local_llm"
    }
}
