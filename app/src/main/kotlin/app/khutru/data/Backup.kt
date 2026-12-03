package app.khutru.data

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.util.Base64
import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import app.khutru.data.db.KhutruDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.OutputStreamWriter

/** What a backup file holds, read before restoring. */
data class BackupInfo(val schemaVersion: Int, val createdAt: Long, val rows: Map<String, Int>) {
    val total: Int get() = rows.values.sum()
}

class BackupException(message: String) : Exception(message)

/**
 * Full JSON backup of every table, schema-agnostic: `{"app":"khutru","format":1,"schemaVersion":N,"createdAt":ms,
 * "tables":{"name":[{"col":value,...}]}}`. Blobs are `{"b64":"..."}`. Receipts, app settings and the SMS inbox
 * ([EXCLUDED]: raw bank SMS with balances and account digits) are not included, because backups often go to cloud drives.
 * Restore replaces all data in one transaction; columns unknown to this version are ignored.
 */
class BackupManager(private val db: KhutruDatabase) {

    private fun sql(): SupportSQLiteDatabase = db.openHelper.writableDatabase

    private fun tables(s: SupportSQLiteDatabase): List<String> = s.query(
        "SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' AND name NOT IN ('android_metadata', 'room_master_table')"
    ).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }

    private fun columns(s: SupportSQLiteDatabase, table: String): Set<String> =
        s.query("PRAGMA table_info(`$table`)").use { c -> buildSet { while (c.moveToNext()) add(c.getString(c.getColumnIndexOrThrow("name"))) } }

    suspend fun write(out: OutputStream): BackupInfo = withContext(Dispatchers.IO) {
        val s = sql()
        val counts = linkedMapOf<String, Int>()
        val now = System.currentTimeMillis()
        // A read transaction keeps the snapshot consistent across tables.
        db.withTransaction {
            JsonWriter(OutputStreamWriter(out, Charsets.UTF_8)).use { w ->
                w.beginObject()
                w.name("app").value("khutru")
                w.name("format").value(FORMAT)
                w.name("schemaVersion").value(s.version.toLong())
                w.name("createdAt").value(now)
                w.name("tables").beginObject()
                for (t in tables(s)) {
                    if (t in EXCLUDED) continue
                    w.name(t).beginArray()
                    var n = 0
                    s.query("SELECT * FROM `$t`").use { c ->
                        while (c.moveToNext()) { writeRow(w, c); n++ }
                    }
                    w.endArray()
                    counts[t] = n
                }
                w.endObject()
                w.endObject()
                w.flush()
            }
        }
        BackupInfo(s.version, now, counts)
    }

    private fun writeRow(w: JsonWriter, c: Cursor) {
        w.beginObject()
        for (i in 0 until c.columnCount) {
            w.name(c.getColumnName(i))
            when (c.getType(i)) {
                Cursor.FIELD_TYPE_NULL -> w.nullValue()
                Cursor.FIELD_TYPE_INTEGER -> w.value(c.getLong(i))
                Cursor.FIELD_TYPE_FLOAT -> w.value(c.getDouble(i))
                Cursor.FIELD_TYPE_BLOB -> { w.beginObject(); w.name("b64").value(Base64.encodeToString(c.getBlob(i), Base64.NO_WRAP)); w.endObject() }
                else -> w.value(c.getString(i))
            }
        }
        w.endObject()
    }

    /** Reads the header and counts rows without changing anything. */
    suspend fun inspect(input: InputStream): BackupInfo = withContext(Dispatchers.IO) {
        parse(input) { _, _ -> }
    }

    /** Replaces all data with the backup. Nothing changes if the file is invalid. */
    suspend fun restore(input: InputStream): BackupInfo = withContext(Dispatchers.IO) {
        val s = sql()
        val known = tables(s).associateWith { columns(s, it) }
        lateinit var info: BackupInfo
        db.withTransaction {
            s.execSQL("PRAGMA defer_foreign_keys = ON")
            // Any failure below throws and rolls this back, so a bad file never leaves the database half-empty.
            known.keys.forEach { s.delete("`$it`", null, null) }
            info = parse(input) { table, row ->
                val cols = known[table] ?: return@parse // table from a newer version: skip
                val cv = ContentValues()
                row.forEach { (k, v) ->
                    if (k !in cols) return@forEach
                    when (v) {
                        null -> cv.putNull(k)
                        is Long -> cv.put(k, v)
                        is Double -> cv.put(k, v)
                        is ByteArray -> cv.put(k, v)
                        else -> cv.put(k, v.toString())
                    }
                }
                s.insert("`$table`", SQLiteDatabase.CONFLICT_REPLACE, cv)
            }
            if (info.schemaVersion > s.version) throw BackupException("This backup is from a newer Khutru. Update the app first.")
        }
        info
    }

    private inline fun parse(input: InputStream, onRow: (String, Map<String, Any?>) -> Unit): BackupInfo {
        var app: String? = null; var version = -1; var created = 0L
        val counts = linkedMapOf<String, Int>()
        try {
            JsonReader(InputStreamReader(input, Charsets.UTF_8)).use { r ->
                r.beginObject()
                while (r.hasNext()) {
                    when (r.nextName()) {
                        "app" -> app = r.nextString()
                        "format" -> if (r.nextInt() > FORMAT) throw BackupException("Backup format is newer than this app understands.")
                        "schemaVersion" -> version = r.nextInt()
                        "createdAt" -> created = r.nextLong()
                        "tables" -> {
                            if (app != "khutru") throw BackupException("Not a Khutru backup.")
                            r.beginObject()
                            while (r.hasNext()) {
                                val table = r.nextName()
                                var n = 0
                                r.beginArray()
                                while (r.hasNext()) { onRow(table, readRow(r)); n++ }
                                r.endArray()
                                counts[table] = n
                            }
                            r.endObject()
                        }
                        else -> r.skipValue()
                    }
                }
                r.endObject()
            }
        } catch (e: BackupException) { throw e }
        catch (e: Exception) { throw BackupException("The file is damaged or not a Khutru backup (${e.javaClass.simpleName}).") }
        if (app != "khutru" || version < 1) throw BackupException("Not a Khutru backup.")
        return BackupInfo(version, created, counts)
    }

    private fun readRow(r: JsonReader): Map<String, Any?> {
        val m = HashMap<String, Any?>()
        r.beginObject()
        while (r.hasNext()) {
            val k = r.nextName()
            m[k] = when (r.peek()) {
                JsonToken.NULL -> { r.nextNull(); null }
                JsonToken.NUMBER -> { val raw = r.nextString(); raw.toLongOrNull() ?: raw.toDouble() }
                JsonToken.BOOLEAN -> if (r.nextBoolean()) 1L else 0L
                JsonToken.BEGIN_OBJECT -> {
                    var b: ByteArray? = null
                    r.beginObject()
                    while (r.hasNext()) if (r.nextName() == "b64") b = Base64.decode(r.nextString(), Base64.NO_WRAP) else r.skipValue()
                    r.endObject(); b
                }
                else -> r.nextString()
            }
        }
        r.endObject()
        return m
    }

    companion object {
        const val FORMAT = 1
        /** Never written to a backup file. */
        val EXCLUDED = setOf("inbox_item")
    }
}
