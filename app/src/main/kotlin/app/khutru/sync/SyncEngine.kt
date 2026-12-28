package app.khutru.sync

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import app.khutru.data.OwedRepository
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
        rekeyOwedAccounts()
        alignSharedCategories(sql())
        var total = 0
        for (t in TABLES) {
            val server = schema[t.name] ?: continue
            val s = sql()
            val cols = localColumns(s, t.name).map { it.name }.filter { snake(it) in server && it != "dirty" }
            if (cols.isEmpty() || "dirty" !in localColumns(s, t.name).map { it.name }) continue
            while (true) {
                data class Row(val rowid: Long, val updatedAt: Long, val obj: JsonObject?)
                val batch = s.query("SELECT rowid AS _rid, * FROM `${t.name}` WHERE dirty = 1 LIMIT $BATCH").use { c ->
                    buildList {
                        while (c.moveToNext()) {
                            // Sample data ("sample-cash", ...) and anything tied to it stays on this phone: the server takes
                            // only UUID keys, and one refused row would stop every sync.
                            val local = cols.any { col -> server.getValue(snake(col)) == "uuid" && col !in OWNER_COLUMNS &&
                                c.getColumnIndexOrThrow(col).let { i -> !c.isNull(i) && !isUuid(c.getString(i)) } }
                            val obj = if (local) null
                                else JsonObject(cols.associate { col -> snake(col) to toServer(c, col, server.getValue(snake(col)), userId) })
                            add(Row(c.getLong(c.getColumnIndexOrThrow("_rid")), c.getLong(c.getColumnIndexOrThrow("updatedAt")), obj))
                        }
                    }
                }
                if (batch.isEmpty()) break
                val send = batch.mapNotNull { it.obj }
                if (send.isNotEmpty()) api.upsert(token, t.name, send, t.key)
                db.withTransaction {
                    batch.forEach { r -> s.execSQL("UPDATE `${t.name}` SET dirty = 0 WHERE rowid = ? AND updatedAt = ?", arrayOf<Any>(r.rowid, r.updatedAt)) }
                }
                total += send.size
                if (batch.size < BATCH) break
            }
        }
        return total
    }

    /**
     * An entry in someone else's (shared) account must use that owner's categories: the server refuses any other,
     * and one refused row would stop every sync. Before sending, swap a category this phone picked for the
     * owner's category of the same name and kind (under a parent of the same name), or none when they have no match.
     */
    internal fun alignSharedCategories(s: SupportSQLiteDatabase) = s.execSQL(
        """
        UPDATE txn_line SET categoryId = (
            SELECT oc.id FROM category mc
              JOIN txn t ON t.id = txn_line.txnId
              JOIN account a ON a.id = t.accountId
              JOIN category oc ON oc.ownerId = a.ownerId AND oc.deleted = 0 AND (oc.type = mc.type OR oc.type = 'BOTH' OR mc.type = 'BOTH') AND lower(oc.name) = lower(mc.name)
              LEFT JOIN category mp ON mp.id = mc.parentId
              LEFT JOIN category op ON op.id = oc.parentId
            WHERE mc.id = txn_line.categoryId
              AND ((mp.id IS NULL AND op.id IS NULL) OR lower(mp.name) = lower(op.name))
            ORDER BY oc.type = mc.type DESC
            LIMIT 1)
        WHERE dirty = 1 AND categoryId IS NOT NULL
          AND (SELECT c.ownerId FROM category c WHERE c.id = txn_line.categoryId) IS NOT
              (SELECT a.ownerId FROM txn t JOIN account a ON a.id = t.accountId WHERE t.id = txn_line.txnId)
        """.trimIndent()
    )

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

    /** Rows changed on this phone and not sent yet. */
    fun unsent(): Int = TABLES.sumOf { t ->
        runCatching { sql().query("SELECT COUNT(*) FROM `${t.name}` WHERE dirty = 1").use { c -> if (c.moveToFirst()) c.getInt(0) else 0 } }
            .getOrDefault(0)
    }

    /** True when an account shared with [userId] is not on this phone. */
    fun sharedAccountMissing(userId: String): Boolean =
        sql().query("SELECT 1 FROM account_share s WHERE s.userId = ? AND s.deleted = 0 AND NOT EXISTS (SELECT 1 FROM account a WHERE a.id = s.accountId) LIMIT 1",
            arrayOf<Any>(userId)).use { it.moveToFirst() }

    /** Accounts other people share with [userId], as this phone knows them. */
    fun sharedWithMe(userId: String): Set<String> =
        sql().query("SELECT accountId FROM account_share WHERE userId = ? AND deleted = 0", arrayOf<Any>(userId))
            .use { c -> buildSet { while (c.moveToNext()) add(c.getString(0)) } }

    /** Pulls every table; returns rows written and the new cursors. */
    suspend fun pull(api: SupabaseApi, token: String, schema: Map<String, TableColumns>, cursors: Map<String, Long>,
                     only: Set<String>? = null): Pair<Int, Map<String, Long>> {
        val next = cursors.toMutableMap()
        var total = 0
        for (t in TABLES) {
            if (schema[t.name] == null || (only != null && t.name !in only)) continue
            val s = sql()
            val local = localColumns(s, t.name)
            // Pages by (updated_at, key). Rows at the cursor's time are read again from the start (one statement can
            // stamp thousands of rows alike), and within one time the page goes on by offset, so none is skipped.
            var skip = 0
            val start = next[t.name] ?: 0L
            while (true) {
                val since = next[t.name] ?: 0L
                val rows = api.changedSince(token, t.name, since, PAGE, skip, t.key)
                if (rows.isEmpty()) break
                val stamps = rows.map { (it["updated_at"] as? JsonPrimitive)?.longOrNull ?: since }
                // Rows read again at the starting time are not news: only later ones count as received.
                db.withTransaction { rows.forEachIndexed { i, row -> if (apply(s, t.name, local, row) && (stamps[i] > start || start == 0L)) total++ } }
                val last = stamps.max()
                skip = (if (last == since) skip else 0) + stamps.count { it == last }
                next[t.name] = last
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
            // A null the server allows but this phone does not (e.g. created_by on a row written outside the app):
            // keep the local value on update, a neutral one on insert, rather than failing the whole sync.
            val v = sqlValue(row[key], col)
            if (v == null && col.notNull) {
                if (existing == null) put(cv, col.name, if (col.type.contains("INT") || col.type.contains("REAL")) 0L else "")
                continue
            }
            put(cv, col.name, v)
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
     * "Owed to me" accounts made before 0.3.35 had ids like "owed-NPR-<uuid>", which the server refuses, so push kept
     * them, and every share and payback tied to them, on this phone. Gives each a UUID id (see [OwedRepository.owedId])
     * everywhere it is used and marks the rows to send. Runs before each push; a no-op once done.
     */
    suspend fun rekeyOwedAccounts() = db.withTransaction {
        val s = sql()
        val old = s.query("SELECT id, currency FROM account WHERE id LIKE '${OwedRepository.OWED_PREFIX}%'")
            .use { c -> buildList { while (c.moveToNext()) add(c.getString(0) to c.getString(1)) } }
        if (old.isEmpty()) return@withTransaction
        val now = System.currentTimeMillis()
        val tables = s.query("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' AND name NOT IN ('android_metadata','room_master_table')")
            .use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
        for ((id, ccy) in old) {
            val new = OwedRepository.owedId(ccy)
            for (t in tables) {
                val cols = localColumns(s, t).map { it.name }
                val stamp = (if ("dirty" in cols) ", dirty = 1" else "") + (if ("updatedAt" in cols) ", updatedAt = $now" else "")
                for (col in cols.filter { it == "accountId" || it == "toAccountId" })
                    s.execSQL("UPDATE `$t` SET `$col` = ?$stamp WHERE `$col` = ?", arrayOf<Any>(new, id))
            }
            s.execSQL("UPDATE account SET id = ?, dirty = 1, updatedAt = ? WHERE id = ?", arrayOf<Any>(new, now, id))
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
