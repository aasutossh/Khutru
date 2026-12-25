package app.khutru.ui.home

import app.khutru.ui.components.cardRow
import app.khutru.ui.components.KToggleRow
import app.khutru.ui.components.KNavRow
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.PersonOff
import androidx.compose.material.icons.filled.Warning
import app.khutru.data.db.TxnWithLines
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.MoreVert
import sh.calvin.reorderable.ReorderableItem
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Work
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.khutru.data.db.AccountKind
import app.khutru.settings.Feature
import app.khutru.ui.components.DonutSlice
import app.khutru.ui.components.IconBadge
import app.khutru.ui.components.KCard
import app.khutru.ui.components.KCardTitle
import app.khutru.ui.components.KDivider
import app.khutru.ui.components.KIcons
import app.khutru.ui.components.KSectionLabel
import app.khutru.ui.components.LabeledDonut
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.components.MoneyColors
import app.khutru.ui.components.colorOf
import app.khutru.ui.reports.ChartPalette
import app.khutru.ui.txn.TxnRow
import java.time.LocalDate
import app.khutru.ui.i18n.t
import app.khutru.ui.i18n.tCount

/**
 * Home: a dashboard of ready-made widgets (spending, accounts, budgets, bills…) that the user orders, shows and hides
 * with Edit home (sliders icon, the button at the end, or a long press on any widget). New users also get a short
 * Getting started checklist.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    onAddAccount: () -> Unit,
    onOpenAccount: (String) -> Unit,
    onOpenTxn: (String) -> Unit,
    onSeeAllActivity: () -> Unit,
    onTogglePrivacy: () -> Unit,
    contentPadding: PaddingValues,
    onOpenInbox: () -> Unit = {},
    onOpenBudgets: () -> Unit = {},
    onOpenBudget: (String) -> Unit = {},
    onOpenGoals: () -> Unit = {},
    onOpenGoal: (String) -> Unit = {},
    onOpenSalary: () -> Unit = {},
    onOpenFocus: (kind: String, id: String) -> Unit = { _, _ -> },
    onOpenReports: () -> Unit = {},
    onAddEntry: () -> Unit = {},
    onOpenTag: (String) -> Unit = {},
    onOpenBills: () -> Unit = {},
    /** Sync settings, where an email is added to an account made without one. */
    onOpenSync: () -> Unit = {},
    onOpenUpdates: () -> Unit = {},
    /** Opens the Entries list for a ready route (Routes.entries). */
    onOpenEntries: (String) -> Unit = {},
    vm: HomeViewModel = viewModel(factory = HomeViewModel.Factory),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    // Tells Android when Home shows real data ("Fully drawn" in logcat), so start-up speed can be measured in any build.
    androidx.activity.compose.ReportDrawnWhen { state.loaded }
    androidx.compose.runtime.SideEffect { app.khutru.startupMark(if (state.loaded) "home composed with data" else "home composed, waiting for data") }
    val layout by vm.layout.collectAsStateWithLifecycle()
    val features = app.khutru.settings.LocalFeatures.current
    val d = LocalDisplay.current
    var editing by rememberSaveable { mutableStateOf(false) }
    val edit = { editing = true }
    val shown = layout.shown(features)

    // The status bar gets the page colour behind it, so cards scrolling up do not run under the clock and icons.
    app.khutru.ui.components.KRefreshBox(Modifier.fillMaxSize(), belowStatusBar = true) {
    LazyColumn(Modifier.fillMaxSize().padding(contentPadding), contentPadding = PaddingValues(bottom = 112.dp)) {
        item(key = "header") {
            // With the greeting the icons line up with its top line; without it the date is the heading, centred on them.
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 8.dp, top = 16.dp, bottom = 4.dp),
                verticalAlignment = if (layout.greeting) Alignment.Top else Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    val today = LocalDate.now()
                    Text(app.khutru.core.calendar.BsNames.weekdayName(today.dayOfWeek,
                        if (d.settings.nepaliLanguage) app.khutru.core.calendar.CalendarLanguage.NE else app.khutru.core.calendar.CalendarLanguage.EN) +
                        ", " + d.date(today),
                        style = if (layout.greeting) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleLarge,
                        color = if (layout.greeting) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
                    if (layout.greeting) {
                        val payday by vm.payday.collectAsStateWithLifecycle()
                        // Worked out again when Home comes back into view, so it follows the time of day.
                        val greeting = remember(LocalDate.now(), java.time.LocalTime.now().hour, payday?.date) {
                            Greeting.of(LocalDate.now(), java.time.LocalTime.now(), payday?.date == LocalDate.now())
                        }
                        Text(greeting, style = MaterialTheme.typography.headlineLarge)
                    }
                }
                RoundIcon(if (d.settings.privacyMode) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                    if (d.settings.privacyMode) t("Show amounts") else t("Hide amounts"), onTogglePrivacy)
                RoundIcon(Icons.Filled.Tune, t("Edit home"), edit)
            }
        }
        item(key = "no-email") { app.khutru.ui.settings.NoEmailWarning(onAddEmail = onOpenSync) }
        item(key = "update") { app.khutru.ui.settings.UpdateCard(onOpen = onOpenUpdates) }
        item(key = "sync") { SyncCard() }
        item(key = "start") { GettingStarted(vm, state, onAddAccount, onOpenInbox, onAddEntry, onOpenBudgets, onOpenSalary) }
        shown.forEach { w ->
            item(key = w.name) {
                // No long-press menu on the cards themselves (other money apps don't have one either: a card's tap
                // already goes where it leads, and layout changes live in Edit home). Long-press is kept for items
                // where it saves steps, e.g. a recent entry (Add again, Delete).
                val edit: (() -> Unit)? = null
                Box(Modifier.animateItem()) {
                    when (w) {
                        HomeWidget.ATTENTION -> AttentionWidget(vm, state, onOpenEntries, onOpenAccount)
                        HomeWidget.REVIEW -> ReviewWidget(vm, onOpenInbox, edit)
                        HomeWidget.PAYDAY -> PaydayWidget(vm, onOpenSalary, edit)
                        HomeWidget.FLOW -> FlowWidget(vm, state, onOpenReports, edit)
                        HomeWidget.CATEGORIES -> CategoriesWidget(vm, onOpenFocus, onOpenEntries, edit)
                        HomeWidget.ACCOUNTS -> AccountsWidget(state, layout.accountsOptions(), onOpenAccount, onAddAccount, edit)
                        HomeWidget.BALANCE_LINE -> BalanceLineWidget(vm, layout, state.accountNames, onOpenAccount, onOpenEntries)
                        HomeWidget.BUDGETS -> BudgetsWidget(vm, layout.budgetsOptions(), onOpenBudgets, onOpenBudget, edit)
                        HomeWidget.GOALS -> GoalsWidget(vm, onOpenGoals, onOpenGoal, edit)
                        HomeWidget.UPCOMING -> UpcomingWidget(vm, state, onOpenTxn, onOpenBills, edit)
                        HomeWidget.PEOPLE -> PeopleWidget(vm, onOpenFocus, onOpenEntries, edit)
                        HomeWidget.RECENT -> RecentWidget(vm, state, onOpenTxn, onSeeAllActivity, edit)
                        HomeWidget.TAG -> TagWidget(vm, onOpenTag, edit)
                        HomeWidget.TREND -> if (state.trend.isNotEmpty()) Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).clip(MaterialTheme.shapes.large)
                            .combinedClickable(onClick = onOpenReports, onLongClick = edit)) {
                            app.khutru.ui.reports.CashFlowTrendCard(state.trend, d.home) { b, income ->
                                onOpenEntries(app.khutru.ui.reports.entriesRoute(if (income) t("Money in · {0}", d.month(b.period.start)) else t("Spending · {0}", d.month(b.period.start)),
                                    b.period.range, if (income) app.khutru.data.db.TxnType.INCOME else app.khutru.data.db.TxnType.EXPENSE))
                            }
                        }
                        HomeWidget.HEATMAP -> HeatmapWidget(state, onOpenEntries, edit)
                        HomeWidget.NET_WORTH -> NetWorthWidget(state, onOpenReports, edit)
                    }
                }
            }
        }
    }
    Spacer(Modifier.fillMaxWidth().windowInsetsTopHeight(androidx.compose.foundation.layout.WindowInsets.statusBars)
        .background(MaterialTheme.colorScheme.background))
    }
    if (editing) {
        val budgets by vm.budgets.collectAsStateWithLifecycle()
        EditHomeSheet(layout, state.accounts, budgets.filter { it.progress.status != app.khutru.core.budget.BudgetStatus.ENDED },
            onChange = vm::setLayout, onDone = { editing = false })
    }
}

