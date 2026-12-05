package app.khutru.core.sms

import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Siddhartha Bank message FORMATS from real SMS supplied by a project user (Dec 2026). Names, account digits and
 * reference numbers are replaced with invented values; spacing, truncation and line breaks are kept as sent.
 */
class SiddharthaSmsTest {
    private val parser = SmsParser()
    private val ktm = ZoneId.of("Asia/Kathmandu")
    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int, s: Int) = ZonedDateTime.of(y, mo, d, h, mi, s, 0, ktm).toInstant().toEpochMilli()
    private val now = at(2026, 12, 5, 12, 0, 0)

    @Test fun depositFromAPersonWithANote() {
        val t = parser.parse("SBL_Alert", "Dear RAM, AC ###501000111, NPR 5,000.00 deposited on 11/11/2026 07:34:15 for Fund Trf frm HARI SHARMA-Rent\nSiddhartha Bank", now)!!
        assertEquals("siddhartha", t.patternId)
        assertEquals(Direction.CREDIT, t.direction)
        assertEquals(500_000L, t.amountMinor)
        assertEquals("0111", t.accountHint)
        assertEquals(at(2026, 11, 11, 7, 34, 15), t.occurredAt)
        assertEquals("Fund Trf frm HARI SHARMA-Rent", t.remarks)
        assertEquals(HintKind.BANK_TRANSFER, t.hint?.kind)
        assertEquals("HARI SHARMA", t.hint?.counterparty)
        assertEquals("Rent", t.hint?.note)
    }

    @Test fun transferToAPersonWithANote() {
        val t = parser.parse("SBL_Alert", "Dear RAM, AC ###501000111, NPR 856.17 withdrawn on 08/09/2026 09:08:39 for Fund Trf to SITA KARKI-khaja\nSiddhartha Bank", now)!!
        assertEquals(Direction.DEBIT, t.direction)
        assertEquals(85_617L, t.amountMinor)
        assertEquals("SITA KARKI", t.hint?.counterparty)
        assertEquals("khaja", t.hint?.note)
    }

    @Test fun transferToAnAccountTruncatedBySms() {
        val t = parser.parse("SBL_Alert", "Dear RAM, AC ###501000111, NPR 39,000.00 withdrawn on 24/09/2026 14:02:30 for Fund Trf to A/C PAYABLE NPS (NEP-isis\nSiddhartha Bank", now)!!
        assertEquals(3_900_000L, t.amountMinor)
        assertEquals(HintKind.BANK_TRANSFER, t.hint?.kind)
    }

    @Test fun smallFeeAndChargeLines() {
        val fee = parser.parse("SBL_Alert", "Dear RAM, AC ###501000111, NPR 5.00 withdrawn on 24/09/2026 14:02:30 for Fund Transfer @\nSiddhartha Bank", now)!!
        assertEquals(500L, fee.amountMinor)
        val charge = parser.parse("SBL_Alert", "Dear RAM, AC ###501000111, NPR 8.00 withdrawn on 11/06/2026 11:59:34 for cIPS Fund Trf Charge", now)!!
        assertEquals(800L, charge.amountMinor)
        assertEquals(ChargeKind.TRANSFER, BankCharges.chargeOf(charge.remarks))
    }

    @Test fun mobileBankingTransferWithoutBankNameLine() {
        val t = parser.parse("SBL_Alert", "Dear RAM, AC ###501000111, NPR 9,992.00 withdrawn on 11/06/2026 11:59:34 for NIBL /RAM SHARMA/MOB_SIDBL_XP-1111111/SIDBL_", now)!!
        assertEquals(999_200L, t.amountMinor)
        assertEquals("NIBL /RAM SHARMA/MOB_SIDBL_XP-1111111/SIDBL_", t.remarks)
        assertNull(t.merchant)
    }

    @Test fun qrPaymentStillNamesTheShop() {
        val t = parser.parse("SBL_Alert", "Dear RAM, AC ###501000111, NPR 450.00 withdrawn on 01/12/2026 10:00:00 for QR Payment to BHAT BHATENI\nSiddhartha Bank", now)!!
        assertEquals("BHAT BHATENI", t.merchant)
    }
}
