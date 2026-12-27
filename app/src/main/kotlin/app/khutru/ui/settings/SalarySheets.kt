package app.khutru.ui.settings

import app.khutru.data.everydayAccountId

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.khutru.core.money.Currencies
import app.khutru.core.money.Currency
import app.khutru.core.money.MoneyParser
import app.khutru.core.money.toMajorUnits
import app.khutru.data.SalaryEdits
import app.khutru.data.SalaryPreview
import app.khutru.data.db.AccountSubtype
import app.khutru.ui.components.KDatePickerDialog
import app.khutru.ui.components.KField
import app.khutru.ui.components.KSheet
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.i18n.t
import app.khutru.ui.txn.AccountChips
import java.time.LocalDate

/*
 * Recording a month's salary or a bonus, as sheets that open from anywhere (the Salary page, or Salary / Bonus on the
 * new-entry page). Each reads like a payslip: the amount, the cuts, and what reaches the bank as the result.
 */

/** Typed money: blank is 0, null when it does not parse. */
internal fun parseAmount(text: String, ccy: Currency): Long? = if (text.isBlank()) 0L else MoneyParser.parse(text, ccy)

/** This month's payslip edits from what was typed; null texts are "as worked out", and lines that do not parse are left out. */
internal fun salaryEditsOf(gross: String?, lines: Map<String, String>, tds: String?, ccy: Currency) = SalaryEdits(
    gross = gross?.let { parseAmount(it, ccy) },
    lines = lines.mapNotNull { (k, v) -> parseAmount(v, ccy)?.let { k to it } }.toMap(),
    tds = tds?.let { parseAmount(it, ccy) },
)

/** The tax withheld on a bonus: what was typed, or the worked-out amount while nothing (or nothing valid) is. */
internal fun bonusTaxOf(typed: String?, worked: Long, ccy: Currency): Long = typed?.let { MoneyParser.parse(it, ccy) } ?: worked

/** A bonus can be recorded once it has an amount and an account, and its tax is between nothing and the whole bonus. */
internal fun bonusReady(amount: Long, tax: Long, accountId: String?): Boolean = amount > 0 && accountId != null && tax in 0..amount

private fun plain(v: Long, ccy: Currency) = v.toMajorUnits(ccy).stripTrailingZeros().toPlainString()

/**
 * Records a month's salary. Every figure starts as worked out from the salary setup; whatever is typed is used for this
 * month only. With no salary set up yet it asks for the gross and the account first (and saves them to the setup).
 * [onRecorded] runs once the salary is saved; errors stay in the sheet.
 */
