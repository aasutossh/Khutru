package app.khutru.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Celebration
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.FamilyRestroom
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Handshake
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocalGroceryStore
import androidx.compose.material.icons.filled.LocalHospital
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Money
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Percent
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material.icons.filled.Redeem
import androidx.compose.material.icons.filled.RequestQuote
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.Spa
import androidx.compose.material.icons.filled.Store
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.TwoWheeler
import androidx.compose.material.icons.filled.Work
import androidx.compose.material.icons.filled.Public
import androidx.compose.ui.graphics.vector.ImageVector
import app.khutru.data.db.AccountKind
import app.khutru.data.db.AccountSubtype

/** Icon keys stored in the database → Material icons. Unknown keys fall back to a generic icon. */
object KIcons {
    private val map: Map<String, ImageVector> = mapOf(
        "grocery" to Icons.Filled.LocalGroceryStore,
        "restaurant" to Icons.Filled.Restaurant,
        "transport" to Icons.Filled.DirectionsCar,
        "home" to Icons.Filled.Home,
        "bolt" to Icons.Filled.Bolt,
        "health" to Icons.Filled.LocalHospital,
        "school" to Icons.Filled.School,
        "shopping" to Icons.Filled.ShoppingBag,
        "festival" to Icons.Filled.Celebration,
        "people" to Icons.Filled.Groups,
        "person" to Icons.Filled.Person,
        "flight" to Icons.Filled.Flight,
        "receipt" to Icons.Filled.Receipt,
        "work" to Icons.Filled.Work,
        "store" to Icons.Filled.Store,
        "remittance" to Icons.Filled.Public,
        "percent" to Icons.Filled.Percent,
        "gift" to Icons.Filled.Redeem,
        "undo" to Icons.AutoMirrored.Filled.Undo,
        "add" to Icons.Filled.Add,
        "bike" to Icons.Filled.TwoWheeler,
        "spa" to Icons.Filled.Spa,
        "movie" to Icons.Filled.Movie,
        "family" to Icons.Filled.FamilyRestroom,
        "tax" to Icons.Filled.RequestQuote,
        "more" to Icons.Filled.MoreHoriz,
        "cash" to Icons.Filled.Money,
        "bank" to Icons.Filled.AccountBalance,
        "wallet" to Icons.Filled.PhoneAndroid,
        "cooperative" to Icons.Filled.Handshake,
        "retirement" to Icons.Filled.Savings,
        "fd" to Icons.Filled.Lock,
        "card" to Icons.Filled.CreditCard,
        "transfer" to Icons.Filled.SwapHoriz,
        "other" to Icons.Filled.AccountBalanceWallet,
    )

    val categoryKeys: List<String> = listOf("grocery", "restaurant", "transport", "bike", "home", "bolt", "health", "school",
        "shopping", "spa", "movie", "festival", "family", "people", "person", "flight", "receipt", "tax", "work", "store", "remittance",
        "percent", "gift", "undo", "add", "more")

    fun of(key: String?): ImageVector = map[key] ?: Icons.Filled.Category

    fun forAccount(kind: AccountKind, subtype: AccountSubtype): ImageVector = when {
        kind == AccountKind.CREDIT_CARD -> Icons.Filled.CreditCard
        kind == AccountKind.LOAN -> Icons.Filled.Handshake
        else -> when (subtype) {
            AccountSubtype.CASH -> Icons.Filled.Money
            AccountSubtype.BANK -> Icons.Filled.AccountBalance
            AccountSubtype.WALLET -> Icons.Filled.PhoneAndroid
            AccountSubtype.COOPERATIVE -> Icons.Filled.Handshake
            AccountSubtype.RETIREMENT_FUND -> Icons.Filled.Savings
            AccountSubtype.FIXED_DEPOSIT -> Icons.Filled.Lock
            AccountSubtype.OTHER -> Icons.Filled.AccountBalanceWallet
        }
    }
}
