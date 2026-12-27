package app.khutru.core.sms

import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Tests named `real_*` use message formats taken from the public test suites of
 * github.com/sarim2000/pennywiseai-tracker (customer data already masked there).
 * Tests named `synthetic_*` use INVENTED messages: no real sample exists for those banks/wallets.
 */
class SmsParserTest {
    private val parser = SmsParser()
    private val kathmandu = ZoneId.of("Asia/Kathmandu")
    private fun at(y: Int, mo: Int, d: Int, h: Int = 12, mi: Int = 0, s: Int = 0) =
        ZonedDateTime.of(y, mo, d, h, mi, s, 0, kathmandu).toInstant().toEpochMilli()

    private val now = at(2026, 4, 17, 8, 0)

    @Test fun bundledPatternsAllCompile() {
        assertEquals(emptyList(), parser.invalidPatternIds)
    }

    @Test fun bundledPatternsAreHonestlyLabelled() {
        val all = PatternLoader.loadBundled().patterns
        assertTrue(all.all { !it.source.isNullOrBlank() })
        assertTrue(all.filter { it.verified }.all { it.source!!.contains("github.com") || it.source!!.contains("Real SMS format provided") })
        assertFalse(all.any { it.autoPost })
        assertTrue(all.size >= 20)
    }

    // ---- real (third party) samples ----

    @Test fun real_nabilWithdrawn() {
        val t = parser.parse(
            "NABIL_ALERT",
            "Dear Customer, Your 091##04118 has been withdrawn by NPR 20,008.00 on 17/04/2026 07:58:06, Remarks: MTXN0000517374-130\nDownload App: https://rebrand.ly/nBank",
            now,
        )!!
        assertEquals("Nabil Bank", t.institution)
        assertEquals(Direction.DEBIT, t.direction)
        assertEquals(2_000_800L, t.amountMinor)
        assertEquals("4118", t.accountHint)
        assertEquals("MTXN0000517374-130", t.ref)
        assertEquals(at(2026, 4, 17, 7, 58, 6), t.occurredAt)
        assertEquals("nabil_debit", t.patternId)
        assertEquals(0.95, t.confidence)
        assertFalse(t.autoPost)
    }

    @Test fun real_nepalBankCreditAndDebit() {
        val c = parser.parse("NBL_Alert", "Dear CUSTOMER_NAME,##001 credited NPR 5,000.00 15/06/2026 12:53:44,5345345/1233123", now)!!
        assertEquals(Direction.CREDIT, c.direction)
        assertEquals(500_000L, c.amountMinor)
        assertEquals("001", c.accountHint)
        assertEquals("5345345/1233123", c.ref)
        val d = parser.parse("NBL_Alert", "Dear CUSTOMER_NAME,##001 debited NPR 5,000.00 04/04/2026 12:12:12,42343244@4234234 43432@VISA", now)!!
        assertEquals(Direction.DEBIT, d.direction)
        assertEquals("42343244@4234234", d.ref)
    }

    @Test fun real_siddharthaVariants() {
        val qr = parser.parse("SBL_Alert", "Dear [NAME], AC ###XXXX1234, NPR 810.00 withdrawn on 05/12/2025 18:06:50 for QR Payment to FALCHA KHAJA GHAR - falcha", now)!!
        assertEquals(Direction.DEBIT, qr.direction)
        assertEquals(81_000L, qr.amountMinor)
        assertEquals("1234", qr.accountHint)
        assertEquals("FALCHA KHAJA GHAR - falcha", qr.merchant)
        val dep = parser.parse("SBL-Alert", "Dear [NAME], AC ###XXXX1234, NPR 120,000.00 deposited on 28/11/2025 20:13:59 for Fund Trf frm A/C PAYABLE IBF-FON:IBFT:1171853", now)!!
        assertEquals(Direction.CREDIT, dep.direction)
        assertEquals(12_000_000L, dep.amountMinor)
        assertEquals("Siddhartha Bank", dep.institution)
    }

