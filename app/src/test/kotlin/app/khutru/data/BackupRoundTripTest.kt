package app.khutru.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.khutru.data.db.AccountEntity
import app.khutru.data.db.AccountKind
import app.khutru.data.db.AccountSubtype
import app.khutru.data.db.KhutruDatabase
import app.khutru.data.db.TxnEntity
import app.khutru.data.db.TxnLineEntity
import app.khutru.data.db.TxnType
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

@RunWith(RobolectricTestRunner::class)
class BackupRoundTripTest {
    private lateinit var a: KhutruDatabase
    private lateinit var b: KhutruDatabase

    private fun mem() = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), KhutruDatabase::class.java)
        .allowMainThreadQueries().build()

    @Before fun setUp() { a = mem(); b = mem() }
    @After fun tearDown() { a.close(); b.close() }

    private fun acc(id: String, name: String) = AccountEntity(id = id, ownerId = "u", name = name, kind = AccountKind.NORMAL,
        subtype = AccountSubtype.BANK, currency = "NPR", openingBalance = 1_000_00, createdAt = 1, updatedAt = 1, createdBy = "u", updatedBy = "u")

    private fun seed(db: KhutruDatabase) = runBlocking {
        db.accounts().upsert(acc("a1", "Bank ‘नेपाल’ \"quoted\""))
        db.accounts().upsert(acc("a2", "Cash"))
        db.txns().upsertTxn(TxnEntity(id = "t1", type = TxnType.EXPENSE, accountId = "a1", amount = 250_50, date = 1_780_000_000_000,
            title = "Momo, tea", note = null, createdAt = 1, updatedAt = 1, createdBy = "u", updatedBy = "u"))
        db.txns().upsertLines(listOf(TxnLineEntity(id = "l1", txnId = "t1", categoryId = null, amount = 250_50, createdAt = 1, updatedAt = 1, createdBy = "u", updatedBy = "u")))
    }

    private fun backup(db: KhutruDatabase): ByteArray = runBlocking {
        ByteArrayOutputStream().also { BackupManager(db).write(it) }.toByteArray()
    }

    @Test fun roundTripReplacesTargetWithSourceExactly() = runBlocking {
        seed(a)
        b.accounts().upsert(acc("zz", "Only in target"))
        val bytes = backup(a)
        val info = BackupManager(b).inspect(ByteArrayInputStream(bytes))
        assertEquals(2, info.rows["account"]); assertEquals(1, info.rows["txn"])
        assertTrue("raw SMS must not be backed up", "inbox_item" !in info.rows)
        BackupManager(b).restore(ByteArrayInputStream(bytes))
        assertNull(b.accounts().get("zz"))
        assertEquals("Bank ‘नेपाल’ \"quoted\"", b.accounts().get("a1")?.name)
        val t = b.txns().get("t1")?.txn
        assertEquals(250_50L, t?.amount); assertEquals("Momo, tea", t?.title); assertNull(t?.note)
        assertEquals(1_780_000_000_000, t?.date)
        // Backing up the restored copy gives the same bytes apart from the timestamp.
        fun strip(x: ByteArray) = String(x).replace(Regex("\"createdAt\":\\d+,\"tables\""), "")
        assertEquals(strip(bytes), strip(backup(b)))
    }

    @Test fun badFileChangesNothing() = runBlocking {
        seed(b)
        for (junk in listOf("not json", "{\"app\":\"other\",\"format\":1,\"schemaVersion\":1,\"tables\":{}}",
            "{\"app\":\"khutru\",\"format\":1,\"schemaVersion\":1,\"tables\":{\"account\":[{\"id\":\"x\"")) {
            try { BackupManager(b).restore(ByteArrayInputStream(junk.toByteArray())); fail("accepted: $junk") }
            catch (e: BackupException) { assertTrue(e.message!!.isNotEmpty()) }
            assertEquals("Cash", b.accounts().get("a2")?.name)
        }
    }

    @Test fun passwordProtectedBackupRoundTrips() = runBlocking {
        seed(a)
        val out = ByteArrayOutputStream()
        BackupManager(a).write(BackupCrypto.encrypting(out, "correct horse".toCharArray()))
        val bytes = out.toByteArray()
        assertTrue("no plain text in the file", !String(bytes, Charsets.ISO_8859_1).contains("Momo"))
        assertTrue(BackupCrypto.isEncrypted(ByteArrayInputStream(bytes).buffered()))
        val info = BackupManager(b).inspect(BackupCrypto.decrypting(ByteArrayInputStream(bytes), "correct horse".toCharArray()))
        assertEquals(1, info.rows["txn"])
        BackupManager(b).restore(BackupCrypto.decrypting(ByteArrayInputStream(bytes), "correct horse".toCharArray()))
        assertEquals("Momo, tea", b.txns().get("t1")?.txn?.title)

        try { BackupCrypto.decrypting(ByteArrayInputStream(bytes), "wrong".toCharArray()); fail("wrong password accepted") }
        catch (e: BackupException) { assertTrue(e.message!!.startsWith("Wrong password")) }
        val tampered = bytes.copyOf().also { it[it.size - 20] = (it[it.size - 20].toInt() xor 1).toByte() }
        try { BackupCrypto.decrypting(ByteArrayInputStream(tampered), "correct horse".toCharArray()); fail("tampered file accepted") }
        catch (_: BackupException) {}
        assertTrue(!BackupCrypto.isEncrypted(ByteArrayInputStream(backup(a)).buffered()))
    }

    @Test fun newerSchemaIsRefusedAndRolledBack() = runBlocking {
        seed(a); seed(b)
        val newer = String(backup(a)).replace(Regex("\"schemaVersion\":\\d+"), "\"schemaVersion\":99")
        try { BackupManager(b).restore(ByteArrayInputStream(newer.toByteArray())); fail() } catch (_: BackupException) {}
        assertEquals("Cash", b.accounts().get("a2")?.name)
    }
}
