package com.nessuno6.mycollection.capture

import android.content.Context
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import com.nessuno6.mycollection.data.ContextualAction
import com.nessuno6.mycollection.data.ContextualActionType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

data class WebLinkPreview(
    val url: String,
    val title: String,
    val description: String,
    val domain: String,
)

object CaptureHelper {

    fun copyUriToInternalMedia(context: Context, uri: Uri, extensionHint: String = "bin"): Pair<String, String>? {
        return runCatching {
            val mime = context.contentResolver.getType(uri).orEmpty()
            val displayName = queryDisplayName(context, uri)
            val ext = displayName.substringAfterLast('.', "").takeIf { it.length in 1..6 }
                ?: mime.substringAfter('/', "").substringBefore(';').takeIf { it.length in 1..6 }
                ?: extensionHint
            val mediaDir = File(context.filesDir, "media").apply { mkdirs() }
            val outFile = File(mediaDir, "mc_${UUID.randomUUID().toString().take(12)}.$ext")
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(outFile).use { output ->
                    input.copyTo(output)
                }
            } ?: return null
            outFile.absolutePath to mime
        }.getOrNull()
    }

    fun queryDisplayName(context: Context, uri: Uri): String {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0).orEmpty() else ""
            }.orEmpty()
        }.getOrDefault("")
    }

    fun resolveAppName(context: Context, packageName: String?): String {
        if (packageName.isNullOrBlank()) return ""
        return runCatching {
            val ai = context.packageManager.getApplicationInfo(packageName, 0)
            context.packageManager.getApplicationLabel(ai).toString()
        }.getOrDefault(packageName.substringAfterLast('.').replaceFirstChar { it.uppercase() })
    }

    fun extractFirstUrl(text: String): String {
        val regex = Regex("""https?://[^\s<>"')\]]+""", RegexOption.IGNORE_CASE)
        return regex.find(text)?.value.orEmpty()
    }

    fun extractHeuristicActions(text: String, sourceUrl: String = ""): List<ContextualAction> {
        val actions = mutableListOf<ContextualAction>()
        val url = sourceUrl.ifBlank { extractFirstUrl(text) }
        if (url.isNotBlank()) {
            val host = runCatching { URL(url).host.removePrefix("www.") }.getOrDefault("website")
            actions.add(ContextualAction(ContextualActionType.OPEN_URL, "Open $host", url))
        }

        val email = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""").find(text)?.value
        if (!email.isNullOrBlank()) {
            actions.add(ContextualAction(ContextualActionType.SEND_EMAIL, "Email $email", email))
        }

        val phone = Regex("""(?<!\d)(?:\+?\d{1,3}[\s.-]?)?\(?\d{3}\)?[\s.-]?\d{3}[\s.-]?\d{4}(?!\d)""").find(text)?.value
        if (!phone.isNullOrBlank()) {
            actions.add(ContextualAction(ContextualActionType.CALL_PHONE, "Call $phone", phone))
        }

        return actions.distinctBy { it.type to it.value }
    }

    suspend fun fetchLinkPreview(rawUrl: String): WebLinkPreview = withContext(Dispatchers.IO) {
        val normalized = if (rawUrl.startsWith("http://") || rawUrl.startsWith("https://")) rawUrl else "https://$rawUrl"
        val domain = runCatching { URL(normalized).host.removePrefix("www.") }.getOrDefault(normalized)
        runCatching {
            val conn = (URL(normalized).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 8_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 15) MyCollection/1.0")
            }
            if (conn.responseCode in 200..299) {
                val html = conn.inputStream.bufferedReader().use { reader ->
                    val buf = CharArray(32_768)
                    val read = reader.read(buf)
                    if (read > 0) String(buf, 0, read) else ""
                }
                val ogTitle = Regex(
                    """<meta[^>]+property=["']og:title["'][^>]+content=["']([^"']+)["']""",
                    RegexOption.IGNORE_CASE,
                ).find(html)?.groupValues?.getOrNull(1)
                val htmlTitle = Regex("""<title[^>]*>([^<]+)</title>""", RegexOption.IGNORE_CASE)
                    .find(html)?.groupValues?.getOrNull(1)
                val ogDesc = Regex(
                    """<meta[^>]+(?:property=["']og:description["']|name=["']description["'])[^>]+content=["']([^"']+)["']""",
                    RegexOption.IGNORE_CASE,
                ).find(html)?.groupValues?.getOrNull(1)

                val cleanTitle = decodeHtmlEntities((ogTitle ?: htmlTitle ?: domain).trim())
                val cleanDesc = decodeHtmlEntities(ogDesc.orEmpty().trim())
                WebLinkPreview(normalized, cleanTitle.ifBlank { domain }, cleanDesc, domain)
            } else {
                WebLinkPreview(normalized, domain, "", domain)
            }
        }.getOrElse {
            WebLinkPreview(normalized, domain, "", domain)
        }
    }

    private fun decodeHtmlEntities(text: String): String =
        text.replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace(Regex("\\s+"), " ")
            .trim()
}

class VoiceRecorderManager(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var activeFile: File? = null
    private var startedAtMs: Long = 0L

    fun startRecording(): Result<File> = runCatching {
        stopAndDiscard()
        val mediaDir = File(context.filesDir, "media").apply { mkdirs() }
        val outFile = File(mediaDir, "voice_${UUID.randomUUID().toString().take(12)}.m4a")
        val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        mr.apply {
            setAudioSource(MediaRecorder.AudioSource.MIC)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            setAudioEncodingBitRate(96_000)
            setAudioSamplingRate(44_100)
            setOutputFile(outFile.absolutePath)
            prepare()
            start()
        }
        recorder = mr
        activeFile = outFile
        startedAtMs = System.currentTimeMillis()
        outFile
    }

    fun currentAmplitudeNormalized(): Float {
        val raw = runCatching { recorder?.maxAmplitude ?: 0 }.getOrDefault(0)
        return (raw / 24_000f).coerceIn(0.05f, 1f)
    }

    fun stopAndSave(): Pair<File, Long>? {
        val file = activeFile ?: return null
        val duration = (System.currentTimeMillis() - startedAtMs).coerceAtLeast(500L)
        return runCatching {
            recorder?.stop()
            recorder?.release()
            recorder = null
            activeFile = null
            file to duration
        }.getOrElse {
            stopAndDiscard()
            null
        }
    }

    fun stopAndDiscard() {
        runCatching { recorder?.stop() }
        runCatching { recorder?.release() }
        recorder = null
        activeFile?.delete()
        activeFile = null
    }
}
