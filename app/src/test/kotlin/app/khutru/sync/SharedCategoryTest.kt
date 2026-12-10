package app.khutru.sync

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.khutru.data.CategoryRepository
import app.khutru.data.LineDraft
import app.khutru.data.Session
import app.khutru.data.TxnDraft
import app.khutru.data.TxnRepository
import app.khutru.data.db.AccountEntity
import app.khutru.data.db.CategoryEntity
import app.khutru.data.db.CategoryType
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

/** An entry in someone else's account is sent with that owner's matching category (the server allows no other). */
@RunWith(RobolectricTestRunner::class)
class SharedCategoryTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var db: KhutruDatabase
    private lateinit var cats: CategoryRepository
    private lateinit var txns: TxnRepository
    private lateinit var session: Session

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(app, KhutruDatabase::class.java).allowMainThreadQueries().build()
        val settings = SettingsRepository(app); session = Session(settings)
        cats = CategoryRepository(db, session, settings); txns = TxnRepository(db, session)
    }
    @After fun tearDown() { db.close() }

    private fun ownerCat(id: String, name: String, parent: String? = null) =
        CategoryEntity(id = id, ownerId = "owner", parentId = parent, name = name, type = CategoryType.EXPENSE,
            createdAt = 0, updatedAt = 0, createdBy = "owner", updatedBy = "owner", dirty = false)

    private fun line(txn: String) = db.openHelper.readableDatabase.query("SELECT categoryId FROM txn_line WHERE txnId = ?", arrayOf(txn))
        .use { c -> c.moveToFirst(); if (c.isNull(0)) null else c.getString(0) }

    @Test fun swapsToTheOwnersSameNamedCategory() = runBlocking {
        val me = session.userId()
        db.accounts().upsert(AccountEntity(id = "shared", ownerId = "owner", name = "Owner wallet", createdAt = 0, updatedAt = 0, createdBy = "owner", updatedBy = "owner"))
        db.accounts().upsert(AccountEntity(id = "mine", ownerId = me, name = "My cash", createdAt = 0, updatedAt = 0, createdBy = me, updatedBy = me))
        db.categories().upsert(ownerCat("o-groc", "Groceries"))
        db.categories().upsert(ownerCat("o-milk", "milk & dairy", "o-groc"))
        db.categories().upsert(ownerCat("o-other-milk", "Milk & Dairy", null))
        val groc = cats.create("Groceries", CategoryType.EXPENSE, null, null, null)
        val milk = cats.create("Milk & Dairy", CategoryType.EXPENSE, groc, null, null)
        val rent = cats.create("Rent", CategoryType.EXPENSE, null, null, null)

        val inShared = txns.save(TxnDraft(type = TxnType.EXPENSE, accountId = "shared", amount = 100, date = 1, lines = listOf(LineDraft(milk, 100))))
        val noMatch = txns.save(TxnDraft(type = TxnType.EXPENSE, accountId = "shared", amount = 100, date = 1, lines = listOf(LineDraft(rent, 100))))
        val inMine = txns.save(TxnDraft(type = TxnType.EXPENSE, accountId = "mine", amount = 100, date = 1, lines = listOf(LineDraft(milk, 100))))

        SyncEngine(db).alignSharedCategories(db.openHelper.writableDatabase)

        assertEquals("o-milk", line(inShared))   // same name and same-named parent, not the top-level namesake
        assertNull(line(noMatch))                 // the owner has no Rent: sent without a category
        assertEquals(milk, line(inMine))          // own account: untouched
    }
}
