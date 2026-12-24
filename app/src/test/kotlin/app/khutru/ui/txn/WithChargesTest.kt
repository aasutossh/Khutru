package app.khutru.ui.txn

import app.khutru.data.CHARGE_REF
import app.khutru.data.db.TxnEntity
import app.khutru.data.db.TxnType
import app.khutru.data.db.TxnWithLines
import org.junit.Assert.assertEquals
import org.junit.Test

/** A bank charge shows on its entry's row; on its own only when that entry is not in the list. */
class WithChargesTest {
    private fun txn(id: String, type: TxnType, amount: Long, ref: String? = null) = TxnWithLines(
        TxnEntity(id = id, type = type, accountId = "bank", toAccountId = if (type == TxnType.TRANSFER) "wallet" else null, amount = amount,
            date = 0, title = id, sourceRef = ref, createdAt = 0, updatedAt = 0, createdBy = "u", updatedBy = "u"), emptyList())

    @Test fun chargeRidesOnItsEntry() {
        val transfer = txn("t", TxnType.TRANSFER, 500_000)
        val fee = txn("f", TxnType.EXPENSE, 800, CHARGE_REF + "t")
        val lunch = txn("l", TxnType.EXPENSE, 25_000)
        val (rows, charges) = withCharges(listOf(fee, transfer, lunch))
        assertEquals(listOf("t", "l"), rows.map { it.txn.id })
        assertEquals(mapOf("t" to 800L), charges)
    }

    @Test fun chargeWithoutItsEntryStaysARow() {
        // E.g. the list is filtered to "Transfer charges": the transfer is not in it.
        val fee = txn("f", TxnType.EXPENSE, 800, CHARGE_REF + "t")
        val (rows, charges) = withCharges(listOf(fee))
        assertEquals(listOf("f"), rows.map { it.txn.id })
        assertEquals(emptyMap<String, Long>(), charges)
    }
}