@Composable
private fun RoundIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.padding(start = 4.dp).size(48.dp)) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerLowest, modifier = Modifier.size(44.dp)) {
            Box(contentAlignment = Alignment.Center) { Icon(icon, label, Modifier.size(22.dp)) }
        }
    }
}

/**
 * Edit home: drag widgets by their handle (or long-press a row) to reorder, remove with the red button, and add
 * from the list below. Changes are kept locally while dragging and saved as they happen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditHomeSheet(layout: HomeLayout, accounts: List<AccountRow>, budgets: List<app.khutru.data.BudgetCard>,
                          onChange: (HomeLayout) -> Unit, onDone: () -> Unit) {
    val features = app.khutru.settings.LocalFeatures.current
    // Local copy: dragging updates it on every step without waiting for the saved setting to come back.
    var local by remember { mutableStateOf(layout) }
    fun set(l: HomeLayout) { local = l; onChange(l) }
    // The card whose options (⋮) are open, if any.
    var optionsFor by remember { mutableStateOf<HomeWidget?>(null) }
    optionsFor?.let { w -> CardOptionsSheet(w, local, accounts, budgets, onChange = { set(it) }, onDismiss = { optionsFor = null }) }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val reorder = sh.calvin.reorderable.rememberReorderableLazyListState(listState) { from, to ->
        val a = (from.key as? String)?.removePrefix("on-")?.let { k -> HomeWidget.entries.firstOrNull { it.name == k } }
        val b = (to.key as? String)?.removePrefix("on-")?.let { k -> HomeWidget.entries.firstOrNull { it.name == k } }
        if (a != null && b != null && (to.key as String).startsWith("on-")) set(local.moveTo(a, b))
        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.SegmentFrequentTick)
    }
    // Swipe-down-to-close is off so a drag inside never closes the sheet; Done, Back or a tap outside close it.
    // A reorderable lazy list, so not a KSheet (its content scrolls as one column); styled to match it.
    ModalBottomSheet(onDismissRequest = onDone, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        sheetGesturesEnabled = false, dragHandle = null) {
        LazyColumn(Modifier.fillMaxWidth(), state = listState, contentPadding = PaddingValues(top = 20.dp, bottom = 32.dp)) {
            item(key = "head") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(t("Edit home"), Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                    Button(onClick = onDone) { Text(t("Done")) }
                }
            }
            // The same checklist as "Adding an entry": ticked cards show on Home in this order (drag ⠿ to change it),
            // unticked ones are listed below to tick.
            item(key = "greeting") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                    .clickable(role = androidx.compose.ui.semantics.Role.Checkbox) { set(local.toggleGreeting()) }.heightIn(min = 56.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Checkbox(local.greeting, { set(local.toggleGreeting()) })
                    Text(t("Greeting at the top"), style = MaterialTheme.typography.bodyLarge)
                }
            }
            val on = local.shown(features)
            item(key = "on-label") { KSectionLabel(t("Cards, in order")) }
            items(on, key = { "on-" + it.name }) { w ->
                ReorderableItem(reorder, key = "on-" + w.name) { dragging ->
                    val i = on.indexOf(w)
                    Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp), shape = MaterialTheme.shapes.medium,
                        shadowElevation = if (dragging) 8.dp else 0.dp,
                        color = if (dragging) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainerLowest) {
                        Row(with(this@ReorderableItem) { Modifier.longPressDraggableHandle() }.fillMaxWidth().heightIn(min = 60.dp)
                            .clickable(role = androidx.compose.ui.semantics.Role.Checkbox) { set(local.toggle(w)) }
                            .semantics {
                                // TalkBack cannot drag: offer the same moves as actions.
                                customActions = listOfNotNull(
                                    if (i > 0) androidx.compose.ui.semantics.CustomAccessibilityAction(t("Move up")) { set(local.move(w, -1, features)); true } else null,
                                    if (i < on.size - 1) androidx.compose.ui.semantics.CustomAccessibilityAction(t("Move down")) { set(local.move(w, 1, features)); true } else null,
                                )
                            },
                            verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.material3.Checkbox(true, { set(local.toggle(w)) })
                            Column(Modifier.weight(1f)) {
                                Text(t(w.title), style = MaterialTheme.typography.bodyLarge)
                                Text(t(w.description), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (w.configurable) IconButton(onClick = { optionsFor = w }) {
                                Icon(Icons.Filled.MoreVert, t("Options for {0}", t(w.title)), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            IconButton(onClick = {}, modifier = with(this@ReorderableItem) { Modifier.draggableHandle() }) {
                                Icon(Icons.Filled.DragIndicator, t("Drag to reorder {0}", t(w.title)), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
            items(local.addable(features), key = { "off-" + it.name }) { w ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp).clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.6f))
                    .clickable(role = androidx.compose.ui.semantics.Role.Checkbox) { set(local.toggle(w)) }.heightIn(min = 60.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Checkbox(false, { set(local.toggle(w)) })
                    Column(Modifier.weight(1f).padding(end = 16.dp)) {
                        Text(t(w.title), style = MaterialTheme.typography.bodyLarge)
                        Text(t(w.description), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (local != HomeLayout.DEFAULT) item(key = "reset") {
                TextButton(onClick = { set(HomeLayout.DEFAULT) }, modifier = Modifier.padding(start = 12.dp, top = 8.dp)) { Text(t("Back to the standard layout")) }
            }
        }
    }
}

/** First days: the few steps that make Khutru useful, ticked off as they are done. Closes for good with ✕. */
@Composable
private fun GettingStarted(vm: HomeViewModel, state: HomeState, onAddAccount: () -> Unit, onOpenInbox: () -> Unit, onAddEntry: () -> Unit,
                           onOpenBudgets: () -> Unit, onOpenSalary: () -> Unit) {
    val hidden by vm.gettingStartedHidden.collectAsStateWithLifecycle()
    val budgets by vm.budgetCount.collectAsStateWithLifecycle()
    val salary by vm.salarySetUp.collectAsStateWithLifecycle()
    val features = app.khutru.settings.LocalFeatures.current
    val context = LocalContext.current
    if (hidden || !state.loaded) return
    val sms = ContextCompat.checkSelfPermission(context, Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED
    data class Step(val title: String, val why: String?, val done: Boolean, val go: () -> Unit)
    val steps = buildList {
        add(Step(t("Add your accounts"), t("Cash, bank, eSewa…"), state.accounts.isNotEmpty(), onAddAccount))
        if (features[Feature.SMS]) add(Step(t("Let bank SMS add entries"), t("You confirm each one"), sms, onOpenInbox))
        add(Step(t("Add your first expense"), null, state.anyEntries, onAddEntry))
        if (features[Feature.BUDGETS]) add(Step(t("Set a monthly budget"), t("Optional"), budgets > 0, onOpenBudgets))
        if (features[Feature.SALARY]) add(Step(t("Set up your salary"), t("Optional"), salary, onOpenSalary))
    }
    val done = steps.count { it.done }
    if (done == steps.size) return
    KCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(t("Getting started"), style = MaterialTheme.typography.titleLarge)
                Text(t("{0} of {1} done", done, steps.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = vm::hideGettingStarted) { Icon(Icons.Filled.Close, t("Close getting started")) }
        }
        LinearProgressIndicator(progress = { done.toFloat() / steps.size }, Modifier.fillMaxWidth(), drawStopIndicator = {})
        // Only what is left: finished steps drop off, so the card shrinks as the user goes.
        steps.filter { !it.done }.forEach { s ->
            Row(Modifier.fillMaxWidth().cardRow().clickable(onClick = s.go).heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(26.dp).clip(CircleShape)
                    .then(if (s.done) Modifier.background(MaterialTheme.colorScheme.primary) else Modifier.border(2.dp, MaterialTheme.colorScheme.outline, CircleShape)),
                    contentAlignment = Alignment.Center) {
                    if (s.done) Icon(Icons.Filled.Check, t("Done"), Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onPrimary)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(s.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold,
                        textDecoration = if (s.done) TextDecoration.LineThrough else null)
                    s.why?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        }
    }
}

@Composable
private fun ReviewWidget(vm: HomeViewModel, onOpenInbox: () -> Unit, edit: (() -> Unit)?) {
    val n by vm.inboxCount.collectAsStateWithLifecycle()
    if (n == 0) return
    Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.primary) {
        Column(Modifier.clickableWithLong(onOpenInbox, edit).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Sms, null, tint = MaterialTheme.colorScheme.onPrimary)
                Spacer(Modifier.width(10.dp))
                Text(t("{0} bank SMS to review", n), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimary)
            }
            Button(onClick = onOpenInbox, colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.onPrimary, contentColor = MaterialTheme.colorScheme.primary)) { Text(t("Review now")) }
        }
    }
}

