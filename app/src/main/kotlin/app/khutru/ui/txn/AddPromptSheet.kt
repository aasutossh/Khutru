package app.khutru.ui.txn

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.animation.animateContentSize
import app.khutru.ui.components.stepEnter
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
import androidx.compose.ui.unit.sp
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
import app.khutru.ui.i18n.t
import kotlinx.coroutines.launch

/** Whether [step] is worth asking for the entry as it is now (a category set from the title skips Category). */
internal fun stepApplies(step: AddStep, s: EditTxnUi, features: Features, spenders: Boolean): Boolean = when (step) {
    AddStep.CATEGORY -> (s.type == TxnType.EXPENSE || s.type == TxnType.INCOME) && s.categoryId == null && !s.split
    AddStep.SPENT_BY -> s.type == TxnType.EXPENSE && features[Feature.SPENT_BY] && spenders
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
    val people by vm.spenders.collectAsStateWithLifecycle()
    val quick by vm.quickEntries.collectAsStateWithLifecycle()
    val features = app.khutru.settings.LocalFeatures.current
    val d = LocalDisplay.current
    val scope = rememberCoroutineScope()
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    // Reads the latest state, so an answer given in the same tap (a category from the title) counts.
    val applies: (AddStep) -> Boolean = { stepApplies(it, vm.ui.value, features, vm.spenders.value.isNotEmpty()) }
    // Focus leaves the text field first and the next prompt comes a frame later: swapping out a focused field in the
    // same frame crashed Compose ("visitAncestors called on an unattached node").
    fun advance() {
        focusManager.clearFocus()
        scope.launch {
            androidx.compose.runtime.withFrameNanos { }
            cfg.next(step, applies)?.let(onStep) ?: onFinish()
        }
    }
    // Jumps to [to] (Change on the title's category), with the same focus-first frame as advance().
    fun goTo(to: AddStep) {
        focusManager.clearFocus()
        scope.launch { androidx.compose.runtime.withFrameNanos { }; onStep(to) }
    }
    // The button names what comes next ("Select category", "Enter amount"), as Cashew does; the last one adds.
    // From the title, a category the title points to is taken on Next, so the label already skips Category:
    // it must not say "Select category" and then open the amount.
    val titleCat = s.suggestedCategoryId?.takeIf { step == AddStep.TITLE && s.categoryId == null &&
        (s.type == TxnType.EXPENSE || s.type == TxnType.INCOME) }
    val nextStep = if (titleCat != null) cfg.next(step) { stepApplies(it, s.copy(categoryId = titleCat), features, people.isNotEmpty()) }
        else cfg.next(step, applies)
    val nextLabel = nextStep?.prompt ?: t(if (cfg.addImmediately) "Add" else "Done")
    val first = cfg.steps.firstOrNull() == step
    // Who spent it, under the account: no need to close the sheet to change the person. Left out when the steps
    // already ask it on its own.
    val spenders = people.takeIf { s.type == TxnType.EXPENSE && features[Feature.SPENT_BY] && AddStep.SPENT_BY !in cfg.steps }.orEmpty()
    val typeColor = when (s.type) { TxnType.INCOME -> MoneyColors.income(); TxnType.EXPENSE -> MoneyColors.expense(); else -> MaterialTheme.colorScheme.primary }

    // The step's button is the sheet's bottom edge (as on every page and sheet). Steps without one (amount has its
    // keypad, category is picked by tapping) keep a margin above the gesture bar instead.
    var bar = false
    @Composable fun NextButton(onClick: () -> Unit = ::advance) {
        bar = true
        app.khutru.ui.components.KBarButton(nextLabel, onClick, bleed = 16.dp)
    }

    // One prompt in front of the full form, which stays in view behind it. A tap outside (or Back) closes the prompt
    // and keeps every answer given so far: the form behind already holds them.
    // Drawn in the page (not a window of its own), so the title field has the keyboard the moment the sheet shows.
    // Typing steps sit on the keyboard; the others sit on the bottom edge, so going from the title to the amount
    // keypad does not drop the sheet with the closing keyboard and grow it back up. Between the two kinds the
    // height swaps at once (the keypad stands about where the keyboard stood); within one kind it eases.
    val typing = step == AddStep.TITLE || step == AddStep.NOTE
    val lastTyping = remember { booleanArrayOf(typing) }
    val sameKind = lastTyping[0] == typing
    androidx.compose.runtime.SideEffect { lastTyping[0] = typing }
    // Searching categories opens the keyboard too: the sheet then rides on it, or the matches sat behind it.
    var catSearch by remember(step) { mutableStateOf(false) }
    app.khutru.ui.components.KOverlaySheet(onDismiss = onClose, followKeyboard = typing || catSearch) {
        Column(Modifier.fillMaxWidth()
            .then(if (sameKind) Modifier.animateContentSize(androidx.compose.animation.core.tween(180)) else Modifier).stepEnter(step)
            .padding(horizontal = 16.dp).padding(top = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(step.prompt, Modifier.weight(1f).padding(start = 4.dp), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                IconButton(onClick = onChangeSteps) { Icon(Icons.Filled.Tune, t("Change the questions")) }
            }
            val types = listOf(TxnType.EXPENSE to t("Expense"), TxnType.INCOME to t("Income"), TxnType.TRANSFER to t("Transfer"))
            if (first) SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                types.forEachIndexed { i, (t, label) ->
                    SegmentedButton(selected = s.type == t, onClick = { vm.setType(t) }, shape = SegmentedButtonDefaults.itemShape(i, types.size),
                        icon = {}) {
                        Text(label, maxLines = 1, softWrap = false,
                            autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = 14.sp))
                    }
                }
            }

            if (!stepApplies(step, s, features, people.isNotEmpty()) && step != AddStep.CATEGORY) {
                Text(t("Not needed for this kind of entry."), color = MaterialTheme.colorScheme.onSurfaceVariant)
                NextButton()
            } else when (step) {
                AddStep.TITLE -> {
                    val focus = remember { FocusRequester() }
                    LaunchedEffect(Unit) { focus.requestFocus() }
                    OutlinedTextField(
                        value = s.title, onValueChange = vm::setTitle, singleLine = true, shape = MaterialTheme.shapes.small,
                        label = { Text(t("Title (e.g. Momo, Groceries, Rent)")) },
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                        keyboardActions = KeyboardActions(onNext = { titleNext(vm); advance() }),
                        modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    )
                    // The category the title points to (a rule or past entries): used when moving on, so Category is skipped.
                    val suggestion = s.suggestedCategoryId?.takeIf { s.categoryId == null }?.let { id -> categories.firstOrNull { it.id == id } }
                    // It shows which category Next will use; tapping it opens the category step to pick another.
                    if (suggestion != null) SuggestedCategoryPill(t("Category: {0}", suggestion.name), action = t("Change")) {
                        if (AddStep.CATEGORY in cfg.steps) goTo(AddStep.CATEGORY) else { vm.setCategory(suggestion.id); advance() }
                    }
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
                    NextButton { titleNext(vm); advance() }
                }
                AddStep.CATEGORY -> {
                    if (s.type == TxnType.TRANSFER) {
                        Text(t("Transfers have no category."), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        NextButton()
                    } else {
                        val type = vm.categoryTypeFor(s.type)
                        val list = remember(categories, type) { categories.filter { it.type.fits(type) && !it.archived } }
                        CategoryPickerContent(list, onPick = { id -> vm.setCategory(id); advance() }, showTitle = false,
                            onSearchFocus = { catSearch = it })
                    }
                }
                AddStep.AMOUNT -> {
                    val ccy = vm.currencyOf(s.accountId)
                    var error by remember { mutableStateOf(false) }
                    AmountDisplay(label = ccy.code, expr = s.expr, preview = vm.amountMinor(s)?.let { d.money(it, ccy) },
                        color = typeColor, focused = true, onClick = {})
                    PromptAccounts(vm, s, accounts, spenders)
                    if (error) Text(t("Enter the amount"), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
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
                AddStep.ACCOUNT -> { PromptAccounts(vm, s, accounts, spenders); NextButton() }
                AddStep.DATE -> {
                    var picking by remember { mutableStateOf(false) }
                    val today = java.time.LocalDate.now()
                    Text(d.date(s.date) + "  ·  " + d.altDate(s.date), style = MaterialTheme.typography.titleMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(s.date == today, { vm.setDate(today); advance() }, label = { Text(t("Today")) })
                        FilterChip(s.date == today.minusDays(1), { vm.setDate(today.minusDays(1)); advance() }, label = { Text(t("Yesterday")) })
                        AssistChip(onClick = { picking = true }, label = { Text(t("Another day…")) })
                    }
                    NextButton()
                    if (picking) KDatePickerDialog(s.date, onDismiss = { picking = false }) { vm.setDate(it); picking = false; advance() }
                }
                AddStep.TIME -> {
                    var picking by remember { mutableStateOf(false) }
                    Text(d.time(s.time), style = MaterialTheme.typography.headlineMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AssistChip(onClick = { vm.setTime(java.time.LocalTime.now().withSecond(0).withNano(0)); advance() }, label = { Text(t("Now")) })
                        AssistChip(onClick = { picking = true }, label = { Text(t("Another time…")) })
                    }
                    NextButton()
                    if (picking) TimeDialog(s.time, onDismiss = { picking = false }) { vm.setTime(it); picking = false; advance() }
                }
                AddStep.NOTE -> {
                    val focus = remember { FocusRequester() }
                    LaunchedEffect(Unit) { focus.requestFocus() }
                    OutlinedTextField(value = s.note, onValueChange = vm::setNote, label = { Text(t("Note")) }, minLines = 2,
                        shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth().focusRequester(focus))
                    NextButton()
                }
                AddStep.SPENT_BY -> {
                    if (people.isEmpty()) Text(t("Add people first: More → People."),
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
            if (!bar) androidx.compose.foundation.layout.Spacer(Modifier.navigationBarsPadding())
        }
    }
}

/**
 * The category a title points to, as a tappable pill. A plain Surface, not an AssistChip: the chip disappears once its
 * category is chosen, and removing an M3 AssistChip in that same frame crashed Compose
 * ("visitAncestors called on an unattached node", material3 ChildSemanticsNode).
 */
@Composable
internal fun SuggestedCategoryPill(text: String, action: String? = null, onClick: () -> Unit) {
    val fg = MaterialTheme.colorScheme.onSecondaryContainer
    Row(
        Modifier.heightIn(min = 40.dp).clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.AutoAwesome, null, Modifier.size(18.dp), tint = fg)
        // A long category name shortens with "…"; the action stays whole on one line.
        Text(text, Modifier.padding(start = 8.dp).weight(1f, fill = false), style = MaterialTheme.typography.labelLarge, color = fg,
            maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        if (action != null) Text("  ·  $action", style = MaterialTheme.typography.labelLarge, color = fg, fontWeight = FontWeight.SemiBold,
            maxLines = 1, softWrap = false)
    }
}

/** Moving on from the title:a category the title points to is taken, so the Category step is skipped. */
private fun titleNext(vm: EditTxnViewModel) {
    val s = vm.ui.value
    if (s.categoryId == null && (s.type == TxnType.EXPENSE || s.type == TxnType.INCOME)) s.suggestedCategoryId?.let(vm::setCategory)
}

/** The account (and for a transfer, where it goes), as on the form. */
@Composable
private fun PromptAccounts(vm: EditTxnViewModel, s: EditTxnUi, accounts: List<app.khutru.data.db.AccountEntity>,
    spenders: List<app.khutru.data.db.PersonEntity> = emptyList()) {
    val active = accounts.filter { !it.archived }
    // Spending and income: everyday accounts. Transfers may also reach locked savings (FD, SSF), but loans are worked
    // from the Loan tab. Only new entries ask here, so a loan account never shows.
    val everyday = if (s.type == TxnType.EXPENSE || s.type == TxnType.INCOME)
        active.filter { it.kind != AccountKind.LOAN && !it.locked }
    else active.filter { it.kind != AccountKind.LOAN }
    Text(t(when (s.type) { TxnType.TRANSFER -> "From"; TxnType.INCOME -> "Received into"; else -> "Paid from" }),
        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    AccountChips(everyday, s.accountId, onPick = vm::setAccount)
    if (s.type == TxnType.TRANSFER) {
        Text(t("To"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        AccountChips(everyday.filter { it.id != s.accountId }, s.toAccountId, onPick = vm::setToAccount)
    }
    if (spenders.isNotEmpty()) {
        Text(t("Spent by"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        // One scrolling line, like the accounts above, so the keypad keeps its place.
        Row(Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            spenders.forEach { p -> FilterChip(selected = s.spentBy == p.id, onClick = { vm.toggleSpentBy(p.id) }, label = { Text(p.name) }) }
        }
    }
}