    @Test fun real_everestDespiteOtpFooter() {
        val t = parser.parse(
            "EBL_ALERT",
            "Dear Customer, Your A/c ###439 is debited by NPR 4,000.00 For: CWDR/606308002664/202603040849. Never Share Password/OTP With Anyone",
            now,
        )!!
        assertEquals("Everest Bank", t.institution)
        assertEquals(Direction.DEBIT, t.direction)
        assertEquals(400_000L, t.amountMinor)
        assertEquals("439", t.accountHint)
        assertEquals("CWDR/606308002664/202603040849", t.merchant)
        val credit = parser.parse(
            "EVEREST",
            "Dear Customer, Your A/c 87654321 is credited by NPR 15,000.00 For: Salary Payment/Monthly Salary,UJJ SH. Never Share Password/OTP With Anyone",
            now,
        )!!
        assertEquals(Direction.CREDIT, credit.direction)
        assertEquals("Salary Payment/Monthly Salary,UJJ SH", credit.merchant)
    }

    @Test fun real_laxmiSunrise() {
        val t = parser.parse(
            "LAXMI_ALERT",
            "Dear Customer, Your #12344560 has been debited by NPR 720.00 on 05/09/25. Remarks:ESEWA LOAD/9763698550,127847587\n-Laxmi Sunrise",
            now,
        )!!
        assertEquals("Laxmi Sunrise Bank", t.institution)
        assertEquals(72_000L, t.amountMinor)
        assertEquals("4560", t.accountHint)
        assertEquals("ESEWA LOAD/9763698550,127847587", t.merchant)
        assertEquals(at(2025, 9, 5), t.occurredAt)
    }

    @Test fun real_nmbThreeFormats() {
        val w = parser.parse(
            "NMB_ALERT",
            "Enjoy the new features of eNMB App. Click here to learn more bit.ly/3qpteyE A/C 0#16 withdrawn NPR 700.00 on 24/05/2025 (FBS:D:FPQR:523396049).",
            now,
        )!!
        assertEquals(Direction.DEBIT, w.direction)
        assertEquals(70_000L, w.amountMinor)
        assertEquals("16", w.accountHint)
        assertEquals("FBS:D:FPQR:523396049", w.ref)
        val ft = parser.parse("NMB_ALERT", "Fund transfer of NPR 250.00 to A/C 01000000055 was successful on 19-Feb-2025 15:38:23 If you have not done this transfer please contact us immediately.", now)!!
        assertEquals(Direction.DEBIT, ft.direction)
        assertEquals(25_000L, ft.amountMinor)
        assertEquals(at(2025, 2, 19, 15, 38, 23), ft.occurredAt)
        val load = parser.parse("NMB_ALERT", "Your Esewa Wallet Load for 9850000007 of 300.00 is successful", now)!!
        assertEquals(30_000L, load.amountMinor)
        assertEquals(Direction.DEBIT, load.direction)
    }

    // ---- synthetic samples (invented) ----

    @Test fun synthetic_globalImeAccountFirstWithBalance() {
        val t = parser.parse("GIBL", "A/C XXXX1234 debited with NPR 1,500.00 on 12-Jan-2026. Avl Bal NPR 20,000.00", now)!!
        assertEquals("Global IME Bank", t.institution)
        assertEquals(Direction.DEBIT, t.direction)
        assertEquals(150_000L, t.amountMinor)
        assertEquals(2_000_000L, t.balanceMinor)
        assertEquals("1234", t.accountHint)
        assertEquals(at(2026, 1, 12), t.occurredAt)
        assertEquals(0.75, t.confidence)
    }

    @Test fun synthetic_nicAsiaAmountFirstWithRef() {
        val t = parser.parse("NICASIA", "NPR 3,25,000.50 credited to A/C XXXX9876 on 12-Jan-2026. Avl Bal NPR 4,00,000.00. Ref 998877", now)!!
        assertEquals("NIC Asia Bank", t.institution)
        assertEquals(Direction.CREDIT, t.direction)
        assertEquals(32_500_050L, t.amountMinor)
        assertEquals(40_000_000L, t.balanceMinor)
        assertEquals("9876", t.accountHint)
        assertEquals("998877", t.ref)
    }

