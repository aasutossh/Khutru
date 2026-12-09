package app.khutru.sync

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import app.khutru.data.db.KhutruDatabase
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import java.util.UUID

/** A synced table: Room name (same as the server's) and the server's primary-key columns. */
data class SyncTable(val name: String, val key: List<String>)

data class SyncReport(val pushed: Int, val pulled: Int)

/**
 * Generic two-way sync between Room and PostgREST. Room columns are camelCase and the server's snake_case; only columns
 * both sides have are exchanged. Push uploads rows with dirty = 1 and marks them clean if unchanged meanwhile; pull
 * downloads rows by server updated_at. A pulled row never overwrites a local row with unsent changes.
 */
class SyncEngine(private val db: KhutruDatabase) {
    private val json = Json

    private fun sql(): SupportSQLiteDatabase = db.openHelper.writableDatabase

    data class LocalColumn(val name: String, val type: String, val notNull: Boolean, val pk: Int)

    private fun localColumns(s: SupportSQLiteDatabase, table: String): List<LocalColumn> =
        s.query("PRAGMA table_info(`$table`)").use { c ->
            buildList {
                while (c.moveToNext()) add(LocalColumn(c.getString(c.getColumnIndexOrThrow("name")), c.getString(c.getColumnIndexOrThrow("type")).uppercase(),
                    c.getInt(c.getColumnIndexOrThrow("notnull")) == 1, c.getInt(c.getColumnIndexOrThrow("pk"))))
            }
        }

    // ---------- push ----------

    suspend fun push(api: SupabaseApi, token: String, schema: Map<String, TableColumns>, userId: String): Int {
        var total = 0
        for (t in TABLES) {
            val server = schema[t.name] ?: continue
            val s = sql()
            val cols = localColumns(s, t.name).map { it.name }.filter { snake(it) in server && it != "dirty" }
            if (cols.isEmpty() || "dirty" !in localColumns(s, t.name).map { it.name }) continue
            while (true) {
                data class Row(val rowid: Long, val updatedAt: Long, val obj: JsonObject)
                val batch = s.query("SELECT rowid AS _rid, * FROM `${t.name}` WHERE dirty = 1 LIMIT $BATCH").use { c ->
                    buildList {
                        while (c.moveToNext()) {
                            val obj = JsonObject(cols.associate { col -> snake(col) to toServer(c, col, server.getValue(snake(col)), userId) })
                            add(Row(c.getLong(c.getColumnIndexOrThrow("_rid")), c.getLong(c.getColumnIndexOrThrow("updatedAt")), obj))
                        }
                    }
                }
                if (batch.isEmpty()) break
                api.upsert(token, t.name, batch.map { it.obj }, t.key)
                db.withTransaction {
                    batch.forEach { r -> s.execSQL("UPDATE `${t.name}` SET dirty = 0 WHERE rowid = ? AND updatedAt = ?", arrayOf<Any>(r.rowid, r.updatedAt)) }
                }
                total += batch.size
                if (batch.size < BATCH) break
            }
        }
        return total
    }

    private fun toServer(c: Cursor, col: String, format: String, userId: String): JsonElement {
        val i = c.getColumnIndexOrThrow(col)
        if (c.isNull(i)) return if (col in OWNER_COLUMNS) JsonPrimitive(userId) else JsonNull
        return when {
            format == "boolean" -> JsonPrimitive(c.getLong(i) != 0L)
            format == "jsonb" || format == "json" -> runCatching { json.parseToJsonElement(c.getString(i)) }.getOrElse { JsonPrimitive(c.getString(i)) }
            format == "uuid" -> {
                val v = c.getString(i)
                if (isUuid(v)) JsonPrimitive(v) else if (col in OWNER_COLUMNS) JsonPrimitive(userId) else JsonNull
            }
            c.getType(i) == Cursor.FIELD_TYPE_INTEGER -> JsonPrimitive(c.getLong(i))
            c.getType(i) == Cursor.FIELD_TYPE_FLOAT -> JsonPrimitive(c.getDouble(i))
            else -> JsonPrimitive(c.getString(i))
        }
    }

    // ---------- pull ----------

    /** Pulls every table; returns rows written and the new cursors. */
    suspend fun pull(api: SupabaseApi, token: String, schema: Map<String, TableColumns>, cursors: Map<String, Long>): Pair<Int, Map<String, Long>> {
        val next = cursors.toMutableMap()
        var total = 0
        for (t in TABLES) {
            if (schema[t.name] == null) continue
            val s = sql()
            val local = localColumns(s, t.name)
            while (true) {
                val since = next[t.name] ?: 0L
                val rows = api.changedSince(token, t.name, since, PAGE)
                if (rows.isEmpty()) break
                db.withTransaction { rows.forEach { if (apply(s, t.name, local, it)) total++ } }
                next[t.name] = rows.maxOf { (it["updated_at"] as? JsonPrimitive)?.longOrNull ?: since }
                if (rows.size < PAGE) break
            }
        }
        return total to next
    }

