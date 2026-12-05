package app.khutru.core.sms

import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * "Teach this SMS": patterns built from one sample and the spans the user tapped. All messages here are INVENTED in
 * the shape of NMB, NIC Asia, Nabil and Global IME alerts; account digits, names and references are made up.
 */
class PatternBuilderTest {
    private val now = ZonedDateTime.of(2026, 12, 5, 10, 0, 0, 0, ZoneId.of("Asia/Kathmandu")).toInstant().toEpochMilli()

    /** The range of [part] in [body] (the [nth] occurrence), as a tap on that token gives. */
    private fun at(body: String, part: String, nth: Int = 0): IntRange {
        var i = -1
        repeat(nth + 1) { i = body.indexOf(part, i + 1) }
        require(i >= 0) { "\"$part\" not in \"$body\"" }
        return i until i + part.length
    }

    private fun ok(r: TeachResult): SmsPattern {
        assertIs<TeachResult.Ok>(r, "build failed: $r")
        return r.pattern
    }

    private fun parse(p: SmsPattern, sender: String, body: String): ParsedTxn? =
        SmsParser(listOf(p)).parse(sender, body, now)?.takeIf { it.patternId == p.id }

    // ---- NMB style: account, amount, date, balance and remarks ----

    private val nmbSample = "Dear Customer, Your A/C 0123XXXXXXX4567 has been debited by NPR 1,500.00 on 05/12/2026. " +
        "Bal: NPR 25,300.50 Remarks: QR PAYMENT-12345, BHATBHATENI"

    private fun nmb(): SmsPattern = ok(PatternBuilder.build("user_nmb", "NMB_INFO", nmbSample, TeachMarks(
        amount = at(nmbSample, "1,500.00"), direction = Direction.DEBIT, account = at(nmbSample, "0123XXXXXXX4567"),
        balance = at(nmbSample, "25,300.50"), directionWord = at(nmbSample, "debited"),
    ), institution = "NMB Bank", receivedAt = now))

    // ---- "for <purpose>" without a colon (Sanima-style; found on the emulator): the purpose must not be fixed ----

    @Test fun purposeAfterPlainForIsFreeText() {
        val s = "Dear Customer, A/C XX4455 is debited NPR 1,234.50 on 2026-12-05 for Mobile topup. Avl Bal NPR 12,000.00 -Sanima Bank"
        val p = ok(PatternBuilder.build("user_sanima", "SANIMA", s, TeachMarks(
            amount = at(s, "1,234.50"), direction = Direction.DEBIT, account = at(s, "XX4455"), balance = at(s, "12,000.00"),
            date = at(s, "2026-12-05"), directionWord = at(s, "debited"),
        ), institution = "Sanima Bank", receivedAt = now))
        assertEquals("Mobile topup", parse(p, "SANIMA", s)!!.remarks)
        val salary = parse(p, "SANIMA", "Dear Customer, A/C XX4455 is credited NPR 25,000.00 on 2026-12-06 for Salary Dec from ACME PVT LTD. Avl Bal NPR 37,000.00 -Sanima Bank")!!
        assertEquals(Direction.CREDIT, salary.direction)
        assertEquals(25_000_00L, salary.amountMinor)
        assertEquals(37_000_00L, salary.balanceMinor)
        assertEquals("Salary Dec from ACME PVT LTD", salary.remarks)
        val bill = parse(p, "SANIMA", "Dear Customer, A/C XX4455 is debited NPR 80.00 on 2026-12-06 for NEA bill. Avl Bal NPR 36,920.00 -Sanima Bank")!!
        assertEquals(80_00L, bill.amountMinor)
        assertEquals("NEA bill", bill.remarks)
    }

    @Test fun nmb_readsItsOwnSample() {
        val t = parse(nmb(), "NMB_INFO", nmbSample)!!
        assertEquals(1_500_00L, t.amountMinor)
        assertEquals(Direction.DEBIT, t.direction)
        assertEquals(25_300_50L, t.balanceMinor)
        assertEquals("4567", t.accountHint)
        assertEquals("QR PAYMENT-12345, BHATBHATENI", t.remarks)
        assertEquals("NMB Bank", t.institution)
        assertFalse(t.autoPost)
    }

