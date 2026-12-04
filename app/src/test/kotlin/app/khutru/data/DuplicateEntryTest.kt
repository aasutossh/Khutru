package app.khutru.data

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.khutru.data.db.AccountEntity
import app.khutru.data.db.KhutruDatabase
import app.khutru.data.db.TxnType
import app.khutru.settings.SettingsRepository
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DuplicateEntryTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var db: KhutruDatabase
    private lateinit var txns: TxnRepository

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(app, KhutruDatabase::class.java).allowMainThreadQueries().build()
        txns = TxnRepository(db, Session(SettingsRepository(app)))
        runBlocking {
            AccountRepository(db, Session(SettingsRepository(app))).save(AccountEntity(id = "cash", ownerId = "", name = "Cash",
                createdAt = 0, updatedAt = 0, createdBy = "", updatedBy = ""))
        }
    }
    @After fun tearDown() { db.close() }

    @Test fun addAgainCopiesTheEntryAsNewAtTheGivenTime() = runBlocking {
        val id = txns.save(TxnDraft(type = TxnType.EXPENSE, accountId = "cash", amount = 150_00, date = 1_000, title = "Momo",
            note = "with friends", lines = listOf(LineDraft(null, 100_00), LineDraft(null, 50_00))))
        val copy = txns.duplicate(id, at = 5_000)!!
        assertNotEquals(id, copy)
        val c = txns.get(copy)!!
        assertEquals(TxnType.EXPENSE, c.txn.type)
        assertEquals(150_00L, c.txn.amount)
        assertEquals(5_000L, c.txn.date)
        assertEquals("Momo", c.txn.title)
        assertEquals("with friends", c.txn.note)
        assertEquals(listOf(100_00L, 50_00L), c.lines.map { it.amount }.sortedDescending())
        // The original is untouched.
        assertEquals(1_000L, txns.get(id)!!.txn.date)
        assertNull(txns.duplicate("missing"))
    }
}
