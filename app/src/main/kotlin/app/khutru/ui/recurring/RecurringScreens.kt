package app.khutru.ui.recurring

import app.khutru.ui.components.cardRow
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.width
import androidx.compose.material3.FilledTonalButton

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.EventRepeat
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import kotlinx.coroutines.flow.flowOn
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.khutru.AppContainer
import app.khutru.core.calendar.CalendarMode
import app.khutru.core.calendar.toBsDate
import app.khutru.core.money.AmountExpression
import app.khutru.core.money.Currencies
import app.khutru.core.money.ExprResult
import app.khutru.core.money.toMajorUnits
import app.khutru.core.recurrence.Frequency
import app.khutru.data.RecurringView
import app.khutru.data.TemplateLine
import app.khutru.data.TxnTemplate
import app.khutru.data.db.CategoryType
import app.khutru.data.db.RecurringRuleEntity
import app.khutru.data.db.TxnType
import app.khutru.data.newId
import app.khutru.ui.components.Display
import app.khutru.ui.components.EmptyState
import app.khutru.ui.components.KBottomAction
import app.khutru.ui.components.KCard
import app.khutru.ui.components.KCardTitle
import app.khutru.ui.components.KChoiceChips
import app.khutru.ui.components.KDatePickerDialog
import app.khutru.ui.components.KDivider
import app.khutru.ui.components.KField
import app.khutru.ui.components.KMoreOptions
import app.khutru.ui.components.KNavRow
import app.khutru.ui.components.KPage
import app.khutru.ui.components.KSectionLabel
import app.khutru.ui.components.KToggleRow
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.container
import app.khutru.ui.txn.AccountChips
import app.khutru.ui.txn.CategoryField
import app.khutru.ui.txn.CategoryPickerSheet
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

// ---------------- list ----------------

