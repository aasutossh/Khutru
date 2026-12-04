package app.khutru.data

import app.khutru.data.db.CategoryType
import app.khutru.ui.components.KIcons
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every category the code finds by name must exist in the default tree, under the right type and parent. */
class DefaultCategoriesTest {
    private data class Node(val type: CategoryType, val parent: String?, val name: String)

    private val nodes = DefaultCategories.all().flatMap { (type, seed) ->
        listOf(Node(type, null, seed.name)) + seed.children.map { Node(type, seed.name, it) }
    }
    private fun find(name: String) = nodes.filter { it.name == name }.let { assertEquals("one default named $name", 1, it.size); it.single() }

    @Test fun namesAreUniqueSoLookupsByNameAreExact() {
        val dupes = nodes.groupBy { it.name.lowercase() }.filterValues { it.size > 1 }.keys
        assertTrue("duplicate names: $dupes", dupes.isEmpty())
    }

    @Test fun treeStaysSmall() {
        assertTrue(DefaultCategories.expense.size in 12..16)
        assertTrue(DefaultCategories.income.size in 5..8)
        assertEquals("one catch-all expense", 1, DefaultCategories.expense.count { it.name.startsWith("Other") })
    }

    @Test fun bankChargeCategoriesSitUnderFees() {
        assertEquals(Node(CategoryType.EXPENSE, null, DefaultCategories.FEES), find(DefaultCategories.FEES))
        CHARGE_NAMES.values.forEach { assertEquals(Node(CategoryType.EXPENSE, DefaultCategories.FEES, it), find(it)) }
    }

    @Test fun salaryPartsResolve() {
        assertEquals(Node(CategoryType.INCOME, null, DefaultCategories.SALARY), find(DefaultCategories.SALARY))
        assertEquals(Node(CategoryType.INCOME, DefaultCategories.SALARY, DefaultCategories.BONUS), find(DefaultCategories.BONUS))
        assertEquals(CategoryType.EXPENSE, find(DefaultCategories.INCOME_TAX).type)
        assertEquals(CategoryType.EXPENSE, find(DefaultCategories.TAXES).type)
    }

    @Test fun loanInterestResolves() {
        assertEquals(CategoryType.EXPENSE, find(DefaultCategories.LOAN_INTEREST).type)
        assertTrue(nodes.any { it.type == CategoryType.INCOME && it.name.startsWith(DefaultCategories.INTEREST_INCOME_PREFIX) })
    }

    @Test fun formerNamesPointAtCurrentDefaults() {
        DefaultCategories.formerNames.keys.forEach { find(it) }
    }

    @Test fun everyIconIsPickable() {
        DefaultCategories.all().forEach { (_, s) -> assertTrue("${s.name}: ${s.icon}", s.icon in KIcons.categoryKeys) }
    }
}