    @Test fun nmb_readsTheOppositeWordAndOtherNumbers() {
        val credit = "Dear Customer, Your A/C 0123XXXXXXX4567 has been credited by NPR 50,000.00 on 01/12/2026. " +
            "Bal: NPR 75,300.50 Remarks: SALARY NOV 2026"
        val t = parse(nmb(), "NMB_INFO", credit)!!
        assertEquals(Direction.CREDIT, t.direction)
        assertEquals(50_000_00L, t.amountMinor)
        assertEquals(75_300_50L, t.balanceMinor)
        assertEquals("SALARY NOV 2026", t.remarks)
    }

    @Test fun nmb_toleratesExtraSpacesAndWholeAmounts() {
        val body = "Dear Customer,  Your A/C 0123XXXXXXX4567 has been  debited by NPR 200 on 6/12/2026. Bal: NPR 25,100.5 Remarks: ATM CWDR/111/KTM"
        val t = parse(nmb(), "NMB_INFO", body)!!
        assertEquals(200_00L, t.amountMinor)
        assertEquals(25_100_50L, t.balanceMinor)
    }

    @Test fun nmb_otherShapesFromTheSameSenderAreNotRead() {
        assertNull(parse(nmb(), "NMB_INFO", "Dear Customer, your EMI of NPR 10,000.00 for loan A/C 0456XXXX1234 is due on 10/12/2026."))
    }

    @Test fun nmb_patternIsLooseAndAnchoredOnTheWords() {
        val p = nmb()
        assertFalse(p.bodyRegex.startsWith("^")); assertFalse(p.bodyRegex.endsWith("$"))
        assertTrue("(?<amount>[0-9,]+(?:\\.[0-9]+)?)" in p.bodyRegex)
        assertTrue("(?<account>[0-9Xx*#]+)" in p.bodyRegex)
        assertTrue("(?<direction>debited|credited)" in p.bodyRegex)
        assertTrue("A/C" in p.bodyRegex)
        assertEquals(mapOf("debited" to Direction.DEBIT, "credited" to Direction.CREDIT), p.directionWords)
        assertNull(p.fixedDirection)
        assertFalse(p.autoPost)
        assertEquals(nmbSample, p.source)
    }

    @Test fun check_countsOnlyTheSameSenderAndSkipsOtps() {
        val p = nmb()
        val messages = listOf(
            "NMB_INFO" to nmbSample,
            "NMB_INFO" to "Dear Customer, Your A/C 0123XXXXXXX4567 has been credited by NPR 2,000.00 on 02/12/2026. Bal: NPR 26,800.50 Remarks: FROM HARI",
            "NMB_INFO" to "Dear Customer, your EMI of NPR 10,000.00 for loan A/C 0456XXXX1234 is due on 10/12/2026.",
            "NMB_INFO" to "Your OTP is 123456. Do not share it.",
            "AD-NMB_INFO" to "Dear Customer, Your A/C 0123XXXXXXX4567 has been debited by NPR 99.00 on 03/12/2026. Bal: NPR 26,701.50 Remarks: NTC TOPUP",
            "NABIL_ALERT" to nmbSample,
        )
        val c = PatternBuilder.check(p, messages, now)
        assertEquals(4, c.total)
        assertEquals(3, c.matched.size)
        assertEquals(listOf(1_500_00L, 2_000_00L, 99_00L), c.matched.map { it.parsed.amountMinor })
        assertEquals(listOf(Direction.DEBIT, Direction.CREDIT, Direction.DEBIT), c.matched.map { it.parsed.direction })
        assertEquals(1, c.missed.size)
    }

    // ---- NIC Asia style: masked account, date-time, remarks to the end of the line, sign-off ----

    private val nicSample = "Your 001###12345 has been Credited by NPR 100,000.00 on 03/12/2026 18:42:12, Remarks: FPY:IBFT:1111111111:NARBNPKA:.\nNIC ASIA BANK"

