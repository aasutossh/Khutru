package app.khutru.data

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.khutru.core.sms.ChargeKind
import app.khutru.data.db.AccountEntity
import app.khutru.data.db.KhutruDatabase
import app.khutru.data.db.TxnType
import app.khutru.settings.SettingsRepository
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BankChargeEntryTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var db: KhutruDatabase
    private lateinit var txns: TxnRepository
    private lateinit var cats: CategoryRepository

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(app, KhutruDatabase::class.java).allowMainThreadQueries().build()
        val settings = SettingsRepository(app)
        val session = Session(settings)
        txns = TxnRepository(db, session); cats = CategoryRepository(db, session, settings)
        runBlocking {
            AccountRepository(db, session).save(AccountEntity(id = "bank", ownerId = "", name = "Bank", openingBalance = 50_000_00,
                createdAt = 0, updatedAt = 0, createdBy = "", updatedBy = ""))
        }
    }
    @After fun tearDown() { db.close() }

    @Test fun chargeCategoriesAreCreatedOnceUnderFees() = runBlocking {
        val first = cats.chargeCategories()
        assertEquals(first, cats.chargeCategories())
        val all = db.categories().all()
        val fees = all.single { it.parentId == null && it.name == "Fees & Charges" }
        assertEquals(fees.id, all.single { it.id == first[ChargeKind.TRANSFER] }.parentId)
        assertEquals("ATM charges", all.single { it.id == first[ChargeKind.ATM] }.name)
    }

    @Test fun chargeFollowsItsEntry() = runBlocking {
        val main = txns.save(TxnDraft(type = TxnType.EXPENSE, accountId = "bank", amount = 7_100_00, date = 1_000, lines = listOf(LineDraft(null, 7_100_00))))
        val cat = cats.chargeCategories().getValue(ChargeKind.TRANSFER)
        txns.saveCharge(main, 8_00L to cat, "Transfer charge")
        val fee = txns.chargeFor(main)!!
        assertEquals(8_00L, fee.txn.amount)
        assertEquals(TxnType.EXPENSE, fee.txn.type)
        assertEquals(cat, fee.lines.single().categoryId)
        // Changing it updates the same entry; removing it deletes it.
        txns.saveCharge(main, 10_00L to cat, "Transfer charge")
        assertEquals(fee.txn.id, txns.chargeFor(main)!!.txn.id)
        assertEquals(10_00L, txns.chargeFor(main)!!.txn.amount)
        txns.saveCharge(main, null, "")
        assertNull(txns.chargeFor(main))
    }
}
