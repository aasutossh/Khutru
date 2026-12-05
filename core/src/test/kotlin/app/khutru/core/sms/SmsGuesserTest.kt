package app.khutru.core.sms

import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/** First guesses for "Teach this SMS" on INVENTED messages shaped like Nepali bank alerts. */
class SmsGuesserTest {
    private fun RangeOrNull(body: String, r: IntRange?) = r?.let { body.substring(it) }

    private fun check(body: String, amount: String?, account: String?, balance: String?, date: String?, word: String?, dir: Direction?) {
        val g = SmsGuesser.guess(body)
        assertEquals(amount, RangeOrNull(body, g.amount), "amount")
        assertEquals(account, RangeOrNull(body, g.account), "account")
        assertEquals(balance, RangeOrNull(body, g.balance), "balance")
        assertEquals(date, RangeOrNull(body, g.date), "date")
        assertEquals(word, RangeOrNull(body, g.directionWord), "word")
        assertEquals(dir, g.direction, "direction")
    }

    @Test fun nmbStyle() = check(
        "Dear Customer, Your A/C 0123XXXXXXX4567 has been debited by NPR 1,500.00 on 05/12/2026. Bal: NPR 25,300.50 Remarks: QR PAYMENT-12345",
        "1,500.00", "0123XXXXXXX4567", "25,300.50", "05/12/2026", "debited", Direction.DEBIT,
    )

    @Test fun nicStyleWithTime() = check(
        "Your 001###12345 has been Credited by NPR 100,000.00 on 03/12/2026 18:42:12, Remarks: FPY:IBFT:1111111111:NARBNPKA:.\nNIC ASIA BANK",
        "100,000.00", "001###12345", null, "03/12/2026 18:42:12", "Credited", Direction.CREDIT,
    )

    @Test fun nabilStyleGluedCurrencyMonthNameAndAvlBal() = check(
        "Rs.2,500.00 withdrawn from A/c ##4118 on 05-Dec-2026 10:15 AM at ATM KTM. Avl Bal Rs.12,000.00. -Nabil Bank",
        "2,500.00", "##4118", "12,000.00", "05-Dec-2026 10:15 AM", "withdrawn", Direction.DEBIT,
    )

    @Test fun globalImeStyleIsoDate() = check(
        "Your account 1234XXXX5678 is debited by NPR 3,000.00 on 2026-12-04 14:22:10 by eSewa load 9800000001",
        "3,000.00", "1234XXXX5678", null, "2026-12-04 14:22:10", "debited", Direction.DEBIT,
    )

    @Test fun nimbStyleCompactDateAndDrCr() = check(
        "A/C #0710XXXX1234 Cr. by NPR 45,000.00 on 01Dec26 12:00:01 - SALARY",
        "45,000.00", "#0710XXXX1234", null, "01Dec26 12:00:01", "Cr", Direction.CREDIT,
    )

    @Test fun unmaskedAccountAfterLabelAndBalanceFirst() = check(
        "Balance NPR 9,000.00. A/C No. 12345678 deposited with NPR 500 on 4-12-26",
        "500", "12345678", "9,000.00", "4-12-26", "deposited", Direction.CREDIT,
    )

    @Test fun creditCardIsNotADirectionWord() {
        val body = "Payment of NPR 20,000.00 is posted to your Credit Card ending 4321"
        val g = SmsGuesser.guess(body)
        assertEquals("20,000.00", RangeOrNull(body, g.amount))
        assertNull(g.directionWord); assertNull(g.direction)
    }

    @Test fun noAmountNoGuess() {
        val g = SmsGuesser.guess("Dear customer, our branch will remain closed tomorrow.")
        assertEquals(TeachGuess(), g)
    }

    @Test fun guessedMarksBuildAWorkingPatternThatReadsTheDate() {
        val body = "Your 001###12345 has been Credited by NPR 100,000.00 on 03/12/2026 18:42:12, Remarks: SALARY.\nNIC ASIA BANK"
        val g = SmsGuesser.guess(body)
        val r = PatternBuilder.build("u", "NICASIA_X", body, TeachMarks(g.amount!!, g.direction!!, g.account, g.balance, g.directionWord, g.date))
        assertIs<TeachResult.Ok>(r)
        val ktm = ZoneId.of("Asia/Kathmandu")
        val now = ZonedDateTime.of(2026, 12, 5, 9, 0, 0, 0, ktm).toInstant().toEpochMilli()
        val t = SmsParser(listOf(r.pattern)).parse("NICASIA_X",
            "Your 001###12345 has been Debited by NPR 700.00 on 30/11/2026 09:05:01, Remarks: ATM.\nNIC ASIA BANK", now)!!
        assertEquals(ZonedDateTime.of(2026, 11, 30, 9, 5, 1, 0, ktm).toInstant().toEpochMilli(), t.occurredAt)
        assertEquals(Direction.DEBIT, t.direction)
        // "When the SMS arrived" ignores the date in the message.
        val r2 = PatternBuilder.build("u2", "NICASIA_X", body, TeachMarks(g.amount!!, g.direction!!, g.account, g.balance, g.directionWord, g.date,
            useArrivalTime = true)) as TeachResult.Ok
        assertEquals(now, SmsParser(listOf(r2.pattern)).parse("NICASIA_X", body, now)!!.occurredAt)
    }

    @Test fun dateShapeReadsOtherDatesOfTheSameForm() {
        assertEquals("[0-9]+/[0-9]+/[0-9]+\\s+[0-9]+:[0-9]+:[0-9]+", PatternBuilder.dateShape("03/12/2026 18:42:12"))
        assertEquals("[0-9]+-[A-Za-z]+-[0-9]+", PatternBuilder.dateShape("05-Dec-2026"))
    }
}
