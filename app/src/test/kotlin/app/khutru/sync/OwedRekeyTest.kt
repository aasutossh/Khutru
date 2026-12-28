package app.khutru.sync

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.khutru.data.OwedRepository
import app.khutru.data.db.AccountEntity
import app.khutru.data.db.KhutruDatabase
import app.khutru.data.db.TxnEntity
import app.khutru.data.db.TxnType
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** "Owed to me" accounts from before 0.3.35 get a UUID id, and their shares and paybacks follow, ready to sync. */
@RunWith(RobolectricTestRunner::class)
class OwedRekeyTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var db: KhutruDatabase

    @Before fun setUp() { db = Room.inMemoryDatabaseBuilder(app, KhutruDatabase::class.java).allowMainThreadQueries().build() }
    @After fun tearDown() { db.close() }

    @Test fun idFormat() {
        val id = OwedRepository.owedId("NPR")
        assertTrue(SyncEngine.isUuid(id))
        assertTrue(OwedRepository.isOwed(id))
        assertEquals("NPR", OwedRepository.currencyOf(id))
        assertEquals("USD", OwedRepository.currencyOf(OwedRepository.owedId("usd")))
        assertTrue(OwedRepository.isOwed("owed-NPR-33333333-3333-4333-8333-333333333333"))
        assertEquals("NPR", OwedRepository.currencyOf("owed-NPR-33333333-3333-4333-8333-333333333333"))
        // Ordinary (v4) ids are never taken for one.
        repeat(2000) { assertFalse(OwedRepository.isOwed(java.util.UUID.randomUUID().toString())) }
        assertFalse(OwedRepository.isOwed("00000eed-4e50-4052-8000-000000000000"))
    }

    @Test fun oldOwedAccountAndItsEntriesMove() = runBlocking {
        val me = "11111111-1111-4111-8111-111111111111"
        val bank = "22222222-2222-4222-8222-222222222222"
        val wallet = "44444444-4444-4444-8444-444444444444"
        val old = "owed-NPR-33333333-3333-4333-8333-333333333333"
        fun acc(id: String) = AccountEntity(id = id, ownerId = me, name = id, createdAt = 0, updatedAt = 0, createdBy = me, updatedBy = me, dirty = false)
        fun txn(id: String, from: String, to: String) = TxnEntity(id = id, type = TxnType.TRANSFER, accountId = from, toAccountId = to,
            amount = 275000, date = 1, createdAt = 0, updatedAt = 0, createdBy = me, updatedBy = me, dirty = false)
        listOf(acc(bank), acc(wallet), acc(old)).forEach { db.accounts().upsert(it) }
        db.txns().upsertTxn(txn("55555555-5555-4555-8555-555555555555", bank, old))
        db.txns().upsertTxn(txn("66666666-6666-4666-8666-666666666666", old, wallet))

        val engine = SyncEngine(db)
        engine.rekeyOwedAccounts()
        engine.rekeyOwedAccounts() // a second run changes nothing

        val r = db.openHelper.readableDatabase
        val ids = r.query("SELECT id FROM account WHERE dirty = 1").use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
        assertEquals(1, ids.size)
        val new = ids.single()
        assertTrue(SyncEngine.isUuid(new) && OwedRepository.isOwed(new))
        assertEquals(0, r.query("SELECT COUNT(*) FROM txn WHERE accountId = '$old' OR toAccountId = '$old'").use { it.moveToFirst(); it.getInt(0) })
        assertEquals(2, r.query("SELECT COUNT(*) FROM txn WHERE dirty = 1 AND (accountId = '$new' OR toAccountId = '$new')").use { it.moveToFirst(); it.getInt(0) })
    }
}
