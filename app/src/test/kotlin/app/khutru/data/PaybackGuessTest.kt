package app.khutru.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PaybackGuessTest {
    private val ram = OwedParty("p-ram", null, "Ram")
    private val sita = OwedParty(null, "y-sita", "Sita")
    private fun share(id: String, bill: String?, who: OwedParty, amount: Long, left: Long = amount) =
        ShareStatus(id, bill, who.personId, who.payeeId, "NPR", amount, left)

    private val views = listOf(OwedView(ram, "NPR", 400_00, 0, 2), OwedView(sita, "NPR", 275_000, 0, 1))

    @Test fun exactShareComesBackFromItsPerson() {
        val s = share("s1", "bill", sita, 275_000)
        val book = OwedBook(mapOf("bill" to BillOwed(listOf(s))), mapOf("s1" to s))
        val g = Paybacks.guess(275_000, "NPR", book, views)
        assertEquals("Sita", g.first().label)
        assertEquals(listOf(s), g.first().shares)
    }

    @Test fun wholeBillPaidByOne() {
        val a = share("a", "bill", ram, 1_000_00); val b = share("b", "bill", sita, 1_750_00)
        val book = OwedBook(mapOf("bill" to BillOwed(listOf(a, b))), mapOf("a" to a, "b" to b))
        val g = Paybacks.guess(2_750_00, "NPR", book, views)
        assertEquals(listOf(a, b), g.single { it.shares.size == 2 }.shares)
    }

    @Test fun balanceMatchAndNameFromTheBankComesFirst() {
        val g = Paybacks.guess(400_00, "NPR", OwedBook.EMPTY, views + OwedView(OwedParty("p-hari", null, "Hari"), "NPR", 400_00, 0, 1), "RAM SHARMA")
        assertEquals("Ram", g.first().label)
        assertEquals(ram, g.first().party)
    }

    @Test fun noMatchNoGuess() {
        assertTrue(Paybacks.guess(123_00, "NPR", OwedBook.EMPTY, views).isEmpty())
        assertTrue(Paybacks.guess(400_00, "USD", OwedBook.EMPTY, views).isEmpty())
        // Already paid back: nothing left, so nothing to match.
        val s = share("s1", "bill", sita, 275_000, left = 0)
        assertTrue(Paybacks.guess(275_000, "NPR", OwedBook(emptyMap(), mapOf("s1" to s)), emptyList()).isEmpty())
    }
}