@Composable
private fun PaydayWidget(vm: HomeViewModel, onOpenSalary: () -> Unit, edit: (() -> Unit)?) {
    val prompt by vm.salaryPrompt.collectAsStateWithLifecycle()
    val pay by vm.payday.collectAsStateWithLifecycle()
    val msg by vm.salaryMessage.collectAsStateWithLifecycle()
    val d = LocalDisplay.current
    msg?.let { m ->
        Text(m, Modifier.padding(horizontal = 20.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
        androidx.compose.runtime.LaunchedEffect(m) { kotlinx.coroutines.delay(4000); vm.salaryMessage.value = null }
    }
    // Recording pay happens here, in the same sheets as Salary / Bonus on the add page; the Salary page only sets up.
    var sheet by remember { mutableStateOf<String?>(null) } // "record" or "bonus"
    val p = prompt
    if (p != null) KCard(onLongClick = edit) {
        KCardTitle(t("{0} salary received?", p.month), takeHome(d.money(p.takeHome, d.currency(p.currency)),
            if (p.tax > 0) d.money(p.tax, d.currency(p.currency)) else null))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = vm::salaryReceived) { Text(t("Received")) }
            OutlinedButton(onClick = vm::salaryNotYet) { Text(t("Not yet")) }
            // A different amount this month (overtime, unpaid leave): the payslip sheet, filled in, to change and record.
            TextButton(onClick = { sheet = "record" }) { Text(t("Change")) }
        }
    } else pay?.let { pd ->
        val days = java.time.temporal.ChronoUnit.DAYS.between(LocalDate.now(), pd.date)
        KCard(onClick = { sheet = "record" }, onLongClick = edit) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBadge(Icons.Filled.Work, MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (days <= 0) t("Payday today") else if (days == 1L) t("Payday tomorrow") else t("Payday in {0} days", days), style = MaterialTheme.typography.titleMedium)
                    Text(takeHome(d.money(pd.takeHome.rupees(), d.currency(pd.currency)), if (pd.tax > 0) d.money(pd.tax.rupees(), d.currency(pd.currency)) else null) +
                        " · " + d.date(pd.date), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { sheet = "record" }) { Text(t("Record salary")) }
                TextButton(onClick = { sheet = "bonus" }) { Text(t("Bonus")) }
            }
        }
    }
    when (sheet) {
        "record" -> app.khutru.ui.settings.RecordSalarySheet(onDismiss = { sheet = null }, onRecorded = { sheet = null })
        "bonus" -> app.khutru.ui.settings.RecordBonusSheet(onDismiss = { sheet = null }, onRecorded = { sheet = null })
    }
}

