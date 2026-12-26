package com.nessuno6.mycollection.sync

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import android.util.Base64
import com.nessuno6.mycollection.data.AiStatus
import com.nessuno6.mycollection.data.CollectionDatabase
import com.nessuno6.mycollection.data.CollectionItem
import com.nessuno6.mycollection.data.CollectionPreferences
import com.nessuno6.mycollection.data.ContextualAction
import com.nessuno6.mycollection.data.ItemType
import com.nessuno6.mycollection.data.SmartCollection
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Zero-trust ContentProvider bridging My Collection with Better Ecosystem Services
 * (`com.deangelis.betterecosystemservices.plugin.intelligence`) for end-to-end encrypted
 * bidirectional sync of every saved element, collection, deletion tombstone, and attached media.
 */
class CollectionSyncProvider : ContentProvider() {

    private val ktJson = Json { ignoreUnknownKeys = true }

    override fun onCreate(): Boolean = true

    private fun enforceTrustedCaller(ctx: Context) {
        val callerUid = Binder.getCallingUid()
        if (callerUid == Process.myUid()) return
        val uidPackages = ctx.packageManager.getPackagesForUid(callerUid)?.toSet().orEmpty()
        val caller = callingPackage?.takeIf { it in uidPackages } ?: uidPackages.firstOrNull()
        if (caller == null || caller !in TRUSTED_CALLERS) {
            throw SecurityException("Package $caller is not authorized to sync My Collection")
        }
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val ctx = context?.applicationContext ?: return null
        enforceTrustedCaller(ctx)
        val db = CollectionDatabase.getInstance(ctx)

        return when (method) {
            METHOD_GET_MANIFEST -> {
                val colsArr = JSONArray()
                for (c in db.getAllCollections()) {
                    colsArr.put(JSONObject().put("id", c.id).put("updatedAtMs", c.updatedAtMs))
                }
                val itemsArr = JSONArray()
                for (item in db.getAllItemsForSync()) {
                    val file = item.localMediaPath.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.isFile && it.length() > 0 }
                    val sha = if (file != null) cachedSha256(file) else ""
                    itemsArr.put(
                        JSONObject()
                            .put("id", item.id)
                            .put("updatedAtMs", item.updatedAtMs)
                            .put("hasMedia", file != null)
                            .put("mediaSize", file?.length() ?: 0L)
                            .put("mediaSha256", sha),
                    )
                }
                val tombsArr = JSONArray()
                for (t in db.getAllTombstones()) {
                    tombsArr.put(
                        JSONObject()
                            .put("entityType", t.entityType)
                            .put("entityId", t.entityId)
                            .put("deletedAtMs", t.deletedAtMs),
                    )
                }
                val manifest = JSONObject()
                    .put("collections", colsArr)
                    .put("items", itemsArr)
                    .put("tombstones", tombsArr)
                Bundle().apply {
                    putBoolean("ok", true)
                    putString("json", manifest.toString())
                    putInt("item_count", itemsArr.length())
                    putInt("collection_count", colsArr.length())
                }
            }

            METHOD_EXPORT_COLLECTION -> {
                val id = arg ?: extras?.getString("id").orEmpty()
                val col = db.getCollectionById(id) ?: return Bundle().apply { putBoolean("ok", false) }
                Bundle().apply {
                    putBoolean("ok", true)
                    putString("json", serializeCollection(col).toString())
                }
            }

            METHOD_EXPORT_ITEM -> {
                val id = arg ?: extras?.getString("id").orEmpty()
                val item = db.getItemById(id) ?: return Bundle().apply { putBoolean("ok", false) }
                val file = item.localMediaPath.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.isFile && it.length() > 0 }
                val sha = if (file != null) cachedSha256(file) else ""
                val ext = file?.extension?.takeIf { it.length in 1..6 }
                    ?: item.mimeType.substringAfter('/', "").substringBefore(';').takeIf { it.length in 1..6 }
                    ?: "bin"
                val obj = serializeItem(item)
                    .put("hasMedia", file != null)
                    .put("mediaSize", file?.length() ?: 0L)
                    .put("mediaSha256", sha)
                    .put("mediaExt", ext)
                Bundle().apply {
                    putBoolean("ok", true)
                    putString("json", obj.toString())
                    putBoolean("has_media", file != null)
                    putLong("media_size", file?.length() ?: 0L)
                    putString("media_sha256", sha)
                    putString("media_ext", ext)
                }
            }

