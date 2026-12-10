package app.khutru.ui.i18n

/**
 * The app's language. English is written in the code as it shows; in Nepali, [t] looks each phrase up in the area
 * word lists (NeCommon, NeHome …), and a phrase not in them yet shows in English. Set from the Appearance setting
 * (DisplaySettings.nepaliLanguage) by MainActivity, which rebuilds the screen when it changes.
 */
object Lang {
    @Volatile var nepali: Boolean = false
    /** Devanagari digits on: numbers put into phrases ({0} = 4) are written ४. */
    @Volatile var devanagari: Boolean = false
}

/** A value for a {n} slot: whole numbers in the app's digits; text (already formatted money, dates) as it is. */
private fun slot(a: Any?): String = when (a) {
    is Int, is Long, is Short -> a.toString().let { if (Lang.devanagari) app.khutru.core.calendar.Devanagari.toDevanagariDigits(it) else it }
    else -> a.toString()
}

/** Every area's list in one map, built once on first use in Nepali. */
private val ne: Map<String, String> by lazy {
    NeCommon + NeHome + NeTxn + NeReports + NeSettings + NeFamily + NeMoney + NeOther + NeAgreed
}

/**
 * One word for each idea across the app, where the area lists chose differently (applied last, so it wins), and the
 * meanings of words used in more than one sense (see [tOf]).
 */
private val NeAgreed: Map<String, String> = mapOf(
    "Category" to "श्रेणी",
    "No category" to "श्रेणी छैन",
    "Uncategorised" to "श्रेणी नभएको",
    "Title" to "शीर्षक",
    "Transfer" to "स्थानान्तरण",
    "Entries" to "कारोबारहरू",
    "{0} entry" to "{0} कारोबार",
    "{0} entries" to "{0} कारोबार",
    "Clear" to "खाली गर्नुहोस्",
    "More" to "थप",
    "Export" to "निर्यात",
    "Paid" to "तिरियो",
    "Received" to "पाइयो",
    "Saved" to "सेभ भयो",
    "Saved · money" to "बचत",
    "Saved · quick entries" to "सेभ गरिएका",
    "Not set" to "तोकिएको छैन",
    "Spent by: not set" to "खर्च गर्ने: तोकिएको छैन",
    "Bank SMS to review" to "जाँच्न बाँकी बैंक SMS",
    "Where it went" to "पैसा कहाँ गयो",
    "{0} used" to "{0} खर्च भयो",
    "Adjustment" to "मिलान",
    "Show fewer" to "कम देखाउनुहोस्",
    "Note (optional)" to "टिप्पणी (ऐच्छिक)",
    "Skipped" to "छोडियो",
    "Opening balance" to "सुरुको मौज्दात",
    "Locked" to "रोकिएको",
    "Paid from" to "तिरेको खाता",
    "Repayment" to "किस्ता तिराइ",
    "EMI: {0}" to "किस्ता (EMI): {0}",
    "Tags" to "ट्यागहरू",
    "Person" to "मान्छे",
    "Add people first: More → People." to "पहिले मान्छे थप्नुहोस्: थप → मान्छेहरू।",
    "In {0}" to "आम्दानी {0}",
    "In {0} · place" to "{0} मा",
    "No" to "होइन",
    "Note" to "टिप्पणी",
    "Rename" to "नाम बदल्नुहोस्",
    "Quick entries" to "छिटो कारोबार",
    "Year in review" to "वर्षको सारांश",
    "Share {0}" to "{0} सेयर गर्नुहोस्",
    "Add person" to "मान्छे थप्नुहोस्",
    "Archived" to "सङ्ग्रहित",
)

/** [en] in the app's language. Write the English exactly as it shows: it is also the key. */
fun t(en: String): String = if (!Lang.nepali) en else ne[en] ?: en

/**
 * A phrase with values in it: [en] holds {0}, {1} … where [args] go ("Spent in {0}"), so the Nepali can put them in
 * its own order ("{0} मा खर्च").
 */
fun t(en: String, vararg args: Any?): String {
    var s = t(en)
    args.forEachIndexed { i, a -> s = s.replace("{$i}", slot(a)) }
    return s
}

/**
 * For an English word with more than one meaning ("Saved": an entry saved, money saved, saved quick entries): [key]
 * names the meaning for the Nepali list ("Saved · money"), [en] is what English shows.
 */
fun tOf(key: String, en: String): String = if (!Lang.nepali) en else ne[key] ?: ne[en] ?: en

/** [tOf] with values for {0}, {1} … */
fun tOf(key: String, en: String, vararg args: Any?): String {
    var s = tOf(key, en)
    args.forEachIndexed { i, a -> s = s.replace("{$i}", slot(a)) }
    return s
}

/** "1 entry" / "3 entries" in the app's language: [one] and [many] are the English forms, with {0} for the count. */
fun tCount(n: Int, one: String, many: String, count: String = slot(n)): String = t(if (n == 1) one else many, count)