    @Test fun nic_remarksRunToTheEndOfTheLine() {
        val p = ok(PatternBuilder.build("user_nic", "VM-NICASIA", nicSample, TeachMarks(
            amount = at(nicSample, "100,000.00"), direction = Direction.CREDIT, account = at(nicSample, "001###12345"),
            directionWord = at(nicSample, "Credited"),
        ), receivedAt = now))
        val debit = "Your 001###12345 has been Debited by NPR 10,000.00 on 30/11/2026 15:38:43, Remarks: CWDR/111111/4000XXXXXXXX1111.\nNIC ASIA BANK"
        val t = parse(p, "NICASIA", debit)!!
        assertEquals(Direction.DEBIT, t.direction)
        assertEquals(10_000_00L, t.amountMinor)
        assertEquals("2345", t.accountHint)
        assertEquals("CWDR/111111/4000XXXXXXXX1111", t.remarks)
        assertEquals(HintKind.ATM_WITHDRAWAL, t.hint?.kind)
        // A bundled pattern knows this sender, so the institution name matches the user's accounts.
        assertEquals("NIC Asia Bank", p.institution)
    }

    // ---- Nabil style: amount glued to "Rs.", month names, AM/PM, merchant after "at", sign-off ----

    private val nabilSample = "Rs.2,500.00 withdrawn from A/c ##4118 on 05-Dec-2026 10:15 AM at ATM KTM. Avl Bal Rs.12,000.00. -Nabil Bank"

    private fun nabil() = ok(PatternBuilder.build("user_nabil", "NABIL_ALERT", nabilSample, TeachMarks(
        amount = at(nabilSample, "2,500.00"), direction = Direction.DEBIT, account = at(nabilSample, "##4118"),
        balance = at(nabilSample, "12,000.00"),
    ), receivedAt = now))

    @Test fun nabil_otherMonthTimeAndPlace() {
        val p = nabil()
        assertEquals(Direction.DEBIT, p.fixedDirection)
        val t = parse(p, "NABIL_ALERT", "Rs.700 withdrawn from A/c ##4118 on 28-Nov-2026 07:40 PM at ATM PKR NEW ROAD. Avl Bal Rs.14,500.00. -Nabil Bank")!!
        assertEquals(700_00L, t.amountMinor)
        assertEquals(14_500_00L, t.balanceMinor)
        assertEquals("ATM PKR NEW ROAD", t.merchant)
        assertEquals("4118", t.accountHint)
    }

    @Test fun nabil_fixedDirectionKeepsTheWordLiteral() {
        // Without a marked direction word the word stays literal: a deposit is not read as money out.
        assertNull(parse(nabil(), "NABIL_ALERT", "Rs.10,000.00 deposited from A/c ##4118 on 01-Nov-2026 09:05 AM at ATM KTM. Avl Bal Rs.22,000.00. -Nabil Bank"))
    }

    @Test fun nabil_spaceAfterCurrencyIsTolerated() {
        assertNotNull(parse(nabil(), "NABIL_ALERT", "Rs. 300.00 withdrawn from A/c ##4118 on 02-Dec-2026 11:00 AM at ATM BKT. Avl Bal Rs. 11,700.00. -Nabil Bank"))
    }

    // ---- Global IME style: ISO date, "by" free text at the end ----

    @Test fun globalIme_byTextAtTheEnd() {
        val sample = "Your account 1234XXXX5678 is debited by NPR 3,000.00 on 2026-12-04 14:22:10 by eSewa load 9800000001"
        val p = ok(PatternBuilder.build("user_gibl", "GIBL_ALERT", sample, TeachMarks(
            amount = at(sample, "3,000.00"), direction = Direction.DEBIT, account = at(sample, "1234XXXX5678"),
            directionWord = at(sample, "debited"),
        ), receivedAt = now))
        val t = parse(p, "GIBL_ALERT", "Your account 1234XXXX5678 is credited by NPR 45,000.00 on 2026-11-30 09:00:01 by SALARY TRANSFER ABC PVT LTD")!!
        assertEquals(Direction.CREDIT, t.direction)
        assertEquals(45_000_00L, t.amountMinor)
        assertEquals("SALARY TRANSFER ABC PVT LTD", t.remarks)
    }