class RecurringListViewModel(private val c: AppContainer) : ViewModel() {
    val rules: StateFlow<List<Pair<RecurringView, String>>> = combine(c.recurring.rules, c.accounts.accounts) { rules, accs ->
        val names = accs.associate { it.id to it.currency }
        rules.mapNotNull { r -> c.recurring.view(r)?.let { v -> v to (names[v.template.accountId] ?: "NPR") } }
            .sortedWith(compareBy({ !it.first.rule.active }, { it.first.next }))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Per rule: missing payments and the next one to pay (a Due entry, or the next date to pay early). */
    val status: StateFlow<Map<String, RuleStatus>> = combine(c.recurring.rules, c.recurring.allLinked) { rules, linked ->
        val byRule = linked.groupBy { it.recurringId }
        rules.associate { r ->
            val t = c.recurring.timeline(r, byRule[r.id].orEmpty())
            r.id to RuleStatus(t.count { it.state == app.khutru.data.PaymentState.MISSING },
                t.firstOrNull { it.state == app.khutru.data.PaymentState.DUE || it.state == app.khutru.data.PaymentState.UPCOMING })
        }
    }.flowOn(kotlinx.coroutines.Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory { initializer { RecurringListViewModel(container()) } }
    }
}

data class RuleStatus(val missing: Int, val next: app.khutru.data.ScheduledPayment?)

fun describe(rule: RecurringRuleEntity, d: Display): String {
    val n = rule.interval
    val unit = when (rule.freq) {
        "DAILY", "CUSTOM_DAYS" -> if (n == 1) "Every day" else "Every $n days"
        "WEEKLY" -> if (n == 1) "Every week" else "Every $n weeks"
        "YEARLY" -> if (n == 1) "Every year" else "Every $n years"
        else -> if (n == 1) "Every month" else "Every $n months"
    }
    val cal = if ((rule.freq == "MONTHLY" || rule.freq == "YEARLY") && rule.calendar == "BS") " (BS)" else ""
    return unit + cal
}

@Composable
fun RecurringListScreen(
    onBack: () -> Unit, onEdit: (String?) -> Unit, onPay: (ruleId: String, date: LocalDate) -> Unit = { _, _ -> },
    onOpenEntry: (String) -> Unit = {}, vm: RecurringListViewModel = viewModel(factory = RecurringListViewModel.Factory),
) {
    val rules by vm.rules.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    val d = LocalDisplay.current
    val context = LocalContext.current
    // Reminders need the notification permission on Android 13+. Asked only when the user taps "Turn on" (never on
    // opening the page); if Android will not ask again, the button opens the app's notification settings.
    fun allowed() = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    var remindersOn by remember { mutableStateOf(allowed()) }
    var askedOnce by remember { mutableStateOf(false) }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> remindersOn = ok; askedOnce = true }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) { remindersOn = allowed(); onPauseOrDispose { } }
    val (subs, others) = rules.partition { it.first.template.subscription }
    KPage(
        title = "Bills & subscriptions",
        onBack = onBack,
        floatingActionButton = {
            if (rules.isNotEmpty()) ExtendedFloatingActionButton(onClick = { onEdit(null) }, icon = { Icon(Icons.Filled.Add, null) },
                text = { Text("New bill") })
        },
    ) {
        if (rules.isEmpty()) item(key = "empty") {
            KCard {
                EmptyState(Icons.Filled.EventRepeat, "No bills yet",
                    "Rent, EMI, school fees, Netflix… Each shows on Home when due. Nothing is paid until you tap Pay.") {
                    Button(onClick = { onEdit(null) }) { Text("Add a bill") }
                }
            }
        }
        if (rules.isNotEmpty() && !remindersOn) item(key = "reminders") {
            KCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.NotificationsOff, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(12.dp))
                    Text("Reminders are off", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    FilledTonalButton(onClick = {
                        val activity = context as? android.app.Activity
                        val canAsk = activity == null || !askedOnce || androidx.core.app.ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.POST_NOTIFICATIONS)
                        if (canAsk) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        else context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName))
                    }) { Text("Turn on") }
                }
            }
        }
        if (subs.isNotEmpty()) {
            val home = d.settings.homeCurrency
            val active = subs.filter { it.first.rule.active && it.second == home }
            val perMonth = active.sumOf { app.khutru.data.monthlyCost(it.first.template.amount, it.first.rule.freq, it.first.rule.interval) }
            item(key = "subs-h") { KSectionLabel("Subscriptions") }
            item(key = "subs") {
                KCard {
                    KCardTitle(d.money(perMonth) + " a month", "${active.size} active · ${d.money(perMonth * 12)} a year")
                    subs.forEach { (v, ccyCode) -> KDivider(); RuleRow(v, ccyCode, status[v.rule.id], onEdit, onPay, onOpenEntry) }
                }
            }
        }
        if (others.isNotEmpty()) {
            if (subs.isNotEmpty()) item(key = "others-h") { KSectionLabel("Bills & payments") }
            item(key = "others") {
                KCard {
                    others.forEachIndexed { i, (v, ccyCode) ->
                        if (i > 0) KDivider()
                        RuleRow(v, ccyCode, status[v.rule.id], onEdit, onPay, onOpenEntry)
                    }
                }
            }
        }
    }
}

@Composable
private fun RuleRow(v: RecurringView, ccyCode: String, st: RuleStatus?, onEdit: (String?) -> Unit,
                    onPay: (String, LocalDate) -> Unit, onOpenEntry: (String) -> Unit) {
    val d = LocalDisplay.current
    val ccy = d.currency(ccyCode)
    // Name and amount on one line; when it repeats and what is missing under it, with Pay at the end.
    Row(Modifier.fillMaxWidth().cardRow().heightIn(min = 56.dp).clickable { onEdit(v.rule.id) }.padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(v.rule.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium,
                    maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                Text(d.money(v.template.amount, ccy), style = MaterialTheme.typography.titleMedium)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(describe(v.rule, d) + (v.next?.let { " · next " + d.shortDate(it) } ?: if (!v.rule.active) " · paused" else " · ended"),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if ((st?.missing ?: 0) > 0) Text("${st!!.missing} missing payment${if (st.missing == 1) "" else "s"}",
                        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
                }
                st?.next?.takeIf { v.rule.active }?.let { n ->
                    TextButton(onClick = { n.entry?.let { onOpenEntry(it.id) } ?: onPay(v.rule.id, n.date) },
                        contentPadding = PaddingValues(horizontal = 8.dp), modifier = Modifier.padding(start = 4.dp)) {
                        Text(if (n.state == app.khutru.data.PaymentState.DUE) "Pay" else "Pay early")
                    }
                }
            }
        }
    }
}

