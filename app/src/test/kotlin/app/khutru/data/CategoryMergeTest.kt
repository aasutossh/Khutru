package app.khutru.data

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.khutru.data.db.BudgetEntity
import app.khutru.data.db.CategoryType
import app.khutru.data.db.KhutruDatabase
import app.khutru.data.db.TxnType
import app.khutru.settings.SettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CategoryMergeTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var db: KhutruDatabase
    private lateinit var cats: CategoryRepository
    private lateinit var txns: TxnRepository

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(app, KhutruDatabase::class.java).allowMainThreadQueries().build()
        val settings = SettingsRepository(app); val session = Session(settings)
        cats = CategoryRepository(db, session, settings); txns = TxnRepository(db, session)
    }
    @After fun tearDown() { db.close() }

    private suspend fun spend(cat: String) = txns.save(TxnDraft(type = TxnType.EXPENSE, accountId = "a", amount = 100, date = 1, lines = listOf(LineDraft(cat, 100))))

    @Test fun mergingTopLevelMovesEntriesChildrenAndBudgets() = runBlocking {
        val food = cats.create("Food", CategoryType.EXPENSE, null, null, null)
        val dining = cats.create("Dining", CategoryType.EXPENSE, null, null, null)
        val momo = cats.create("Momo", CategoryType.EXPENSE, dining, null, null)
        val t1 = spend(dining); val t2 = spend(momo)
        db.budgets().upsert(BudgetEntity(id = "b", ownerId = "u", name = "Eat", period = "MONTH", amount = 1, categoryIds = "[\"$dining\",\"$food\"]",
            createdAt = 0, updatedAt = 0, createdBy = "u", updatedBy = "u"))

        cats.merge(dining, food)

        val all = db.categories().observeAll().first()
        assertTrue(all.none { it.id == dining })
        assertEquals(food, all.single { it.id == momo }.parentId)
        assertEquals(food, db.txns().get(t1)!!.lines.single().categoryId)
        assertEquals(momo, db.txns().get(t2)!!.lines.single().categoryId)
        assertEquals("[\"$food\"]", db.budgets().get("b")!!.categoryIds)
    }

    @Test fun mergingIntoSubcategoryFoldsChildren() = runBlocking {
        val a = cats.create("A", CategoryType.EXPENSE, null, null, null)
        val a1 = cats.create("A1", CategoryType.EXPENSE, a, null, null)
        val b = cats.create("B", CategoryType.EXPENSE, null, null, null)
        val b1 = cats.create("B1", CategoryType.EXPENSE, b, null, null)
        val t = spend(a1)
        cats.merge(a, b1)
        assertEquals(b1, db.txns().get(t)!!.lines.single().categoryId)
        val ids = db.categories().observeAll().first().map { it.id }
        assertTrue(a !in ids && a1 !in ids)
    }
}