    // ---- free text before a marked balance: its digits are never read as the balance ----

    @Test fun remarksDigitsDoNotBecomeTheBalance() {
        val sample = "A/C XXXX9988 Dr. by NPR 1,000.00. Remarks: TOPUP 98000 Bal NPR 2,000.00"
        val p = ok(PatternBuilder.build("user_x", "SBL_ALERT", sample, TeachMarks(
            amount = at(sample, "1,000.00"), direction = Direction.DEBIT, account = at(sample, "XXXX9988"),
            balance = at(sample, "2,000.00"), directionWord = at(sample, "Dr"),
        ), receivedAt = now))
        val t = parse(p, "SBL_ALERT", "A/C XXXX9988 Cr. by NPR 5,000.00. Remarks: FROM RAM 12345 55 Bal NPR 7,000.00")!!
        assertEquals(Direction.CREDIT, t.direction)
        assertEquals(7_000_00L, t.balanceMinor)
        assertEquals("FROM RAM 12345 55", t.remarks)
        assertEquals(mapOf("dr" to Direction.DEBIT, "cr" to Direction.CREDIT), p.directionWords)
    }

    @Test fun cardPurchase_merchantAfterAtStopsBeforeTheDate() {
        val sample = "Your Card ending 4321 was used for NPR 450.00 at BHAT-BHATENI SUPERMARKET on 04/12/2026 19:10."
        val p = ok(PatternBuilder.build("user_card", "KUMARI_CARD", sample, TeachMarks(
            amount = at(sample, "450.00"), direction = Direction.DEBIT, account = at(sample, "4321"),
        ), receivedAt = now))
        val t = parse(p, "KUMARI_CARD", "Your Card ending 4321 was used for NPR 1,299.00 at DARAZ on 01/12/2026 08:05.")!!
        assertEquals(1_299_00L, t.amountMinor)
        assertEquals("DARAZ", t.merchant)
        assertEquals(Direction.DEBIT, t.direction)
    }

    // ---- what cannot be taught ----

    @Test fun phoneNumberSendersAreRefused() {
        val body = "Your A/C 0123 debited by NPR 500.00"
        val r = PatternBuilder.build("u", "+9779801234567", body, TeachMarks(at(body, "500.00"), Direction.DEBIT))
        assertEquals(TeachResult.Failed(TeachProblem.PHONE_SENDER), r)
    }

    @Test fun otpMessagesAreRefused() {
        val body = "Your OTP for NPR 500.00 payment is 445566"
        assertEquals(TeachResult.Failed(TeachProblem.NOISE), PatternBuilder.build("u", "NABIL", body, TeachMarks(at(body, "500.00"), Direction.DEBIT)))
    }

    @Test fun amountMustBeANumber() {
        val body = "Your A/C 0123 debited by NPR 500.00"
        assertEquals(TeachResult.Failed(TeachProblem.NOT_A_NUMBER), PatternBuilder.build("u", "NABIL", body, TeachMarks(at(body, "debited"), Direction.DEBIT)))
    }

    @Test fun overlappingMarksAreRefused() {
        val body = "Your A/C 0123 debited by NPR 500.00"
        assertEquals(TeachResult.Failed(TeachProblem.OVERLAP), PatternBuilder.build("u", "NABIL", body,
            TeachMarks(at(body, "500.00"), Direction.DEBIT, balance = at(body, "500"))))
        assertEquals(TeachResult.Failed(TeachProblem.OVERLAP), PatternBuilder.build("u", "NABIL", body,
            TeachMarks(200..210, Direction.DEBIT)))
    }

    @Test fun regexCharactersInTheTextAreEscaped() {
        val body = "[Alert] (A/C *1234) debited? NPR 75.00 + charges $0 | done"
        val p = ok(PatternBuilder.build("u", "HBL", body, TeachMarks(at(body, "75.00"), Direction.DEBIT), receivedAt = now))
        assertEquals(75_00L, parse(p, "HBL", body)!!.amountMinor)
    }