/** Top-right overflow menu with one "Delete…" entry. */
@Composable
private fun DeleteMenu(label: String, onDelete: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Filled.MoreVert, "More actions") }
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem(text = { Text(label, color = MaterialTheme.colorScheme.error) }, onClick = { open = false; onDelete() })
        }
    }
}

// ---------------- edit ----------------

data class RecurringForm(
    val loaded: Boolean = false,
    val isNew: Boolean = true,
    val id: String = newId(),
    val name: String = "",
    val type: TxnType = TxnType.EXPENSE,
    val amount: String = "",
    val accountId: String? = null,
    val toAccountId: String? = null,
    val categoryId: String? = null,
    val freq: Frequency = Frequency.MONTHLY,
    val interval: String = "1",
    val calendar: CalendarMode = CalendarMode.BS,
    val start: LocalDate = LocalDate.now(),
    val end: LocalDate? = null,
    val remindDays: Int = 0,
    val active: Boolean = true,
    val subscription: Boolean = false,
    val error: String? = null,
    val saved: Boolean = false,
)

class EditRecurringViewModel(private val c: AppContainer, handle: SavedStateHandle) : ViewModel() {
    private val editId: String? = handle.get<String>("id")
    private val zone = ZoneId.systemDefault()
    private var original: RecurringRuleEntity? = null
    private val _form = MutableStateFlow(RecurringForm())
    val form = _form.asStateFlow()
    val accounts = c.accounts.accounts.map { l -> l.filter { !it.archived } }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val categories = c.categories.categories.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    init {
        viewModelScope.launch {
            val accs = c.accounts.accounts.first().filter { !it.archived }
            val cal = c.settings.display.first().calendar
            val r = editId?.let { c.recurring.get(it) }
            original = r
            val t = r?.let { c.recurring.template(it) }
            _form.value = if (r == null || t == null) RecurringForm(loaded = true, accountId = accs.firstOrNull()?.id, calendar = cal)
            else {
                val ccy = Currencies.find(accs.firstOrNull { it.id == t.accountId }?.currency ?: "NPR") ?: Currencies.NPR
                RecurringForm(
                    loaded = true, isNew = false, id = r.id, name = r.name, type = t.type,
                    amount = t.amount.toMajorUnits(ccy).stripTrailingZeros().toPlainString(),
                    accountId = t.accountId, toAccountId = t.toAccountId, categoryId = t.lines.singleOrNull()?.categoryId,
                    freq = runCatching { Frequency.valueOf(r.freq) }.getOrDefault(Frequency.MONTHLY),
                    interval = r.interval.toString(), calendar = if (r.calendar == "BS") CalendarMode.BS else CalendarMode.AD,
                    start = Instant.ofEpochMilli(r.anchorDate).atZone(zone).toLocalDate(),
                    end = r.endDate?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() },
                    remindDays = r.remindDaysBefore, active = r.active, subscription = t.subscription,
                )
            }
        }
    }

    /** Every scheduled payment of the saved rule, with what pays it. */
    val payments: StateFlow<List<app.khutru.data.ScheduledPayment>> =
        (if (editId == null) kotlinx.coroutines.flow.flowOf(emptyList()) else combine(c.recurring.rules, c.recurring.entries(editId)) { rules, entries ->
            rules.firstOrNull { it.id == editId }?.let { c.recurring.timeline(it, entries) } ?: emptyList()
        }).flowOn(kotlinx.coroutines.Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    /** Existing entries that look like the missing payments. */
    val matches = MutableStateFlow<Map<LocalDate, app.khutru.data.PaymentMatch>>(emptyMap())

    init {
        if (editId != null) viewModelScope.launch {
            payments.collect { list ->
                val r = c.recurring.get(editId) ?: return@collect
                val missing = list.filter { it.state == app.khutru.data.PaymentState.MISSING }.map { it.date }
                matches.value = c.recurring.suggestions(r, missing).associateBy { it.date }
            }
        }
    }

    fun link(m: app.khutru.data.PaymentMatch) = viewModelScope.launch { c.txns.linkRecurring(m.entry.txn.id, editId, m.date.toEpochDay()) }
    fun linkAll() = viewModelScope.launch { matches.value.values.forEach { m -> c.txns.linkRecurring(m.entry.txn.id, editId, m.date.toEpochDay()) } }
    fun skip(date: LocalDate) = viewModelScope.launch { c.recurring.get(editId ?: return@launch)?.let { c.recurring.skipPayment(it, date) } }

    fun update(f: (RecurringForm) -> RecurringForm) = _form.update { f(it).copy(error = null) }

    private fun fail(m: String) = _form.update { it.copy(error = m) }
    private fun millis(d: LocalDate) = d.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()

    fun save() = viewModelScope.launch {
        val f = _form.value
        val acc = accounts.value.firstOrNull { it.id == f.accountId } ?: return@launch fail("Choose an account")
        val ccy = Currencies.find(acc.currency) ?: Currencies.NPR
        val amount = (AmountExpression.evaluate(f.amount) as? ExprResult.Success)?.toMinor(ccy)?.takeIf { it > 0 }
            ?: return@launch fail("Enter an amount")
        if (f.type == TxnType.TRANSFER && (f.toAccountId == null || f.toAccountId == f.accountId)) return@launch fail("Choose where the money goes")
        val interval = f.interval.toIntOrNull()?.takeIf { it in 1..365 } ?: return@launch fail("Repeat interval must be 1–365")
        if (f.end != null && f.end.isBefore(f.start)) return@launch fail("End date is before the start date")
        val name = f.name.trim().ifEmpty { return@launch fail("Give it a name, e.g. Rent") }
        val template = TxnTemplate(
            type = f.type, accountId = acc.id, toAccountId = f.toAccountId.takeIf { f.type == TxnType.TRANSFER },
            amount = amount, title = name,
            lines = if (f.type == TxnType.TRANSFER) emptyList() else listOf(TemplateLine(f.categoryId, amount)),
            subscription = f.subscription && f.type == TxnType.EXPENSE,
        )
        val o = original
        val scheduleChanged = o == null || o.freq != f.freq.name || o.interval != interval || o.anchorDate != millis(f.start) ||
            o.calendar != f.calendar.name
        // A changed schedule restarts generation from today, so old dates are not re-created.
        val generatedThrough = when {
            o == null -> null
            scheduleChanged -> millis(LocalDate.now(zone).minusDays(1)).coerceAtLeast(millis(f.start.minusDays(1)))
            else -> o.generatedThrough
        }
        c.recurring.save(RecurringRuleEntity(
            id = f.id, ownerId = o?.ownerId ?: "", name = name, templateJson = c.recurring.encode(template),
            freq = f.freq.name, interval = interval, anchorDate = millis(f.start), calendar = f.calendar.name,
            endDate = f.end?.let(::millis), remindDaysBefore = f.remindDays, generatedThrough = generatedThrough,
            active = f.active, createdAt = 0, updatedAt = 0, createdBy = "", updatedBy = "",
        ))
        c.recurring.generateDue()
        _form.update { it.copy(saved = true) }
    }

    fun delete() = viewModelScope.launch {
        c.recurring.delete(_form.value.id)
        _form.update { it.copy(saved = true) }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory { initializer { EditRecurringViewModel(container(), createSavedStateHandle()) } }
    }
}

