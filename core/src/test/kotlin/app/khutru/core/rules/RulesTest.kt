package app.khutru.core.rules

import app.khutru.core.sms.Direction
import app.khutru.core.sms.PatternKind
import app.khutru.core.sms.SmsParser
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RuleEngineTest {
    private val cand = Candidate(
        amountMinor = 52_000, direction = Direction.DEBIT, title = "Foodmandu order", merchant = "Foodmandu",
        rawText = "paid Rs 520 to Foodmandu", sender = "eSewa", institution = "eSewa", accountId = "acc1",
    )

    private fun rule(id: String, priority: Int = 100, c: Conditions, a: Actions, match: MatchMode = MatchMode.ALL, enabled: Boolean = true) =
        Rule(id, priority, enabled, match, c, a)

    @Test fun textContainsIsCaseInsensitiveAndSetsActions() {
        val r = RuleEngine.apply(cand, listOf(
            rule("food", c = Conditions(textContains = "FOODMANDU"), a = Actions(setCategory = "cat-food", setPayee = "Foodmandu", addTags = listOf("delivery"))),
        ))
        assertEquals("cat-food", r.categoryId)
        assertEquals("Foodmandu", r.payee)
        assertEquals(setOf("delivery"), r.tags)
        assertEquals(listOf("food"), r.appliedRuleIds)
        assertFalse(r.ignore)
    }

    @Test fun firstMatchWinsPerFieldByPriority() {
        val rules = listOf(
            rule("low", priority = 50, c = Conditions(textContains = "food"), a = Actions(setCategory = "cat-low", setTitle = "T-low")),
            rule("high", priority = 10, c = Conditions(textContains = "food"), a = Actions(setCategory = "cat-high", setPayee = "P-high", addTags = listOf("a"))),
            rule("tags", priority = 20, c = Conditions(textContains = "food"), a = Actions(addTags = listOf("a", "b"))),
        )
        val r = RuleEngine.apply(cand, rules)
        assertEquals("cat-high", r.categoryId)
        assertEquals("P-high", r.payee)
        assertEquals("T-low", r.title)
        assertEquals(setOf("a", "b"), r.tags)
        assertEquals(listOf("high", "tags", "low"), r.appliedRuleIds)
    }

    @Test fun fullyShadowedRuleIsNotListedAsApplied() {
        val rules = listOf(
            rule("a", priority = 1, c = Conditions(textContains = "food"), a = Actions(setCategory = "x")),
            rule("b", priority = 2, c = Conditions(textContains = "food"), a = Actions(setCategory = "y")),
        )
        assertEquals(listOf("a"), RuleEngine.apply(cand, rules).appliedRuleIds)
    }

    @Test fun disabledRulesAndNoConditionRulesNeverApply() {
        val r = RuleEngine.apply(cand, listOf(
            rule("off", c = Conditions(textContains = "food"), a = Actions(setCategory = "x"), enabled = false),
            rule("empty", c = Conditions(), a = Actions(setCategory = "y")),
        ))
        assertNull(r.categoryId)
        assertEquals(emptyList(), r.appliedRuleIds)
    }

    @Test fun allVersusAny() {
        val conds = Conditions(textContains = "foodmandu", institution = "khalti")
        val all = rule("all", c = conds, a = Actions(setCategory = "x"))
        val any = rule("any", c = conds, a = Actions(setCategory = "x"), match = MatchMode.ANY)
        assertFalse(RuleEngine.matches(cand, all))
        assertTrue(RuleEngine.matches(cand, any))
    }

    @Test fun amountDirectionAccountSenderInstitutionConditions() {
        val c = Conditions(amountMin = 50_000, amountMax = 52_000, direction = Direction.DEBIT, accountId = "acc1", sender = "ESEWA", institution = "esewa")
        assertTrue(RuleEngine.matches(cand, rule("r", c = c, a = Actions())))
        assertFalse(RuleEngine.matches(cand, rule("r", c = c.copy(amountMin = 52_001), a = Actions())))
        assertFalse(RuleEngine.matches(cand, rule("r", c = c.copy(amountMax = 51_999), a = Actions())))
        assertFalse(RuleEngine.matches(cand, rule("r", c = c.copy(direction = Direction.CREDIT), a = Actions())))
        assertFalse(RuleEngine.matches(cand, rule("r", c = c.copy(accountId = "other"), a = Actions())))
    }

    @Test fun regexConditionAndInvalidRegexIsFalse() {
        assertTrue(RuleEngine.matches(cand, rule("r", c = Conditions(textRegex = "paid\\s+rs\\s*\\d+"), a = Actions())))
        assertFalse(RuleEngine.matches(cand, rule("r", c = Conditions(textRegex = "(unclosed"), a = Actions())))
    }

    @Test fun transferIgnoreAutoPostAndAccountActions() {
        val r = RuleEngine.apply(cand, listOf(
            rule("t", priority = 1, c = Conditions(textContains = "food"), a = Actions(markTransferTo = "acc2", setAccount = "acc9", ignore = true, autoPost = true)),
        ))
        assertEquals("acc2", r.transferToAccountId)
        assertEquals("acc9", r.accountId)
        assertTrue(r.ignore)
        assertEquals(true, r.autoPost)
    }

    @Test fun rulesRoundTripThroughJson() {
        val rules = listOf(rule("j", priority = 3, c = Conditions(textContains = "x", direction = Direction.CREDIT), a = Actions(setCategory = "c", addTags = listOf("t"))))
        val json = Json.encodeToString(kotlinx.serialization.builtins.ListSerializer(Rule.serializer()), rules)
        assertEquals(rules, Json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(Rule.serializer()), json))
    }

    @Test fun parsedTxnConvertsToCandidate() {
        val parsed = SmsParser().parse("NABIL_ALERT", "Dear Customer, Your 091##04118 has been withdrawn by NPR 20,008.00 on 17/04/2026 07:58:06, Remarks: MTXN1", 1_776_000_000_000L)!!
        val c = parsed.toCandidate("NABIL_ALERT", "raw")
        assertEquals(2_000_800L, c.amountMinor)
        assertEquals("Nabil Bank", c.institution)
        val r = RuleEngine.apply(c, listOf(rule("n", c = Conditions(institution = "nabil bank", direction = Direction.DEBIT), a = Actions(setCategory = "cash"))))
        assertEquals("cash", r.categoryId)
    }
}

