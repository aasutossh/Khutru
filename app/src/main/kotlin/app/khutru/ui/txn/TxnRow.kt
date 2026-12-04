package app.khutru.ui.txn

import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import app.khutru.data.db.CategoryEntity
import app.khutru.data.db.TxnType
import app.khutru.data.db.TxnWithLines
import app.khutru.ui.components.AmountText
import app.khutru.ui.components.IconBadge
import app.khutru.ui.components.KIcons
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.components.colorOf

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
            x.type == TxnType.TRANSFER -> "Transfer"
            x.type == TxnType.ADJUSTMENT -> "Balance correction"
            split -> "Split · ${live.size} items"
            cat != null -> cat.name
            else -> "Uncategorised"
        }
    }
    val sub = buildList {
        if (x.type == TxnType.TRANSFER) add("${accountNames[x.accountId] ?: "?"} → ${accountNames[x.toAccountId] ?: "?"}")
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

    ListItem(
        modifier = Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick),
        colors = if (selected) androidx.compose.material3.ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
            else androidx.compose.material3.ListItemDefaults.colors(),
        leadingContent = {
            if (selected) IconBadge(Icons.Filled.Check, MaterialTheme.colorScheme.primary) else IconBadge(icon, tint)
        },
        headlineContent = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(sub, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        trailingContent = {
            // Time under the amount: the subtitle is already full, and it explains the order within a day.
            androidx.compose.foundation.layout.Column(horizontalAlignment = androidx.compose.ui.Alignment.End) {
                AmountText(shownAmount, x.type, ccy, perspectiveAccountIsDestination = isDest)
                Text(d.time(x.date), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
    )
}