@Composable
fun EditRecurringScreen(
    onDone: () -> Unit, onPay: (ruleId: String, date: LocalDate) -> Unit = { _, _ -> }, onOpenEntry: (String) -> Unit = {},
    vm: EditRecurringViewModel = viewModel(factory = EditRecurringViewModel.Factory),
) {
    val f by vm.form.collectAsStateWithLifecycle()
    val payments by vm.payments.collectAsStateWithLifecycle()
    val matches by vm.matches.collectAsStateWithLifecycle()
    var showAllPayments by remember { mutableStateOf(false) }
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    val d = LocalDisplay.current
    var pickCategory by remember { mutableStateOf(false) }
    var pickDate by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(f.saved) { if (f.saved) onDone() }
    if (!f.loaded) return
    val catById = categories.associateBy { it.id }

    val transfer = f.type == TxnType.TRANSFER
    val calendarBased = f.freq == Frequency.MONTHLY || f.freq == Frequency.YEARLY
    val n = f.interval.toIntOrNull() ?: 1
    val unit = when (f.freq) { Frequency.WEEKLY -> "weeks"; Frequency.YEARLY -> "years"; Frequency.MONTHLY -> "months"; else -> "days" }
    val category = f.categoryId?.let { catById[it] }
    val optionsSet = listOfNotNull(
        when (f.type) { TxnType.INCOME -> "Income"; TxnType.TRANSFER -> "Transfer"; else -> null },
        category?.name?.takeIf { !transfer },
        "Subscription".takeIf { f.subscription && f.type == TxnType.EXPENSE },
        "Every $n $unit".takeIf { n > 1 },
        (if (f.calendar == CalendarMode.BS) "Nepali months" else "English months").takeIf { calendarBased && f.calendar != d.settings.calendar },
        f.end?.let { "Ends " + d.shortDate(it) },
        when (f.remindDays) { 0 -> null; 1 -> "Due 1 day before"; 7 -> "Due 1 week before"; else -> "Due ${f.remindDays} days before" },
        "Paused".takeIf { !f.active },
    )

    KPage(
        title = if (f.isNew) "New bill" else "Edit bill",
        subtitle = if (f.isNew) "Khutru reminds you when it's due; nothing is paid automatically" else null,
        onBack = onDone,
        actions = { if (!f.isNew) DeleteMenu("Delete bill", vm::delete) },
        bottomBar = { KBottomAction("Save bill", vm::save) },
    ) {
        item(key = "main") {
            KCard {
                KField(f.name, { v -> vm.update { it.copy(name = v) } }, "Name", placeholder = "e.g. Rent, Internet, Netflix")
                KField(f.amount, { v -> vm.update { it.copy(amount = v) } }, "Amount", number = true)
                Text(if (transfer) "From" else "Paid from", style = MaterialTheme.typography.labelLarge)
                // Bills are paid from everyday accounts: loan and locked accounts (SSF, FD) only clutter the choice, unless
                // this bill already uses one, or it is a transfer (e.g. a monthly saving into an FD).
                val everyday = if (transfer) accounts else accounts.filter {
                    (it.kind != app.khutru.data.db.AccountKind.LOAN && !it.locked) || it.id == f.accountId }
                AccountChips(everyday, f.accountId) { id -> vm.update { it.copy(accountId = id) } }
                if (transfer) {
                    Text("To", style = MaterialTheme.typography.labelLarge)
                    AccountChips(accounts.filter { it.id != f.accountId }, f.toAccountId) { id -> vm.update { it.copy(toAccountId = id) } }
                }
                f.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            }
        }
        item(key = "when") {
            KCard {
                Text("How often", style = MaterialTheme.typography.labelLarge)
                KChoiceChips(listOf(Frequency.MONTHLY to "Monthly", Frequency.WEEKLY to "Weekly", Frequency.YEARLY to "Yearly", Frequency.DAILY to "Every few days"),
                    f.freq, { fr -> vm.update { it.copy(freq = fr) } })
                // One short line: the repeat day. (Past payments can be linked after saving, from the bill's page.)
                KNavRow("First payment", subtitle = if (calendarBased) repeatHint(f).substringBefore(':') else null,
                    value = dateIn(f.start, f.calendar)) { pickDate = "start" }
            }
        }
        item(key = "more") {
            KMoreOptions(summary = optionsSet.joinToString(" · "), initiallyOpen = !f.isNew && optionsSet.isNotEmpty()) {
                Text("Kind", style = MaterialTheme.typography.labelLarge)
                KChoiceChips(listOf(TxnType.EXPENSE to "Expense", TxnType.INCOME to "Income", TxnType.TRANSFER to "Transfer"),
                    f.type, { t -> vm.update { it.copy(type = t, categoryId = null) } })
                if (!transfer) {
                    Text("Category", style = MaterialTheme.typography.labelLarge)
                    CategoryField(category, catById) { pickCategory = true }
                }
                if (f.type == TxnType.EXPENSE) KToggleRow("Subscription", f.subscription, { v -> vm.update { it.copy(subscription = v) } },
                    subtitle = "Netflix, Spotify, iCloud…")
                KField(f.interval, { v -> vm.update { it.copy(interval = v.filter(Char::isDigit).take(3)) } }, "Repeat every ($unit)",
                    hint = "1 = every ${unit.removeSuffix("s")}; 3 = every 3 $unit", number = true)
                if (calendarBased) {
                    Text("Months follow", style = MaterialTheme.typography.labelLarge)
                    KChoiceChips(listOf(CalendarMode.BS to "Nepali (BS)", CalendarMode.AD to "English (AD)"), f.calendar,
                        { m -> vm.update { it.copy(calendar = m) } })
                }
                Text("Show as due", style = MaterialTheme.typography.labelLarge)
                KChoiceChips(listOf(0 to "On the day", 1 to "1 day before", 3 to "3 days before", 7 to "1 week before"), f.remindDays,
                    { v -> vm.update { it.copy(remindDays = v) } })
                KNavRow("Ends", value = f.end?.let { d.date(it) } ?: "Never") { pickDate = "end" }
                if (f.end != null) TextButton(onClick = { vm.update { it.copy(end = null) } }) { Text("Remove end date") }
                if (!f.isNew) KToggleRow("Active", f.active, { v -> vm.update { it.copy(active = v) } },
                    subtitle = "Turn off to pause it without deleting")
            }
        }
        if (!f.isNew && payments.isNotEmpty()) item(key = "payments") {
            KCard { PaymentsSection(f, payments, matches, showAllPayments, { showAllPayments = it }, vm, onPay, onOpenEntry) }
        }
    }

    if (pickCategory) CategoryPickerSheet(
        categories = categories.filter { it.type == (if (f.type == TxnType.INCOME) CategoryType.INCOME else CategoryType.EXPENSE) && !it.archived },
        onDismiss = { pickCategory = false },
        onPick = { id -> vm.update { it.copy(categoryId = id) }; pickCategory = false },
    )
    pickDate?.let { which ->
        KDatePickerDialog(if (which == "start") f.start else (f.end ?: f.start), onDismiss = { pickDate = null },
            calendar = if (f.freq == Frequency.MONTHLY || f.freq == Frequency.YEARLY) f.calendar else null) { date ->
            vm.update { if (which == "start") it.copy(start = date) else it.copy(end = date) }
            pickDate = null
        }
    }
}