    @Test fun synthetic_otherBanksMatchTheirOwnPattern() {
        val cases = listOf(
            Triple("HBL", "Your A/C XXXX1111 has been credited by NPR 500.00 on 10/01/2026", "himalayan"),
            Triple("SANIMA", "A/C XXXX2222 debited by NPR 75.00", "sanima"),
            Triple("KUMARI", "A/C XXXX3333 withdrawn by Rs. 2,000", "kumari"),
            Triple("PRABHU", "NPR 900.00 withdrawn from A/C XXXX4444", "prabhu"),
            Triple("NIBL", "NPR 100.00 debited from A/C XXXX5555", "nibl"),
        )
        for ((sender, body, id) in cases) {
            val t = assertNotNull(parser.parse(sender, body, now), body)
            assertEquals(id, t.patternId, body)
        }
    }

    @Test fun synthetic_walletNotifications() {
        val paid = parser.parseNotification("com.f1soft.esewa", "Payment Successful", "You have paid Rs. 500.00 to Foodmandu. Balance: Rs. 1,200.50", now)!!
        assertEquals("eSewa", paid.institution)
        assertEquals(PatternKind.WALLET, paid.kind)
        assertEquals(Direction.DEBIT, paid.direction)
        assertEquals(50_000L, paid.amountMinor)
        assertEquals("Foodmandu", paid.merchant)
        assertEquals(120_050L, paid.balanceMinor)

        val got = parser.parseNotification("com.khalti", null, "You received Rs. 1,000 from Ram Sharma.", now)!!
        assertEquals("Khalti", got.institution)
        assertEquals(Direction.CREDIT, got.direction)
        assertEquals(100_000L, got.amountMinor)
        assertEquals("Ram Sharma", got.merchant)

        // IME Pay merged into Khalti: an IME Pay-worded load in the Khalti app goes to the Khalti wallet.
        val load = parser.parseNotification("com.khalti", "Khalti", "Rs. 2,000 has been loaded to your IME Pay wallet.", now)!!
        assertEquals("Khalti", load.institution)
        assertEquals(Direction.CREDIT, load.direction)
        assertEquals(200_000L, load.amountMinor)
    }

    @Test fun esewaServicePaymentNotification() {
        val t = parser.parseNotification("com.f1soft.esewa", "Fonepay Payment",
            "Dear Customer,\nYour transaction of Rs. 576.0 for Fonepay Payment has been successfully completed.\nThank you.\neSewa.", now)!!
        assertEquals("esewa_service_payment", t.patternId)
        assertEquals(Direction.DEBIT, t.direction)
        assertEquals(57_600L, t.amountMinor)
        assertEquals("Fonepay Payment", t.merchant)
    }

    @Test fun walletSmsSenderAlsoMatches() {
        val t = parser.parse("eSewa", "You have paid Rs. 50 to Ncell.", now)!!
        assertEquals("eSewa", t.institution)
        assertEquals(5_000L, t.amountMinor)
    }

    @Test fun unknownPackageNotificationIsIgnored() {
        assertNull(parser.parseNotification("com.example.pay", null, "Rs. 100 paid to Shop", now))
    }

    @Test fun lookalikePackageNotificationIsIgnored() {
        // Whole-name match only: a look-alike app must not be treated as eSewa.
        assertNull(parser.parseNotification("com.f1soft.esewa.fake", "Payment Successful", "You have paid Rs. 500.00 to Foodmandu.", now))
        assertNull(parser.parseNotification("evil.com.f1soft.esewa", "Payment Successful", "You have paid Rs. 500.00 to Foodmandu.", now))
        // Package names are case-sensitive on Android; a differently-cased package is a different app.
        assertNull(parser.parseNotification("COM.F1SOFT.ESEWA", "Payment Successful", "You have paid Rs. 500.00 to Foodmandu.", now))
    }

    @Test fun phoneNumberSenderNeverMatchesBankPatternOrAutoPosts() {
        val t = parser.parse("+9779812345678", "Dear Customer, NPR 5,000.00 debited from A/C ##1234 at Everest Bank.", now)
        if (t != null) {
            assertNull(t.patternId)
            assertEquals(SmsParser.GENERIC_CONFIDENCE, t.confidence)
            assertEquals(false, t.autoPost)
        }
        assertEquals(true, SmsParser.isPhoneNumber("9812345678"))
        assertEquals(false, SmsParser.isPhoneNumber("NABIL_ALERT"))
    }

