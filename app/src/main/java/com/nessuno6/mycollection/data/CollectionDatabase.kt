package com.nessuno6.mycollection.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

class CollectionDatabase private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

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
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    @Synchronized
    fun upsertItem(item: CollectionItem) {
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
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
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
    fun moveToTrash(ids: Collection<String>) {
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
    }

    @Synchronized
    fun restoreFromTrash(ids: Collection<String>) {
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
    }

    @Synchronized
    fun setPrivate(ids: Collection<String>, isPrivate: Boolean) {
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
    }

    @Synchronized
    fun assignCollection(ids: Collection<String>, collectionId: String?) {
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
    }

    @Synchronized
    fun deletePermanently(ids: Collection<String>) {
        if (ids.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            ids.forEach { id ->
                db.delete("items", "id = ?", arrayOf(id))
                db.delete("items_fts", "item_id = ?", arrayOf(id))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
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
    fun upsertCollection(collection: SmartCollection) {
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
        writableDatabase.insertWithOnConflict("collections", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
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
    fun deleteCollection(collectionId: String) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val cv = ContentValues().apply { putNull("collection_id") }
            db.update("items", cv, "collection_id = ?", arrayOf(collectionId))
            db.delete("collections", "id = ?", arrayOf(collectionId))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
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
        private const val DB_VERSION = 1

        @Volatile
        private var instance: CollectionDatabase? = null

        fun getInstance(context: Context): CollectionDatabase =
            instance ?: synchronized(this) {
                instance ?: CollectionDatabase(context).also { instance = it }
            }
    }
}
