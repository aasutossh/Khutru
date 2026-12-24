package app.khutru.ui.txn

import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Tune
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.khutru.data.db.CategoryEntity
import app.khutru.data.db.TxnType
import app.khutru.data.db.TxnWithLines
import app.khutru.ui.components.AmountText
import app.khutru.ui.components.IconBadge
import app.khutru.ui.components.KIcons
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.components.colorOf
import app.khutru.ui.i18n.t
import app.khutru.ui.i18n.tCount

/**
 * Bank charges saved with an entry (its own expense, for the charge reports) ride on that entry's row: a charge whose
 * entry is in [list] is left out, and its amount comes back by entry id for [TxnRow]'s `charge`. A charge whose entry is
 * not in the list (e.g. filtered to "Transfer charges") stays as a row of its own.
 */
fun withCharges(list: List<TxnWithLines>): Pair<List<TxnWithLines>, Map<String, Long>> {
    val ids = list.mapTo(HashSet()) { it.txn.id }
    val charges = HashMap<String, Long>()
    val rows = list.filter { t ->
        val of = t.txn.sourceRef?.takeIf { it.startsWith(app.khutru.data.CHARGE_REF) }?.removePrefix(app.khutru.data.CHARGE_REF)
        if (of != null && of in ids) { charges[of] = (charges[of] ?: 0) + t.txn.amount; false } else true
    }
    return rows to charges
}

/** One transaction in a list. [perspectiveAccountId] flips transfer sign when viewing the destination account. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun TxnRow(
    t: TxnWithLines,
    categories: Map<String, CategoryEntity>,
    accountNames: Map<String, String>,
    accountCurrency: Map<String, String>,
    onClick: () -> Unit,
    perspectiveAccountId: String? = null,
    showDate: Boolean = true,
    /** Names for "spent by"; when given, the person shows in the subtitle. */
    personNames: Map<String, String> = emptyMap(),
    onLongClick: (() -> Unit)? = null,
    selected: Boolean = false,
    /** The bank charge saved with this entry (see [withCharges]), shown under its amount. */
    charge: Long? = null,
) {
    val d = LocalDisplay.current
    val x = t.txn
    val live = t.lines.filter { !it.deleted }
    val cat = live.firstOrNull()?.categoryId?.let { categories[it] }
    val parent = cat?.parentId?.let { categories[it] }
    val split = live.size > 1
    val (icon, tint) = when (x.type) {
        TxnType.TRANSFER -> Icons.Filled.SwapHoriz to MaterialTheme.colorScheme.primary
        TxnType.ADJUSTMENT -> Icons.Filled.Tune to MaterialTheme.colorScheme.outline
        else -> if (split) Icons.AutoMirrored.Filled.CallSplit to MaterialTheme.colorScheme.tertiary
        else KIcons.of(cat?.icon ?: parent?.icon) to colorOf(cat?.color ?: parent?.color, MaterialTheme.colorScheme.secondary)
    }
    val title = x.title.ifBlank {
        when {
            x.type == TxnType.TRANSFER -> t("Transfer")
            x.type == TxnType.ADJUSTMENT -> t("Balance correction")
            split -> tCount(live.size, "Split · {0} item", "Split · {0} items")
            cat != null -> cat.name
            else -> t("Uncategorised")
        }
    }
    val sub = buildList {
        if (x.type == TxnType.TRANSFER) {
            // The hidden "Owed to me" account is in no list: name it here.
            fun name(id: String?) = accountNames[id] ?: if (app.khutru.data.OwedRepository.isOwed(id)) t("Owed to me") else "?"
            add("${name(x.accountId)} → ${name(x.toAccountId)}")
        }
        else {
            if (x.title.isNotBlank() && cat != null) add(if (parent != null) "${parent.name} › ${cat.name}" else cat.name)
            add(accountNames[x.accountId] ?: "")
        }
        x.spentBy?.let { personNames[it] }?.let { add(it) }
        if (showDate) add(d.shortDate(d.localDate(x.date)))
    }.filter { it.isNotBlank() }.joinToString(" · ")

    val isDest = perspectiveAccountId != null && x.toAccountId == perspectiveAccountId
    val shownAmount = if (isDest) (x.toAmount ?: x.amount) else x.amount
    val ccy = d.currency(accountCurrency[if (isDest) x.toAccountId else x.accountId])

    // Transparent row (tinted when picked), so it sits on a white card or on the page alike.
    Row(
        Modifier.fillMaxWidth()
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (selected) IconBadge(Icons.Filled.Check, MaterialTheme.colorScheme.primary) else IconBadge(icon, tint)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub.isNotBlank()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        // Time under the amount: the subtitle is already full, and it explains the order within a day.
        Column(horizontalAlignment = Alignment.End) {
            AmountText(shownAmount, x.type, ccy, style = MaterialTheme.typography.titleSmall, perspectiveAccountIsDestination = isDest)
            charge?.takeIf { it > 0 }?.let { Text(t("+{0} charge", d.money(it, ccy)), style = MaterialTheme.typography.labelSmall,
                color = app.khutru.ui.components.MoneyColors.expense()) }
            Text(d.time(x.date), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