class CategoryLearnerTest {
    @Test fun normalizeLowercasesAndStripsDigitsAndRefs() {
        assertEquals("mobile recharge ncell", CategoryLearner.normalize("9843368/Mobile Recharge,Ncell"))
        assertEquals("foodmandu order", CategoryLearner.normalize("FOODMANDU Order #12345"))
        assertEquals("remarks esewa load", CategoryLearner.normalize("Remarks: ESEWA LOAD MTXN0000517374-130"))
        assertEquals("", CategoryLearner.normalize("123 456"))
    }

    @Test fun pluralAndSingularMatch() {
        val l = CategoryLearner(listOf("Egg" to "groceries", "Tomatoes" to "veg", "Batteries" to "home"))
        assertEquals("groceries", l.suggest("Eggs")!!.categoryId)
        assertEquals(CategorySuggestion.Basis.EXACT, l.suggest("eggs")!!.basis)
        assertEquals("veg", l.suggest("tomato")!!.categoryId)
        assertEquals("home", l.suggest("battery")!!.categoryId)
        assertEquals("bus", CategoryLearner.singular("bus"))
        assertEquals("glass", CategoryLearner.singular("glass"))
        assertEquals("groceries", l.suggest("Eggs dozen")!!.takeIf { it.confidence >= 0.5 }?.categoryId)
    }

    @Test fun exactMatchSuggestsLearnedCategory() {
        val l = CategoryLearner(listOf("Foodmandu order 123" to "food", "Foodmandu Order 987" to "food"))
        val s = l.suggest("FOODMANDU order 555")!!
        assertEquals("food", s.categoryId)
        assertEquals(CategorySuggestion.Basis.EXACT, s.basis)
        assertTrue(s.confidence >= 0.7)
    }

    @Test fun exactConfidenceGrowsWithEvidenceAndDropsOnConflict() {
        val one = CategoryLearner(listOf("daraz" to "shopping")).suggest("daraz")!!
        val three = CategoryLearner(List(3) { "daraz" to "shopping" }).suggest("daraz")!!
        val mixed = CategoryLearner(listOf("daraz" to "shopping", "daraz" to "shopping", "daraz" to "gifts")).suggest("daraz")!!
        assertTrue(three.confidence > one.confidence)
        assertTrue(mixed.confidence < three.confidence)
        assertEquals("shopping", mixed.categoryId)
        assertEquals(1.0, three.confidence, 1e-9)
    }

