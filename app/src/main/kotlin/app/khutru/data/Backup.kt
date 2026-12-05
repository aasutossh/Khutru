package app.khutru.data

import android.content.ContentValues
import app.khutru.ui.i18n.t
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
data class BackupInfo(
    val schemaVersion: Int, val createdAt: Long, val rows: Map<String, Int>,
    /** The taught bank SMS formats (PatternFile JSON); null in backups without any (and in older backups). */
    val smsPatterns: String? = null,
) {
    val total: Int get() = rows.values.sum()
}

class BackupException(message: String) : Exception(message)

/**
 * Password protection for backup files: "KHUTRUENC1", a 16-byte salt and a 12-byte nonce, then the gzipped JSON
 * sealed with AES-256-GCM under a key stretched from the password (PBKDF2-HMAC-SHA256, 310,000 rounds). A wrong
 * password or a changed byte fails the GCM check, so a damaged file is never half-restored.
 */
object BackupCrypto {
    private val MAGIC = "KHUTRUENC1".toByteArray(Charsets.US_ASCII)
    private const val ROUNDS = 310_000

    private fun key(password: CharArray, salt: ByteArray): javax.crypto.SecretKey {
        val spec = javax.crypto.spec.PBEKeySpec(password, salt, ROUNDS, 256)
        try {
            val raw = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            return javax.crypto.spec.SecretKeySpec(raw, "AES")
        } finally { spec.clearPassword() }
    }

    /** Wraps [out] so what is written is compressed and encrypted; close the result to finish the file. */
    fun encrypting(out: OutputStream, password: CharArray): OutputStream {
        val rnd = java.security.SecureRandom()
        val salt = ByteArray(16).also(rnd::nextBytes); val nonce = ByteArray(12).also(rnd::nextBytes)
        out.write(MAGIC); out.write(salt); out.write(nonce)
        val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, key(password, salt), javax.crypto.spec.GCMParameterSpec(128, nonce))
        cipher.updateAAD(MAGIC)
        // Large buffers on both sides: the JSON writer makes many tiny writes, and each one through the cipher is slow.
        return java.io.BufferedOutputStream(
            java.util.zip.GZIPOutputStream(java.io.BufferedOutputStream(javax.crypto.CipherOutputStream(out, cipher), 1 shl 16), 1 shl 16), 1 shl 16)
    }

    /** True when [input] (which must support mark) starts with the encrypted-backup header; the stream is not consumed. */
    fun isEncrypted(input: InputStream): Boolean {
        input.mark(MAGIC.size)
        val head = ByteArray(MAGIC.size)
        var n = 0
        while (n < head.size) { val r = input.read(head, n, head.size - n); if (r < 0) break; n += r }
        input.reset()
        return n == MAGIC.size && head.contentEquals(MAGIC)
    }

    /** The decrypted, decompressed JSON of an encrypted backup; throws [BackupException] for a wrong password. */
    fun decrypting(input: InputStream, password: CharArray): InputStream {
        val head = ByteArray(MAGIC.size + 28)
        var n = 0
        while (n < head.size) { val r = input.read(head, n, head.size - n); if (r < 0) break; n += r }
        if (n < head.size || !head.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) throw BackupException(t("This is not a Khutru backup."))
        val salt = head.copyOfRange(MAGIC.size, MAGIC.size + 16); val nonce = head.copyOfRange(MAGIC.size + 16, head.size)
        val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(javax.crypto.Cipher.DECRYPT_MODE, key(password, salt), javax.crypto.spec.GCMParameterSpec(128, nonce))
        cipher.updateAAD(MAGIC)
        // GCM only releases data once the tag checks out, so decrypt fully before parsing anything.
        val plain = try { cipher.doFinal(input.readBytes()) } catch (e: javax.crypto.AEADBadTagException) {
            throw BackupException(t("Wrong password, or the file is damaged."))
        }
        return java.util.zip.GZIPInputStream(java.io.ByteArrayInputStream(plain))
    }
}

/**
 * Full JSON backup of every table, schema-agnostic: `{"app":"khutru","format":1,"schemaVersion":N,"createdAt":ms,
 * "tables":{"name":[{"col":value,...}]}}`. Blobs are `{"b64":"..."}`. Receipts, app settings and the SMS inbox
 * ([EXCLUDED]: raw bank SMS with balances and account digits) are not included, because backups often go to cloud drives.
 * Restore replaces all data in one transaction; columns unknown to this version are ignored. One setting is kept:
 * the taught bank SMS formats, as `"smsPatterns": "<PatternFile JSON>"` (without their sample messages).
 */
class BackupManager(private val db: KhutruDatabase, private val smsPatterns: app.khutru.capture.SmsPatternStore? = null) {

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
        // Taught bank SMS formats, without their sample messages. Older apps skip this unknown key.
        val patterns = smsPatterns?.exportJson()
        // A read transaction keeps the snapshot consistent across tables.
        db.withTransaction {
            JsonWriter(java.io.BufferedWriter(OutputStreamWriter(out, Charsets.UTF_8), 1 shl 16)).use { w ->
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
                if (patterns != null) w.name("smsPatterns").value(patterns)
                w.endObject()
                w.flush()
            }
        }
        BackupInfo(s.version, now, counts, patterns)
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
            if (info.schemaVersion > s.version) throw BackupException(t("This backup is from a newer Khutru. Update the app first."))
        }
        // Only once the data is restored; a backup without taught formats leaves the phone's own alone.
        info.smsPatterns?.let { smsPatterns?.importJson(it) }
        info
    }

    private inline fun parse(input: InputStream, onRow: (String, Map<String, Any?>) -> Unit): BackupInfo {
        var app: String? = null; var version = -1; var created = 0L; var patterns: String? = null
        val counts = linkedMapOf<String, Int>()
        try {
            JsonReader(InputStreamReader(input, Charsets.UTF_8)).use { r ->
                r.beginObject()
                while (r.hasNext()) {
                    when (r.nextName()) {
                        "app" -> app = r.nextString()
                        "format" -> if (r.nextInt() > FORMAT) throw BackupException(t("Backup format is newer than this app understands."))
                        "schemaVersion" -> version = r.nextInt()
                        "createdAt" -> created = r.nextLong()
                        "smsPatterns" -> patterns = if (r.peek() == JsonToken.NULL) { r.nextNull(); null } else r.nextString()
                        "tables" -> {
                            if (app != "khutru") throw BackupException(t("Not a Khutru backup."))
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
        catch (e: Exception) { throw BackupException(t("The file is damaged or not a Khutru backup ({0}).", e.javaClass.simpleName)) }
        if (app != "khutru" || version < 1) throw BackupException(t("Not a Khutru backup."))
        return BackupInfo(version, created, counts, patterns)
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