@Composable
private fun FlowWidget(vm: HomeViewModel, state: HomeState, onOpenReports: () -> Unit, edit: (() -> Unit)?) {
    val s by vm.spend.collectAsStateWithLifecycle()
    val d = LocalDisplay.current
    val spent = s?.spent ?: 0
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        MiniStat(s?.let { t("Spent in {0}", d.month(it.monthStart).substringBefore(' ')) } ?: t("Spent this month"),
            if (s == null) "–" else d.money(spent.rupees()), MoneyColors.expense(),
            s?.let { x ->
                val diff = x.spent - x.lastMonthSameDays
                if (x.lastMonthSameDays <= 0) null else (if (diff <= 0) "▼ " else "▲ ") + t("{0} vs last month", d.money(kotlin.math.abs(diff).rupees()))
            }, Modifier.weight(1f), onOpenReports, edit)
        MiniStat(t("Came in"), d.money(state.monthIncome.rupees()), MoneyColors.income(),
            if (state.monthIncome > 0) t("Saved {0}", d.percent(((state.monthIncome - spent).toDouble() / state.monthIncome).coerceAtLeast(0.0))) else null,
            Modifier.weight(1f), onOpenReports, edit)
    }
}

@Composable
private fun MiniStat(label: String, value: String, color: Color, note: String?, modifier: Modifier, onClick: () -> Unit, edit: (() -> Unit)?) {
    Surface(modifier, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Column(Modifier.clickableWithLong(onClick, edit).padding(14.dp)) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            // Shrinks to fit (as the account tiles): a large amount otherwise wrapped at the space and showed only "Rs.".
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = color, maxLines = 1,
                autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = 22.sp))
            note?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2) }
        }
    }
}

