package app.khutru.core.sms

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BankChargesTest {
    private val transfer = TxnHint(HintKind.BANK_TRANSFER)

    @Test fun connectIpsTransferCarriesEightRupees() {
        assertEquals(ChargeSplit(7_100_00, 8_00, ChargeKind.TRANSFER), BankCharges.suggestSplit(7_108_00, Direction.DEBIT, transfer))
        assertEquals(ChargeSplit(2_500_00, 3_00, ChargeKind.TRANSFER),
            BankCharges.suggestSplit(2_503_00, Direction.DEBIT, TxnHint(HintKind.PAYMENT, note = "rent")))
    }

    @Test fun ordinaryAmountsAreLeftAlone() {
        assertNull(BankCharges.suggestSplit(2_685_00, Direction.DEBIT, transfer)) // 85 over is not a charge
        assertNull(BankCharges.suggestSplit(7_108_50, Direction.DEBIT, transfer)) // paisa: a real price
        assertNull(BankCharges.suggestSplit(7_108_00, Direction.CREDIT, transfer)) // money in
        assertNull(BankCharges.suggestSplit(10_008_00, Direction.DEBIT, TxnHint(HintKind.ATM_WITHDRAWAL)))
        assertNull(BankCharges.suggestSplit(550_00, Direction.DEBIT, TxnHint(HintKind.QR_PAYMENT, merchant = "Shop")))
        assertNull(BankCharges.suggestSplit(58_00, Direction.DEBIT, transfer)) // too small to tell
    }

    @Test fun chargeMessagesAreSorted() {
        assertEquals(ChargeKind.ATM, BankCharges.chargeOf("ATM WDL Charge/NABIL"))
        assertEquals(ChargeKind.TRANSFER, BankCharges.chargeOf("CIPS Charge 8"))
        assertEquals(ChargeKind.CARD, BankCharges.chargeOf("Debit card annual fee"))
        assertEquals(ChargeKind.OTHER, BankCharges.chargeOf("SMS banking service charge"))
        assertNull(BankCharges.chargeOf("QR PAYMENT-123, MOBILE SHOP"))
        assertNull(BankCharges.chargeOf("CIPS/53208300086062/20830005857001"))
    }

    @Test fun cipsRemarkIsATransfer() {
        assertEquals(HintKind.BANK_TRANSFER, RemarkHints.classify("CIPS/53208300086062/20830005857001/5320830008")?.kind)
    }
}
