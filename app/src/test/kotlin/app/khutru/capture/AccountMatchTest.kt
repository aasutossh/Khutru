package app.khutru.capture

import app.khutru.core.sms.SmsParser
import app.khutru.data.db.AccountEntity
import app.khutru.data.db.AccountKind
import app.khutru.data.db.AccountSubtype
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AccountMatchTest {
    private val parser = SmsParser()
    private val now = 1_796_000_000_000L

    private fun acc(id: String, kind: AccountKind = AccountKind.NORMAL, subtype: AccountSubtype = AccountSubtype.BANK, inst: String? = null, hint: String? = null) =
        AccountEntity(id = id, ownerId = "u", name = id, kind = kind, subtype = subtype, institution = inst, accountHint = hint,
            createdAt = 0, updatedAt = 0, createdBy = "u", updatedBy = "u")

    private val accounts = listOf(
        acc("cash", subtype = AccountSubtype.CASH),
        acc("nic", inst = "NIC Asia Bank", hint = "2345"),
        acc("niccard", kind = AccountKind.CREDIT_CARD, subtype = AccountSubtype.OTHER, inst = "NIC Asia Bank", hint = "1234"),
        acc("nimb", inst = "NIMB (Nepal Investment Mega Bank)", hint = "1234"),
        acc("gibl", inst = "Global IME Bank", hint = "1234"),
        acc("esewa", subtype = AccountSubtype.WALLET, inst = "eSewa", hint = "1111"),
        acc("khalti", subtype = AccountSubtype.WALLET, inst = "Khalti", hint = "0009"),
    )

    private fun parse(sender: String, body: String) = parser.parse(sender, body, now)!!

    @Test fun sameDigitsAtDifferentBanksResolveByBank() {
        assertEquals("nimb", CaptureRepository.matchAccount(parse("NIMB", "AC#099XX1234 Dr by NPR 2685 on 03Dec26 08:36:29 - x"), accounts)?.id)
        assertEquals("gibl", CaptureRepository.matchAccount(parse("GBIME_ALERT", "Dear user, Your account ##1234 is debited by NPR 8000 on 2026-11-21 14:10:08 by from:ATM/Gibl Atm"), accounts)?.id)
    }

    @Test fun cardMessagesPreferTheCard() {
        val p = parse("NICA_ALERT", "Dear CUSTOMER, Your Card ****1234 was used for NPR 90  at SHOP         K,NP with Auth Ref 1 on (29/11/2026 15:59:56) .Thank you.")
        assertEquals("niccard", CaptureRepository.matchAccount(p, accounts)?.id)
    }

    @Test fun transferTargetsFromHints() {
        val atm = parse("NICA_ALERT", "Your 001###12345 has been Debited by NPR 10,000.00 on 30/11/2026 15:38:43, Remarks: CWDR/1/4000XXXXXXXX1111.")
        assertEquals("cash", CaptureRepository.matchCounterAccount(atm, accounts, "nic")?.id)

        val bill = parse("NICA_ALERT", "Your 001###12345 has been Debited by NPR 700.00 on 09/11/2026 12:36:37, Remarks: Credit Card PMT:4000XXXXXXXX1234.")
        assertEquals("niccard", CaptureRepository.matchCounterAccount(bill, accounts, "nic")?.id)

        val ownLoad = parse("NICA_ALERT", "Your 001###12345 has been Debited by NPR 15,000.00 on 17/11/2026 17:53:20, Remarks: LoadeSewa/981111.")
        assertEquals("esewa", CaptureRepository.matchCounterAccount(ownLoad, accounts, "nic")?.id)
    }

    @Test fun payingSomeoneElsesWalletIsNotATransfer() {
        val p = parse("GBIME_ALERT", "Payment successful to Khalti with amount 550.00 and remarks MOS/Khalti/9800000002/taxi dai \nFrom a/c : ###1234\nTxn ID : X1")
        assertNull(CaptureRepository.matchCounterAccount(p, accounts, "gibl"))
    }

    private fun txn(id: String, type: app.khutru.data.db.TxnType, from: String, to: String?, amount: Long, at: Long) =
        app.khutru.data.db.TxnEntity(id = id, type = type, accountId = from, toAccountId = to, amount = amount, date = at,
            createdAt = 0, updatedAt = 0, createdBy = "u", updatedBy = "u")

    @Test fun cardBillPairIsRecognisedInEitherOrder() {
        val bankDebit = parse("NICA_ALERT", "Your 001###12345 has been Debited by NPR 700.00 on 09/11/2026 12:36:37, Remarks: Credit Card PMT:4000XXXXXXXX1234. Survey: https://bit.ly/xxxxxxx ,Help us impro")
        val cardCredit = parse("NICA_ALERT", "Dear Cardholder, Payment of NPR 700 is posted  to your Credit Card. Thank you. NIC ASIA")
        val transfer = txn("t", app.khutru.data.db.TxnType.TRANSFER, "nic", "niccard", 700_00, bankDebit.occurredAt)

        // Bank debit was posted as a transfer; the card's message is the same payment.
        assertEquals("niccard", CaptureRepository.matchAccount(cardCredit, accounts)?.id)
        assertEquals("t", CaptureRepository.alreadyRecorded(cardCredit.copy(occurredAt = bankDebit.occurredAt + 3_600_000), "niccard", listOf(transfer))?.id)
        // Card side posted first: the bank debit is the same transfer.
        assertEquals("t", CaptureRepository.alreadyRecorded(bankDebit, "nic", listOf(transfer))?.id)
        // Different amount, wrong direction or too far apart: no match.
        assertNull(CaptureRepository.alreadyRecorded(bankDebit.copy(amountMinor = 701_00), "nic", listOf(transfer)))
        assertNull(CaptureRepository.alreadyRecorded(cardCredit, "nic", listOf(transfer)))
        assertNull(CaptureRepository.alreadyRecorded(bankDebit.copy(occurredAt = bankDebit.occurredAt + 5 * 86_400_000L), "nic", listOf(transfer)))
    }
}
