package app.khutru.ui.txn

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.khutru.core.money.CalcInput
import app.khutru.data.db.AccountKind
import app.khutru.data.db.TxnType
import app.khutru.settings.Feature
import app.khutru.settings.Features
import app.khutru.ui.components.CalculatorPad
import app.khutru.ui.components.KDatePickerDialog
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.components.MoneyColors
import kotlinx.coroutines.launch

/** Whether [step] is worth asking for the entry as it is now (a category set from the title skips Category). */
internal fun stepApplies(step: AddStep, s: EditTxnUi, features: Features): Boolean = when (step) {
    AddStep.CATEGORY -> (s.type == TxnType.EXPENSE || s.type == TxnType.INCOME) && s.categoryId == null && !s.split
    AddStep.SPENT_BY -> s.type == TxnType.EXPENSE && features[Feature.SPENT_BY]
    else -> true
}

/**
 * A new entry's questions, one per step (Settings → Quick add steps). Every answer goes straight into the editor's
 * state, so closing the sheet (✕, Back, a tap outside) leaves the full form filled in with what was given so far.
 * Uses only what the editor has already loaded: no queries of its own.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun AddPromptSheet(
    vm: EditTxnViewModel, cfg: AddSteps, step: AddStep,
    onStep: (AddStep) -> Unit, onFinish: () -> Unit, onClose: () -> Unit, onChangeSteps: () -> Unit,
) {
    val s by vm.ui.collectAsStateWithLifecycle()
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    val people by vm.people.collectAsStateWithLifecycle()
    val quick by vm.quickEntries.collectAsStateWithLifecycle()
    val features = app.khutru.settings.LocalFeatures.current
    val d = LocalDisplay.current
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    // Reads the latest state, so an answer given in the same tap (a category from the title) counts.
    val applies: (AddStep) -> Boolean = { stepApplies(it, vm.ui.value, features) }
    fun advance() { focusManager.clearFocus(); cfg.next(step, applies)?.let(onStep) ?: onFinish() }
    val last = cfg.isLast(step, applies)
    val nextLabel = if (!last) "Next" else if (cfg.addImmediately) "Add" else "Done"
    val shown = cfg.steps.filter { it == step || applies(it) }
    val typeColor = when (s.type) { TxnType.INCOME -> MoneyColors.income(); TxnType.EXPENSE -> MoneyColors.expense(); else -> MaterialTheme.colorScheme.primary }

    @Composable fun NextButton() = Button(onClick = ::advance, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
        Text(nextLabel, style = MaterialTheme.typography.titleMedium)
    }

    ModalBottomSheet(onDismissRequest = onClose, sheetState = sheet) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { scope.launch { sheet.hide() }.invokeOnCompletion { onClose() } }) {
                    Icon(Icons.Filled.Close, "Close the steps and show the whole form")
                }
                Column(Modifier.weight(1f).padding(start = 4.dp)) {
                    Text(step.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Text("Step ${shown.indexOf(step) + 1} of ${shown.size}", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = onChangeSteps) { Text("Change steps") }
            }
            val types = listOf(TxnType.EXPENSE to "Expense", TxnType.INCOME to "Income", TxnType.TRANSFER to "Transfer")
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                types.forEachIndexed { i, (t, label) ->
                    SegmentedButton(selected = s.type == t, onClick = { vm.setType(t) }, shape = SegmentedButtonDefaults.itemShape(i, types.size),
                        icon = {}) { Text(label, maxLines = 1, softWrap = false) }
                }
            }

            if (!stepApplies(step, s, features) && step != AddStep.CATEGORY) {
                Text("Not needed for this kind of entry.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                NextButton()
            } else when (step) {
                AddStep.TITLE -> {
                    val focus = remember { FocusRequester() }
                    LaunchedEffect(Unit) { focus.requestFocus() }
                    OutlinedTextField(
                        value = s.title, onValueChange = vm::setTitle, singleLine = true, shape = MaterialTheme.shapes.small,
                        label = { Text("Title (e.g. Momo, Groceries, Rent)") },
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                        keyboardActions = KeyboardActions(onNext = { titleNext(vm); advance() }),
                        modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    )
                    // The category the title points to (a rule or past entries): used when moving on, so Category is skipped.
                    val suggestion = s.suggestedCategoryId?.takeIf { s.categoryId == null }?.let { id -> categories.firstOrNull { it.id == id } }
                    if (suggestion != null) AssistChip(onClick = { vm.setCategory(suggestion.id); advance() },
                        leadingIcon = { Icon(Icons.Filled.AutoAwesome, null, Modifier.size(18.dp)) },
                        label = { Text("Category: ${suggestion.name}") })
                    if (quick.isNotEmpty() && features[Feature.QUICK]) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(quick.size) { i ->
                                val q = quick[i]
                                AssistChip(onClick = {
                                    vm.applyQuick(q)
                                    // A quick entry with its amount is complete; without one, the amount is what is left to ask.
                                    if (q.template.amount > 0) onFinish()
                                    else if (AddStep.AMOUNT in cfg.steps) onStep(AddStep.AMOUNT) else onFinish()
                                }, label = { Text(q.name + if (q.template.amount > 0) " · " + d.money(q.template.amount, vm.currencyOf(q.template.accountId), compact = true) else "") },
                                    leadingIcon = { Icon(Icons.Filled.Bolt, null, Modifier.size(18.dp)) })
                            }
                        }
                    }
                    Button(onClick = { titleNext(vm); advance() }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                        Text(nextLabel, style = MaterialTheme.typography.titleMedium)
                    }
                }
                AddStep.CATEGORY -> {
                    if (s.type == TxnType.TRANSFER) {
                        Text("Transfers have no category.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        NextButton()
                    } else {
                        val type = vm.categoryTypeFor(s.type)
                        val list = remember(categories, type) { categories.filter { it.type == type && !it.archived } }
                        CategoryPickerContent(list, onPick = { id -> vm.setCategory(id); advance() }, showTitle = false)
                    }
                }
                AddStep.AMOUNT -> {
                    val ccy = vm.currencyOf(s.accountId)
                    var error by remember { mutableStateOf(false) }
                    AmountDisplay(label = ccy.code, expr = s.expr, preview = vm.amountMinor(s)?.let { d.money(it, ccy) },
                        color = typeColor, focused = true, onClick = {})
                    PromptAccounts(vm, s, accounts)
                    if (error) Text("Enter the amount", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    CalculatorPad(
                        onKey = { k -> error = false; vm.setExpr(CalcInput.apply(vm.ui.value.expr, k, ccy.decimals)) },
                        onDone = {
                            val e = vm.ui.value.expr
                            if (CalcInput.isExpression(e)) CalcInput.evaluate(e, ccy.decimals)?.let(vm::setExpr)
                            if ((vm.amountMinor() ?: 0) > 0) advance() else error = true
                        },
                        doneLabel = nextLabel,
                    )
                }
                AddStep.ACCOUNT -> { PromptAccounts(vm, s, accounts); NextButton() }
                AddStep.DATE -> {
                    var picking by remember { mutableStateOf(false) }
                    val today = java.time.LocalDate.now()
                    Text(d.date(s.date) + "  ·  " + d.altDate(s.date), style = MaterialTheme.typography.titleMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(s.date == today, { vm.setDate(today); advance() }, label = { Text("Today") })
                        FilterChip(s.date == today.minusDays(1), { vm.setDate(today.minusDays(1)); advance() }, label = { Text("Yesterday") })
                        AssistChip(onClick = { picking = true }, label = { Text("Another day…") })
                    }
                    NextButton()
                    if (picking) KDatePickerDialog(s.date, onDismiss = { picking = false }) { vm.setDate(it); picking = false; advance() }
                }
                AddStep.TIME -> {
                    var picking by remember { mutableStateOf(false) }
                    Text(d.time(s.time), style = MaterialTheme.typography.headlineMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AssistChip(onClick = { vm.setTime(java.time.LocalTime.now().withSecond(0).withNano(0)); advance() }, label = { Text("Now") })
                        AssistChip(onClick = { picking = true }, label = { Text("Another time…") })
                    }
                    NextButton()
                    if (picking) TimeDialog(s.time, onDismiss = { picking = false }) { vm.setTime(it); picking = false; advance() }
                }
                AddStep.NOTE -> {
                    val focus = remember { FocusRequester() }
                    LaunchedEffect(Unit) { focus.requestFocus() }
                    OutlinedTextField(value = s.note, onValueChange = vm::setNote, label = { Text("Note") }, minLines = 2,
                        shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth().focusRequester(focus))
                    NextButton()
                }
                AddStep.SPENT_BY -> {
                    if (people.isEmpty()) Text("Add family members in More → People to choose who spent it.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        people.forEach { p ->
                            FilterChip(selected = s.spentBy == p.id, onClick = { if (s.spentBy != p.id) vm.toggleSpentBy(p.id); advance() },
                                label = { Text(p.name) })
                        }
                    }
                    NextButton()
                }
            }
        }
    }
}

/** Moving on from the title: a category the title points to is taken, so the Category step is skipped. */
private fun titleNext(vm: EditTxnViewModel) {
    val s = vm.ui.value
    if (s.categoryId == null && (s.type == TxnType.EXPENSE || s.type == TxnType.INCOME)) s.suggestedCategoryId?.let(vm::setCategory)
}

/** The account (and for a transfer, where it goes), as on the form. */
@Composable
private fun PromptAccounts(vm: EditTxnViewModel, s: EditTxnUi, accounts: List<app.khutru.data.db.AccountEntity>) {
    val active = accounts.filter { !it.archived }
    val everyday = if (s.type == TxnType.EXPENSE || s.type == TxnType.INCOME)
        active.filter { (it.kind != AccountKind.LOAN && !it.locked) || it.id == s.accountId } else active
    Text(when (s.type) { TxnType.TRANSFER -> "From"; TxnType.INCOME -> "Received into"; else -> "Paid from" },
        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    AccountChips(everyday, s.accountId, onPick = vm::setAccount)
    if (s.type == TxnType.TRANSFER) {
        Text("To", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        AccountChips(active.filter { it.id != s.accountId }, s.toAccountId, onPick = vm::setToAccount)
    }
}