@Composable
fun RecordSalarySheet(
    onDismiss: () -> Unit,
    onRecorded: () -> Unit,
    initialDate: LocalDate = LocalDate.now(),
    vm: SalaryViewModel = viewModel(factory = SalaryViewModel.Factory),
) {
    val d = LocalDisplay.current
    val p = vm.profile.collectAsStateWithLifecycle().value
    val code by vm.currency.collectAsStateWithLifecycle()
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val ccy = Currencies.find(code) ?: Currencies.NPR
    var date by remember { mutableStateOf(initialDate) }
    var pickDate by remember { mutableStateOf(false) }
    // Decided once the setup has loaded, so the setup fields do not vanish while they are being filled in.
    val setup = remember(p != null) { p != null && (p.gross == 0L || p.bankAccountId == null) }
    var grossText by remember { mutableStateOf<String?>(null) }
    val lineTexts = remember { mutableStateMapOf<String, String>() }
    var taxText by remember { mutableStateOf<String?>(null) }
    var extraText by remember { mutableStateOf("") }
    val extra = parseAmount(extraText, ccy) ?: 0L
    val edits = salaryEditsOf(grossText, lineTexts, taxText, ccy)
    var preview by remember { mutableStateOf<Result<SalaryPreview>?>(null) }
    var dup by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(p, date, edits, extra) { if (p != null) preview = vm.preview(date, extra, edits) }
    LaunchedEffect(p != null, date) { if (p != null) dup = vm.alreadyRecorded(date) }
    val pv = preview?.getOrNull()
    val banks = accounts.filter { it.subtype != AccountSubtype.RETIREMENT_FUND && it.currency == code }

    KSheet(
        title = t("Record salary"),
        onDismiss = onDismiss,
        primaryLabel = if (dup) t("Record again") else t("Record"),
        primaryEnabled = !busy && pv != null && pv.takeHome >= 0 && p?.bankAccountId != null,
        // Only what is typed here for this month; the setup fields above save to the profile at once.
        unsaved = date != initialDate || grossText != null || lineTexts.isNotEmpty() || taxText != null || extraText.isNotEmpty(),
        onPrimary = {
            busy = true; error = null
            vm.record(date, extra, edits) { err -> busy = false; if (err == null) onRecorded() else error = err }
        },
    ) {
        if (p == null) return@KSheet
        AssistChip(onClick = { pickDate = true }, label = { Text(d.date(date)) },
            leadingIcon = { Icon(Icons.Filled.CalendarMonth, null, Modifier.size(18.dp)) })
        if (setup) {
            MoneyField(t("Gross monthly salary ({0})", code), p.gross, ccy, hint = t("Before tax and fund cuts, as on your payslip")) { v ->
                vm.update { it.copy(gross = v) } }
            Text(t("Comes into"), style = MaterialTheme.typography.labelLarge)
            AccountChips(banks, p.bankAccountId, onAdd = null) { id -> vm.update { it.copy(bankAccountId = id) } }
        }
        // The payslip: gross, the cuts, then the take-home as the result.
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (setup) PayslipLine(t("Gross salary"), null, plain(p.gross, ccy), {})
            else {
                val g = grossText ?: plain(p.gross, ccy)
                PayslipLine(t("Gross salary"), null, g, { grossText = it }, isError = parseAmount(g, ccy) == null)
            }
            PayslipLine(t("Bonus / arrears"), null, extraText, { extraText = it }, plus = true, isError = parseAmount(extraText, ccy) == null)
            pv?.transfers?.forEach { l ->
                val typed = lineTexts[l.name] ?: plain(l.amount, ccy)
                // The employer's share is paid in on top of the gross and goes straight to the fund: it leaves the
                // take-home as it is, so it carries no minus.
                val employer = l.name.contains("employer", ignoreCase = true)
                PayslipLine(t(l.name), if (employer) t("Paid by employer, into the fund") else t("To the fund"), typed, { lineTexts[l.name] = it },
                    minus = !employer, isError = parseAmount(typed, ccy) == null)
            }
            val tax = taxText ?: pv?.tds?.let { plain(it, ccy) }.orEmpty()
            PayslipLine(t("Income tax (TDS)"), if (taxText == null) t("Worked out from the slabs") else null, tax, { taxText = it },
                minus = true, isError = parseAmount(tax, ccy) == null)
        }
        when {
            pv != null -> Result(t("Take-home"), d.money(pv.takeHome, ccy),
                banks.firstOrNull { it.id == p.bankAccountId }?.let { t("Into {0}", it.name) }, negative = pv.takeHome < 0)
            preview?.isFailure == true -> Text(preview?.exceptionOrNull()?.message?.let { t(it) } ?: t("Check the numbers"), color = MaterialTheme.colorScheme.error)
        }
        if (pv != null && pv.takeHome < 0) Text(t("Tax and contributions are more than the salary."), color = MaterialTheme.colorScheme.error)
        if (dup) Text(t("This month already has a salary. Recording again adds another."), color = MaterialTheme.colorScheme.error)
        error?.let { Text(t(it), color = MaterialTheme.colorScheme.error) }
    }
    if (pickDate) KDatePickerDialog(date, onDismiss = { pickDate = false }) { date = it; pickDate = false }
}

