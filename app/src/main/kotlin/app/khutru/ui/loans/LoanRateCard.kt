package app.khutru.ui.loans

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.khutru.core.loan.RateChange
import app.khutru.data.LoanRates
import app.khutru.data.LoanView
import app.khutru.ui.components.KCard
import app.khutru.ui.components.KCardTitle
import app.khutru.ui.components.KChoiceChips
import app.khutru.ui.components.KDatePickerDialog
import app.khutru.ui.components.KDivider
import app.khutru.ui.components.KField
import app.khutru.ui.components.KNavRow
import app.khutru.ui.components.KSheet
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.i18n.t
import java.time.LocalDate

/**
 * A loan's interest rate over time: the rate now (and, for a base-rate loan, base + premium), every change with the
 * day it started, and a way to add, fix or remove one. Interest for each month is charged at the rate in force on its
 * due date. When the interest typed for the last payment points to another rate, a hint offers to use it.
 */
@Composable
fun LoanRateCard(v: LoanView, onSave: (List<RateChange>) -> Unit) {
    val d = LocalDisplay.current
    val l = v.loan
    val changes = remember(l.rateChanges) { LoanRates.parse(l.rateChanges) }
    val premium = l.premiumBp
    val today = LocalDate.now()
    val start = java.time.Instant.ofEpochMilli(l.startDate).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
    fun rateOn(day: LocalDate) = changes.lastOrNull { !it.from.isAfter(day) }?.annualRateBp ?: l.annualRateBp
    val now = rateOn(today)
    // null: closed; a change with from = null: a new one.
    var editing by remember { mutableStateOf<Pair<RateChange?, Boolean>?>(null) }

    fun line(bp: Int) = t("{0}% a year", LoanRates.percent(bp)) +
        (premium?.takeIf { bp >= it }?.let { " · " + t("base {0}% + {1}%", LoanRates.percent(bp - it), LoanRates.percent(it)) } ?: "")

    KCard {
        KCardTitle(t("Interest rate"), line(now))
        KDivider()
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(t("From the start ({0})", d.date(start)), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(t("{0}%", LoanRates.percent(l.annualRateBp)), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        }
        changes.forEach { c ->
            KDivider()
            Row(Modifier.fillMaxWidth().clickable { editing = c to true }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(t("From {0}", d.date(c.from)), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Column(horizontalAlignment = Alignment.End) {
                    Text(t("{0}%", LoanRates.percent(c.annualRateBp)), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    premium?.takeIf { c.annualRateBp >= it }?.let {
                        Text(t("base {0}%", LoanRates.percent(c.annualRateBp - it)), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        // What the last payment's interest works out to, against the rate the app used for it.
        val paid = v.paid.sortedBy { it.date }
        val last = paid.lastOrNull { it.interest > 0 }
        if (last != null) {
            val owedBefore = l.principal - paid.filter { it.date.isBefore(last.date) }.sumOf { it.principal }
            val implied = LoanRates.impliedBp(last.interest, owedBefore)
            // Lenders count days, so a month's interest wanders ±0.15 points around the rate: only a bigger gap is news.
            if (implied != null && kotlin.math.abs(implied - rateOn(last.date)) >= 20) {
                KDivider()
                Text(t("The interest you entered on {0} works out to about {1}% a year", d.date(last.date), LoanRates.percent(implied)),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { onSave(LoanRates.put(changes, RateChange(last.date, implied))) }) {
                    Text(t("Use {0}% from {1}", LoanRates.percent(implied), d.date(last.date)))
                }
            }
        }
        TextButton(onClick = { editing = null to false }) {
            Icon(Icons.Filled.Add, null)
            Text(t("Rate changed"))
        }
    }

    editing?.let { (old, _) ->
        RateChangeSheet(old, premium, today, onDismiss = { editing = null },
            onSave = { c -> onSave(LoanRates.put(changes.filter { it.from != old?.from }, c)); editing = null },
            onDelete = old?.let { o -> { onSave(changes.filter { it.from != o.from }); editing = null } })
    }
}

/** One rate change: from which day, and the new rate, typed as the total or (for a base-rate loan) the new base rate. */
@Composable
private fun RateChangeSheet(old: RateChange?, premium: Int?, today: LocalDate, onDismiss: () -> Unit,
                            onSave: (RateChange) -> Unit, onDelete: (() -> Unit)?) {
    val d = LocalDisplay.current
    var from by remember { mutableStateOf(old?.from ?: today) }
    var byBase by remember { mutableStateOf(premium != null) }
    var text by remember {
        mutableStateOf(old?.let { LoanRates.percent(if (premium != null) (it.annualRateBp - premium).coerceAtLeast(0) else it.annualRateBp) } ?: "")
    }
    var picking by remember { mutableStateOf(false) }
    val typed = LoanRates.bp(text)
    val total = typed?.let { if (byBase && premium != null) it + premium else it }?.takeIf { it in 1..10_000 }

    KSheet(
        title = t(if (old == null) "Rate changed" else "Rate change"),
        onDismiss = onDismiss,
        primaryLabel = t("Save"), onPrimary = { total?.let { onSave(RateChange(from, it)) } }, primaryEnabled = total != null,
        secondaryLabel = onDelete?.let { t("Delete") }, onSecondary = { onDelete?.invoke() },
        unsaved = text.isNotBlank() && old == null,
    ) {
        KNavRow(t("Starts on"), value = d.date(from)) { picking = true }
        if (premium != null) KChoiceChips(listOf(true to t("Base rate"), false to t("Total rate")), byBase, { b ->
            // Keep the same rate when switching how it is typed.
            typed?.let { x -> text = LoanRates.percent(if (b) (x - premium).coerceAtLeast(0) else x + premium) }
            byBase = b
        })
        KField(text, { text = it }, t(if (byBase && premium != null) "New base rate %" else "New yearly rate %"), number = true,
            hint = if (byBase && premium != null) t("Your loan: base rate + {0}%", LoanRates.percent(premium)) else t("As the bank shows it, e.g. 7.39"))
        total?.let { Text(t("Interest from {0}: {1}% a year", d.date(from), LoanRates.percent(it)), style = MaterialTheme.typography.titleMedium) }
    }
    if (picking) KDatePickerDialog(from, onDismiss = { picking = false }) { from = it; picking = false }
}
