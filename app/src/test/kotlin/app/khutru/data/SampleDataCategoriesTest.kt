package app.khutru.data

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import app.khutru.AppContainer
import app.khutru.data.db.CategoryEntity
import app.khutru.data.db.CategoryType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The sample household files every entry, budget and bill under a real category, on new and older trees alike. */
@RunWith(RobolectricTestRunner::class)
class SampleDataCategoriesTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val c = AppContainer(app)

    @After fun tearDown() { c.db.close() }

    @Test fun newDefaults() = runBlocking {
        // The "seeded" flag lives in DataStore, shared by every test in this process, so the tree is inserted here as
        // seedDefaultsIfNeeded would.
        DefaultCategories.all().forEachIndexed { i, (type, seed) ->
            c.db.categories().upsert(cat("d$i", null, seed.name, type, i))
            seed.children.forEachIndexed { j, n -> c.db.categories().upsert(cat("d$i-$j", "d$i", n, type, j)) }
        }
        assertAllCategorised()
    }

    @Test fun treeFromBeforeTheRename() = runBlocking {
        LEGACY.entries.forEachIndexed { i, (top, children) ->
            val type = if (top in LEGACY_INCOME) CategoryType.INCOME else CategoryType.EXPENSE
            val id = "legacy-$i"
            c.db.categories().upsert(cat(id, null, top, type, i))
            children.forEachIndexed { j, n -> c.db.categories().upsert(cat("$id-$j", id, n, type, j)) }
        }
        c.categories.seedDefaultsIfNeeded() // a no-op: the user already has categories
        assertEquals(LEGACY.size + LEGACY.values.sumOf { it.size }, c.db.categories().count())
        assertAllCategorised()
    }

    private suspend fun assertAllCategorised() {
        SampleData(c).load()
        val live = c.db.categories().all().map { it.id }.toSet()
        val sql = c.db.openHelper.readableDatabase
        val lines = sql.query("SELECT t.title, l.categoryId FROM txn t JOIN txn_line l ON l.txnId = t.id " +
            "WHERE t.deleted = 0 AND l.deleted = 0 AND t.type IN ('EXPENSE', 'INCOME')").use { cur ->
            buildList { while (cur.moveToNext()) add(cur.getString(0) to if (cur.isNull(1)) null else cur.getString(1)) }
        }
        assertTrue("sample entries exist", lines.size > 100)
        assertEquals("uncategorised sample entries", emptySet<String>(), lines.filter { it.second == null || it.second !in live }.map { it.first }.toSet())
        val budgets = c.db.budgets().observeAll().first()
        assertEquals(2, budgets.size)
        budgets.forEach { b ->
            val ids = c.budgets.categoryIds(b)
            assertTrue("${b.name} has categories", ids.isNotEmpty() && ids.all { it in live })
        }
        c.db.recurring().observeAll().first().forEach { r ->
            assertTrue("${r.name} has a category", c.recurring.template(r)!!.lines.all { it.categoryId in live })
        }
    }

    private fun cat(id: String, parent: String?, name: String, type: CategoryType, sort: Int) =
        CategoryEntity(id, "u", parent, name, type, null, null, sort, false, 0, 0, "u", "u")

    private companion object {
        /** The default tree as shipped before this version: older installs still have these names. */
        val LEGACY: Map<String, List<String>> = linkedMapOf(
            "Food & Groceries" to listOf("Groceries", "Vegetables & Fruits", "Meat & Fish", "Dairy", "Snacks & Momo"),
            "Dining Out" to listOf("Restaurant", "Cafe & Tea", "Food delivery"),
            "Transport" to listOf("Fuel", "Bus & Micro", "Taxi & Ride app", "Vehicle service", "Parking & Toll"),
            "Housing" to listOf("Rent", "Maintenance", "Furniture"),
            "Utilities" to listOf("Electricity (NEA)", "Water (KUKL)", "Internet", "Mobile recharge", "Gas cylinder", "TV"),
            "Health" to listOf("Medicine", "Doctor & Hospital", "Insurance premium"),
            "Education" to listOf("School fee", "Tuition", "Books & Stationery"),
            "Shopping" to listOf("Clothes", "Electronics", "Household items"),
            "Family & Festivals" to listOf("Dashain", "Tihar", "Tika & Dakshina", "Gifts", "Puja"),
            "Social" to listOf("Wedding & Bratabandha", "Donations", "Guests"),
            "Personal" to listOf("Haircut & Care", "Subscriptions", "Hobbies"),
            "Travel" to listOf("Tickets", "Hotel", "Trek"),
            "Fees & Charges" to listOf("Transfer charges", "ATM charges", "Bank charges", "Card fees", "Loan interest", "Taxes"),
            "Salary" to emptyList(), "Business" to emptyList(), "Remittance" to emptyList(), "Interest & Dividend" to emptyList(),
            "Rent received" to emptyList(), "Gifts received" to emptyList(), "Refunds" to emptyList(), "Other income" to emptyList(),
        )
        val LEGACY_INCOME = setOf("Salary", "Business", "Remittance", "Interest & Dividend", "Rent received", "Gifts received", "Refunds", "Other income")
    }
}
