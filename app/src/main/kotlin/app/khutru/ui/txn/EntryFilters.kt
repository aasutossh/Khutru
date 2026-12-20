package app.khutru.ui.txn

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.khutru.core.money.MoneyParser
import app.khutru.data.db.AccountEntity
import app.khutru.data.db.CategoryEntity
import app.khutru.data.db.CategoryType
import app.khutru.data.db.PersonEntity
import app.khutru.data.db.TagEntity
import app.khutru.data.db.TxnType
import app.khutru.settings.Feature
import app.khutru.settings.LocalFeatures
import app.khutru.ui.components.KIcons
import app.khutru.ui.components.KSheet
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.components.colorOf
import app.khutru.ui.i18n.t

/** What an entry list can be filtered by: the household's categories, accounts, people and tags. */
data class FilterChoices(
    val categories: Map<String, CategoryEntity>,
    val accounts: List<AccountEntity>,
    val people: List<PersonEntity>,
    val tags: List<TagEntity>,
)

/**
 * The sort and filters that are on, as chips with ✕ to take each off (one per chosen item, as in Cashew); tapping a
 * chip opens the sheet ([onOpen]). Nothing when none are on.
 */
@Composable
internal fun ActiveFilterChips(
    f: ActivityFilter, person: String?, sort: EntrySort, choices: FilterChoices,
    onOpen: () -> Unit, onFilter: (ActivityFilter) -> Unit, onPerson: (String?) -> Unit, onSort: (EntrySort) -> Unit, onClear: () -> Unit,
) {
    val n = toolCount(f, person, sort)
    if (n == 0) return
    val d = LocalDisplay.current
    val accountNames = remember(choices.accounts) { choices.accounts.associate { it.id to it.name } }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        @Composable fun On(label: String, off: () -> Unit) = InputChip(selected = true, onClick = onOpen, label = { Text(label) },
            trailingIcon = { Icon(Icons.Filled.Close, t("Remove {0}", label), Modifier.size(18.dp).clip(CircleShape).clickable(onClick = off)) })
        if (sort != EntrySort.NEWEST) On(t("{0} first", sort.label)) { onSort(EntrySort.NEWEST) }
        f.types.forEach { ty -> On(typeLabel(ty)) { onFilter(f.copy(types = f.types - ty)) } }
        f.categories.forEach { id -> On(if (id == NOT_SET) t("No category") else choices.categories[id]?.name ?: t("Category")) { onFilter(f.copy(categories = f.categories - id)) } }
        if (f.min != null || f.max != null) On(amountLabel(f.min, f.max) { d.money(it, compact = true) }) { onFilter(f.copy(min = null, max = null)) }
        f.accounts.forEach { id -> On(accountNames[id] ?: t("Account")) { onFilter(f.copy(accounts = f.accounts - id)) } }
        f.tags.forEach { id -> On("#" + (choices.tags.firstOrNull { it.id == id }?.name ?: t("tag"))) { onFilter(f.copy(tags = f.tags - id)) } }
        person?.let { p -> On(if (p == NOT_SET) t("Spent by: not set") else choices.people.firstOrNull { it.id == p }?.name ?: t("Person")) { onPerson(null) } }
        f.extras.forEach { e -> On(e.label) { onFilter(f.copy(extras = f.extras - e)) } }
        if (n > 1) TextButton(onClick = onClear) { Text(t("Clear all")) }
    }
}

internal fun amountLabel(min: Long?, max: Long?, money: (Long) -> String) = when {
    min != null && max != null -> money(min) + " – " + money(max)
    min != null -> t("Over {0}", money(min))
    max != null -> t("Under {0}", money(max))
    else -> t("Any amount")
}

