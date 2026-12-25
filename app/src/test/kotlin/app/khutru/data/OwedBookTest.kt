package app.khutru.data

import app.khutru.data.db.TxnEntity
import app.khutru.data.db.TxnType
import org.junit.Assert.assertEquals
import org.junit.Test

class OwedBookTest {
    private val owed = "owed-NPR-x"
    private var clock = 0L

    private fun share(id: String, bill: String, who: String, amount: Long) = TxnEntity(
        id = id, type = TxnType.TRANSFER, accountId = "bank", toAccountId = owed, amount = amount, date = ++clock,
        spentBy = who, sourceRef = OwedRepository.REF + bill, createdAt = 0, updatedAt = 0, createdBy = "u", updatedBy = "u",
    )

    private fun payback(who: String, amount: Long, bill: String? = null) = TxnEntity(
        id = "p${++clock}", type = TxnType.TRANSFER, accountId = owed, toAccountId = "bank", amount = amount, date = clock,
        spentBy = who, sourceRef = bill?.let { OwedRepository.SETTLE_BILL + it } ?: OwedRepository.SETTLE_REF,
        createdAt = 0, updatedAt = 0, createdBy = "u", updatedBy = "u",
    )

    @Test fun settleUpPaysTheOldestBillsFirst() {
        val b = OwedBook.of(listOf(share("s1", "b1", "a", 300), share("s2", "b2", "a", 500), payback("a", 400)))
        assertEquals(0L, b.bills.getValue("b1").left)
        assertEquals(400L, b.bills.getValue("b2").left)
        assertEquals(400L, b.shares.getValue("s2").left)
    }

    @Test fun aPaybackSavedOnABillGoesToThatBill() {
        val b = OwedBook.of(listOf(share("s1", "b1", "a", 300), share("s2", "b2", "a", 500), payback("a", 500, bill = "b2")))
        assertEquals(300L, b.bills.getValue("b1").left)
        assertEquals(0L, b.bills.getValue("b2").left)
    }

    @Test fun moreThanTheBillGoesToTheOtherBillsAndPeopleStaySeparate() {
        val b = OwedBook.of(listOf(share("s1", "b1", "a", 300), share("s2", "b2", "a", 500), share("s3", "b2", "c", 200),
            payback("a", 600, bill = "b2")))
        assertEquals(200L, b.bills.getValue("b1").left)
        assertEquals(200L, b.bills.getValue("b2").left) // c has not paid
        assertEquals(700L, b.bills.getValue("b2").others)
    }
}