            METHOD_READ_MEDIA_CHUNK -> {
                val id = arg ?: extras?.getString("id").orEmpty()
                val offset = (extras?.getLong("offset", 0L) ?: 0L).coerceAtLeast(0L)
                val length = (extras?.getInt("length", DEFAULT_CHUNK_BYTES) ?: DEFAULT_CHUNK_BYTES)
                    .coerceIn(1024, MAX_CHUNK_BYTES)
                val item = db.getItemById(id) ?: return Bundle().apply { putBoolean("ok", false) }
                val file = item.localMediaPath.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.isFile }
                    ?: return Bundle().apply { putBoolean("ok", false) }
                val totalSize = file.length()
                if (offset >= totalSize) {
                    return Bundle().apply {
                        putBoolean("ok", true)
                        putString("data_b64", "")
                        putBoolean("eof", true)
                        putLong("total_size", totalSize)
                        putString("sha256", cachedSha256(file))
                        putString("ext", file.extension.ifBlank { "bin" })
                        putString("mime_type", item.mimeType)
                    }
                }
                val toRead = minOf(length.toLong(), totalSize - offset).toInt()
                val buf = ByteArray(toRead)
                val readCount = RandomAccessFile(file, "r").use { raf ->
                    raf.seek(offset)
                    var got = 0
                    while (got < toRead) {
                        val n = raf.read(buf, got, toRead - got)
                        if (n <= 0) break
                        got += n
                    }
                    got
                }
                val slice = if (readCount == buf.size) buf else buf.copyOf(readCount)
                Bundle().apply {
                    putBoolean("ok", true)
                    putString("data_b64", Base64.encodeToString(slice, Base64.NO_WRAP))
                    putInt("bytes_read", readCount)
                    putBoolean("eof", offset + readCount >= totalSize)
                    putLong("total_size", totalSize)
                    putString("sha256", cachedSha256(file))
                    putString("ext", file.extension.ifBlank { "bin" })
                    putString("mime_type", item.mimeType)
                }
            }

            METHOD_IMPORT_COLLECTION -> {
                val raw = arg ?: extras?.getString("json").orEmpty()
                val obj = runCatching { JSONObject(raw) }.getOrNull()
                    ?: return Bundle().apply { putBoolean("ok", false) }
                val col = deserializeCollection(obj)
                val applied = db.importCollectionFromSync(col)
                Bundle().apply {
                    putBoolean("ok", true)
                    putBoolean("applied", applied)
                }
            }

            METHOD_IMPORT_ITEM -> {
                val raw = arg ?: extras?.getString("json").orEmpty()
                val obj = runCatching { JSONObject(raw) }.getOrNull()
                    ?: return Bundle().apply { putBoolean("ok", false) }
                val item = deserializeItem(obj)
                val hasMedia = obj.optBoolean("hasMedia", extras?.getBoolean("has_media", false) ?: false)
                val mediaSha = obj.optString("mediaSha256", extras?.getString("media_sha256").orEmpty())
                val res = db.importItemFromSync(
                    incoming = item,
                    incomingHasMedia = hasMedia,
                    incomingMediaSha256 = mediaSha,
                    localMediaSha256 = { path -> File(path).takeIf { it.isFile }?.let(::cachedSha256).orEmpty() },
                )
                Bundle().apply {
                    putBoolean("ok", true)
                    putBoolean("applied", res.applied)
                    putBoolean("needs_media", res.needsMedia)
                }
            }

            METHOD_WRITE_MEDIA_CHUNK -> {
                val id = arg ?: extras?.getString("id").orEmpty()
                val chunkIndex = extras?.getInt("chunk_index", 0) ?: 0
                val isLast = extras?.getBoolean("is_last", false) ?: false
                val dataB64 = extras?.getString("data_b64").orEmpty()
                val expectedSha = extras?.getString("sha256").orEmpty()
                val ext = extras?.getString("ext").orEmpty().replace(Regex("[^a-zA-Z0-9]"), "").take(6).ifBlank { "bin" }
                val mimeType = extras?.getString("mime_type").orEmpty()
                if (id.isBlank()) return Bundle().apply { putBoolean("ok", false) }

                val safeId = id.replace(Regex("[^a-zA-Z0-9_-]"), "_")
                val mediaDir = File(ctx.filesDir, "media").apply { mkdirs() }
                val partFile = File(mediaDir, "mc_sync_${safeId}.part")
                val finalFile = File(mediaDir, "mc_sync_${safeId}.$ext")

                val bytes = if (dataB64.isNotBlank()) {
                    runCatching { Base64.decode(dataB64, Base64.DEFAULT) }.getOrNull()
                        ?: return Bundle().apply { putBoolean("ok", false) }
                } else {
                    ByteArray(0)
                }

                synchronized(mediaWriteLock) {
                    if (chunkIndex == 0 && partFile.exists()) partFile.delete()
                    if (bytes.isNotEmpty()) {
                        java.io.FileOutputStream(partFile, chunkIndex > 0).use { it.write(bytes) }
                    }
                    if (isLast) {
                        if (!partFile.exists()) return Bundle().apply { putBoolean("ok", false) }
                        val actualSha = computeSha256(partFile)
                        if (expectedSha.isNotBlank() && !actualSha.equals(expectedSha, ignoreCase = true)) {
                            partFile.delete()
                            return Bundle().apply {
                                putBoolean("ok", false)
                                putString("error", "checksum_mismatch")
                            }
                        }
                        if (finalFile.exists()) finalFile.delete()
                        if (!partFile.renameTo(finalFile)) {
                            partFile.copyTo(finalFile, overwrite = true)
                            partFile.delete()
                        }
                        shaCache[finalFile.absolutePath] = ShaEntry(finalFile.lastModified(), finalFile.length(), actualSha)
                        db.updateItemLocalMediaPath(id, finalFile.absolutePath, mimeType.takeIf { it.isNotBlank() })
                    }
                }
                Bundle().apply {
                    putBoolean("ok", true)
                    putBoolean("completed", isLast)
                }
            }

            METHOD_APPLY_TOMBSTONE -> {
                val entityType = extras?.getString("entity_type").orEmpty()
                val entityId = extras?.getString("entity_id").orEmpty()
                val deletedAtMs = extras?.getLong("deleted_at_ms", 0L) ?: 0L
                val applied = if (entityType.isNotBlank() && entityId.isNotBlank() && deletedAtMs > 0L) {
                    db.applyTombstoneFromSync(entityType, entityId, deletedAtMs)
                } else {
                    false
                }
                Bundle().apply {
                    putBoolean("ok", true)
                    putBoolean("applied", applied)
                }
            }

            METHOD_NOTIFY_SYNC_STATE -> {
                val prefs = CollectionPreferences(ctx)
                val ts = extras?.getLong("last_sync_ms", System.currentTimeMillis()) ?: System.currentTimeMillis()
                val peer = extras?.getString("peer_name").orEmpty()
                val summary = extras?.getString("summary").orEmpty()
                prefs.lastBesSyncMs = ts
                if (peer.isNotBlank()) prefs.lastBesSyncPeer = peer
                if (summary.isNotBlank()) prefs.lastBesSyncSummary = summary
                Bundle().apply { putBoolean("ok", true) }
            }

            else -> null
        }
    }

    private fun serializeCollection(c: SmartCollection): JSONObject = JSONObject()
        .put("id", c.id)
        .put("name", c.name)
        .put("description", c.description)
        .put("aiSummary", c.aiSummary)
        .put("colorIndex", c.colorIndex)
        .put("isAuto", c.isAuto)
        .put("createdAtMs", c.createdAtMs)
        .put("updatedAtMs", c.updatedAtMs)

    private fun deserializeCollection(o: JSONObject): SmartCollection = SmartCollection(
        id = o.optString("id"),
        name = o.optString("name", "General"),
        description = o.optString("description"),
        aiSummary = o.optString("aiSummary"),
        colorIndex = o.optInt("colorIndex", 0),
        isAuto = o.optBoolean("isAuto", false),
        createdAtMs = o.optLong("createdAtMs", System.currentTimeMillis()),
        updatedAtMs = o.optLong("updatedAtMs", System.currentTimeMillis()),
    )

    private fun serializeItem(i: CollectionItem): JSONObject = JSONObject()
        .put("id", i.id)
        .put("type", i.type.key)
        .put("title", i.title)
        .put("aiSummary", i.aiSummary)
        .put("bodyText", i.bodyText)
        .put("sourceUrl", i.sourceUrl)
        .put("sourceAppName", i.sourceAppName)
        .put("sourceAppPackage", i.sourceAppPackage)
        .put("mimeType", i.mimeType)
        .put("tags", JSONArray(i.tags))
        .put("contextualActionsJson", ktJson.encodeToString(i.contextualActions))
        .put("collectionId", i.collectionId ?: JSONObject.NULL)
        .put("isPrivate", i.isPrivate)
        .put("isFavorite", i.isFavorite)
        .put("isTrashed", i.isTrashed)
        .put("trashedAtMs", i.trashedAtMs)
        .put("createdAtMs", i.createdAtMs)
        .put("updatedAtMs", i.updatedAtMs)
        .put("siItemId", i.siItemId)
        .put("aiStatus", i.aiStatus.key)
        .put("audioDurationMs", i.audioDurationMs)

    private fun deserializeItem(o: JSONObject): CollectionItem {
        val tagsArr = o.optJSONArray("tags")
        val tags = buildList {
            if (tagsArr != null) {
                for (idx in 0 until tagsArr.length()) {
                    val t = tagsArr.optString(idx).trim()
                    if (t.isNotEmpty()) add(t)
                }
            }
        }
        val actionsJson = o.optString("contextualActionsJson", "[]")
        val actions = runCatching { ktJson.decodeFromString<List<ContextualAction>>(actionsJson) }
            .getOrDefault(emptyList())
        val colId = if (o.isNull("collectionId")) null else o.optString("collectionId").takeIf { it.isNotBlank() }
        return CollectionItem(
            id = o.optString("id"),
            type = ItemType.fromKey(o.optString("type")),
            title = o.optString("title"),
            aiSummary = o.optString("aiSummary"),
            bodyText = o.optString("bodyText"),
            sourceUrl = o.optString("sourceUrl"),
            sourceAppName = o.optString("sourceAppName"),
            sourceAppPackage = o.optString("sourceAppPackage"),
            mediaUri = "",
            localMediaPath = "",
            mimeType = o.optString("mimeType"),
            tags = tags,
            contextualActions = actions,
            collectionId = colId,
            isPrivate = o.optBoolean("isPrivate", false),
            isFavorite = o.optBoolean("isFavorite", false),
            isTrashed = o.optBoolean("isTrashed", false),
            trashedAtMs = o.optLong("trashedAtMs", 0L),
            createdAtMs = o.optLong("createdAtMs", System.currentTimeMillis()),
            updatedAtMs = o.optLong("updatedAtMs", System.currentTimeMillis()),
            siItemId = o.optString("siItemId"),
            aiStatus = AiStatus.fromKey(o.optString("aiStatus")),
            audioDurationMs = o.optLong("audioDurationMs", 0L),
        )
    }

    override fun query(uri: Uri, p: Array<out String>?, s: String?, sa: Array<out String>?, so: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    companion object {
        const val AUTHORITY = "com.nessuno6.mycollection.sync"
        const val METHOD_GET_MANIFEST = "get_sync_manifest"
        const val METHOD_EXPORT_COLLECTION = "export_collection"
        const val METHOD_EXPORT_ITEM = "export_item"
        const val METHOD_READ_MEDIA_CHUNK = "read_media_chunk"
        const val METHOD_IMPORT_COLLECTION = "import_collection"
        const val METHOD_IMPORT_ITEM = "import_item"
        const val METHOD_WRITE_MEDIA_CHUNK = "write_media_chunk"
        const val METHOD_APPLY_TOMBSTONE = "apply_tombstone"
        const val METHOD_NOTIFY_SYNC_STATE = "notify_sync_state"

        private const val DEFAULT_CHUNK_BYTES = 128 * 1024
        private const val MAX_CHUNK_BYTES = 192 * 1024

        private val TRUSTED_CALLERS = setOf(
            "com.deangelis.betterecosystemservices.plugin.intelligence",
            "com.deangelis.betterecosystemservices",
            "com.nessuno6.systemintelligence",
            "com.nessuno6.mycollection",
        )

        private data class ShaEntry(val mtime: Long, val len: Long, val sha: String)
        private val shaCache = ConcurrentHashMap<String, ShaEntry>()
        private val mediaWriteLock = Any()

        private fun cachedSha256(file: File): String {
            val path = file.absolutePath
            val mtime = file.lastModified()
            val len = file.length()
            val hit = shaCache[path]
            if (hit != null && hit.mtime == mtime && hit.len == len) return hit.sha
            val sha = computeSha256(file)
            shaCache[path] = ShaEntry(mtime, len, sha)
            return sha
        }

        private fun computeSha256(file: File): String = runCatching {
            val md = MessageDigest.getInstance("SHA-256")
            val buf = ByteArray(16 * 1024)
            file.inputStream().use { ins ->
                while (true) {
                    val n = ins.read(buf)
                    if (n <= 0) break
                    md.update(buf, 0, n)
                }
            }
            md.digest().joinToString("") { "%02x".format(it) }
        }.getOrDefault("")
    }
}