    // ---- sender ----

    @Test fun senderRegex_ignoresOperatorPrefixesButNotOtherSenders() {
        val r = PatternBuilder.senderRegex("AD-NABIL").toRegex(RegexOption.IGNORE_CASE)
        listOf("NABIL", "AD-NABIL", "VM-NABIL", "nabil").forEach { assertTrue(r.containsMatchIn(it), it) }
        listOf("NABILX", "XNABIL", "NABIL INVEST", "AD-NICASIA").forEach { assertFalse(r.containsMatchIn(it), it) }
        val s = PatternBuilder.senderRegex("NIC ASIA").toRegex(RegexOption.IGNORE_CASE)
        listOf("NIC ASIA", "NIC_ASIA", "NICASIA", "NIC-ASIA").forEach { assertTrue(s.containsMatchIn(it), it) }
        assertEquals("NMB_ALERT", PatternBuilder.senderCore("1234-NMB_ALERT"))
        assertEquals("SB-A", PatternBuilder.senderCore("SB-A"))
    }

    @Test fun institution_fromBundledPatternOrTidiedSender() {
        val bundled = PatternLoader.loadBundled().patterns
        assertEquals("Nabil Bank", PatternBuilder.institutionFor("AD-NABIL", bundled))
        assertEquals("MUKTINATH", PatternBuilder.institutionFor("MUKTINATH_ALERT", bundled))
    }

    // ---- tokens ----

    @Test fun tokens_splitAmountsFromCurrencyAndPunctuation() {
        val body = "Rs.1,500.00, A/c ##4118 0123XXXXXXX4567 debited. tax100"
        val toks = PatternBuilder.tokens(body)
        val numbers = toks.filter { it.kind == SmsToken.Kind.NUMBER }.map { it.text }
        assertEquals(listOf("1,500.00", "##4118", "0123XXXXXXX4567", "100"), numbers)
        assertTrue(toks.any { it.text == "debited" && it.kind == SmsToken.Kind.WORD })
        toks.forEach { assertEquals(it.text, body.substring(it.range)) }
    }

    @Test fun suggestDirectionWord_picksTheSafeWordNearTheAmount() {
        val body = nmbSample
        assertEquals(at(body, "debited"), PatternBuilder.suggestDirectionWord(body, Direction.DEBIT, at(body, "1,500.00")))
        assertNull(PatternBuilder.suggestDirectionWord(body, Direction.CREDIT, at(body, "1,500.00")))
        assertNull(PatternBuilder.suggestDirectionWord("Payment posted to your Credit Card NPR 500", Direction.CREDIT, null))
    }

    // ---- user patterns win over bundled ones ----

    @Test fun userPatternsComeFirstAndCanBeSwitchedOff() {
        val p = ok(PatternBuilder.build("user_nic2", "NICASIA", nicSample, TeachMarks(
            amount = at(nicSample, "100,000.00"), direction = Direction.CREDIT, directionWord = at(nicSample, "Credited"),
        ), receivedAt = now))
        val bundled = PatternLoader.loadBundled()
        val on = SmsParser(PatternLoader.userFirst(bundled, PatternFile(patterns = listOf(p))))
        assertEquals("user_nic2", on.parse("NICASIA", nicSample, now)?.patternId)
        val off = SmsParser(PatternLoader.userFirst(bundled, PatternFile(patterns = listOf(p.copy(enabled = false)))))
        assertEquals("nic_asia_account", off.parse("NICASIA", nicSample, now)?.patternId)
        assertEquals("nic_asia_account", SmsParser(PatternLoader.userFirst(bundled, null)).parse("NICASIA", nicSample, now)?.patternId)
    }

    @Test fun taughtPatternSurvivesJsonRoundTrip() {
        val p = nmb()
        val json = kotlinx.serialization.json.Json.encodeToString(PatternFile.serializer(), PatternFile(patterns = listOf(p)))
        val back = PatternLoader.parseFile(json).patterns.single()
        assertEquals(p, back)
        assertEquals(1_500_00L, parse(back, "NMB_INFO", nmbSample)?.amountMinor)
    }
}
