package app.khutru.data

import app.khutru.data.db.CategoryType

/** Starter categories for Nepali households. Icons are keys into ui/components/Icons.kt. */
data class CategorySeed(val name: String, val icon: String, val color: Long, val children: List<String> = emptyList())

object DefaultCategories {
    val expense: List<CategorySeed> = listOf(
        CategorySeed("Food & Groceries", "grocery", 0xFF4CAF50, listOf("Groceries", "Vegetables & Fruits", "Meat & Fish", "Dairy", "Snacks & Momo")),
        CategorySeed("Dining Out", "restaurant", 0xFFFF7043, listOf("Restaurant", "Cafe & Tea", "Food delivery")),
        CategorySeed("Transport", "transport", 0xFF42A5F5, listOf("Fuel", "Bus & Micro", "Taxi & Ride app", "Vehicle service", "Parking & Toll")),
        CategorySeed("Housing", "home", 0xFF8D6E63, listOf("Rent", "Maintenance", "Furniture")),
        CategorySeed("Utilities", "bolt", 0xFFFFCA28, listOf("Electricity (NEA)", "Water (KUKL)", "Internet", "Mobile recharge", "Gas cylinder", "TV")),
        CategorySeed("Health", "health", 0xFFEF5350, listOf("Medicine", "Doctor & Hospital", "Insurance premium")),
        CategorySeed("Education", "school", 0xFF5C6BC0, listOf("School fee", "Tuition", "Books & Stationery")),
        CategorySeed("Shopping", "shopping", 0xFFAB47BC, listOf("Clothes", "Electronics", "Household items")),
        CategorySeed("Family & Festivals", "festival", 0xFFFFA000, listOf("Dashain", "Tihar", "Tika & Dakshina", "Gifts", "Puja")),
        CategorySeed("Social", "people", 0xFF26A69A, listOf("Wedding & Bratabandha", "Donations", "Guests")),
        CategorySeed("Personal", "person", 0xFF78909C, listOf("Haircut & Care", "Subscriptions", "Hobbies")),
        CategorySeed("Travel", "flight", 0xFF29B6F6, listOf("Tickets", "Hotel", "Trek")),
        CategorySeed("Fees & Charges", "receipt", 0xFF9E9E9E, listOf("Transfer charges", "ATM charges", "Bank charges", "Card fees", "Loan interest", "Taxes")),
    )

    val income: List<CategorySeed> = listOf(
        CategorySeed("Salary", "work", 0xFF2E7D32),
        CategorySeed("Business", "store", 0xFF00897B),
        CategorySeed("Remittance", "remittance", 0xFF1E88E5),
        CategorySeed("Interest & Dividend", "percent", 0xFF7CB342),
        CategorySeed("Rent received", "home", 0xFF6D4C41),
        CategorySeed("Gifts received", "gift", 0xFFF06292),
        CategorySeed("Refunds", "undo", 0xFF90A4AE),
        CategorySeed("Other income", "add", 0xFF8BC34A),
    )

    fun all(): List<Pair<CategoryType, CategorySeed>> =
        expense.map { CategoryType.EXPENSE to it } + income.map { CategoryType.INCOME to it }
}