    @Test fun tokenMatchWhenNoExactAndAlwaysBelowExact() {
        val l = CategoryLearner(listOf("Bhat Bhateni Supermarket" to "groceries", "Ncell Recharge" to "phone"))
        val s = l.suggest("Bhat Bhateni Koteshwor 77")!!
        assertEquals("groceries", s.categoryId)
        assertEquals(CategorySuggestion.Basis.TOKEN, s.basis)
        assertTrue(s.confidence < 0.7)
        assertTrue(s.confidence <= 0.6)
    }

    @Test fun noOverlapOrEmptyReturnsNull() {
        val l = CategoryLearner(listOf("Foodmandu" to "food"))
        assertNull(l.suggest("Pharmacy"))
        assertNull(l.suggest("12345"))
        assertNull(CategoryLearner().suggest("anything"))
    }

    @Test fun stopWordsAloneDoNotMatch() {
        val l = CategoryLearner(listOf("Fund Trf to A/C" to "transfers"))
        assertNull(l.suggest("Payment to someone"))
    }

    @Test fun tokenMatchPrefersMajorityCategory() {
        val l = CategoryLearner(listOf("Bhatbhateni Mart" to "groceries", "Bhatbhateni Mart Baneshwor" to "groceries", "Bhatbhateni Gift" to "gifts"))
        assertEquals("groceries", l.suggest("Bhatbhateni Koteshwor")!!.categoryId)
    }

    @Test fun learnAddsEvidenceIncrementally() {
        val l = CategoryLearner()
        assertNull(l.suggest("Pathao ride"))
        l.learn("Pathao ride 42", "transport")
        assertEquals("transport", l.suggest("PATHAO RIDE")!!.categoryId)
    }
}

class TxnMatcherTest {
    private val t0 = 1_800_000_000_000L
    private val min = 60_000L
    private val matcher = TxnMatcher()

    private fun e(
        id: String, dir: Direction, at: Long = t0, amount: Long = 500_000, account: String? = null,
        inst: String? = null, kind: app.khutru.core.sms.PatternKind? = null, ref: String? = null,
    ) = MatchEntry(id, amount, dir, at, account, inst, kind, ref)

    @Test fun duplicateSameAmountInstitutionWithinWindow() {
        val s = matcher.suggest(e("new", Direction.DEBIT, inst = "Nabil Bank"), listOf(e("old", Direction.DEBIT, at = t0 - 3 * min, inst = "nabil bank")))
        assertEquals(1, s.size)
        assertEquals(SuggestionType.DUPLICATE, s[0].type)
        assertEquals("old", s[0].toId)
        assertTrue(s[0].score in 0.6..0.9)
        assertFalse(s[0].autoMerge)
    }

    @Test fun duplicateOutsideWindowOrDifferentAmountOrDirectionIsNotSuggested() {
        val c = e("new", Direction.DEBIT, inst = "Nabil Bank")
        assertEquals(0, matcher.suggest(c, listOf(e("o", Direction.DEBIT, at = t0 - 11 * min, inst = "Nabil Bank"))).size)
        assertEquals(0, matcher.suggest(c, listOf(e("o", Direction.DEBIT, amount = 500_001, inst = "Nabil Bank"))).size)
        assertEquals(0, matcher.suggest(c, listOf(e("o", Direction.CREDIT, inst = "Nabil Bank"))).size)
        assertEquals(0, matcher.suggest(c, listOf(e("o", Direction.DEBIT, inst = "Other Bank"))).size)
        assertEquals(0, matcher.suggest(c, listOf(e("new", Direction.DEBIT, inst = "Nabil Bank"))).size)
    }

    @Test fun windowBoundaryIsInclusive() {
        val c = e("new", Direction.DEBIT, inst = "X")
        assertEquals(1, matcher.suggest(c, listOf(e("o", Direction.DEBIT, at = t0 - 10 * min, inst = "X"))).size)
    }

    @Test fun sameRefIsDuplicateRegardlessOfTimeAndAutoMerges() {
        val s = matcher.suggest(
            e("new", Direction.DEBIT, ref = "MTXN1", inst = "A"),
            listOf(e("old", Direction.DEBIT, at = t0 - 3 * 60 * min, ref = "mtxn1", inst = "B")),
        )
        assertEquals(1, s.size)
        assertEquals(SuggestionType.DUPLICATE, s[0].type)
        assertTrue(s[0].autoMerge)
    }

