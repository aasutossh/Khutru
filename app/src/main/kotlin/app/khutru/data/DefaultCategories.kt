package app.khutru.data

import app.khutru.data.db.CategoryType

/** Starter categories for Nepali households. Icons are keys into ui/components/Icons.kt. */
data class CategorySeed(val name: String, val icon: String, val color: Long, val children: List<String> = emptyList())

/**
 * Seeded once, on a new install with no categories (see CategoryRepository.seedDefaultsIfNeeded); existing users keep
 * their own tree. Code that finds a category by name uses the constants below, which every tree has had.
 *
 * Savings groups (sahakari, dhukuti), SSF/CIT and loan EMIs are transfers to an account, not expenses, so they have
 * no category here: only loan interest is spending.
 */
object DefaultCategories {
    const val FEES = "Fees & Charges"
    const val SALARY = "Salary"
    /** Child of [SALARY]; bonuses fall back to [SALARY] where it is missing (trees from before it existed). */
    const val BONUS = "Bonus"
    /** Tax withheld on salary; falls back to [TAXES], which older trees had under Fees & Charges. */
    const val INCOME_TAX = "Income tax"
    const val TAXES = "Taxes"
    const val LOAN_INTEREST = "Loan interest"
    /** Interest received on money lent goes to the first income category starting with this. */
    const val INTEREST_INCOME_PREFIX = "Interest"

    val expense: List<CategorySeed> = listOf(
        CategorySeed("Groceries", "grocery", 0xFF43A047, listOf("Rice, Dal & Staples", "Vegetables & Fruits", "Meat & Fish", "Milk & Dairy")),
        CategorySeed("Dining Out", "restaurant", 0xFFFF7043, listOf("Momo & Khaja", "Tea & Coffee", "Restaurant", "Food delivery")),
        CategorySeed("Transport", "bike", 0xFF1E88E5, listOf("Fuel", "Bus & Micro", "Taxi & Ride app", "Servicing & Repair", "Bluebook & Insurance", "Parking & Toll")),
        CategorySeed("Home", "home", 0xFF8D6E63, listOf("Rent", "House help", "Repairs & Maintenance", "Household items", "Furniture & Appliances")),
        CategorySeed("Bills", "bolt", 0xFFFBC02D, listOf("Electricity (NEA)", "Water (KUKL)", "Internet", "Mobile & Data", "Gas cylinder", "TV")),
        CategorySeed("Health", "health", 0xFFE53935, listOf("Medicine", "Doctor & Hospital", "Insurance")),
        CategorySeed("Education", "school", 0xFF3949AB, listOf("School fee", "College fee", "Tuition & Classes", "Books & Stationery")),
        CategorySeed("Shopping", "shopping", 0xFF8E24AA, listOf("Clothes & Shoes", "Electronics", "Jewellery")),
        CategorySeed("Personal Care", "spa", 0xFFEC407A, listOf("Haircut & Salon", "Toiletries & Cosmetics", "Laundry & Tailor")),
        CategorySeed("Entertainment", "movie", 0xFF7E57C2, listOf("Subscriptions", "Movies & Outings", "Hobbies & Sports")),
        CategorySeed("Festivals & Puja", "festival", 0xFFFF8F00, listOf("Dashain", "Tihar", "Other festivals", "Puja", "Tika & Dakshina", "Gifts")),
        CategorySeed("Family & Social", "family", 0xFF00897B, listOf("Family support", "Wedding & Bratabandha", "Donations", "Guests")),
        CategorySeed("Travel", "flight", 0xFF00ACC1, listOf("Tickets", "Hotel", "Trek & Tours")),
        CategorySeed(FEES, "receipt", 0xFF757575, listOf("Transfer charges", "ATM charges", "Bank charges", "Card fees", LOAN_INTEREST)),
        CategorySeed(TAXES, "tax", 0xFF546E7A, listOf(INCOME_TAX, "House & land tax")),
        CategorySeed("Other", "more", 0xFFBDBDBD),
    )

    val income: List<CategorySeed> = listOf(
        CategorySeed(SALARY, "work", 0xFF2E7D32, listOf(BONUS, "Allowance & Overtime")),
        CategorySeed("Business & Freelance", "store", 0xFF00796B),
        CategorySeed("Remittance", "remittance", 0xFF1E88E5),
        CategorySeed("Rent received", "home", 0xFF6D4C41),
        CategorySeed("Interest & Dividend", "percent", 0xFF7CB342),
        CategorySeed("Gifts received", "gift", 0xFFF06292),
        CategorySeed("Refunds & Cashback", "undo", 0xFF90A4AE),
        CategorySeed("Other income", "add", 0xFF8BC34A),
    )

    /** Current default name → what the same category was called in earlier trees, for matching on older installs. */
    val formerNames: Map<String, List<String>> = mapOf(
        "Groceries" to listOf("Food & Groceries"),
        "Rice, Dal & Staples" to listOf("Groceries"),
        "Milk & Dairy" to listOf("Dairy"),
        "Momo & Khaja" to listOf("Snacks & Momo"),
        "Tea & Coffee" to listOf("Cafe & Tea"),
        "Servicing & Repair" to listOf("Vehicle service"),
        "Home" to listOf("Housing"),
        "Repairs & Maintenance" to listOf("Maintenance"),
        "Furniture & Appliances" to listOf("Furniture"),
        "Bills" to listOf("Utilities"),
        "Mobile & Data" to listOf("Mobile recharge"),
        "Insurance" to listOf("Insurance premium"),
        "Tuition & Classes" to listOf("Tuition"),
        "Clothes & Shoes" to listOf("Clothes"),
        "Personal Care" to listOf("Personal"),
        "Haircut & Salon" to listOf("Haircut & Care"),
        "Hobbies & Sports" to listOf("Hobbies"),
        "Festivals & Puja" to listOf("Family & Festivals"),
        "Family & Social" to listOf("Social"),
        // New: older trees file it under Social itself.
        "Family support" to listOf("Social"),
        "Trek & Tours" to listOf("Trek"),
        INCOME_TAX to listOf(TAXES),
        "Business & Freelance" to listOf("Business"),
        "Refunds & Cashback" to listOf("Refunds"),
    )

    fun all(): List<Pair<CategoryType, CategorySeed>> =
        expense.map { CategoryType.EXPENSE to it } + income.map { CategoryType.INCOME to it }
}
