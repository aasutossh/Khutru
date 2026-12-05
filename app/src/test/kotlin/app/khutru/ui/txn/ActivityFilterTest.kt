package app.khutru.ui.txn

import app.khutru.data.db.CategoryEntity
import app.khutru.data.db.CategoryType
import app.khutru.data.db.TxnEntity
import app.khutru.data.db.TxnLineEntity
import app.khutru.data.db.TxnType
import app.khutru.data.db.TxnWithLines
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ActivityFilterTest {
    private fun cat(id: String, parent: String? = null) = CategoryEntity(id = id, ownerId = "", parentId = parent, name = id,
        type = CategoryType.EXPENSE, createdAt = 0, updatedAt = 0, createdBy = "", updatedBy = "")
    private val cats = listOf(cat("food"), cat("veg", "food"), cat("fuel"))
    private val known = cats.map { it.id }.toSet()
    private fun txn(type: TxnType, amount: Long, vararg lines: Pair<String?, Long>, account: String = "cash", to: String? = null) = TxnWithLines(
        TxnEntity(id = "t", type = type, accountId = account, toAccountId = to, amount = amount, date = 0, createdAt = 0, updatedAt = 0,
            createdBy = "", updatedBy = ""),
        lines.mapIndexed { i, (c, a) -> TxnLineEntity(id = "l$i", txnId = "t", categoryId = c, amount = a, createdAt = 0, updatedAt = 0, createdBy = "", updatedBy = "") })

    @Test fun parentCategoryIncludesItsSubcategories() {
        assertEquals(setOf("food", "veg"), ActivityFilter.categorySet(setOf("food"), cats))
        assertEquals(setOf("veg"), ActivityFilter.categorySet(setOf("veg"), cats))
        assertEquals(setOf("food", "veg", "fuel"), ActivityFilter.categorySet(setOf("food", "fuel", NOT_SET), cats))
        assertNull(ActivityFilter.categorySet(setOf(NOT_SET), cats))
    }

    @Test fun categoryFilterCountsOnlyTheMatchingPartOfASplit() {
        val f = ActivityFilter(categories = setOf("food"))
        val set = ActivityFilter.categorySet(f.categories, cats)
        val split = txn(TxnType.EXPENSE, 500, "veg" to 300L, "fuel" to 200L)
        assertEquals(300L, ActivityFilter.counted(split, f, set, known))
        assertNull(ActivityFilter.counted(txn(TxnType.EXPENSE, 200, "fuel" to 200L), f, set, known))
        // Several categories: any of them, the parts added up.
        val both = ActivityFilter(categories = setOf("food", "fuel"))
        assertEquals(500L, ActivityFilter.counted(split, both, ActivityFilter.categorySet(both.categories, cats), known))
    }

    @Test fun amountBoundsApplyToTheCountedPart() {
        val split = txn(TxnType.EXPENSE, 500, "veg" to 300L, "fuel" to 200L)
        val f = ActivityFilter(categories = setOf("food"), max = 350)
        assertEquals(300L, ActivityFilter.counted(split, f, ActivityFilter.categorySet(f.categories, cats), known))
        assertNull(ActivityFilter.counted(split, ActivityFilter(min = 600), null, known))
        assertEquals(500L, ActivityFilter.counted(split, ActivityFilter(min = 100, max = 500), null, known))
    }

    @Test fun extrasTagsAndReceipts() {
        val plain = txn(TxnType.EXPENSE, 100, "fuel" to 100L)
        val split = txn(TxnType.EXPENSE, 500, "veg" to 300L, "fuel" to 200L)
        assertNull(ActivityFilter.counted(plain, ActivityFilter(extras = setOf(EntryExtra.SPLIT)), null, known))
        assertEquals(500L, ActivityFilter.counted(split, ActivityFilter(extras = setOf(EntryExtra.SPLIT)), null, known))
        assertNull(ActivityFilter.counted(plain, ActivityFilter(extras = setOf(EntryExtra.NOTE)), null, known))
        assertNull(ActivityFilter.counted(plain, ActivityFilter(extras = setOf(EntryExtra.RECEIPT)), null, known, withReceipt = setOf("x")))
        assertEquals(100L, ActivityFilter.counted(plain, ActivityFilter(extras = setOf(EntryExtra.RECEIPT)), null, known, withReceipt = setOf("t")))
        assertNull(ActivityFilter.counted(plain, ActivityFilter(tags = setOf("trip")), null, known))
        assertEquals(100L, ActivityFilter.counted(plain, ActivityFilter(tags = setOf("trip")), null, known, tagged = setOf("t")))
    }

    @Test fun encodesForARouteAndBack() {
        val f = ActivityFilter(types = setOf(TxnType.EXPENSE, TxnType.INCOME), categories = setOf("food", NOT_SET), accounts = setOf("cash"),
            tags = setOf("trip"), min = 100, max = 900, extras = setOf(EntryExtra.NOTE, EntryExtra.SPLIT))
        assertEquals(f, ActivityFilter.decode(f.encode()))
        assertEquals(ActivityFilter(), ActivityFilter.decode(""))
        assertEquals(ActivityFilter(), ActivityFilter.decode(null))
        assertEquals("", ActivityFilter().encode())
    }

    @Test fun noCategoryMatchesEntriesWithoutOne() {
        val f = ActivityFilter(categories = setOf(NOT_SET))
        assertEquals(100L, ActivityFilter.counted(txn(TxnType.EXPENSE, 100, null to 100L), f, null, known))
        assertEquals(100L, ActivityFilter.counted(txn(TxnType.EXPENSE, 100), f, null, known))
        assertNull(ActivityFilter.counted(txn(TxnType.EXPENSE, 100, "fuel" to 100L), f, null, known))
    }

    @Test fun sortKeepsDaysForDatesAndOneListForAmounts() {
        val zone = java.time.ZoneOffset.UTC
        val day = 86_400_000L
        val items = listOf(1L * day to 50L, 1L * day + 10 to 500L, 3L * day to 200L) // (date, amount)
        val newest = EntrySort.arrange(items, EntrySort.NEWEST, zone, { it.first }, { it.second })
        assertEquals(listOf(java.time.LocalDate.ofEpochDay(3), java.time.LocalDate.ofEpochDay(1)), newest.map { it.first })
        assertEquals(listOf(500L, 50L), newest[1].second.map { it.second })
        val oldest = EntrySort.arrange(items, EntrySort.OLDEST, zone, { it.first }, { it.second })
        assertEquals(listOf(50L, 500L), oldest[0].second.map { it.second })
        val largest = EntrySort.arrange(items, EntrySort.LARGEST, zone, { it.first }, { it.second })
        assertEquals(1, largest.size); assertNull(largest[0].first)
        assertEquals(listOf(500L, 200L, 50L), largest[0].second.map { it.second })
        assertEquals(listOf(50L, 200L, 500L), EntrySort.arrange(items, EntrySort.SMALLEST, zone, { it.first }, { it.second })[0].second.map { it.second })
        assertEquals(0, EntrySort.arrange(emptyList<Pair<Long, Long>>(), EntrySort.LARGEST, zone, { it.first }, { it.second }).size)
    }

    @Test fun typeAndAccountFilters() {
        val t = txn(TxnType.TRANSFER, 100, account = "bank", to = "cash")
        assertNull(ActivityFilter.counted(t, ActivityFilter(types = setOf(TxnType.EXPENSE)), null, known))
        assertEquals(100L, ActivityFilter.counted(t, ActivityFilter(types = setOf(TxnType.EXPENSE, TxnType.TRANSFER)), null, known))
        assertEquals(100L, ActivityFilter.counted(t, ActivityFilter(accounts = setOf("cash")), null, known))
        assertEquals(100L, ActivityFilter.counted(t, ActivityFilter(accounts = setOf("card", "bank")), null, known))
        assertNull(ActivityFilter.counted(t, ActivityFilter(accounts = setOf("card")), null, known))
    }
}