/** A date in the rule's own calendar, e.g. "15 Poush 2082" or "15 Jan 2026", whatever the display setting. */
private fun dateIn(d: LocalDate, cal: CalendarMode): String =
    if (cal == CalendarMode.BS) d.toBsDate().let { b -> "${b.day} ${app.khutru.core.calendar.BsNames.monthName(b.month)} ${b.year}" }
    else d.format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", java.util.Locale.ENGLISH))

/** "Repeats on day 15 of each Nepali month: 15 Poush, 15 Magh, 15 Falgun…" for the chosen start date. */
private fun repeatHint(f: RecurringForm): String {
    val next = (0 until 3).map { i ->
        if (f.calendar == CalendarMode.BS) {
            val b = f.start.toBsDate()
            val m = (b.month - 1 + i * (if (f.freq == Frequency.YEARLY) 12 else 1)) % 12 + 1
            "${b.day} ${app.khutru.core.calendar.BsNames.monthName(m)}"
        } else {
            val d = if (f.freq == Frequency.YEARLY) f.start.plusYears(i.toLong()) else f.start.plusMonths(i.toLong())
            d.format(java.time.format.DateTimeFormatter.ofPattern(if (f.freq == Frequency.YEARLY) "d MMM yyyy" else "d MMM", java.util.Locale.ENGLISH))
        }
    }
    val day = if (f.calendar == CalendarMode.BS) f.start.toBsDate().day else f.start.dayOfMonth
    val unit = if (f.freq == Frequency.YEARLY) "year" else (if (f.calendar == CalendarMode.BS) "Nepali month" else "English month")
    return "Day $day of each $unit: ${next.joinToString(", ")}…"
}