    // ---- generic fallback ----

    @Test fun generic_debitedFromAccount() {
        val t = parser.parse("SOMEBANK", "NPR 1,500.00 debited from A/C ##1234 on 12/01/2026. Bal: NPR 9,000.00 Ref: TXN123456", now)!!
        assertEquals("SOMEBANK", t.institution)
        assertEquals(Direction.DEBIT, t.direction)
        assertEquals(150_000L, t.amountMinor)
        assertEquals(900_000L, t.balanceMinor)
        assertEquals("1234", t.accountHint)
        assertEquals("TXN123456", t.ref)
        assertEquals(0.5, t.confidence)
        assertNull(t.patternId)
    }

    @Test fun generic_creditedWithRsAndLakhGrouping() {
        val t = parser.parse("XYZ", "Rs. 2,00,000 has been credited to your account.", now)!!
        assertEquals(Direction.CREDIT, t.direction)
        assertEquals(20_000_000L, t.amountMinor)
    }

    @Test fun generic_wordsWithdrawnDepositedTransferred() {
        assertEquals(Direction.DEBIT, parser.parse("X", "Rs 100 withdrawn at ATM", now)!!.direction)
        assertEquals(Direction.CREDIT, parser.parse("X", "Rs 100 deposited in your account", now)!!.direction)
        assertEquals(Direction.DEBIT, parser.parse("X", "Rs 100 transferred to Ram", now)!!.direction)
        assertEquals(Direction.CREDIT, parser.parse("X", "Rs 100 transferred from Hari to you", now)!!.direction)
    }

    @Test fun generic_prefixesAndDecimals() {
        assertEquals(12_345L, parser.parse("X", "NRs.123.45 debited", now)!!.amountMinor)
        assertEquals(99_900L, parser.parse("X", "Your a/c is credited by Rs.999", now)!!.amountMinor)
    }

    @Test fun generic_balanceIsNotTakenAsAmount() {
        val t = parser.parse("X", "Avl Bal NPR 50,000.00. NPR 200.00 debited from A/C 1234", now)!!
        assertEquals(20_000L, t.amountMinor)
        assertEquals(5_000_000L, t.balanceMinor)
    }

    @Test fun generic_knownSenderButUnmatchedBodyKeepsInstitution() {
        val t = parser.parse("SBL_Alert", "Dear Customer, NPR 100.00 withdrawn", now)!!
        assertEquals("Siddhartha Bank", t.institution)
        assertEquals(10_000L, t.amountMinor)
        assertNull(t.patternId)
    }

    @Test fun ignoresOtpAndPromotions() {
        val noise = listOf(
            "Your OTP is 123456. Valid for 5 minutes",
            "123456 is your one-time password. NPR 100 debited if not you",
            "Use verification code 998877 to pay Rs. 500",
            "Special offer! Get 20% off. Rs. 500 credited cashback",
            "Dashain offer: pay Rs. 1,000 and win",
            "Enjoy 15% OFF on dining. Rs 200 debited",
        )
        for (n in noise) {
            assertNull(parser.parse("NABIL_ALERT", n, now), n)
            assertNull(parser.parse("RANDOM", n, now), n)
        }
        assertNull(parser.parseNotification("com.khalti", "OTP", "Your OTP is 1234, Rs. 50 paid", now))
    }

    @Test fun ignoresNonTransactionsAndFailures() {
        assertNull(parser.parse("X", "Your balance is Rs. 5,000", now))
        assertNull(parser.parse("X", "Hello, how are you?", now))
        assertNull(parser.parse("X", "Rs. 500 debit failed due to insufficient balance", now))
        assertNull(parser.parse("X", "debited from your account", now))
    }

    // ---- loader ----