/**
 * Sort and filter sheet for an entry list, over the list so it changes as you tap (Cashew style). Every part is "any
 * of these": tap several categories or accounts. A category includes its subcategories; "Subcategory…" opens the
 * usual picker for one part. Parts the list is already narrowed to (a report's category, say) are left out with
 * [showType] etc., and parts for switched-off features are hidden.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EntryFilterSheet(
    f: ActivityFilter, personFilter: String?, sort: EntrySort, choices: FilterChoices,
    onDismiss: () -> Unit, onFilter: (ActivityFilter) -> Unit, onPerson: (String?) -> Unit, onSort: (EntrySort) -> Unit, onClear: () -> Unit,
    showType: Boolean = true, showCategory: Boolean = true, showAccount: Boolean = true, showPerson: Boolean = true,
    showSort: Boolean = true, title: String = t("Sort and filter"),
) {
    val features = LocalFeatures.current
    val d = LocalDisplay.current
    val ccy = d.home
    var pickSub by remember { mutableStateOf(false) }
    val on = toolCount(f, personFilter, sort)
    val catTypes = buildList {
        if (f.types.isEmpty() || TxnType.EXPENSE in f.types) add(CategoryType.EXPENSE)
        if (f.types.isEmpty() || TxnType.INCOME in f.types) add(CategoryType.INCOME)
    }
    KSheet(title, onDismiss = onDismiss, primaryLabel = t("Done"), onPrimary = onDismiss,
        secondaryLabel = if (on > 0) t("Reset all") else null, onSecondary = onClear) {
        @Composable fun Section(icon: ImageVector, title: String) = Row(Modifier.padding(start = 4.dp, top = 12.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
        }
        @Composable fun Chips(content: @Composable () -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }

        if (showSort) {
            Section(Icons.Filled.SwapVert, t("Sort"))
            Chips { EntrySort.entries.forEach { o -> FilterChip(sort == o, { onSort(o) }, label = { Text(o.label) }) } }
        }

        if (showType) {
            Section(Icons.AutoMirrored.Filled.CompareArrows, t("Type"))
            Chips {
                listOf(TxnType.EXPENSE, TxnType.INCOME, TxnType.TRANSFER).forEach { ty ->
                    FilterChip(ty in f.types, { onFilter(f.copy(types = f.types.toggle(ty))) }, label = { Text(typeLabel(ty)) })
                }
            }
        }

        // Categories: the top-level ones for the types chosen, each with its icon; chosen subcategories show too.
        if (showCategory && catTypes.isNotEmpty()) {
            Section(Icons.Filled.Category, t("Category"))
            val live = choices.categories.values.filter { !it.archived && !it.deleted }
            // Both-ways categories get their own group, so each shows once.
            val groups = (catTypes + CategoryType.BOTH).map { type -> type to live.filter { it.type == type && it.parentId == null }.sortedBy { it.sort } }
                .filter { it.second.isNotEmpty() }
            groups.forEach { (type, tops) ->
                if (groups.size > 1) Text(t(when (type) { CategoryType.EXPENSE -> "Spending"; CategoryType.INCOME -> "Income"; CategoryType.BOTH -> "In and out" }),
                    Modifier.padding(start = 4.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Chips {
                    tops.forEach { c -> CategoryChip(c, c.id in f.categories) { onFilter(f.copy(categories = f.categories.toggle(c.id))) } }
                }
            }
            Chips {
                // Subcategories picked one by one, then the two extras.
                f.categories.mapNotNull { choices.categories[it] }.filter { it.parentId != null }.forEach { c ->
                    CategoryChip(c, true, prefix = choices.categories[c.parentId]?.name?.let { "$it › " } ?: "") {
                        onFilter(f.copy(categories = f.categories - c.id))
                    }
                }
                FilterChip(NOT_SET in f.categories, { onFilter(f.copy(categories = f.categories.toggle(NOT_SET))) }, label = { Text(t("No category")) })
                AssistChip(onClick = { pickSub = true }, label = { Text(t("Subcategory…")) }, leadingIcon = { Icon(Icons.Filled.Add, null, Modifier.size(18.dp)) })
            }
        }

        Section(Icons.Filled.Payments, t("Amount"))
        AmountRange(f.min, f.max, ccy) { lo, hi -> onFilter(f.copy(min = lo, max = hi)) }

        if (showAccount && choices.accounts.size > 1) {
            Section(Icons.Filled.AccountBalanceWallet, t("Account"))
            Chips { choices.accounts.forEach { a -> FilterChip(a.id in f.accounts, { onFilter(f.copy(accounts = f.accounts.toggle(a.id))) }, label = { Text(a.name) }) } }
        }

        if (features[Feature.TAGS] && choices.tags.isNotEmpty()) {
            Section(Icons.Filled.Tag, t("Tag"))
            Chips { choices.tags.forEach { tag -> FilterChip(tag.id in f.tags, { onFilter(f.copy(tags = f.tags.toggle(tag.id))) }, label = { Text("#" + tag.name) }) } }
        }

        if (showPerson && features[Feature.SPENT_BY] && choices.people.isNotEmpty()) {
            Section(Icons.Filled.Person, t("Spent by"))
            Chips {
                choices.people.forEach { p -> FilterChip(personFilter == p.id, { onPerson(if (personFilter == p.id) null else p.id) }, label = { Text(p.name) }) }
                FilterChip(personFilter == NOT_SET, { onPerson(if (personFilter == NOT_SET) null else NOT_SET) }, label = { Text(t("Not set")) })
            }
        }

        Section(Icons.Filled.Tune, t("More"))
        EntryExtra.entries.filter {
            when (it) {
                EntryExtra.RECEIPT -> features[Feature.RECEIPTS]
                EntryExtra.SMS -> features[Feature.SMS]
                EntryExtra.BILL -> features[Feature.RECURRING]
                else -> true
            }
        }.forEach { e ->
            val checked = e in f.extras
            Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(role = Role.Checkbox) { onFilter(f.copy(extras = f.extras.toggle(e))) }
                .heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked, null, Modifier.padding(horizontal = 4.dp))
                Spacer(Modifier.width(8.dp))
                Text(e.label, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
    if (pickSub) {
        CategoryPickerSheet(choices.categories.values.filter { !it.archived && !it.deleted && catTypes.any { k -> it.type.fits(k) } }, onDismiss = { pickSub = false }) { id ->
            pickSub = false; onFilter(f.copy(categories = f.categories + (id ?: NOT_SET)))
        }
    }
}

/** A category as a filter chip: its coloured icon, then its name. */
@Composable
private fun CategoryChip(c: CategoryEntity, selected: Boolean, prefix: String = "", onClick: () -> Unit) {
    val tint = colorOf(c.color, MaterialTheme.colorScheme.primary)
    FilterChip(selected, onClick, label = { Text(prefix + c.name) }, leadingIcon = {
        Icon(KIcons.of(c.icon), null, Modifier.size(18.dp).clip(CircleShape).background(tint.copy(alpha = 0.15f)).padding(2.dp), tint = tint)
    })
}