@Composable
private fun CategoriesWidget(vm: HomeViewModel, onOpenFocus: (String, String) -> Unit, onOpenEntries: (String) -> Unit, edit: (() -> Unit)?) {
    val card by vm.categoryCard.collectAsStateWithLifecycle()
    val layout by vm.layout.collectAsStateWithLifecycle()
    val o = layout.categoryOptions()
    val d = LocalDisplay.current
    val c = card
    val rows = c?.rows?.filter { it.amount > 0 }.orEmpty()
    val income = c?.income ?: o.income
    val period = when (o.period) {
        SummaryPeriod.MONTH -> t("This month"); SummaryPeriod.DAYS_30 -> t("Last 30 days"); SummaryPeriod.YEAR -> t("This year")
    }
    KCard(onLongClick = edit) {
        KCardTitle(if (income) t("Where it came from") else t("Where it went"), period)
        if (rows.isEmpty()) {
            Text(if (income) t("Nothing came in yet.") else if (o.period == SummaryPeriod.MONTH) t("Nothing spent yet this month.") else t("Nothing spent yet."),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@KCard
        }
        val slices = rows.mapIndexed { i, r -> DonutSlice(r.name, r.amount, r.color?.let { Color(it) } ?: ChartPalette[i % ChartPalette.size]) }
        // A category opens its report; "Uncategorised" opens the period's entries with no category, to sort them out.
        fun open(r: SpendRow) {
            r.id?.let { onOpenFocus("category", it) } ?: c?.let {
                onOpenEntries(app.khutru.ui.reports.entriesRoute(r.name, it.range,
                    if (it.income) app.khutru.data.db.TxnType.INCOME else app.khutru.data.db.TxnType.EXPENSE, category = "-"))
            }
        }
        LabeledDonut(slices, center = (if (income) t("Came in") else t("Spent")) to d.money(rows.sumOf { it.amount }.rupees(), compact = true), onSlice = { open(rows[it]) })
        val total = rows.sumOf { it.amount }.coerceAtLeast(1)
        rows.take(4).forEachIndexed { i, r ->
            if (i > 0) KDivider()
            Row(Modifier.fillMaxWidth().cardRow().clickable { open(r) }
                .heightIn(min = 44.dp).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(slices[i].color))
                Spacer(Modifier.width(10.dp))
                Text(r.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(d.percent(r.amount.toDouble() / total), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(12.dp))
                Text(d.money(r.amount.rupees()), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun AccountsWidget(state: HomeState, o: AccountsOptions, onOpenAccount: (String) -> Unit, onAddAccount: () -> Unit, edit: (() -> Unit)?) {
    val d = LocalDisplay.current
    val features = app.khutru.settings.LocalFeatures.current
    val all = state.accounts.filter { features[Feature.LOANS] || it.account.kind != AccountKind.LOAN }
    val picked = o.accounts?.let { ids -> all.filter { it.account.id in ids } } ?: all
    val rows = when (o.sort) {
        // The app's account order (default first, then mine, then shared), counted ones before the rest.
        AccountSort.ORDER -> picked.sortedWith(compareBy({ !it.counted }, { it.account.kind == AccountKind.LOAN || it.balance == 0L }))
        AccountSort.NAME -> picked.sortedBy { it.account.name.lowercase() }
        AccountSort.BALANCE -> picked.sortedByDescending { it.balance }
    }
    var showArchived by rememberSaveable { mutableStateOf(false) }
    Column {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(t("Accounts"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = onAddAccount) { Text(t("Add")) }
        }
        if (rows.isEmpty() && state.loaded) {
            KCard(onClick = onAddAccount, onLongClick = edit) {
                KCardTitle(t("No accounts yet"), t("Add cash, bank, eSewa or Khalti to start."))
            }
            return@Column
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                val total = rows.filter { it.counted && !it.account.locked && it.account.currency == d.home.code && it.account.kind == AccountKind.NORMAL }.sumOf { it.balance }
                AccountTile(t("All your money"), d.money(total.rupees()), tCount(rows.count { it.counted }, "{0} account", "{0} accounts"), dark = true, onClick = {}, onLong = edit)
            }
            items(rows, key = { it.account.id }) { r ->
                val a = r.account
                val sub = when {
                    a.excludeFromReports -> t("Held for others")
                    r.shared && !r.counted -> t("Shared with you · not in your total")
                    !r.counted -> t("Someone else's · not in your total")
                    r.shared -> t("Shared with you")
                    a.locked -> t("Locked fund")
                    // A card shows what is left to spend; its balance (below zero) is what is owed.
                    a.kind == AccountKind.CREDIT_CARD -> a.creditLimit?.let { lim -> t("Credit card · {0} available", d.money(lim + r.balance, d.currency(a.currency))) } ?: t("Credit card")
                    a.kind == AccountKind.LOAN -> t("Loan")
                    else -> a.institution ?: t(a.subtype.name.lowercase().replaceFirstChar { it.uppercase() })
                }
                AccountTile(a.name, d.money(r.balance, d.currency(a.currency)), sub, dark = false, onClick = { onOpenAccount(a.id) }, onLong = edit,
                    negative = r.balance < 0)
            }
            // Archived accounts: one tile at the end, opening their list (open one, then Edit → Archived off to restore).
            if (state.archived.isNotEmpty()) item(key = "archived") {
                AccountTile(t("Archived"), state.archived.size.toString(), t("Hidden accounts"), dark = false, onClick = { showArchived = true }, onLong = null)
            }
        }
    }
    if (showArchived) app.khutru.ui.components.KSheet(t("Archived accounts"), onDismiss = { showArchived = false }) {
        Text(t("Open one and turn Archived off to bring it back."), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Column {
            state.archived.forEach { a ->
                app.khutru.ui.components.KNavRow(a.name, a.institution) { showArchived = false; onOpenAccount(a.id) }
            }
        }
    }
}

@Composable
private fun AccountTile(name: String, amount: String, sub: String, dark: Boolean, onClick: () -> Unit, onLong: (() -> Unit)?, negative: Boolean = false) {
    val bg = if (dark) MaterialTheme.colorScheme.inverseSurface else MaterialTheme.colorScheme.surfaceContainerLowest
    val fg = if (dark) MaterialTheme.colorScheme.inverseOnSurface else MaterialTheme.colorScheme.onSurface
    Surface(Modifier.width(150.dp), shape = MaterialTheme.shapes.large, color = bg) {
        Column(Modifier.clickableWithLong(onClick, onLong).padding(14.dp)) {
            Text(name, style = MaterialTheme.typography.bodyMedium, color = fg.copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(14.dp))
            // Shrinks to fit: a large balance otherwise wrapped at the space and showed only "Rs.".
            Text(amount, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1,
                color = if (negative && !dark) MoneyColors.expense() else fg,
                autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = 22.sp))
            Text(sub, style = MaterialTheme.typography.labelSmall, color = fg.copy(alpha = 0.75f), maxLines = 1)
        }
    }
}

@Composable
private fun BudgetsWidget(vm: HomeViewModel, o: BudgetsOptions, onOpenBudgets: () -> Unit, onOpenBudget: (String) -> Unit, edit: (() -> Unit)?) {
    val budgets by vm.budgets.collectAsStateWithLifecycle()
    val d = LocalDisplay.current
    val live = budgets.filter { it.progress.status != app.khutru.core.budget.BudgetStatus.ENDED }
    // The budgets chosen in the card's options, else the first three running.
    val shown = o.budgets?.let { ids -> live.filter { it.budget.id in ids } } ?: live.take(3)
    // Nothing to show until a budget exists (Getting started and More → Budgets offer to make one).
    if (shown.isEmpty()) return
    KCard(onLongClick = edit) {
        KCardTitle(t("Budgets"),
            action = { TextButton(onClick = onOpenBudgets) { Text(t("See all")) } })
        shown.forEach { b ->
            val used = b.progress.usedFraction
            // Same colours as the Budgets page: orange when the pace runs ahead of the limit, red once it is over.
            val color = app.khutru.ui.budgets.statusColor(b.progress.status)
            val over = b.progress.status == app.khutru.core.budget.BudgetStatus.OVER || b.progress.status == app.khutru.core.budget.BudgetStatus.AT_RISK
            Column(Modifier.fillMaxWidth().cardRow().clickable { onOpenBudget(b.budget.id) }.padding(horizontal = 16.dp, vertical = 4.dp)) {
                Row {
                    Text(b.budget.name, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text(t("{0} used", d.percent(used)), fontWeight = FontWeight.SemiBold, color = if (over) color else MaterialTheme.colorScheme.onSurface)
                }
                val grow = app.khutru.ui.reports.rememberChartGrow() // fills from empty the first time it shows
                LinearProgressIndicator(progress = { used.toFloat().coerceIn(0f, 1f) * grow.value }, Modifier.fillMaxWidth().padding(vertical = 6.dp).height(8.dp),
                    color = color, drawStopIndicator = {}, gapSize = 0.dp)
                val left = b.progress.remaining
                Text(if (left >= 0) t("{0} left of {1}", d.money(left.rupees()), d.money(b.progress.amount.rupees())) else t("{0} over the limit", d.money((-left).rupees())),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun GoalsWidget(vm: HomeViewModel, onOpenGoals: () -> Unit, onOpenGoal: (String) -> Unit, edit: (() -> Unit)?) {
    val goals by vm.goals.collectAsStateWithLifecycle()
    // Nothing until a goal exists (More → Savings goals makes one).
    if (goals.isEmpty()) return
    val d = LocalDisplay.current
    KCard(onLongClick = edit) {
        KCardTitle(t("Savings goals"), action = { TextButton(onClick = onOpenGoals) { Text(t("See all")) } })
        goals.take(3).forEach { g ->
            Column(Modifier.fillMaxWidth().cardRow().clickable { onOpenGoal(g.goal.id) }.padding(horizontal = 16.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)) {
                app.khutru.ui.goals.GoalProgressBody(g, d)
            }
        }
    }
}

@Composable
private fun UpcomingWidget(vm: HomeViewModel, state: HomeState, onOpenTxn: (String) -> Unit, onOpenBills: () -> Unit, edit: (() -> Unit)?) {
    val d = LocalDisplay.current
    if (state.due.isEmpty()) return // only when something is actually due
    KCard(onLongClick = edit) {
        KCardTitle(t("Coming up"),
            action = { TextButton(onClick = onOpenBills) { Text(if (state.due.isEmpty()) t("Add") else t("See all")) } })
        state.due.take(3).forEachIndexed { i, t ->
            if (i > 0) KDivider()
            Row(Modifier.fillMaxWidth().cardRow().clickable { onOpenTxn(t.txn.id) }.padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(t.txn.title.ifBlank { app.khutru.ui.i18n.t("Bill") }, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(d.money(t.txn.amount, d.currency(state.accountCurrency[t.txn.accountId])) + " · " + d.shortDate(d.localDate(t.txn.date)),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = { vm.skip(t.txn.id) }) { Text(app.khutru.ui.i18n.t("Skip")) }
                FilledTonalButton(onClick = { vm.post(t.txn.id) }) { Text(app.khutru.ui.i18n.t("Paid")) }
            }
        }
    }
}

/**
 * What needs fixing, only when something does: spending this month with no category or nobody set, entries that look
 * entered twice, and everyday accounts below zero (usually money in that was never recorded). Each row opens the fix.
 */
@Composable
private fun AttentionWidget(vm: HomeViewModel, state: HomeState, onOpenEntries: (String) -> Unit, onOpenAccount: (String) -> Unit) {
    val s by vm.spend.collectAsStateWithLifecycle()
    val d = LocalDisplay.current
    val features = app.khutru.settings.LocalFeatures.current
    val noCategory = s?.byCategory?.firstOrNull { it.id == null }?.amount ?: 0
    // "Nobody set" only matters once someone is: with no people at all, every entry has nobody.
    val noPerson = if (features[app.khutru.settings.Feature.SPENT_BY] && s?.byPerson.orEmpty().any { it.id != null })
        s?.byPerson?.firstOrNull { it.id == null }?.amount ?: 0 else 0
    val negative = state.accounts.filter { r -> r.account.kind == AccountKind.NORMAL && !r.account.locked && !r.account.excludeFromReports && r.balance < 0 }
    val dups = state.duplicates
    if (noCategory <= 0 && noPerson <= 0 && negative.isEmpty() && dups.isEmpty()) return
    KCard {
        KCardTitle(t("Needs attention"))
        val sum = s
        if (noCategory > 0 && sum != null) KNavRow(t("No category"), t("{0} this month", d.money(noCategory.rupees())),
            Icons.AutoMirrored.Filled.HelpOutline) { onOpenEntries(monthEntries(sum, t("No category"), cat = "-")) }
        if (noPerson > 0 && sum != null) KNavRow(t("Nobody set as spender"), t("{0} this month", d.money(noPerson.rupees())),
            Icons.Filled.PersonOff) { onOpenEntries(monthEntries(sum, t("Spent by: not set"), person = app.khutru.ui.txn.NOT_SET)) }
        dups.take(2).forEach { g ->
            KNavRow(t("Entered twice?"), "${g.title} · ${d.money(g.amount, d.currency(state.accountCurrency[g.accountId]))} × ${g.count} · ${d.shortDate(g.day)}",
                Icons.Filled.ContentCopy) {
                val zone = java.time.ZoneId.systemDefault()
                onOpenEntries(app.khutru.ui.Routes.entries(g.title, from = g.day.atStartOfDay(zone).toInstant().toEpochMilli(),
                    to = g.day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1, account = g.accountId))
            }
        }
        negative.forEach { r ->
            KNavRow(t("{0} is below zero", r.account.name), t("Money in may be missing"), Icons.Filled.Warning,
                value = d.money(r.balance, d.currency(r.account.currency))) { onOpenAccount(r.account.id) }
        }
    }
}

/** Route to this month's expenses on Home's Entries drill-down (optionally for nobody set: person = NOT_SET, or no category: cat = "-"). */
private fun monthEntries(s: SpendSummary, title: String, person: String? = null, cat: String? = null): String {
    val zone = java.time.ZoneId.systemDefault()
    val from = s.monthStart.atStartOfDay(zone).toInstant().toEpochMilli()
    val to = LocalDate.now().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1
    return app.khutru.ui.Routes.entries(title, from = from, to = to, type = "EXPENSE", person = person, cat = cat)
}

@Composable
private fun PeopleWidget(vm: HomeViewModel, onOpenFocus: (String, String) -> Unit, onOpenEntries: (String) -> Unit, edit: (() -> Unit)?) {
    val s by vm.spend.collectAsStateWithLifecycle()
    val d = LocalDisplay.current
    val rows = s?.byPerson?.filter { it.amount > 0 }.orEmpty()
    if (rows.size < 2) return
    val total = rows.sumOf { it.amount }.coerceAtLeast(1)
    KCard(onLongClick = edit) {
        KCardTitle(t("Who spent"), t("This month"))
        Row(Modifier.fillMaxWidth().height(30.dp).clip(RoundedCornerShape(15.dp))) {
            rows.forEachIndexed { i, r ->
                val share = r.amount.toFloat() / total
                Box(Modifier.weight(share.coerceAtLeast(0.01f)).fillMaxSize().background(ChartPalette[i % ChartPalette.size]), contentAlignment = Alignment.CenterStart) {
                    if (share > 0.18f) Text(" " + r.name + " " + d.percent(share.toDouble()), color = Color.White,
                        style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.padding(start = 6.dp))
                }
            }
        }
        rows.forEachIndexed { i, r ->
            // A person opens their report; "Not set" opens this month's expenses nobody is set for, to assign them.
            Row(Modifier.fillMaxWidth().cardRow().clickable { r.id?.let { onOpenFocus("person", it) } ?: s?.let { onOpenEntries(monthEntries(it, t("Spent by: not set"), person = app.khutru.ui.txn.NOT_SET)) } }
                .heightIn(min = 48.dp).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(ChartPalette[i % ChartPalette.size]))
                Spacer(Modifier.width(10.dp))
                Text(r.name, Modifier.weight(1f))
                Text(d.percent(r.amount.toDouble() / total), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(12.dp))
                Text(d.money(r.amount.rupees()), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun RecentWidget(vm: HomeViewModel, state: HomeState, onOpenTxn: (String) -> Unit, onSeeAll: () -> Unit, edit: (() -> Unit)?) {
    // As many as the card's options ask for (5 as it comes), transfers left out when they say so.
    val recent by vm.recentEntries.collectAsStateWithLifecycle()
    KCard(onLongClick = edit, padding = PaddingValues(start = 0.dp, end = 0.dp, top = 14.dp, bottom = 6.dp)) {
        Box(Modifier.padding(horizontal = 16.dp)) {
            KCardTitle(t("Recent"), if (recent?.isEmpty() == true) t("No entries yet") else null,
                action = { TextButton(onClick = onSeeAll) { Text(t("See all")) } })
        }
        val owedBook = app.khutru.ui.txn.LocalOwedBook.current
        val (recentRows, recentCharges) = remember(recent, owedBook) { app.khutru.ui.txn.withCharges(recent.orEmpty(), owedBook) }
        recentRows.forEach { t ->
            // Long-press: add it again now (tea, bus fare, the same top-up), or delete it — as in Cashew and YNAB.
            var menu by remember { mutableStateOf(false) }
            Box {
                TxnRow(t, state.categories, state.accountNames, state.accountCurrency, onClick = { onOpenTxn(t.txn.id) },
                    onLongClick = { menu = true }, charge = recentCharges[t.txn.id])
                androidx.compose.material3.DropdownMenu(menu, { menu = false }, offset = androidx.compose.ui.unit.DpOffset(72.dp, 0.dp)) {
                    androidx.compose.material3.DropdownMenuItem(text = { Text(app.khutru.ui.i18n.t("Add again")) },
                        leadingIcon = { Icon(Icons.Filled.ContentCopy, null) },
                        onClick = { menu = false; vm.addAgain(t.txn.id) })
                    androidx.compose.material3.DropdownMenuItem(text = { Text(app.khutru.ui.i18n.t("Delete")) },
                        leadingIcon = { Icon(Icons.Filled.Delete, null) },
                        onClick = { menu = false; vm.delete(t.txn.id) })
                }
            }
        }
    }
}

@Composable
private fun TagWidget(vm: HomeViewModel, onOpenTag: (String) -> Unit, edit: (() -> Unit)?) {
    val t by vm.activeTag.collectAsStateWithLifecycle()
    val d = LocalDisplay.current
    val tag = t ?: return
    KCard(onClick = { onOpenTag(tag.tagId) }, onLongClick = edit) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(KIcons.of("tag"), MaterialTheme.colorScheme.tertiary)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("#" + tag.name, style = MaterialTheme.typography.titleMedium)
                Text(app.khutru.ui.i18n.t("On: new entries get this tag") + " · " + tCount(tag.count, "{0} entry", "{0} entries"), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(d.money(tag.spent.rupees()), fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun HeatmapWidget(state: HomeState, onOpenEntries: (String) -> Unit, edit: (() -> Unit)?) {
    val d = LocalDisplay.current
    if (state.daily.isEmpty()) return
    val max = state.daily.maxOrNull()?.coerceAtLeast(1) ?: 1
    val base = MaterialTheme.colorScheme.primary
    KCard(onLongClick = edit) {
        KCardTitle(t("Daily spending"), t("This month"))
        state.daily.chunked(7).forEachIndexed { w, week ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                week.forEachIndexed { i, v ->
                    val day = w * 7 + i + 1
                    val future = day > state.dayOfMonth
                    val c = when {
                        future -> MaterialTheme.colorScheme.surfaceContainer
                        v == 0L -> base.copy(alpha = 0.06f)
                        else -> base.copy(alpha = 0.2f + 0.8f * (v.toFloat() / max))
                    }
                    // A day opens that day's spending.
                    Box(Modifier.weight(1f).aspectRatio(1.4f).clip(RoundedCornerShape(8.dp)).background(c).clickable(enabled = !future) {
                        val date = LocalDate.now().minusDays((state.dayOfMonth - day).toLong())
                        onOpenEntries(app.khutru.ui.reports.entriesRoute(d.date(date), app.khutru.core.calendar.DateRange(date, date),
                            app.khutru.data.db.TxnType.EXPENSE))
                    }, contentAlignment = Alignment.Center) {
                        Text(day.toString(), style = MaterialTheme.typography.labelSmall,
                            color = if (!future && v > max / 2) Color.White else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                repeat(7 - week.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        val top = state.daily.withIndex().maxByOrNull { it.value }
        if (top != null && top.value > 0) Text(t("Biggest day: the {0}, {1}", if (app.khutru.ui.i18n.Lang.nepali) "${top.index + 1}" else "${top.index + 1}${suffix(top.index + 1)}",
            d.money(top.value.rupees())),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** "Take-home Rs 50,000" or "Take-home Rs 48,000 after Rs 2,000 tax", in the app's language. */
private fun takeHome(amount: String, tax: String?): String =
    if (tax == null) t("Take-home {0}", amount) else t("Take-home {0} after {1} tax", amount, tax)

private fun suffix(n: Int) = if (n in 11..13) "th" else when (n % 10) { 1 -> "st"; 2 -> "nd"; 3 -> "rd"; else -> "th" }

@Composable
private fun NetWorthWidget(state: HomeState, onOpenReports: () -> Unit, edit: (() -> Unit)?) {
    val d = LocalDisplay.current
    // The big figure leaves loans out (a home loan whose house is not recorded would sink it); the figure after loans
    // shows smaller under it.
    val loans = state.loansOwed > 0
    val main = state.netWorth + state.loansOwed
    KCard(onClick = onOpenReports, onLongClick = edit) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(t("Net worth"), style = MaterialTheme.typography.titleMedium)
                if (loans) Text(t("Without loans"),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(d.money(main.rupees(), compact = true), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                    color = if (main < 0) MoneyColors.expense() else MaterialTheme.colorScheme.onSurface)
                if (loans) Text(t("After loans {0}", d.money(state.netWorth.rupees(), compact = true)), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Text(t("You have {0}", d.money(state.have.rupees(), compact = true)) +
            (if (state.locked != 0L) " · " + t("Funds {0}", d.money(state.locked.rupees(), compact = true)) else "") +
            (if (state.owedToMe > 0) " · " + t("Owed to you {0}", d.money(state.owedToMe.rupees(), compact = true)) else "") +
            (if (state.owe > 0) " · " + t("You owe {0}", d.money(state.owe.rupees(), compact = true)) else ""),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.clickableWithLong(onClick: () -> Unit, onLong: (() -> Unit)?) = this.combinedClickable(onClick = onClick, onLongClick = onLong)

/** Whole rupees for headline figures (paisa only add noise there). */
private fun Long.rupees(): Long = (this + 50) / 100 * 100
