package app.khutru.core.sms

import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Message FORMATS from real NIC Asia, NIMB and Global IME SMS supplied by a project user.
 * Names, account digits, card digits, phone numbers and reference numbers are replaced with invented values.
 * Odd spacing and truncation are kept exactly as the banks send them.
 */
class UserBankSmsTest {
    private val parser = SmsParser()
    private val ktm = ZoneId.of("Asia/Kathmandu")
    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int, s: Int) =
        ZonedDateTime.of(y, mo, d, h, mi, s, 0, ktm).toInstant().toEpochMilli()
    private val now = at(2026, 12, 3, 20, 0, 0)

    // ---- NIC Asia: savings account ----

    @Test fun nicCredit_ibft() {
        val t = parser.parse("NICASIA", "Your 001###12345 has been Credited by NPR 100,000.00 on 03/12/2026 18:42:12, Remarks: FPY:IBFT:1111111111:1234:9800000001:NARBNPKA:.\nNIC ASIA BANK", now)!!
        assertEquals("nic_asia_account", t.patternId)
        assertEquals(Direction.CREDIT, t.direction)
        assertEquals(10_000_000L, t.amountMinor)
        assertEquals("2345", t.accountHint)
        assertEquals(at(2026, 12, 3, 18, 42, 12), t.occurredAt)
        assertEquals("FPY:IBFT:1111111111:1234:9800000001:NARBNPKA:", t.remarks)
        assertEquals(HintKind.BANK_TRANSFER, t.hint?.kind)
        assertEquals(0.95, t.confidence)
    }

    @Test fun nicDebit_atm() {
        val t = parser.parse("NICASIA", "Your 001###12345 has been Debited by NPR 10,000.00 on 30/11/2026 15:38:43, Remarks: CWDR/111111/4000XXXXXXXX1111.\nNIC ASIA BANK", now)!!
        assertEquals(Direction.DEBIT, t.direction)
        assertEquals(1_000_000L, t.amountMinor)
        assertEquals(HintKind.ATM_WITHDRAWAL, t.hint?.kind)
    }

    @Test fun nicDebit_qrPaymentGivesMerchant() {
        val t = parser.parse("NICASIA", "Your 001###12345 has been Debited by NPR 550.00 on 29/11/2026 16:02:16, Remarks: QR PAYMENT-11111111ABCD, NEW SAMPLE STORE.\nNIC ASIA BANK", now)!!
        assertEquals(55_000L, t.amountMinor)
        assertEquals(HintKind.QR_PAYMENT, t.hint?.kind)
        assertEquals("NEW SAMPLE STORE", t.merchant)
    }

    @Test fun nicDebit_esewaLoadWithSurveyFooter() {
        val t = parser.parse("NICASIA", "Your 001###12345 has been Debited by NPR 15,000.00 on 17/11/2026 17:53:20, Remarks: LoadeSewa/111111111. Survey: https://bit.ly/xxxxxxx ,Help us improve!.\nNIC A", now)!!
        assertEquals(1_500_000L, t.amountMinor)
        assertEquals("LoadeSewa/111111111", t.remarks)
        assertEquals(HintKind.WALLET_LOAD, t.hint?.kind)
        assertEquals("eSewa", t.hint?.counterparty)
        assertEquals("111111111", t.hint?.reference)
    }

    @Test fun nicDebit_creditCardBillTruncatedFooter() {
        val t = parser.parse("NICASIA", "Your 001###12345 has been Debited by NPR 700.00 on 09/11/2026 12:36:37, Remarks: Credit Card PMT:4000XXXXXXXX1234. Survey: https://bit.ly/xxxxxxx ,Help us impro", now)!!
        assertEquals(70_000L, t.amountMinor)
        assertEquals(HintKind.CARD_PAYMENT, t.hint?.kind)
        assertEquals("1234", t.hint?.reference)
    }

    @Test fun nicDebit_cips() {
        val t = parser.parse("NICASIA", "Your 001###12345 has been Debited by NPR 7,108.00 on 29/10/2026 12:23:16, Remarks: CIPS/11111111111111/22222222222222/3333333333. Survey: https://bit.ly/xxxxxxx", now)!!
        assertEquals(710_800L, t.amountMinor)
        assertEquals(HintKind.BANK_TRANSFER, t.hint?.kind)
    }

    // ---- NIC Asia: credit card ----

    @Test fun nicCardPurchase_paddedMerchant() {
        val t = parser.parse("NICASIA", "Dear CUSTOMER, Your Card ****1234 was used for NPR 90  at KTM EXPRESS MART         K,NP with Auth Ref 111111 on (29/11/2026 15:59:56) .Thank you.", now)!!
        assertEquals("nic_asia_card_purchase", t.patternId)
        assertEquals(Direction.DEBIT, t.direction)
        assertEquals(9_000L, t.amountMinor)
        assertEquals("1234", t.accountHint)
        assertEquals("KTM EXPRESS MART", t.merchant)
        assertEquals("111111", t.ref)
        assertEquals(at(2026, 11, 29, 15, 59, 56), t.occurredAt)
    }

    @Test fun nicCardPaymentPosted() {
        val t = parser.parse("NICASIA", "Dear Cardholder, Payment of NPR 700 is posted  to your Credit Card. Thank you. NIC ASIA", now)!!
        assertEquals("nic_asia_card_payment", t.patternId)
        assertEquals(Direction.CREDIT, t.direction)
        assertEquals(70_000L, t.amountMinor)
    }

    @Test fun nicRemindersAndBalanceAreIgnored() {
        listOf(
            "Dear CUSTOMER, Your remaining card balance is  148126. Thank you. NIC ASIA",
            "Dear Cardholder, Please maintain sufficient balance in your bank account on Nov 09, 2026 to pay credit card due as per SMS and/or statement sent. Kindly ignore if already paid. Thank you. NIC ASIA Bank.",
            "Your credit card total amt due on 25-Oct-26 is NPR 700 with min amt due NPR 700. Please pay your dues within 9-Nov-26 to avoid penalties.Thank You.NIC ASIA Bank",
        ).forEach { assertNull(parser.parse("NICASIA", it, now), it) }
    }

    // ---- NIMB ----

    @Test fun nimbInterestAndInstallment() {
        val i = parser.parse("NIMB", "AC#099XX1234 Dr by NPR 9139.85 on 20Nov26 18:30:18 - Interest Recovery - ", now)!!
        assertEquals("nimb_account", i.patternId)
        assertEquals(Direction.DEBIT, i.direction)
        assertEquals(913_985L, i.amountMinor)
        assertEquals("1234", i.accountHint)
        assertEquals(at(2026, 11, 20, 18, 30, 18), i.occurredAt)
        assertEquals("Interest Recovery", i.remarks)
        assertEquals(HintKind.LOAN_INTEREST, i.hint?.kind)

        val e = parser.parse("NIMB", "AC#099XX1234 Dr by NPR 21095.59 on 20Nov26 18:41:39 - Installment Recovery", now)!!
        assertEquals(2_109_559L, e.amountMinor)
        assertEquals(HintKind.LOAN_INSTALLMENT, e.hint?.kind)
    }

    @Test fun nimbPaymentWithUserNote() {
        val t = parser.parse("NIMB", "AC#099XX1234 Dr by NPR 2685 on 03Dec26 08:36:29 - 11111111Ab1C,chamal ", now)!!
        assertEquals(268_500L, t.amountMinor)
        assertEquals(HintKind.PAYMENT, t.hint?.kind)
        assertEquals("chamal", t.hint?.note)
    }

    @Test fun nimbCreditTransferFromOtherBank() {
        val t = parser.parse("NIMB", "AC#099XX1234 Cr by NPR 50000 on 20Nov26 14:17:39 - XFR From SIDDHARTHA ", now)!!
        assertEquals(Direction.CREDIT, t.direction)
        assertEquals(5_000_000L, t.amountMinor)
        assertEquals(HintKind.BANK_TRANSFER, t.hint?.kind)
        assertEquals("SIDDHARTHA", t.hint?.counterparty)
    }

    @Test fun nimbEmiReminderIgnored() {
        assertNull(parser.parse("NIMB", "Please be informed that NPR 30235.44 on your clean social loan -emi is falling due after 7 days. Kindly requested to deposit the required amount.", now))
    }

    // ---- Global IME ----

    @Test fun globalAtmDebit() {
        val t = parser.parse("GIBL", "Dear user, Your account ##1234 is debited by NPR 8000 on 2026-11-21 14:10:08 by from:ATM/Gibl Putalisadak Atm Ncr  ", now)!!
        assertEquals("global_ime_account", t.patternId)
        assertEquals(Direction.DEBIT, t.direction)
        assertEquals(800_000L, t.amountMinor)
        assertEquals("1234", t.accountHint)
        assertEquals(at(2026, 11, 21, 14, 10, 8), t.occurredAt)
        assertEquals(HintKind.ATM_WITHDRAWAL, t.hint?.kind)
    }

    @Test fun globalCredit() {
        val t = parser.parse("GIBL", "Dear user, Your account ##1234 is credited by NPR 9888.81 on 2026-11-13 14:36:04 by LAW:1111111111111:GLBBNPKA", now)!!
        assertEquals(Direction.CREDIT, t.direction)
        assertEquals(988_881L, t.amountMinor)
        assertEquals(HintKind.BANK_TRANSFER, t.hint?.kind)
    }

    @Test fun globalWalletPayments() {
        val k = parser.parse("GIBL", "Payment successful to Khalti with amount 550.00 and remarks MOS/Khalti/9800000002/taxi dai \nFrom a/c : ###1234\nTxn ID : ABCDEF12345", now)!!
        assertEquals("global_ime_wallet_payment", k.patternId)
        assertEquals(Direction.DEBIT, k.direction)
        assertEquals(55_000L, k.amountMinor)
        assertEquals("1234", k.accountHint)
        assertEquals("ABCDEF12345", k.ref)
        assertEquals(HintKind.WALLET_LOAD, k.hint?.kind)
        assertEquals("Khalti", k.hint?.counterparty)
        assertEquals("9800000002", k.hint?.reference)
        assertEquals("taxi dai", k.hint?.note)

        val e = parser.parse("GIBL", "Payment successful to eSewa with amount 1,200.00 and remarks MOS/eSewa/9800000003/vada \nFrom a/c : ###1234\nTxn ID : 0ABCDEFGHIJ", now)!!
        assertEquals(120_000L, e.amountMinor)
        assertEquals("eSewa", e.hint?.counterparty)
        assertEquals("vada", e.hint?.note)
    }

    // ---- real sender ids as shown on the user's phone ----

    @Test fun realSenderIdsMatchTheirBank() {
        val cases = listOf(
            Triple("NICA_ALERT", "Your 001###12345 has been Debited by NPR 550.00 on 29/11/2026 16:02:16, Remarks: CIPS/1/2/3.", "nic_asia_account"),
            Triple("NIMB", "AC#099XX1234 Dr by NPR 2685 on 03Dec26 08:36:29 - Installment Recovery", "nimb_account"),
            Triple("GBIME_ALERT", "Dear user, Your account ##1234 is debited by NPR 8000 on 2026-11-21 14:10:08 by from:ATM/Gibl Putalisadak Atm Ncr", "global_ime_account"),
        )
        for ((sender, body, id) in cases) assertEquals(id, parser.parse(sender, body, now)?.patternId, sender)
    }
}
