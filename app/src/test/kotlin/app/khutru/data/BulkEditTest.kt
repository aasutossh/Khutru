package app.khutru.data

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.khutru.data.db.AccountEntity
import app.khutru.data.db.CategoryEntity
import app.khutru.data.db.CategoryType
import app.khutru.data.db.KhutruDatabase
import app.khutru.data.db.TxnType
import app.khutru.settings.SettingsRepository
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
class BulkEditTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var db: KhutruDatabase
    private lateinit var txns: TxnRepository
    private fun cat(id: String, type: CategoryType = CategoryType.EXPENSE) =
        CategoryEntity(id = id, ownerId = "", name = id, type = type, createdAt = 0, updatedAt = 0, createdBy = "", updatedBy = "")
    private fun acc(id: String, ccy: String = "NPR") =
        AccountEntity(id = id, ownerId = "", name = id, currency = ccy, createdAt = 0, updatedAt = 0, createdBy = "", updatedBy = "")

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(app, KhutruDatabase::class.java).allowMainThreadQueries().build()
        val settings = SettingsRepository(app)
        val session = Session(settings)
        txns = TxnRepository(db, session)
        runBlocking {
            val accounts = AccountRepository(db, session)
            accounts.save(acc("cash")); accounts.save(acc("bank")); accounts.save(acc("usd", "USD"))
            db.categories().upsertAll(listOf(cat("food"), cat("rent"), cat("salary", CategoryType.INCOME)))
        }
    }
    @After fun tearDown() { db.close() }

    private suspend fun add(type: TxnType = TxnType.EXPENSE, amount: Long = 100_00, lines: List<LineDraft> = listOf(LineDraft("food", amount)), to: String? = null) =
        txns.save(TxnDraft(type = type, accountId = "cash", toAccountId = to, amount = amount, date = 1_000_000, title = "x", lines = lines))

    @Test fun categorySkipsSplitsTransfersAndWrongKind() = runBlocking {
        val a = add(); val b = add()
        val split = add(lines = listOf(LineDraft("food", 60_00), LineDraft("rent", 40_00)))
        val move = add(TxnType.TRANSFER, lines = emptyList(), to = "bank")
        val pay = add(TxnType.INCOME, lines = listOf(LineDraft("salary", 100_00)))
        assertEquals(2, txns.setCategory(listOf(a, b, split, move, pay), cat("rent")))
        assertEquals("rent", txns.get(a)!!.lines.single { !it.deleted }.categoryId)
        assertEquals(listOf("food", "rent"), txns.get(split)!!.lines.filter { !it.deleted }.sortedBy { it.sort }.map { it.categoryId })
        assertEquals("salary", txns.get(pay)!!.lines.single().categoryId)
    }

    @Test fun accountMovesOnlySameCurrency() = runBlocking {
        val a = add()
        assertEquals(0, txns.setAccount(listOf(a), acc("usd", "USD")))
        assertEquals(1, txns.setAccount(listOf(a), acc("bank")))
        assertEquals("bank", txns.get(a)!!.txn.accountId)
    }

    @Test fun dayKeepsTimeAndAmountKeepsLinesInStep() = runBlocking {
        val a = add()
        val zone = ZoneOffset.UTC
        assertEquals(1, txns.setDay(listOf(a), LocalDate.of(2026, 1, 2), zone))
        val d = java.time.Instant.ofEpochMilli(txns.get(a)!!.txn.date).atZone(zone)
        assertEquals(LocalDate.of(2026, 1, 2), d.toLocalDate())
        assertEquals(java.time.Instant.ofEpochMilli(1_000_000).atZone(zone).toLocalTime(), d.toLocalTime())
        assertEquals(1, txns.setAmount(listOf(a), 250_00))
        val t = txns.get(a)!!
        assertEquals(250_00L, t.txn.amount); assertEquals(250_00L, t.lines.single().amount)
    }

    @Test fun titleNoteAndUnchangedCount() = runBlocking {
        val a = add(); val b = add()
        assertEquals(2, txns.setTitle(listOf(a, b), "Rent"))
        assertEquals(0, txns.setTitle(listOf(a, b), "Rent"))
        assertEquals(2, txns.setNote(listOf(a, b), "Poush"))
        assertEquals("Poush", txns.get(b)!!.txn.note)
    }
}