/** Min and max boxes; each applies as it is typed (blank = no bound). */
@Composable
private fun AmountRange(min: Long?, max: Long?, ccy: app.khutru.core.money.Currency, onChange: (Long?, Long?) -> Unit) {
    fun show(v: Long?) = v?.let { java.math.BigDecimal(it).movePointLeft(ccy.decimals).stripTrailingZeros().toPlainString() } ?: ""
    var lo by remember { mutableStateOf(show(min)) }
    var hi by remember { mutableStateOf(show(max)) }
    // Reset elsewhere (a chip's ✕, Reset all) empties the boxes too.
    if (min == null && lo.isNotEmpty() && MoneyParser.parse(lo, ccy) != null) lo = ""
    if (max == null && hi.isNotEmpty() && MoneyParser.parse(hi, ccy) != null) hi = ""
    fun parse(t: String) = t.takeIf { it.isNotBlank() }?.let { MoneyParser.parse(it, ccy) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(lo, { lo = it; onChange(parse(it), parse(hi)) }, Modifier.weight(1f), label = { Text(t("At least")) },
            prefix = { Text(ccy.symbol + " ") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
        OutlinedTextField(hi, { hi = it; onChange(parse(lo), parse(it)) }, Modifier.weight(1f), label = { Text(t("At most")) },
            prefix = { Text(ccy.symbol + " ") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
    }
}

private fun <T> Set<T>.toggle(x: T): Set<T> = if (x in this) this - x else this + x
