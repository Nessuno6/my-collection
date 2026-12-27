package com.nessuno6.mycollection.data

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

data class SyncTombstone(
    val entityType: String,
    val entityId: String,
    val deletedAtMs: Long,
)

data class SyncImportResult(
    val applied: Boolean,
    val needsMedia: Boolean,
)

class CollectionDatabase private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    private val appCtx = context.applicationContext
    private val json = Json { ignoreUnknownKeys = true }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE collections (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                description TEXT NOT NULL DEFAULT '',
                ai_summary TEXT NOT NULL DEFAULT '',
                color_index INTEGER NOT NULL DEFAULT 0,
                is_auto INTEGER NOT NULL DEFAULT 0,
                created_at_ms INTEGER NOT NULL,
                updated_at_ms INTEGER NOT NULL
            )
            """.trimIndent(),
        )

        db.execSQL(
            """
            CREATE TABLE items (
                id TEXT PRIMARY KEY,
                type TEXT NOT NULL,
                title TEXT NOT NULL,
                ai_summary TEXT NOT NULL DEFAULT '',
                body_text TEXT NOT NULL DEFAULT '',
                source_url TEXT NOT NULL DEFAULT '',
                source_app_name TEXT NOT NULL DEFAULT '',
                source_app_package TEXT NOT NULL DEFAULT '',
                media_uri TEXT NOT NULL DEFAULT '',
                local_media_path TEXT NOT NULL DEFAULT '',
                mime_type TEXT NOT NULL DEFAULT '',
                tags TEXT NOT NULL DEFAULT '',
                contextual_actions_json TEXT NOT NULL DEFAULT '[]',
                collection_id TEXT,
                is_private INTEGER NOT NULL DEFAULT 0,
                is_favorite INTEGER NOT NULL DEFAULT 0,
                is_trashed INTEGER NOT NULL DEFAULT 0,
                trashed_at_ms INTEGER NOT NULL DEFAULT 0,
                created_at_ms INTEGER NOT NULL,
                updated_at_ms INTEGER NOT NULL,
                si_item_id TEXT NOT NULL DEFAULT '',
                ai_status TEXT NOT NULL DEFAULT 'LOCAL_ONLY',
                audio_duration_ms INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent(),
        )

        db.execSQL("CREATE INDEX idx_items_state ON items(is_trashed, is_private, created_at_ms DESC)")
        db.execSQL("CREATE INDEX idx_items_collection ON items(collection_id)")
        db.execSQL("CREATE INDEX idx_items_si_id ON items(si_item_id)")

        db.execSQL(
            """
            CREATE VIRTUAL TABLE items_fts USING fts4(
                item_id,
                title,
                ai_summary,
                body_text,
                tags,
                source_app_name,
                source_url,
                tokenize=unicode61
            )
            """.trimIndent(),
        )

        createTombstonesTable(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            createTombstonesTable(db)
        }
    }

    private fun createTombstonesTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS sync_tombstones (
                entity_type TEXT NOT NULL,
                entity_id TEXT NOT NULL,
                deleted_at_ms INTEGER NOT NULL,
                PRIMARY KEY (entity_type, entity_id)
            )
            """.trimIndent(),
        )
    }

    private fun notifyDataChanged(fromSync: Boolean) {
        _syncChanges.tryEmit(System.currentTimeMillis())
        if (!fromSync) {
            notifyBesCollectionChanged(appCtx)
        }
    }

    @Synchronized
    fun upsertItem(item: CollectionItem, fromSync: Boolean = false) {
        val db = writableDatabase
        val values = ContentValues().apply {
            put("id", item.id)
            put("type", item.type.key)
            put("title", item.title)
            put("ai_summary", item.aiSummary)
            put("body_text", item.bodyText)
            put("source_url", item.sourceUrl)
            put("source_app_name", item.sourceAppName)
            put("source_app_package", item.sourceAppPackage)
            put("media_uri", item.mediaUri)
            put("local_media_path", item.localMediaPath)
            put("mime_type", item.mimeType)
            put("tags", item.tags.joinToString(","))
            put("contextual_actions_json", json.encodeToString(item.contextualActions))
            put("collection_id", item.collectionId)
            put("is_private", if (item.isPrivate) 1 else 0)
            put("is_favorite", if (item.isFavorite) 1 else 0)
            put("is_trashed", if (item.isTrashed) 1 else 0)
            put("trashed_at_ms", item.trashedAtMs)
            put("created_at_ms", item.createdAtMs)
            put("updated_at_ms", item.updatedAtMs)
            put("si_item_id", item.siItemId)
            put("ai_status", item.aiStatus.key)
            put("audio_duration_ms", item.audioDurationMs)
        }
        db.beginTransaction()
        try {
            db.insertWithOnConflict("items", null, values, SQLiteDatabase.CONFLICT_REPLACE)
            db.delete("items_fts", "item_id = ?", arrayOf(item.id))
            val ftsValues = ContentValues().apply {
                put("item_id", item.id)
                put("title", item.title)
                put("ai_summary", item.aiSummary)
                put("body_text", item.bodyText)
                put("tags", item.tags.joinToString(" "))
                put("source_app_name", item.sourceAppName)
                put("source_url", item.sourceUrl)
            }
            db.insert("items_fts", null, ftsValues)
            db.delete("sync_tombstones", "entity_type = ? AND entity_id = ?", arrayOf(ENTITY_ITEM, item.id))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        notifyDataChanged(fromSync)
    }

    @Synchronized
    fun getItemById(id: String): CollectionItem? {
        readableDatabase.rawQuery("SELECT * FROM items WHERE id = ? LIMIT 1", arrayOf(id)).use { c ->
            return if (c.moveToFirst()) readItem(c) else null
        }
    }

    @Synchronized
    fun findBySiItemId(siItemId: String): CollectionItem? {
        if (siItemId.isBlank()) return null
        readableDatabase.rawQuery("SELECT * FROM items WHERE si_item_id = ? LIMIT 1", arrayOf(siItemId)).use { c ->
            return if (c.moveToFirst()) readItem(c) else null
        }
    }

    @Synchronized
    fun getActiveItems(includePrivate: Boolean = false): List<CollectionItem> {
        val where = if (includePrivate) "is_trashed = 0" else "is_trashed = 0 AND is_private = 0"
        val list = mutableListOf<CollectionItem>()
        readableDatabase.rawQuery(
            "SELECT * FROM items WHERE $where ORDER BY is_favorite DESC, created_at_ms DESC",
            null,
        ).use { c ->
            while (c.moveToNext()) list.add(readItem(c))
        }
        return list
    }

    @Synchronized
    fun getPendingAnalysisItems(limit: Int = 50): List<CollectionItem> {
        val list = mutableListOf<CollectionItem>()
        readableDatabase.rawQuery(
            "SELECT * FROM items WHERE is_trashed = 0 AND ai_status = ? ORDER BY created_at_ms ASC LIMIT ?",
            arrayOf(AiStatus.PENDING.key, limit.toString()),
        ).use { c ->
            while (c.moveToNext()) list.add(readItem(c))
        }
        return list
    }

    @Synchronized
    fun getPrivateItems(): List<CollectionItem> {
        val list = mutableListOf<CollectionItem>()
        readableDatabase.rawQuery(
            "SELECT * FROM items WHERE is_trashed = 0 AND is_private = 1 ORDER BY created_at_ms DESC",
            null,
        ).use { c ->
            while (c.moveToNext()) list.add(readItem(c))
        }
        return list
    }

    @Synchronized
    fun getTrashedItems(): List<CollectionItem> {
        val list = mutableListOf<CollectionItem>()
        readableDatabase.rawQuery(
            "SELECT * FROM items WHERE is_trashed = 1 ORDER BY trashed_at_ms DESC",
            null,
        ).use { c ->
            while (c.moveToNext()) list.add(readItem(c))
        }
        return list
    }

    @Synchronized
    fun getItemsInCollection(collectionId: String): List<CollectionItem> {
        val list = mutableListOf<CollectionItem>()
        readableDatabase.rawQuery(
            "SELECT * FROM items WHERE collection_id = ? AND is_trashed = 0 AND is_private = 0 ORDER BY created_at_ms DESC",
            arrayOf(collectionId),
        ).use { c ->
            while (c.moveToNext()) list.add(readItem(c))
        }
        return list
    }

    @Synchronized
    fun searchItems(query: String, includePrivate: Boolean = false, limit: Int = 50): List<CollectionItem> {
        val clean = query.trim()
        if (clean.isEmpty()) return getActiveItems(includePrivate).take(limit)
        val tokens = clean.split(Regex("\\s+"))
            .map { it.replace(Regex("[^\\p{L}\\p{N}_-]"), "") }
            .filter { it.isNotBlank() }
        val privateClause = if (includePrivate) "" else "AND i.is_private = 0"

        if (tokens.isNotEmpty()) {
            val matchQuery = tokens.joinToString(" ") { "$it*" }
            val ftsResults = runCatching {
                val list = mutableListOf<CollectionItem>()
                readableDatabase.rawQuery(
                    """
                    SELECT i.* FROM items i
                    INNER JOIN items_fts f ON i.id = f.item_id
                    WHERE items_fts MATCH ? AND i.is_trashed = 0 $privateClause
                    ORDER BY i.is_favorite DESC, i.created_at_ms DESC
                    LIMIT ?
                    """.trimIndent(),
                    arrayOf(matchQuery, limit.toString()),
                ).use { c ->
                    while (c.moveToNext()) list.add(readItem(c))
                }
                list
            }.getOrDefault(emptyList())
            if (ftsResults.isNotEmpty()) return ftsResults
        }

        // Fallback substring LIKE search
        val like = "%$clean%"
        val list = mutableListOf<CollectionItem>()
        readableDatabase.rawQuery(
            """
            SELECT * FROM items
            WHERE is_trashed = 0 ${if (includePrivate) "" else "AND is_private = 0"}
              AND (title LIKE ? OR ai_summary LIKE ? OR body_text LIKE ? OR tags LIKE ? OR source_app_name LIKE ? OR source_url LIKE ?)
            ORDER BY created_at_ms DESC
            LIMIT ?
            """.trimIndent(),
            arrayOf(like, like, like, like, like, like, limit.toString()),
        ).use { c ->
            while (c.moveToNext()) list.add(readItem(c))
        }
        return list
    }

    @Synchronized
    fun moveToTrash(ids: Collection<String>, fromSync: Boolean = false) {
        if (ids.isEmpty()) return
        val now = System.currentTimeMillis()
        val db = writableDatabase
        db.beginTransaction()
        try {
            ids.forEach { id ->
                val cv = ContentValues().apply {
                    put("is_trashed", 1)
                    put("trashed_at_ms", now)
                    put("updated_at_ms", now)
                }
                db.update("items", cv, "id = ?", arrayOf(id))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        notifyDataChanged(fromSync)
    }

    @Synchronized
    fun restoreFromTrash(ids: Collection<String>, fromSync: Boolean = false) {
        if (ids.isEmpty()) return
        val now = System.currentTimeMillis()
        val db = writableDatabase
        db.beginTransaction()
        try {
            ids.forEach { id ->
                val cv = ContentValues().apply {
                    put("is_trashed", 0)
                    put("trashed_at_ms", 0L)
                    put("updated_at_ms", now)
                }
                db.update("items", cv, "id = ?", arrayOf(id))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        notifyDataChanged(fromSync)
    }

    @Synchronized
    fun setFavorite(ids: Collection<String>, isFavorite: Boolean, fromSync: Boolean = false) {
        if (ids.isEmpty()) return
        val now = System.currentTimeMillis()
        val db = writableDatabase
        db.beginTransaction()
        try {
            ids.forEach { id ->
                val cv = ContentValues().apply {
                    put("is_favorite", if (isFavorite) 1 else 0)
                    put("updated_at_ms", now)
                }
                db.update("items", cv, "id = ?", arrayOf(id))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        notifyDataChanged(fromSync)
    }

    @Synchronized
    fun setPrivate(ids: Collection<String>, isPrivate: Boolean, fromSync: Boolean = false) {
        if (ids.isEmpty()) return
        val now = System.currentTimeMillis()
        val db = writableDatabase
        db.beginTransaction()
        try {
            ids.forEach { id ->
                val cv = ContentValues().apply {
                    put("is_private", if (isPrivate) 1 else 0)
                    put("updated_at_ms", now)
                }
                db.update("items", cv, "id = ?", arrayOf(id))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        notifyDataChanged(fromSync)
    }

    @Synchronized
    fun assignCollection(ids: Collection<String>, collectionId: String?, fromSync: Boolean = false) {
        if (ids.isEmpty()) return
        val now = System.currentTimeMillis()
        val db = writableDatabase
        db.beginTransaction()
        try {
            ids.forEach { id ->
                val cv = ContentValues().apply {
                    put("collection_id", collectionId)
                    put("updated_at_ms", now)
                }
                db.update("items", cv, "id = ?", arrayOf(id))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        notifyDataChanged(fromSync)
    }

    @Synchronized
    fun deletePermanently(ids: Collection<String>, fromSync: Boolean = false, deletedAtMs: Long = System.currentTimeMillis()) {
        if (ids.isEmpty()) return
        val mediaPaths = mutableListOf<String>()
        val db = writableDatabase
        db.beginTransaction()
        try {
            ids.forEach { id ->
                readableDatabase.rawQuery("SELECT local_media_path FROM items WHERE id = ? LIMIT 1", arrayOf(id)).use { c ->
                    if (c.moveToFirst()) {
                        val p = c.getString(0).orEmpty()
                        if (p.isNotBlank()) mediaPaths.add(p)
                    }
                }
                db.delete("items", "id = ?", arrayOf(id))
                db.delete("items_fts", "item_id = ?", arrayOf(id))
                val tomb = ContentValues().apply {
                    put("entity_type", ENTITY_ITEM)
                    put("entity_id", id)
                    put("deleted_at_ms", deletedAtMs)
                }
                db.insertWithOnConflict("sync_tombstones", null, tomb, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        mediaPaths.forEach { p -> runCatching { File(p).takeIf { it.exists() }?.delete() } }
        notifyDataChanged(fromSync)
    }

    @Synchronized
    fun deleteAutoSyncedSiItems(): Int {
        val ids = mutableListOf<String>()
        readableDatabase.rawQuery(
            "SELECT id FROM items WHERE si_item_id != ''",
            null,
        ).use { c ->
            while (c.moveToNext()) ids.add(c.getString(0))
        }
        if (ids.isNotEmpty()) deletePermanently(ids)
        return ids.size
    }

    @Synchronized
    fun purgeExpiredTrash(retentionDays: Int = 30) {
        val cutoff = System.currentTimeMillis() - retentionDays * 24L * 60L * 60L * 1000L
        val expired = mutableListOf<String>()
        readableDatabase.rawQuery(
            "SELECT id FROM items WHERE is_trashed = 1 AND trashed_at_ms > 0 AND trashed_at_ms < ?",
            arrayOf(cutoff.toString()),
        ).use { c ->
            while (c.moveToNext()) expired.add(c.getString(0))
        }
        deletePermanently(expired)
    }

    @Synchronized
    fun getAllCollections(): List<SmartCollection> {
        val list = mutableListOf<SmartCollection>()
        readableDatabase.rawQuery(
            "SELECT * FROM collections ORDER BY updated_at_ms DESC",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    SmartCollection(
                        id = c.getString(c.getColumnIndexOrThrow("id")),
                        name = c.getString(c.getColumnIndexOrThrow("name")),
                        description = c.getString(c.getColumnIndexOrThrow("description")),
                        aiSummary = c.getString(c.getColumnIndexOrThrow("ai_summary")),
                        colorIndex = c.getInt(c.getColumnIndexOrThrow("color_index")),
                        isAuto = c.getInt(c.getColumnIndexOrThrow("is_auto")) == 1,
                        createdAtMs = c.getLong(c.getColumnIndexOrThrow("created_at_ms")),
                        updatedAtMs = c.getLong(c.getColumnIndexOrThrow("updated_at_ms")),
                    ),
                )
            }
        }
        return list
    }

    @Synchronized
    fun upsertCollection(collection: SmartCollection, fromSync: Boolean = false) {
        val db = writableDatabase
        val cv = ContentValues().apply {
            put("id", collection.id)
            put("name", collection.name)
            put("description", collection.description)
            put("ai_summary", collection.aiSummary)
            put("color_index", collection.colorIndex)
            put("is_auto", if (collection.isAuto) 1 else 0)
            put("created_at_ms", collection.createdAtMs)
            put("updated_at_ms", collection.updatedAtMs)
        }
        db.beginTransaction()
        try {
            db.insertWithOnConflict("collections", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            db.delete("sync_tombstones", "entity_type = ? AND entity_id = ?", arrayOf(ENTITY_COLLECTION, collection.id))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        notifyDataChanged(fromSync)
    }

    @Synchronized
    fun findOrCreateCollectionByName(name: String, isAuto: Boolean = true): SmartCollection {
        val normalized = name.trim().take(48)
        val existing = getAllCollections().firstOrNull { it.name.equals(normalized, ignoreCase = true) }
        if (existing != null) return existing
        val now = System.currentTimeMillis()
        val created = SmartCollection(
            id = "col_${UUID.randomUUID().toString().take(12)}",
            name = normalized.ifBlank { "General" },
            colorIndex = Math.abs(normalized.hashCode()) % 6,
            isAuto = isAuto,
            createdAtMs = now,
            updatedAtMs = now,
        )
        upsertCollection(created)
        return created
    }

    @Synchronized
    fun deleteCollection(collectionId: String, fromSync: Boolean = false, deletedAtMs: Long = System.currentTimeMillis()) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val cv = ContentValues().apply { putNull("collection_id") }
            db.update("items", cv, "collection_id = ?", arrayOf(collectionId))
            db.delete("collections", "id = ?", arrayOf(collectionId))
            val tomb = ContentValues().apply {
                put("entity_type", ENTITY_COLLECTION)
                put("entity_id", collectionId)
                put("deleted_at_ms", deletedAtMs)
            }
            db.insertWithOnConflict("sync_tombstones", null, tomb, SQLiteDatabase.CONFLICT_REPLACE)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        notifyDataChanged(fromSync)
    }

    // ─── Cross-device Sync Helpers ────────────────────────────────────────────

    @Synchronized
    fun getAllItemsForSync(): List<CollectionItem> {
        val list = mutableListOf<CollectionItem>()
        readableDatabase.rawQuery("SELECT * FROM items ORDER BY updated_at_ms DESC", null).use { c ->
            while (c.moveToNext()) list.add(readItem(c))
        }
        return list
    }

    @Synchronized
    fun getCollectionById(id: String): SmartCollection? {
        readableDatabase.rawQuery("SELECT * FROM collections WHERE id = ? LIMIT 1", arrayOf(id)).use { c ->
            if (!c.moveToFirst()) return null
            return SmartCollection(
                id = c.getString(c.getColumnIndexOrThrow("id")),
                name = c.getString(c.getColumnIndexOrThrow("name")),
                description = c.getString(c.getColumnIndexOrThrow("description")),
                aiSummary = c.getString(c.getColumnIndexOrThrow("ai_summary")),
                colorIndex = c.getInt(c.getColumnIndexOrThrow("color_index")),
                isAuto = c.getInt(c.getColumnIndexOrThrow("is_auto")) == 1,
                createdAtMs = c.getLong(c.getColumnIndexOrThrow("created_at_ms")),
                updatedAtMs = c.getLong(c.getColumnIndexOrThrow("updated_at_ms")),
            )
        }
    }

    @Synchronized
    fun getAllTombstones(): List<SyncTombstone> {
        val list = mutableListOf<SyncTombstone>()
        readableDatabase.rawQuery("SELECT entity_type, entity_id, deleted_at_ms FROM sync_tombstones", null).use { c ->
            while (c.moveToNext()) {
                list.add(SyncTombstone(c.getString(0), c.getString(1), c.getLong(2)))
            }
        }
        return list
    }

    @Synchronized
    fun getTombstoneDeletedAt(entityType: String, entityId: String): Long? {
        readableDatabase.rawQuery(
            "SELECT deleted_at_ms FROM sync_tombstones WHERE entity_type = ? AND entity_id = ? LIMIT 1",
            arrayOf(entityType, entityId),
        ).use { c ->
            return if (c.moveToFirst()) c.getLong(0) else null
        }
    }

    @Synchronized
    fun importCollectionFromSync(incoming: SmartCollection): Boolean {
        val tomb = getTombstoneDeletedAt(ENTITY_COLLECTION, incoming.id)
        if (tomb != null && tomb >= incoming.updatedAtMs) return false
        val local = getCollectionById(incoming.id)
        if (local != null && local.updatedAtMs >= incoming.updatedAtMs) return false
        upsertCollection(incoming, fromSync = true)
        return true
    }

    @Synchronized
    fun importItemFromSync(
        incoming: CollectionItem,
        incomingHasMedia: Boolean,
        incomingMediaSha256: String,
        localMediaSha256: (String) -> String,
    ): SyncImportResult {
        val tomb = getTombstoneDeletedAt(ENTITY_ITEM, incoming.id)
        if (tomb != null && tomb >= incoming.updatedAtMs) {
            return SyncImportResult(applied = false, needsMedia = false)
        }
        val local = getItemById(incoming.id)
        val localPath = local?.localMediaPath.orEmpty()
        val localHasMatchingFile = localPath.isNotBlank() && File(localPath).exists() && (
            incomingMediaSha256.isBlank() || localMediaSha256(localPath) == incomingMediaSha256
        )
        val needsMedia = incomingHasMedia && !localHasMatchingFile
        if (local != null && local.updatedAtMs >= incoming.updatedAtMs) {
            return SyncImportResult(applied = false, needsMedia = needsMedia)
        }
        val merged = incoming.copy(
            mediaUri = "",
            localMediaPath = if (localHasMatchingFile) localPath else local?.localMediaPath.orEmpty(),
        )
        upsertItem(merged, fromSync = true)
        return SyncImportResult(applied = true, needsMedia = needsMedia)
    }

    @Synchronized
    fun updateItemLocalMediaPath(itemId: String, localMediaPath: String, mimeType: String?) {
        val cv = ContentValues().apply {
            put("local_media_path", localMediaPath)
            if (!mimeType.isNullOrBlank()) put("mime_type", mimeType)
        }
        writableDatabase.update("items", cv, "id = ?", arrayOf(itemId))
        _syncChanges.tryEmit(System.currentTimeMillis())
    }

    @Synchronized
    fun applyTombstoneFromSync(entityType: String, entityId: String, deletedAtMs: Long): Boolean {
        val existingTomb = getTombstoneDeletedAt(entityType, entityId)
        if (existingTomb != null && existingTomb >= deletedAtMs) return false
        when (entityType) {
            ENTITY_ITEM -> {
                val local = getItemById(entityId)
                if (local != null && local.updatedAtMs > deletedAtMs) return false
                deletePermanently(listOf(entityId), fromSync = true, deletedAtMs = deletedAtMs)
                return true
            }
            ENTITY_COLLECTION -> {
                val local = getCollectionById(entityId)
                if (local != null && local.updatedAtMs > deletedAtMs) return false
                deleteCollection(entityId, fromSync = true, deletedAtMs = deletedAtMs)
                return true
            }
            else -> return false
        }
    }

    private fun readItem(c: Cursor): CollectionItem {
        val rawTags = c.getString(c.getColumnIndexOrThrow("tags")).orEmpty()
        val tags = rawTags.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val actionsJson = c.getString(c.getColumnIndexOrThrow("contextual_actions_json")).orEmpty()
        val actions = runCatching {
            json.decodeFromString<List<ContextualAction>>(actionsJson)
        }.getOrDefault(emptyList())

        val colIdx = c.getColumnIndexOrThrow("collection_id")
        return CollectionItem(
            id = c.getString(c.getColumnIndexOrThrow("id")),
            type = ItemType.fromKey(c.getString(c.getColumnIndexOrThrow("type"))),
            title = c.getString(c.getColumnIndexOrThrow("title")),
            aiSummary = c.getString(c.getColumnIndexOrThrow("ai_summary")),
            bodyText = c.getString(c.getColumnIndexOrThrow("body_text")),
            sourceUrl = c.getString(c.getColumnIndexOrThrow("source_url")),
            sourceAppName = c.getString(c.getColumnIndexOrThrow("source_app_name")),
            sourceAppPackage = c.getString(c.getColumnIndexOrThrow("source_app_package")),
            mediaUri = c.getString(c.getColumnIndexOrThrow("media_uri")),
            localMediaPath = c.getString(c.getColumnIndexOrThrow("local_media_path")),
            mimeType = c.getString(c.getColumnIndexOrThrow("mime_type")),
            tags = tags,
            contextualActions = actions,
            collectionId = if (c.isNull(colIdx)) null else c.getString(colIdx),
            isPrivate = c.getInt(c.getColumnIndexOrThrow("is_private")) == 1,
            isFavorite = c.getInt(c.getColumnIndexOrThrow("is_favorite")) == 1,
            isTrashed = c.getInt(c.getColumnIndexOrThrow("is_trashed")) == 1,
            trashedAtMs = c.getLong(c.getColumnIndexOrThrow("trashed_at_ms")),
            createdAtMs = c.getLong(c.getColumnIndexOrThrow("created_at_ms")),
            updatedAtMs = c.getLong(c.getColumnIndexOrThrow("updated_at_ms")),
            siItemId = c.getString(c.getColumnIndexOrThrow("si_item_id")),
            aiStatus = AiStatus.fromKey(c.getString(c.getColumnIndexOrThrow("ai_status"))),
            audioDurationMs = c.getLong(c.getColumnIndexOrThrow("audio_duration_ms")),
        )
    }

    companion object {
        private const val DB_NAME = "my_collection_v1.db"
        private const val DB_VERSION = 2

        const val ENTITY_ITEM = "item"
        const val ENTITY_COLLECTION = "collection"
        const val ACTION_COLLECTION_CHANGED = "com.nessuno6.mycollection.ACTION_COLLECTION_CHANGED"
        private const val BES_INTEL_PLUGIN_PKG = "com.deangelis.betterecosystemservices.plugin.intelligence"
        private const val BES_CORE_PKG = "com.deangelis.betterecosystemservices"

        private val _syncChanges = MutableSharedFlow<Long>(extraBufferCapacity = 16)
        val syncChanges: SharedFlow<Long> = _syncChanges.asSharedFlow()

        fun notifyBesCollectionChanged(context: Context) {
            val app = context.applicationContext
            listOf(BES_INTEL_PLUGIN_PKG, BES_CORE_PKG).forEach { pkg ->
                runCatching {
                    app.sendBroadcast(Intent(ACTION_COLLECTION_CHANGED).setPackage(pkg))
                }
            }
        }

        @Volatile
        private var instance: CollectionDatabase? = null

        fun getInstance(context: Context): CollectionDatabase =
            instance ?: synchronized(this) {
                instance ?: CollectionDatabase(context).also { instance = it }
            }
    }
}
