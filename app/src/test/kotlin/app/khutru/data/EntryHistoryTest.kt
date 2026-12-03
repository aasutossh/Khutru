package app.khutru.data

import org.junit.Assert.assertEquals
import org.junit.Test

class EntryHistoryTest {
    private val names = HistoryNames(
        account = { mapOf("a" to "Bank", "b" to "Cash")[it] ?: "—" },
        category = { mapOf("food" to "Food", "tea" to "Tea")[it] ?: "Uncategorised" },
        person = { mapOf("mom" to "Mom")[it] ?: "—" },
        money = { "Rs ${it / 100}" }, date = { "d$it" },
    )
    private val base = EntrySnapshot("EXPENSE", "a", null, 50000, null, 1, "Momo", null, "POSTED", listOf("food"))

    @Test fun created() {
        assertEquals("Created" to listOf("Expense of Rs 500 on d1"), EntryHistory.describe(null, base, names))
    }

    @Test fun listsEachChangedField() {
        val after = base.copy(amount = 60000, accountId = "b", categories = listOf("tea"), spentBy = "mom", title = "Momo & tea")
        val (action, changes) = EntryHistory.describe(base, after, names)
        assertEquals("Edited", action)
        assertEquals(listOf("Amount: Rs 500 → Rs 600", "Account: Bank → Cash", "Title: Momo → Momo & tea", "Category: Food → Tea", "Spent by: — → Mom"), changes)
    }

    @Test fun statusAndDeletion() {
        assertEquals("Posted", EntryHistory.describe(base.copy(status = "DUE"), base, names).first)
        assertEquals("Deleted" to emptyList<String>(), EntryHistory.describe(base, base.copy(deleted = true), names))
        assertEquals("Restored", EntryHistory.describe(base.copy(deleted = true), base, names).first)
    }

    @Test fun oldRecordsWithoutNewFieldsStillDecode() {
        val old = """{"type":"EXPENSE","accountId":"a","toAccountId":null,"amount":100,"toAmount":null,"date":1,"title":"x","note":null,"status":"POSTED"}"""
        assertEquals(emptyList<String?>(), EntryHistory.decode(old)?.categories)
    }
}
