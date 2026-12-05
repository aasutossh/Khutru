package app.khutru.ui.i18n

/**
 * The app's language. English is written in the code as it shows; in Nepali, [t] looks each phrase up in the area
 * word lists (NeCommon, NeHome …), and a phrase not in them yet shows in English. Set from the Appearance setting
 * (DisplaySettings.nepaliLanguage) by MainActivity, which rebuilds the screen when it changes.
 */
object Lang {
    @Volatile var nepali: Boolean = false
}

/** Every area's list in one map, built once on first use in Nepali. */
private val ne: Map<String, String> by lazy {
    NeCommon + NeHome + NeTxn + NeReports + NeSettings + NeMoney + NeOther
}

/** [en] in the app's language. Write the English exactly as it shows: it is also the key. */
fun t(en: String): String = if (!Lang.nepali) en else ne[en] ?: en

/**
 * A phrase with values in it: [en] holds {0}, {1} … where [args] go ("Spent in {0}"), so the Nepali can put them in
 * its own order ("{0} मा खर्च").
 */
fun t(en: String, vararg args: Any?): String {
    var s = t(en)
    args.forEachIndexed { i, a -> s = s.replace("{$i}", a.toString()) }
    return s
}

/** "1 entry" / "3 entries" in the app's language: [one] and [many] are the English forms, with {0} for the count. */
fun tCount(n: Int, one: String, many: String, count: String = n.toString()): String = t(if (n == 1) one else many, count)
