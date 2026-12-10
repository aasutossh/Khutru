package app.khutru.settings

import androidx.compose.runtime.staticCompositionLocalOf
import app.khutru.ui.i18n.t

/**
 * Parts of the app a household can switch off (More → Features). Off means hidden everywhere: menus, Home, the
 * entry editor and Reports. Data already recorded is kept and comes back when switched on again.
 * [titleEn]/[descriptionEn] are the English (and the translation keys); [title]/[description] are in the app's language.
 */
enum class Feature(val titleEn: String, val descriptionEn: String) {
    SALARY("Salary, SSF & CIT", "Payday with fund contributions and income tax; SSF and CIT accounts"),
    LOANS("Loans", "Bank loans and EMIs, money lent to or borrowed from people"),
    BUDGETS("Budgets", "Monthly, yearly and festival spending limits"),
    GOALS("Savings goals", "Save toward a bike, a trip or Dashain"),
    OWED("Paid for others", "Pay for friends and family and track what they owe you"),
    RECURRING("Bills & subscriptions", "Rent, bills and subscriptions shown when due"),
    FORECAST("Forecast", "Money left after upcoming bills, EMIs and salary"),
    SPENT_BY("Spent by", "Mark which family member spent each expense"),
    TAGS("Tags", "Trips, events and projects across categories"),
    RECEIPTS("Receipt photos", "Scan and keep a photo of the bill"),
    CHARGES("Bank charges", "Split transfer and ATM charges off payments"),
    QUICK("Quick entries", "Chips for things you add often"),
    SMS("Bank SMS and wallet alerts", "Read bank SMS and eSewa/Khalti notifications into the inbox");

    val title: String get() = t(titleEn)
    val description: String get() = t(descriptionEn)
}

/** Which features are on. Everything is on unless switched off. */
data class Features(val off: Set<Feature> = emptySet()) {
    operator fun get(f: Feature): Boolean = f !in off
}

val LocalFeatures = staticCompositionLocalOf { Features() }