    @Test fun sameAccountExactTimeReachesThreshold() {
        val s = matcher.suggest(e("n", Direction.DEBIT, account = "a1"), listOf(e("o", Direction.DEBIT, account = "a1")))
        assertTrue(s[0].autoMerge)
        val loose = TxnMatcher(autoMergeThreshold = 1.1)
        assertFalse(loose.suggest(e("n", Direction.DEBIT, account = "a1"), listOf(e("o", Direction.DEBIT, account = "a1")))[0].autoMerge)
    }

    @Test fun bankDebitPlusWalletCreditProposesTransfer() {
        val bank = e("bank", Direction.DEBIT, inst = "Nabil Bank", kind = app.khutru.core.sms.PatternKind.BANK)
        val wallet = e("wallet", Direction.CREDIT, at = t0 + 2 * min, inst = "eSewa", kind = app.khutru.core.sms.PatternKind.WALLET)
        val s = matcher.suggest(wallet, listOf(bank))
        assertEquals(1, s.size)
        assertEquals(SuggestionType.TRANSFER, s[0].type)
        assertEquals("bank", s[0].fromId)
        assertEquals("wallet", s[0].toId)
        assertTrue(s[0].score > 0.75)
        assertFalse(s[0].autoMerge)
    }

    @Test fun transferFromCandidateSideIsSymmetric() {
        val bank = e("bank", Direction.DEBIT, inst = "Nabil Bank", kind = app.khutru.core.sms.PatternKind.BANK)
        val wallet = e("wallet", Direction.CREDIT, inst = "eSewa", kind = app.khutru.core.sms.PatternKind.WALLET)
        val s = matcher.suggest(bank, listOf(wallet))
        assertEquals("bank", s[0].fromId)
        assertEquals("wallet", s[0].toId)
    }

    @Test fun bankToBankScoresLowerThanBankToWallet() {
        val debit = e("d", Direction.DEBIT, inst = "Nabil Bank", kind = PatternKind.BANK)
        val toWallet = matcher.suggest(debit, listOf(e("w", Direction.CREDIT, inst = "eSewa", kind = PatternKind.WALLET)))[0]
        val toBank = matcher.suggest(debit, listOf(e("b", Direction.CREDIT, inst = "NIC Asia", kind = PatternKind.BANK)))[0]
        assertEquals(SuggestionType.TRANSFER, toBank.type)
        assertTrue(toBank.score < toWallet.score)
        assertFalse(toBank.autoMerge)
    }

    @Test fun noTransferWithinSameAccountOrUnknownAccountsOrOutsideWindow() {
        val d = e("d", Direction.DEBIT, inst = "Nabil Bank", account = "a1")
        assertEquals(0, matcher.suggest(d, listOf(e("c", Direction.CREDIT, inst = "nabil bank", account = "a1"))).size)
        assertEquals(0, matcher.suggest(e("d", Direction.DEBIT), listOf(e("c", Direction.CREDIT))).size)
        assertEquals(0, matcher.suggest(d, listOf(e("c", Direction.CREDIT, at = t0 + 11 * min, inst = "eSewa"))).size)
    }

    @Test fun transferByDistinctAccountIdsAndResultsSortedByScore() {
        val d = e("d", Direction.DEBIT, account = "a1")
        val far = e("far", Direction.CREDIT, at = t0 + 9 * min, account = "a2")
        val near = e("near", Direction.CREDIT, at = t0 + 1 * min, account = "a3")
        val s = matcher.suggest(d, listOf(far, near))
        assertEquals(listOf("near", "far"), s.map { it.toId })
    }

    @Test fun parsedTxnsFeedTheMatcher() {
        val parser = SmsParser()
        val received = 1_776_000_000_000L
        val sms = parser.parse("NABIL_ALERT", "Dear Customer, Your 091##04118 has been withdrawn by NPR 300.00 on 17/04/2026 07:58:06, Remarks: MTXN9", received)!!
        val note = parser.parseNotification("com.f1soft.esewa", null, "Rs. 300.00 has been loaded to your eSewa wallet", sms.occurredAt + 30_000)!!
        val s = matcher.suggest(note.toMatchEntry("n"), listOf(sms.toMatchEntry("s")))
        assertEquals(SuggestionType.TRANSFER, s[0].type)
        assertEquals("s", s[0].fromId)
        assertEquals("n", s[0].toId)
    }
}