    @Test fun overrideReplacesByIdAndCanDisable() {
        val override = """{"version":1,"patterns":[
          {"id":"nabil_debit","institution":"Nabil Custom","senderRegex":"nabil","bodyRegex":"(?<direction>debited) (?<amount>[0-9,.]+)","autoPost":true},
          {"id":"mine","institution":"MyCoop","senderRegex":"coop","fixedDirection":"CREDIT","bodyRegex":"got (?<amount>[0-9,.]+)"},
          {"id":"khalti_txn","institution":"Khalti","bodyRegex":"x","enabled":false}
        ],"disabledIds":["esewa_txn"]}"""
        val merged = PatternLoader.load(override)
        val ids = merged.map { it.id }
        assertTrue("mine" in ids)
        assertFalse("khalti_txn" in ids)
        assertFalse("esewa_txn" in ids)
        assertEquals("Nabil Custom", merged.first { it.id == "nabil_debit" }.institution)
        val bundledIds = PatternLoader.loadBundled().patterns.map { it.id }
        assertEquals(bundledIds.indexOf("nabil_debit"), ids.indexOf("nabil_debit")) // override keeps its slot

        val p = SmsParser(merged)
        val t = p.parse("NABIL_ALERT", "debited 1,000.00", now)!!
        assertEquals("Nabil Custom", t.institution)
        assertTrue(t.autoPost)
        assertEquals(5_000L, p.parse("MYCOOP", "got 50", now)!!.amountMinor)
        assertEquals(Direction.CREDIT, p.parse("MYCOOP", "got 50", now)!!.direction)
    }

    @Test fun rejectsNewerVersionAndSkipsBadRegex() {
        assertFailsWithIllegal { PatternLoader.parseFile("""{"version":99,"patterns":[]}""") }
        val bad = SmsPattern(id = "bad", institution = "B", senderRegex = "b", bodyRegex = "(unclosed")
        val p = SmsParser(listOf(bad))
        assertEquals(listOf("bad"), p.invalidPatternIds)
    }

    @Test fun customDirectionWordsAreUsed() {
        val pat = SmsPattern(
            id = "ne", institution = "NepBank", senderRegex = "nep",
            bodyRegex = "(?<direction>kharcha|aamdani) (?<amount>[0-9,.]+)",
            directionWords = mapOf("kharcha" to Direction.DEBIT, "aamdani" to Direction.CREDIT),
        )
        val p = SmsParser(listOf(pat))
        assertEquals(Direction.CREDIT, p.parse("NEP", "aamdani 10", now)!!.direction)
        assertEquals(Direction.DEBIT, p.parse("NEP", "kharcha 10", now)!!.direction)
    }

    @Test fun dotLocaleAmounts() {
        assertEquals(150_050L, AmountParser.parseMinor("1.500,50", AmountLocale.DOT))
    }

    // ---- amount parser ----

    @Test fun amountParsing() {
        assertEquals(15_000_050L, AmountParser.parseMinor("1,50,000.50"))
        assertEquals(150_000_050L, AmountParser.parseMinor("1,500,000.50"))
        assertEquals(200_000L, AmountParser.parseMinor("Rs. 2,000"))
        assertEquals(150_000L, AmountParser.parseMinor("NPR 1,500.00"))
        assertEquals(150_000L, AmountParser.parseMinor("NPR1500."))
        assertEquals(5L, AmountParser.parseMinor("0.05"))
        assertEquals(1_000L, AmountParser.parseMinor("10.0"))
        assertNull(AmountParser.parseMinor("0"))
        assertNull(AmountParser.parseMinor("abc"))
        assertNull(AmountParser.parseMinor(""))
    }

    @Test fun accountTail() {
        assertEquals("4118", SmsParser.accountTail("091##04118"))
        assertEquals("1234", SmsParser.accountTail("XXXX1234"))
        assertEquals("439", SmsParser.accountTail("###439"))
        assertNull(SmsParser.accountTail("XXXX"))
    }

    // ---- dates ----

    @Test fun dateParsing() {
        assertEquals(at(2026, 4, 17, 7, 58, 6), DateParser.parse("17/04/2026 07:58:06", now))
        assertEquals(at(2025, 9, 5), DateParser.parse("05/09/25", now))
        assertEquals(now, DateParser.parse("17/04/2026", now), "same day keeps receive time")
        assertNull(DateParser.parse("garbage", now))
        assertNull(DateParser.parse("17/04/2030", now), "far future rejected")
    }

    private fun assertFailsWithIllegal(block: () -> Unit) {
        val e = runCatching(block).exceptionOrNull()
        assertTrue(e is IllegalArgumentException, "expected IllegalArgumentException but got $e")
    }
}