    /** Writes one server row; false when skipped because the local copy has unsent changes. */
    private fun apply(s: SupportSQLiteDatabase, table: String, local: List<LocalColumn>, row: JsonObject): Boolean {
        val pk = local.filter { it.pk > 0 }.sortedBy { it.pk }
        val where = pk.joinToString(" AND ") { "`${it.name}` = ?" }
        val keyArgs = pk.map { sqlValue(row[snake(it.name)], it) }
        if (keyArgs.any { it == null }) return false
        val existing = s.query("SELECT dirty FROM `$table` WHERE $where", keyArgs.toTypedArray()).use { c -> if (c.moveToFirst()) c.getInt(0) else null }
        if (existing == 1) return false
        val cv = ContentValues()
        for (col in local) {
            if (col.name == "dirty") { cv.put("dirty", 0); continue }
            val key = snake(col.name)
            if (!row.containsKey(key)) {
                // Column the server does not keep: on insert, fill NOT NULL ones with a neutral value.
                if (existing == null && col.notNull) put(cv, col.name, if (col.type.contains("INT") || col.type.contains("REAL")) 0L else "")
                continue
            }
            put(cv, col.name, sqlValue(row[key], col))
        }
        if (existing == null) s.insert("`$table`", SQLiteDatabase.CONFLICT_REPLACE, cv)
        else s.update("`$table`", SQLiteDatabase.CONFLICT_REPLACE, cv, where, keyArgs.toTypedArray())
        return true
    }

    private fun sqlValue(e: JsonElement?, col: LocalColumn): Any? = when {
        e == null || e is JsonNull -> null
        e is JsonPrimitive && e.isString -> e.content
        e is JsonPrimitive -> e.booleanOrNull?.let { if (it) 1L else 0L } ?: e.longOrNull ?: e.doubleOrNull ?: e.content
        else -> e.toString() // jsonb object/array stored as text in Room
    }.let { v -> if (v is String && col.type.contains("INT")) v.toLongOrNull() ?: v else v }

    private fun put(cv: ContentValues, k: String, v: Any?) = when (v) {
        null -> cv.putNull(k)
        is Long -> cv.put(k, v)
        is Double -> cv.put(k, v)
        else -> cv.put(k, v.toString())
    }

    // ---------- identity ----------

    /** Rewrites the local install id to the signed-in user id in every owner/author column. */
    suspend fun adoptUser(oldId: String, newId: String) = db.withTransaction {
        val s = sql()
        val tables = s.query("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' AND name NOT IN ('android_metadata','room_master_table')")
            .use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
        for (t in tables) {
            val cols = localColumns(s, t).map { it.name }
            for (col in listOf("ownerId", "createdBy", "updatedBy", "userId")) {
                if (col !in cols) continue
                s.execSQL("UPDATE `$t` SET `$col` = ? WHERE `$col` = ? OR `$col` = ''", arrayOf<Any>(newId, oldId))
            }
        }
    }

    /**
     * After the first pull on a phone that joins an existing account: the starter categories seeded on this phone are
     * dropped when the server already had categories, unless an entry uses them.
     */
    suspend fun dropUnsentUnusedCategories() = db.withTransaction {
        sql().execSQL("DELETE FROM category WHERE dirty = 1 AND id NOT IN (SELECT categoryId FROM txn_line WHERE categoryId IS NOT NULL) " +
            "AND id NOT IN (SELECT parentId FROM category WHERE parentId IS NOT NULL AND dirty = 0)")
    }

    companion object {
        const val BATCH = 500
        const val PAGE = 1000
        private val OWNER_COLUMNS = setOf("ownerId", "createdBy", "updatedBy")

        /** Push order follows the server's foreign keys. fx_rate (different key), audit_log (server-written) and the SMS inbox stay local. */
        val TABLES = listOf(
            SyncTable("account", listOf("id")), SyncTable("account_share", listOf("account_id", "user_id")),
            SyncTable("category", listOf("id")), SyncTable("payee", listOf("id")), SyncTable("person", listOf("id")), SyncTable("tag", listOf("id")),
            SyncTable("budget", listOf("id")), SyncTable("budget_limit", listOf("budget_id", "category_id")),
            SyncTable("recurring_rule", listOf("id")), SyncTable("template", listOf("id")), SyncTable("rule", listOf("id")),
            SyncTable("loan", listOf("id")), SyncTable("goal", listOf("id")), SyncTable("txn", listOf("id")), SyncTable("txn_line", listOf("id")),
            SyncTable("txn_tag", listOf("txn_id", "tag_id")), SyncTable("attachment", listOf("id")),
        )

        fun snake(camel: String): String = camel.replace(Regex("([a-z0-9])([A-Z])"), "$1_$2").lowercase()

        fun isUuid(s: String?): Boolean = s != null && runCatching { UUID.fromString(s); s.length == 36 }.getOrDefault(false)
    }
}
