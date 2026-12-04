package app.khutru.core.sms

import kotlin.test.Test
import kotlin.test.assertEquals

/** The user's real transfers that carried a charge (numbers masked). Each must open split: sent + charge. */
class ChargeSmsSamplesTest {
    private val parser = SmsParser()
    private val now = 1_790_000_000_000L

    private fun split(sender: String, body: String): ChargeSplit? {
        val p = parser.parse(sender, body, now)!!
        return BankCharges.suggestSplit(p.amountMinor, p.direction, p.hint)
    }

    @Test fun nimbTransferToAnotherBank() {
        assertEquals(ChargeSplit(50_000_00, 10_00, ChargeKind.TRANSFER),
            split("NIMB", "AC#017XX1111 Dr by NPR 50010 on 18Sep26 13:30:06 - 130763513,JBBLNPKA;"))
    }

    @Test fun nicTransferWithBankCode() {
        assertEquals(ChargeSplit(10_000_00, 10_00, ChargeKind.TRANSFER),
            split("NICA_ALERT", "Your 003###21111 has been Debited by NPR 10,010.00 on 26/09/2026 10:53:20, Remarks: ADBLNPKA;1005701334693026/415953581. Survey: https://bit.ly/x ,Help us\nNIC ASIA BANK"))
    }

    @Test fun nicNpsTransfer() {
        assertEquals(ChargeSplit(45_000_00, 3_00, ChargeKind.TRANSFER),
            split("NICA_ALERT", "Your 003###21111 has been Debited by NPR 45,003.00 on 04/10/2026 14:21:10, Remarks: NPS/pappa. Survey: https://bit.ly/x ,Help us improve!.\nNIC ASIA BANK"))
    }
}