/** Records a bonus paid on its own: amount, account and the tax withheld on it (worked out, editable to match the payslip). */
@Composable
fun RecordBonusSheet(
    onDismiss: () -> Unit,
    onRecorded: () -> Unit,
    vm: SalaryViewModel = viewModel(factory = SalaryViewModel.Factory),
) {
    val d = LocalDisplay.current
    val p = vm.profile.collectAsStateWithLifecycle().value
    val code by vm.currency.collectAsStateWithLifecycle()
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val ccy = Currencies.find(code) ?: Currencies.NPR
    var amountText by remember { mutableStateOf("") }
    var title by remember { mutableStateOf(t("Dashain bonus")) }
    var account by remember { mutableStateOf<String?>(null) }
    // The salary account once the setup and accounts have loaded, else the first account.
    LaunchedEffect(p, accounts) { if (account == null && p != null) account = p.bankAccountId ?: accounts.everydayAccountId() }
    var taxText by remember { mutableStateOf<String?>(null) } // null = use the worked-out tax
    val amount = MoneyParser.parse(amountText, ccy) ?: 0
    val worked by produceState(0L, amount, p) { value = vm.bonusTax(amount) }
    val tax = bonusTaxOf(taxText, worked, ccy)
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    KSheet(
        title = t("Record a bonus"),
        onDismiss = onDismiss,
        primaryLabel = t("Record"),
        primaryEnabled = !busy && bonusReady(amount, tax, account),
        // The account filled in by itself above is not a change.
        unsaved = amountText.isNotEmpty() || title != t("Dashain bonus") || taxText != null ||
            account != (p?.bankAccountId ?: accounts.everydayAccountId()),
        onPrimary = {
            val a = account ?: return@KSheet
            busy = true; error = null
            vm.recordBonus(amount, a, title, tax) { err -> busy = false; if (err == null) onRecorded() else error = err }
        },
    ) {
        KField(title, { title = it }, t("What"))
        Text(t("Paid into"), style = MaterialTheme.typography.labelLarge)
        AccountChips(accounts, account, onAdd = null) { account = it }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PayslipLine(t("Bonus (before tax)"), null, amountText, { amountText = it; taxText = null },
                isError = amountText.isNotBlank() && MoneyParser.parse(amountText, ccy) == null)
            PayslipLine(t("Tax withheld"), t("From your slabs: {0}", d.money(worked, ccy)),
                taxText ?: if (worked > 0) plain(worked, ccy) else "", { taxText = it }, minus = true,
                isError = taxText?.let { it.isNotBlank() && MoneyParser.parse(it, ccy) == null } == true)
        }
        if (amount > 0) Result(t("You receive"), d.money(amount - tax, ccy), accounts.firstOrNull { it.id == account }?.let { t("Into {0}", it.name) },
            negative = tax > amount)
        error?.let { Text(t(it), color = MaterialTheme.colorScheme.error) }
    }
}

/** One payslip line: its name (and a muted note) on the left, the amount on the right, typed over in place. */
@Composable
private fun PayslipLine(
    label: String, note: String?, text: String, onChange: (String) -> Unit,
    minus: Boolean = false, plus: Boolean = false, isError: Boolean = false,
) {
    Row(Modifier.fillMaxWidth().padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        OutlinedTextField(
            text, onChange, Modifier.width(150.dp), singleLine = true, isError = isError, shape = MaterialTheme.shapes.small,
            prefix = when { minus -> { { Text("−") } }; plus -> { { Text("+") } }; else -> null },
            placeholder = { Text("0", Modifier.fillMaxWidth(), textAlign = TextAlign.End) },
            textStyle = MaterialTheme.typography.bodyLarge.copy(textAlign = TextAlign.End),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
    }
}

/** The figure the sheet is about, big, on a soft tile; [detail] (where it goes) under it. */
@Composable
private fun Result(label: String, amount: String, detail: String?, negative: Boolean) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(cs.secondaryContainer).padding(16.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = cs.onSecondaryContainer)
            Text(amount, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                color = if (negative) cs.error else cs.onSecondaryContainer)
        }
        detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = cs.onSecondaryContainer) }
    }
}