/** The rule's payments, newest first: paid, due, skipped, missing (with a suggested entry) and the next one. */
@Composable
private fun PaymentsSection(
    f: RecurringForm, payments: List<app.khutru.data.ScheduledPayment>, matches: Map<LocalDate, app.khutru.data.PaymentMatch>,
    showAll: Boolean, setShowAll: (Boolean) -> Unit, vm: EditRecurringViewModel,
    onPay: (String, LocalDate) -> Unit, onOpenEntry: (String) -> Unit,
) {
    val d = LocalDisplay.current
    val ccy = d.currency(vm.accounts.value.firstOrNull { it.id == f.accountId }?.currency)
    val count = payments.groupingBy { it.state }.eachCount()
    KCardTitle("Payments", listOfNotNull(
        count[app.khutru.data.PaymentState.PAID]?.let { "$it paid" },
        count[app.khutru.data.PaymentState.DUE]?.let { "$it due" },
        count[app.khutru.data.PaymentState.SKIPPED]?.let { "$it skipped" },
        count[app.khutru.data.PaymentState.MISSING]?.let { "$it missing" },
    ).joinToString(" · "))
    if (matches.isNotEmpty()) androidx.compose.material3.OutlinedButton(onClick = vm::linkAll) {
        Text("Link ${matches.size} matching ${if (matches.size == 1) "entry" else "entries"}")
    }
    val shown = payments.reversed().let { if (showAll) it else it.take(8) }
    shown.forEach { p ->
        val (label, color) = when (p.state) {
            app.khutru.data.PaymentState.PAID -> "Paid" to MaterialTheme.colorScheme.primary
            app.khutru.data.PaymentState.DUE -> "Due" to MaterialTheme.colorScheme.tertiary
            app.khutru.data.PaymentState.SKIPPED -> "Skipped" to MaterialTheme.colorScheme.onSurfaceVariant
            app.khutru.data.PaymentState.MISSING -> "Missing" to MaterialTheme.colorScheme.error
            app.khutru.data.PaymentState.UPCOMING -> "Next" to MaterialTheme.colorScheme.secondary
        }
        androidx.compose.material3.Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer,
            onClick = { p.entry?.let { onOpenEntry(it.id) } }, enabled = p.entry != null, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(dateIn(p.date, f.calendar), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    Text(label, color = color, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                }
                p.entry?.takeIf { p.state == app.khutru.data.PaymentState.PAID }?.let { e ->
                    val paidOn = Instant.ofEpochMilli(e.date).atZone(ZoneId.systemDefault()).toLocalDate()
                    Text(d.money(e.amount, ccy) + (if (paidOn != p.date) " · paid " + d.shortDate(paidOn) else ""),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                when (p.state) {
                    app.khutru.data.PaymentState.MISSING -> {
                        matches[p.date]?.let { m ->
                            Text("Looks like: " + m.entry.txn.title.ifBlank { "entry" } + " · " + d.money(m.entry.txn.amount, ccy) + " on " +
                                d.shortDate(Instant.ofEpochMilli(m.entry.txn.date).atZone(ZoneId.systemDefault()).toLocalDate()),
                                style = MaterialTheme.typography.bodySmall)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            matches[p.date]?.let { m -> TextButton(onClick = { vm.link(m) }) { Text("Link") } }
                            TextButton(onClick = { onPay(f.id, p.date) }) { Text("Add payment") }
                            TextButton(onClick = { vm.skip(p.date) }) { Text("Not needed") }
                        }
                    }
                    app.khutru.data.PaymentState.DUE -> TextButton(onClick = { p.entry?.let { onOpenEntry(it.id) } }) { Text("Pay") }
                    app.khutru.data.PaymentState.UPCOMING -> TextButton(onClick = { onPay(f.id, p.date) }) { Text("Pay early") }
                    else -> {}
                }
            }
        }
    }
    if (payments.size > 8) TextButton(onClick = { setShowAll(!showAll) }) { Text(if (showAll) "Show fewer" else "Show all ${payments.size}") }
}
