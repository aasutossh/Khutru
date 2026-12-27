package app.khutru.ui.txn

import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.filled.Add
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.background
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.navigationBars
import app.khutru.ui.components.KBottomAction
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EventRepeat
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Redeem
import androidx.compose.material.icons.filled.Work
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Tag
import app.khutru.ui.components.KDivider
import app.khutru.ui.components.KConfirmSheet
import app.khutru.ui.components.KSheet
import app.khutru.ui.components.KSheetOption
import app.khutru.ui.components.KSheetOptions
import app.khutru.ui.components.KToggleRow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.khutru.data.db.AccountEntity
import app.khutru.data.db.CategoryEntity
import app.khutru.data.db.TxnType
import app.khutru.ui.components.IconBadge
import app.khutru.ui.components.CalculatorPad
import app.khutru.core.money.CalcInput
import app.khutru.ui.components.KDatePickerDialog
import app.khutru.ui.components.KCard
import app.khutru.ui.components.KIcons
import app.khutru.ui.components.KMoreOptions
import app.khutru.ui.components.KPage
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.components.MoneyColors
import app.khutru.ui.components.colorOf
import app.khutru.ui.i18n.t

/** What the calculator keypad types into: the main amount, the received amount, or a split line (by line id). */
private const val MAIN = "main"
private const val RECEIVED = "received"
private const val INTEREST = "interest"

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EditTxnScreen(
    onDone: () -> Unit, onEditSteps: () -> Unit = {},
    vm: EditTxnViewModel = viewModel(factory = EditTxnViewModel.Factory),
) {
    val s by vm.ui.collectAsStateWithLifecycle()
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val loans by vm.loans.collectAsStateWithLifecycle()
    val people by vm.people.collectAsStateWithLifecycle()
    val spenders by vm.spenders.collectAsStateWithLifecycle()
    var addingPerson by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    var pickRecurring by remember { mutableStateOf(false) }
    val rules by vm.recurringRules.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    val d = LocalDisplay.current
    // The keypad shows only while an amount is being typed. A new entry starts on the amount; an edit starts closed.
    var keypadFor by rememberSaveable { mutableStateOf<String?>(null) }
    var keypadInit by rememberSaveable { mutableStateOf(false) }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    /** Opens the keypad for an amount and drops focus from any text field, which hides the system keyboard. */
    fun openKeypad(target: String) { focusManager.clearFocus(); keypadFor = target }
    /** Text fields close the keypad when they get focus. */
    val closesKeypad = Modifier.onFocusChanged { if (it.isFocused) keypadFor = null }
    var pickCategoryFor by remember { mutableStateOf<String?>(null) } // "main" or split line id
    var showDate by remember { mutableStateOf(false) }
    var showTime by remember { mutableStateOf(false) }
    val features = app.khutru.settings.LocalFeatures.current
    val quick by vm.quickEntries.collectAsStateWithLifecycle()
    val quickSaved by vm.quickSaved.collectAsStateWithLifecycle()
    var namingQuick by remember { mutableStateOf(false) }
    var salarySheet by remember { mutableStateOf<String?>(null) } // "record" or "bonus"
    // Any sheet or dialog opened over the page closes the amount keypad and the keyboard first, so the sheet slides up
    // over a clear page (the Salary chip left the keypad standing and the sheet came up over it).
    val overlayOpen = showHistory || pickRecurring || pickCategoryFor != null || showDate || showTime || namingQuick ||
        salarySheet != null || addingPerson
    androidx.compose.runtime.SideEffect { if (overlayOpen && keypadFor != null) { focusManager.clearFocus(); keypadFor = null } }

    // A plain new entry asks its questions step by step first (Settings → Quick add steps); null = the full form.
    val stepsCfg by vm.addSteps.collectAsStateWithLifecycle()
    var promptStep by rememberSaveable { mutableStateOf<String?>(null) }
    var promptInit by rememberSaveable { mutableStateOf(false) }
    var promptSaving by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current

    LaunchedEffect(s.saved) { if (s.saved) onDone() }
    if (!s.loaded) return
    if (!promptInit) {
        // Scanning a receipt first: no step sheet over the scanner; the form is filled after.
        if (vm.plainNew && s.isNew && !vm.scanFirst) {
            val cfg = stepsCfg ?: return // read from memory: there in the same moment
            if (cfg.enabled) promptStep = cfg.next(null) { stepApplies(it, s, features, vm.spenders.value.isNotEmpty()) }?.name
        }
        promptInit = true
    }
    // A new entry reads Title first, like the steps: the keyboard opens on the title (the keypad only when the title
    // is already there). Not while the steps sheet is showing, and an edit starts with nothing open.
    val titleFocus = remember { FocusRequester() }
    var focusTitle by remember { mutableIntStateOf(0) }
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    LaunchedEffect(focusTitle) {
        if (focusTitle == 0) return@LaunchedEffect
        withFrameNanos { } // the title field is laid out by now
        if (runCatching { titleFocus.requestFocus() }.isSuccess) keyboard?.show()
    }
    fun startOnTitle(now: EditTxnUi) {
        if (now.expr.isNotEmpty()) return
        if (now.title.isBlank() && now.loanMode != LoanMode.REPAY) { keypadFor = null; focusTitle++ } else keypadFor = MAIN
    }
    if (!keypadInit) { keypadInit = true; if (s.isNew && promptStep == null) startOnTitle(s) }

    val loanMode = s.loanMode
    val payingLoan = loans.firstOrNull { it.loan.id == s.loanId }
    val active = accounts.filter { !it.archived && (loanMode == null || it.kind != app.khutru.data.db.AccountKind.LOAN) }
        .filter { payingLoan == null || loanMode != LoanMode.REPAY || it.currency == payingLoan.currency }
    val ccy = vm.currencyOf(s.accountId)
    val toCcy = vm.currencyOf(s.toAccountId)
    val crossCurrency = s.type == TxnType.TRANSFER && s.toAccountId != null && ccy.code != toCcy.code
    val catById = categories.associateBy { it.id }
    val lentSide = loanMode == LoanMode.LEND || (loanMode == LoanMode.REPAY && payingLoan?.direction == app.khutru.core.loan.LoanDirection.LENT)
    val typeColor = when {
        loanMode != null -> MaterialTheme.colorScheme.tertiary
        s.type == TxnType.INCOME -> MoneyColors.income(); s.type == TxnType.EXPENSE -> MoneyColors.expense(); else -> MaterialTheme.colorScheme.primary
    }

    // Keep the last keypad target while the keypad slides away, so it does not blank out mid-animation.
    var lastTarget by remember { mutableStateOf(keypadFor ?: MAIN) }
    keypadFor?.let { lastTarget = it }

    val unsaved by vm.unsaved.collectAsStateWithLifecycle()
    KPage(
        title = t(if (s.isNew) "New entry" else "Edit entry"),
        onBack = onDone,
        unsaved = unsaved,
        actions = {
            if (!s.isNew) IconButton(onClick = { showHistory = true }) { Icon(Icons.Filled.History, t("History")) }
            // Deletes at once; "Deleted · Undo" shows after (and the trash keeps it for 30 days).
            if (!s.isNew) IconButton(onClick = { vm.delete() }) { Icon(Icons.Filled.Delete, t("Delete")) }
            if (s.loanMode == null && s.type != TxnType.ADJUSTMENT && features[app.khutru.settings.Feature.QUICK]) IconButton(onClick = { namingQuick = true }) {
                Icon(Icons.Filled.BookmarkAdd, t("Save as quick entry"))
            }
        },
        // Save is one wide button at the bottom; the calculator keypad sits under it while an amount is being typed, and
        // the form scrolls above both.
        bottomBar = {
            val pad = remember { androidx.compose.animation.core.MutableTransitionState(false) }
            pad.targetState = keypadFor != null
            Column {
                // With the keypad up, its own wide Done button replaces Save (Cashew style), so only one big button shows.
                if (!pad.currentState && !pad.targetState) KBottomAction(t(if (s.isNew) "Save" else "Save changes"), onClick = { vm.save() })
            AnimatedVisibility(
                visibleState = pad,
                enter = slideInVertically(tween(220)) { it } + fadeIn(tween(160)),
                exit = slideOutVertically(tween(180)) { it } + fadeOut(tween(140)),
            ) {
                Surface(tonalElevation = 3.dp) {
                    fun cur(t: String) = when (t) { MAIN -> s.expr; RECEIVED -> s.toExpr; INTEREST -> s.interestExpr; else -> s.lines.firstOrNull { it.id == t }?.expr }
                    fun set(t: String, v: String) = when (t) {
                        MAIN -> vm.setExpr(v); RECEIVED -> vm.setToExpr(v); INTEREST -> vm.setInterestExpr(v)
                        else -> s.lines.firstOrNull { it.id == t }?.let { vm.updateLine(it.copy(expr = v)) }
                    }
                    val decimals = (if (lastTarget == RECEIVED) toCcy else ccy).decimals
                    CalculatorPad(
                        modifier = Modifier.navigationBarsPadding(),
                        onKey = { k -> cur(lastTarget)?.let { set(lastTarget, CalcInput.apply(it, k, decimals)) } },
                        onDone = {
                            // Done works the expression out, like "=", then closes the keypad.
                            cur(lastTarget)?.let { e -> if (CalcInput.isExpression(e)) CalcInput.evaluate(e, decimals)?.let { set(lastTarget, it) } }
                            keypadFor = null
                        },
                    )
                }
            }
            }
        },
    ) {
        // One list item for the whole form (a handful of cards). As separate lazy items, a card scrolled off by the keypad
        // was deactivated, and a Material Surface in it then crashed Compose on the next change ("visitAncestors called
        // on an unattached node", material3 ChildSemanticsNode).
        item(key = "form") { Column {
        // Quick entries: one tap fills the form ("Tea Rs 50"); then Save.
        if (vm.plainNew && loanMode == null && quick.isNotEmpty() && features[app.khutru.settings.Feature.QUICK]) Column {
            androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp)) {
                items(quick.size) { i ->
                    val q = quick[i]
                    androidx.compose.material3.AssistChip(onClick = { vm.applyQuick(q); keypadFor = if (q.template.amount > 0) null else MAIN },
                        label = { Text(q.name + if (q.template.amount > 0) " · " + d.money(q.template.amount, vm.currencyOf(q.template.accountId), compact = true) else "") },
                        leadingIcon = { Icon(Icons.Filled.Bolt, null, Modifier.size(18.dp)) })
                }
            }
        }
        quickSaved?.let { n ->
            Column {
                Text(t("Saved \"{0}\" as a quick entry: it shows here on new entries.", n), Modifier.padding(horizontal = 20.dp),
                    color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
            }
        }

        // Laid out like Cashew: kind › category beside the amount (and the account) › when › title and note › extras.
        // 1. What kind of entry; salary/bonus and the loan choices sit with it. No card: it is a switch, not content.
        if (s.type != TxnType.ADJUSTMENT) Column {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // "Loan" starts a loan or pays one; only for new entries (saved loan entries edit as transfers).
                val types = listOf(TxnType.EXPENSE to t("Expense"), TxnType.INCOME to t("Income"), TxnType.TRANSFER to t("Transfer")) +
                    (if (s.isNew && features[app.khutru.settings.Feature.LOANS]) listOf(null to t("Loan")) else emptyList())
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    types.forEachIndexed { i, (t, label) ->
                        SegmentedButton(
                            selected = if (t == null) loanMode != null else loanMode == null && s.type == t,
                            onClick = { if (t == null) vm.setLoanMode(loanMode ?: LoanMode.BORROW) else vm.setType(t) },
                            shape = SegmentedButtonDefaults.itemShape(i, types.size),
                            // No tick: the filled colour shows the choice, and the label keeps its room at large text sizes.
                            icon = {},
                        ) {
                            // Four labels on a narrow phone with big text: each shrinks to fit rather than being cut.
                            Text(label, maxLines = 1, softWrap = false,
                                autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = 14.sp))
                        }
                    }
                }
                // Salary and bonus have their own sheets (SSF, CIT and tax split out), opened right here.
                if (s.isNew && loanMode == null && s.type == TxnType.INCOME && features[app.khutru.settings.Feature.SALARY]) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        AssistChip(onClick = { salarySheet = "record" }, label = { Text(t("Salary")) },
                            leadingIcon = { Icon(Icons.Filled.Work, null, Modifier.size(18.dp)) })
                        AssistChip(onClick = { salarySheet = "bonus" }, label = { Text(t("Bonus")) },
                            leadingIcon = { Icon(Icons.Filled.Redeem, null, Modifier.size(18.dp)) })
                    }
                }
                if (loanMode != null) {
                    val modes = listOf(LoanMode.BORROW to t("I borrowed"), LoanMode.LEND to t("I lent"), LoanMode.REPAY to t("Repayment"))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        modes.forEach { (m, label) -> FilterChip(selected = loanMode == m, onClick = { vm.setLoanMode(m) }, label = { Text(label) }) }
                    }
                    if (loanMode == LoanMode.REPAY) {
                        Label(t("Loan"))
                        if (loans.isEmpty()) Text(t("No open loans yet."), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            loans.forEach { l ->
                                FilterChip(selected = l.loan.id == s.loanId, onClick = { vm.setLoan(l.loan.id) },
                                    label = { Text((if (l.direction == app.khutru.core.loan.LoanDirection.LENT) t("Lent") + " · " else "") + l.loan.counterparty +
                                        " · " + d.money(l.outstanding, d.currency(l.currency), compact = true)) })
                            }
                        }
                    }
                }
            }
        }

        val plain = loanMode == null && (s.type == TxnType.EXPENSE || s.type == TxnType.INCOME)
        val transfer = loanMode == null && s.type == TxnType.TRANSFER

        // Optional details, each shown in the card it belongs to: split and bank charge with the amount, who spent it with
        // the account, the bill it pays with the date, tags and receipts with the title. Each starts as one small
        // button with an icon, and opens in place when tapped (or when it already holds something).
        val extras = loanMode == null && s.type != TxnType.ADJUSTMENT
        val receiptCount = vm.receipts.collectAsStateWithLifecycle().value.size + vm.pendingReceipts.collectAsStateWithLifecycle().value.size
        var showTags by rememberSaveable { mutableStateOf(false) }
        var showReceipt by rememberSaveable { mutableStateOf(vm.scanFirst) }
        val tagsAllowed = extras && (features[app.khutru.settings.Feature.TAGS] || s.tagIds.isNotEmpty())
        val tagsOn = tagsAllowed && (showTags || s.tagIds.isNotEmpty())
        val receiptAllowed = extras && features[app.khutru.settings.Feature.RECEIPTS]
        val receiptOn = receiptAllowed && (showReceipt || receiptCount > 0)
        val chargeAllowed = extras && vm.chargeAllowed(s) && s.chargeFromTotal == null && (features[app.khutru.settings.Feature.CHARGES] || s.chargeOn)
        val billAllowed = extras && (rules.isNotEmpty() || s.recurringId != null) && (features[app.khutru.settings.Feature.RECURRING] || s.recurringId != null)
        val spentByOn = extras && s.type == TxnType.EXPENSE && features[app.khutru.settings.Feature.SPENT_BY] && spenders.isNotEmpty()
        val owedAllowed = extras && s.type == TxnType.EXPENSE && !s.split && (features[app.khutru.settings.Feature.OWED] || s.forOthers)
        val splitAdd = extras && plain && !s.split && !s.forOthers
        val owedAdd = owedAllowed && !s.forOthers
        val chargeAdd = chargeAllowed && !s.chargeOn
        // More options: rarely used details, closed until asked for. It opens by itself when one of them holds something.
        val moreHasValue = tagsOn || receiptOn || s.recurringId != null
        val moreAvailable = tagsAllowed || receiptAllowed || splitAdd || owedAdd || chargeAdd || billAllowed
        var moreOpen by rememberSaveable { mutableStateOf(false) }
        val showMore = moreAvailable && (moreOpen || moreHasValue)

        // 2. When: right under the kind, large (as in Cashew). Swiping the date moves a day back or forward.
        Column {
            KCard(padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DaySwiper(s.date, Modifier.weight(1f), onPick = { showDate = true; keypadFor = null }) { vm.setDate(it) }
                    TimeButton(d.time(s.time)) { showTime = true; keypadFor = null }
                }
                if (s.date.isAfter(java.time.LocalDate.now(d.zone))) Text(t("Future date: it counts from that day, not today."),
                    Modifier.padding(horizontal = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        // 3. How much: the category sits on the amount's left (as in Cashew), then the account it left or came into.
        Column {
            KCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (plain && !s.split) CategoryTile(catById[s.categoryId], catById) { pickCategoryFor = "main"; keypadFor = null }
                    // Amount display: tap to bring up the calculator keypad.
                    Box(Modifier.weight(1f)) {
                        AmountDisplay(
                            label = when (loanMode) {
                                LoanMode.BORROW -> t("Amount borrowed ({0})", ccy.code)
                                LoanMode.LEND -> t("Amount lent ({0})", ccy.code)
                                LoanMode.REPAY -> t(if (lentSide) "Principal received back ({0})" else "Principal ({0})", ccy.code)
                                null -> if (crossCurrency) t("Sent ({0})", ccy.code) else if (s.forOthers && s.type == TxnType.EXPENSE) t("Whole bill ({0})", ccy.code) else ccy.code
                            },
                            expr = s.expr, preview = vm.amountMinor(s)?.let { d.money(it, ccy) },
                            color = typeColor, focused = keypadFor == MAIN,
                            onClick = { openKeypad(MAIN) },
                        )
                    }
                }
                // The category the title points to (a rule or past entries). Hidden while a prompt is open: it shows its own.
                val suggestion = s.suggestedCategoryId?.takeIf { it != s.categoryId }?.let { catById[it] }
                if (suggestion != null && plain && !s.split && promptStep == null) {
                    SuggestedCategoryPill(t("Use {0}", suggestion.name)) { vm.setCategory(suggestion.id) }
                }
                if (plain && s.split) {
                    SplitEditor(s, vm, catById, ccy, typeColor, keypadFor, onFocusLine = { openKeypad(it) },
                        onRemoveLine = { id -> if (keypadFor == id) keypadFor = null; vm.removeLine(id) },
                    ) { lineId -> pickCategoryFor = lineId; keypadFor = null }
                }
                if (crossCurrency) {
                    AmountDisplay(
                        label = t("Received ({0})", toCcy.code), expr = s.toExpr,
                        preview = vm.evalMinor(s.toExpr, toCcy)?.let { d.money(it, toCcy) },
                        color = typeColor, focused = keypadFor == RECEIVED,
                        onClick = { openKeypad(RECEIVED) },
                    )
                }

                // A charge split off a bank SMS stays in view, since the amount above depends on it; otherwise it is a detail.
                if (vm.chargeAllowed(s) && s.chargeFromTotal != null) ChargeRow(s, vm, ccy, onFocus = { keypadFor = null })

                if (loanMode == LoanMode.REPAY && s.loanId != null) {
                    AmountDisplay(
                        label = t("Interest ({0})", ccy.code), expr = s.interestExpr,
                        preview = vm.evalMinor(s.interestExpr, ccy)?.let { d.money(it, ccy) },
                        color = MaterialTheme.colorScheme.onSurfaceVariant, focused = keypadFor == INTEREST,
                        onClick = { openKeypad(INTEREST) },
                    )
                    val principal = vm.amountMinor(s) ?: 0
                    val interest = vm.evalMinor(s.interestExpr, ccy) ?: 0
                    Text(t(if (lentSide) "Total received {0}" else "Total paid {0}", d.money(principal + interest, ccy)),
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(t(if (lentSide) "Principal reduces what is owed to you; interest is recorded as income."
                        else "Principal reduces what is owed; interest is recorded as an expense."),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                // The account the money left or came into; a transfer shows both.
                if (transfer) {
                    // Loans are worked from the Loan tab (lend, borrow, repay with interest), not moved into by hand: a
                    // transfer lists them only when this entry already uses one.
                    val movable = active.filter { it.kind != app.khutru.data.db.AccountKind.LOAN }
                    Label(t("From"))
                    AccountChips(movable, s.accountId, onPick = vm::setAccount)
                    Label(t("To"))
                    AccountChips(movable.filter { it.id != s.accountId }, s.toAccountId, onPick = vm::setToAccount)
                } else {
                    Label(t(when {
                        loanMode != null -> if (lentSide) (if (loanMode == LoanMode.LEND) "Paid from" else "Received into") else (if (loanMode == LoanMode.BORROW) "Received into" else "Paid from")
                        s.type == TxnType.EXPENSE -> "Paid from"
                        s.type == TxnType.INCOME -> "Received into"
                        else -> "Account"
                    }))
                    // Spending and income happen in everyday accounts: loan and locked accounts (SSF, FD) only clutter the
                    // choice there; locked ones stay available for transfers. Loan accounts never show: loans are worked from the Loan tab.
                    val everyday = if (plain) active.filter { (it.kind != app.khutru.data.db.AccountKind.LOAN && !it.locked) } else active
                    AccountChips(everyday, s.accountId, onPick = vm::setAccount)
                }

                // Who spent it: with the account it was paid from.
                if (spentByOn) {
                    IconLabel(Icons.Filled.Person, t("Spent by"))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        spenders.forEach { p ->
                            FilterChip(selected = s.spentBy == p.id, onClick = { vm.toggleSpentBy(p.id) }, label = { Text(p.name) })
                        }
                        AssistChip(onClick = { addingPerson = true; keypadFor = null }, label = { Text(t(if (spenders.isEmpty()) "Add person" else "Person")) },
                            leadingIcon = { Icon(Icons.Filled.Add, null, Modifier.size(18.dp)) })
                    }
                }
                // Paid for others: who else the bill was for, and each share.
                if (owedAllowed && s.forOthers) ForOthersSection(vm, s, people, ccy, onFocus = { keypadFor = null })
                if (s.chargeOn && chargeAllowed) ChargeRow(s, vm, ccy, onFocus = { keypadFor = null })
            }
        }

        // 4. Title and note. Loans name the other side and keep no note (the loan's own page holds the details).
        if (loanMode != LoanMode.REPAY) Column {
            KCard {
                OutlinedTextField(
                    value = s.title, onValueChange = vm::setTitle,
                    label = { Text(t(when (loanMode) { LoanMode.BORROW -> "Lender (bank or person)"; LoanMode.LEND -> "Lent to"; else -> "Title (e.g. Momo, Groceries, Rent)" })) },
                    singleLine = true, modifier = Modifier.fillMaxWidth().focusRequester(titleFocus).then(closesKeypad), shape = MaterialTheme.shapes.small,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
                if (loanMode == null) OutlinedTextField(value = s.note, onValueChange = vm::setNote, label = { Text(t("Note (optional)")) },
                    modifier = Modifier.fillMaxWidth().then(closesKeypad), shape = MaterialTheme.shapes.small,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
            }
        }

        // 5. More options: tags and receipts, then the advanced ones (split, paid for others, bank charge, bill it pays).
        if (moreAvailable) Column {
            if (!moreHasValue) Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.Center) {
                androidx.compose.material3.FilledTonalButton(onClick = { moreOpen = !moreOpen; keypadFor = null }) {
                    Text(t(if (showMore) "Fewer options" else "More options"))
                    Spacer(Modifier.width(4.dp))
                    Icon(if (showMore) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null, Modifier.size(18.dp))
                }
            }
            if (showMore) KCard {
                // Tapping "Tag" opens the tag picker straight away; the row stays once the entry has a tag.
                if (tagsOn) TagsRow(s, vm, openPicker = showTags && s.tagIds.isEmpty(), onFocus = { keypadFor = null })
                if (receiptOn) ReceiptsRow(vm, onClose = { keypadFor = null }, autoStart = vm.scanFirst)
                if ((tagsAllowed && !tagsOn) || (receiptAllowed && !receiptOn)) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (tagsAllowed && !tagsOn) DetailChip(Icons.Filled.Tag, t("Tag")) { showTags = true; keypadFor = null }
                    if (receiptAllowed && !receiptOn) DetailChip(Icons.AutoMirrored.Filled.ReceiptLong, t("Receipt")) { showReceipt = true; keypadFor = null }
                }
                if (splitAdd || owedAdd || chargeAdd || billAllowed) {
                    Label(t("Advanced"))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (splitAdd) DetailChip(Icons.AutoMirrored.Filled.CallSplit, t("Split")) { vm.toggleSplit() }
                        if (owedAdd) DetailChip(Icons.Filled.Groups, t("For others")) { vm.setForOthers(true); keypadFor = null }
                        if (chargeAdd) DetailChip(Icons.Filled.AccountBalance, t("Bank charge")) { vm.setChargeOn(true); keypadFor = null }
                        if (billAllowed) {
                            val rule = s.recurringId?.let { id -> rules.firstOrNull { it.id == id } }
                            if (s.recurringId != null) AssistChip(onClick = { pickRecurring = true; keypadFor = null }, leadingIcon = { Icon(Icons.Filled.EventRepeat, null, Modifier.size(18.dp)) },
                                label = { Text(s.occurrence?.let { t("Pays {0} for {1}", rule?.name ?: t("a bill"), d.shortDate(it)) }
                                    ?: t("Pays {0}", rule?.name ?: t("a bill"))) })
                            else DetailChip(Icons.Filled.EventRepeat, t("Bill it pays")) { pickRecurring = true; keypadFor = null }
                        }
                    }
                }
            }
        }

        if (loanMode == LoanMode.BORROW || loanMode == LoanMode.LEND) Column {
            Text(t("Interest and EMIs can be added later in Loans."), Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        s.error?.let { e -> Text(e, Modifier.padding(horizontal = 20.dp, vertical = 6.dp), color = MaterialTheme.colorScheme.error) }
        } }
    }

    val cfg = stepsCfg
    val current = promptStep?.let { n -> AddStep.entries.firstOrNull { it.name == n } }
    if (cfg != null && current != null) AddPromptSheet(
        vm, cfg, current,
        onStep = { promptStep = it.name },
        onFinish = {
            if (!cfg.addImmediately) { promptStep = null; keypadFor = null }
            else if (!promptSaving) {
                promptSaving = true
                val now = vm.ui.value
                val what = listOfNotNull(now.title.ifBlank { null } ?: catById[now.categoryId]?.name,
                    vm.amountMinor(now)?.let { d.money(it, vm.currencyOf(now.accountId)) }).joinToString(" · ")
                scope.launch {
                    // One notice: "Added: Momo · Rs. 200" with Undo (the save posts it).
                    vm.save(if (what.isNotEmpty()) t("Added: {0}", what) else t("Added")).join()
                    promptSaving = false
                    val after = vm.ui.value
                    if (!after.saved) {
                        // Not complete (e.g. no account yet): the full form shows what is missing.
                        promptStep = null
                        after.error?.let { android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_LONG).show() }
                    }
                }
            }
        },
        // Closing the questions shows the whole page as it is: no keyboard or keypad opens over it.
        onClose = { promptStep = null; focusManager.clearFocus(); keypadFor = null },
        onChangeSteps = { promptStep = null; onEditSteps() },
    )

    pickCategoryFor?.let { target ->
        CategoryPickerSheet(
            categories = categories.filter { it.type.fits(vm.categoryTypeFor(s.type)) && !it.archived },
            onDismiss = { pickCategoryFor = null },
            onPick = { id ->
                if (target == "main") vm.setCategory(id)
                else s.lines.firstOrNull { it.id == target }?.let { vm.updateLine(it.copy(categoryId = id)) }
                pickCategoryFor = null
            },
        )
    }
    if (pickRecurring) RecurringPicker(vm, rules, s, onDismiss = { pickRecurring = false })
    if (showHistory) HistorySheet(vm, accounts, catById, people, onDismiss = { showHistory = false })
    if (addingPerson) {
        var name by remember { mutableStateOf("") }
        KSheet(t("Add person"), onDismiss = { addingPerson = false }, primaryLabel = t("Add"), primaryEnabled = name.isNotBlank(),
            onPrimary = { vm.addPerson(name); addingPerson = false }) {
            OutlinedTextField(name, { name = it }, label = { Text(t("Name")) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words))
        }
    }
    if (showDate) KDatePickerDialog(s.date, onDismiss = { showDate = false }) { vm.setDate(it); showDate = false }
    if (showTime) TimeDialog(s.time, onDismiss = { showTime = false }) { vm.setTime(it); showTime = false }
    if (namingQuick) {
        var name by remember { mutableStateOf(s.title.ifBlank { catById[s.categoryId]?.name.orEmpty() }) }
        KSheet(t("Save as quick entry"), onDismiss = { namingQuick = false }, primaryLabel = t("Save"), primaryEnabled = name.isNotBlank(),
            onPrimary = { namingQuick = false; vm.saveAsQuick(name) }) {
            Text(t("Keeps the account, category, title and amount (leave the amount empty to type it each time)."),
                Modifier.padding(start = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(name, { name = it }, singleLine = true, label = { Text(t("Name")) }, modifier = Modifier.fillMaxWidth())
        }
    }
    // Recorded salary or bonus entries are saved by the sheet: leave the editor as a save does.
    when (salarySheet) {
        "record" -> app.khutru.ui.settings.RecordSalarySheet(onDismiss = { salarySheet = null }, onRecorded = {
            salarySheet = null
            android.widget.Toast.makeText(context, t("Salary recorded"), android.widget.Toast.LENGTH_SHORT).show()
            onDone()
        })
        "bonus" -> app.khutru.ui.settings.RecordBonusSheet(onDismiss = { salarySheet = null }, onRecorded = {
            salarySheet = null
            android.widget.Toast.makeText(context, t("Bonus recorded"), android.widget.Toast.LENGTH_SHORT).show()
            onDone()
        })
    }
}

@Composable
private fun Label(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** A [Label] with a small icon before it. */
@Composable
private fun IconLabel(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) =
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(icon, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Label(text)
    }

/**
 * Paid for others: chips for who the bill was for (Me, the family's people, anyone owed before, any typed name) and
 * each share. Shares are equal (whole rupees, the odd amount on me) until one is typed; "Split equally" goes back.
 * Only my share is spending; the rest shows on More → Owed to me until paid back.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ForOthersSection(vm: EditTxnViewModel, s: EditTxnUi, people: List<app.khutru.data.db.PersonEntity>,
                             ccy: app.khutru.core.money.Currency, onFocus: () -> Unit) {
    val d = LocalDisplay.current
    val known by vm.owedParties.collectAsStateWithLifecycle()
    val split = vm.shareSplit(s)
    val owed by vm.billOwed.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf(false) }
    // Each saved share with what is still to come back, paired with the name shown here.
    fun statusOf(sh: ShareUi) = owed?.shares?.firstOrNull {
        (sh.personId != null && it.personId == sh.personId) || (sh.payeeId != null && it.personId == null && it.payeeId == sh.payeeId)
    }
    val open = s.shares.mapNotNull { sh -> statusOf(sh)?.takeIf { it.left > 0 }?.let { it to sh.name } }
    var settling by remember { mutableStateOf(false) }
    if (settling && open.isNotEmpty()) {
        // One sheet for the whole bill: tick who paid back (their full share), and where the money came in.
        val back = app.khutru.core.money.Currencies.find(open.first().first.currency) ?: ccy
        val accounts = remember(back.code) { vm.paybackAccounts(back.code) }
        var picked by remember { mutableStateOf(open.map { it.first.shareId }.toSet().takeIf { open.size == 1 } ?: emptySet()) }
        var into by remember { mutableStateOf((accounts.firstOrNull { it.id == s.accountId } ?: accounts.firstOrNull())?.id) }
        val total = open.filter { it.first.shareId in picked }.sumOf { it.first.left }
        KSheet(t("Who paid you back?"), onDismiss = { settling = false },
            primaryLabel = if (total > 0) t("Save · {0}", d.money(total, back)) else t("Save"),
            primaryEnabled = picked.isNotEmpty() && into != null, unsaved = picked.isNotEmpty(),
            onPrimary = {
                open.filter { it.first.shareId in picked }.forEach { (st, name) -> vm.settleShare(st, name, vm.majorText(st.left, back), into!!) }
                settling = false
            }) {
            Column {
                open.forEach { (st, name) ->
                    val on = st.shareId in picked
                    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable { picked = if (on) picked - st.shareId else picked + st.shareId },
                        verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.Checkbox(on, null)
                        Text(name, Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodyLarge, maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        Text(d.money(st.left, back), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            Text(t("Received into"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            app.khutru.ui.components.KChoiceChips(accounts.map { it.id to it.name }, into, { into = it })
            Text(t("Paid back only part? Record it on More → Owed to me."), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { IconLabel(Icons.Filled.Groups, t("Paid for")) }
        IconButton(onClick = { vm.setForOthers(false) }) { Icon(Icons.Filled.Close, t("Not paid for others")) }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = s.includeMe, onClick = vm::toggleIncludeMe, label = { Text(t("Me")) })
        people.filter { !vm.isMe(it.id) }.forEach { p ->
            FilterChip(selected = s.shares.any { it.personId == p.id }, onClick = { vm.toggleShare("p:${p.id}", p.id, null, p.name) }, label = { Text(p.name) })
        }
        // Names typed before (not family people), most recent first; then names typed in this bill.
        known.filter { it.party.payeeId != null }.sortedByDescending { it.lastDate }.distinctBy { it.party.key }.take(8).forEach { o ->
            FilterChip(selected = s.shares.any { it.key == o.party.key }, onClick = { vm.toggleShare(o.party.key, null, o.party.payeeId, o.party.name) },
                label = { Text(o.party.name) })
        }
        s.shares.filter { it.key.startsWith("n:") }.forEach { sh ->
            FilterChip(selected = true, onClick = { vm.toggleShare(sh.key, null, null, sh.name) }, label = { Text(sh.name) })
        }
        AssistChip(onClick = { adding = true; onFocus() }, label = { Text(t("Name")) },
            leadingIcon = { Icon(Icons.Filled.Add, null, Modifier.size(18.dp)) })
    }
    if (s.shares.isEmpty()) {
        Text(t("Pick who else this was for, or type any name."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    } else if (split != null) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (s.includeMe) Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(t("Me (spending)"), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Text(d.money(split.mine, ccy), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold,
                    color = if (split.mine <= 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
            }
            s.shares.forEachIndexed { i, sh ->
                // Name with how much is back under it (saved bills), and the share on the right: one row per person.
                val st = statusOf(sh)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(sh.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        if (st != null) {
                            val back = app.khutru.core.money.Currencies.find(st.currency) ?: ccy
                            Text(when {
                                st.left == 0L -> "✓ " + t("Paid back")
                                st.left < st.amount -> t("{0} to come back", d.money(st.left, back))
                                else -> t("Not paid back")
                            }, style = MaterialTheme.typography.bodySmall,
                                color = if (st.left == 0L) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    OutlinedTextField(
                        value = if (s.customShares) sh.expr else vm.majorText(split.others.getOrElse(i) { 0 }, ccy),
                        onValueChange = { vm.setShareExpr(sh.key, it) }, singleLine = true, shape = MaterialTheme.shapes.small,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        textStyle = MaterialTheme.typography.bodyLarge.copy(textAlign = androidx.compose.ui.text.style.TextAlign.End),
                        modifier = Modifier.width(140.dp).onFocusChanged { if (it.isFocused) onFocus() }
                            .semantics { contentDescription = t("{0}'s share", sh.name) },
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(t("Owed to you: {0}", d.money(split.others.sum(), ccy)), Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (s.customShares) TextButton(onClick = vm::equalShares) { Text(t("Split equally")) }
            }
            // One Settle up for the bill (not one per person): the sheet asks who paid back.
            if (open.isNotEmpty()) androidx.compose.material3.FilledTonalButton(onClick = { settling = true },
                Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Icon(Icons.Filled.Groups, null, Modifier.size(18.dp))
                Text(t("Settle up"), Modifier.padding(start = 8.dp))
            }
            if (split.mine < 0 || (!s.includeMe && split.mine != 0L))
                Text(t("Shares add up to {0}; the bill is {1}", d.money(split.others.sum(), ccy), d.money(split.others.sum() + split.mine, ccy)),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
    }
    if (adding) {
        var name by remember { mutableStateOf("") }
        KSheet(t("Paid for"), onDismiss = { adding = false }, primaryLabel = t("Add"), primaryEnabled = name.isNotBlank(),
            onPrimary = { vm.addShareName(name); adding = false }) {
            Text(t("Anyone: they do not need Khutru or to be in the family."), Modifier.padding(start = 4.dp),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(name, { name = it }, label = { Text(t("Name")) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words))
        }
    }
}

/** One optional detail not added yet (Split, Bank charge, Tag…): a small button with its icon. */
@Composable
private fun DetailChip(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) =
    AssistChip(onClick = onClick, label = { Text(label) }, leadingIcon = { Icon(icon, null, Modifier.size(18.dp)) })

/** Clock-face time picker (switchable to typing), 12-hour like the times shown in lists. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun TimeDialog(initial: java.time.LocalTime, onDismiss: () -> Unit, onPick: (java.time.LocalTime) -> Unit) {
    val state = androidx.compose.material3.rememberTimePickerState(initial.hour, initial.minute, is24Hour = false)
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = { onPick(java.time.LocalTime.of(state.hour, state.minute)) }) { Text(t("OK")) } },
        dismissButton = {
            Row {
                TextButton(onClick = { onPick(java.time.LocalTime.now().withSecond(0).withNano(0)) }) { Text(t("Now")) }
                TextButton(onClick = onDismiss) { Text(t("Cancel")) }
            }
        },
        text = { androidx.compose.material3.TimePicker(state) },
    )
}

@Composable
internal fun AmountDisplay(label: String, expr: String, preview: String?, color: androidx.compose.ui.graphics.Color, focused: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick, shape = MaterialTheme.shapes.medium,
        // A soft tint of the entry's colour; a border while the keypad types into it.
        color = color.copy(alpha = 0.06f),
        border = if (focused) androidx.compose.foundation.BorderStroke(1.5.dp, color) else null,
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = t("Amount") },
    ) {
        // As in Cashew: while a sum is typed, the sum shows small and the worked-out amount big.
        val sum = CalcInput.isExpression(expr) && preview != null
        Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.End) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (sum) Text(expr, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.End, maxLines = 1, modifier = Modifier.weight(1f).padding(start = 8.dp),
                    autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 11.sp, maxFontSize = 18.sp))
            }
            // Shrinks to fit beside the category tile, so long amounts stay on one line.
            Text(if (sum) preview!! else expr.ifEmpty { "0" }, style = MaterialTheme.typography.displayMedium, color = color,
                fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End, maxLines = 1,
                modifier = Modifier.fillMaxWidth(),
                autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 18.sp, maxFontSize = 45.sp))
        }
    }
}

/** Opens the Add account page (set by the app's navigation); null where a page cannot be opened over a sheet. */
val LocalAddAccount = androidx.compose.runtime.staticCompositionLocalOf<(() -> Unit)?> { null }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AccountChips(accounts: List<AccountEntity>, selected: String?, onAdd: (() -> Unit)? = LocalAddAccount.current,
                          onPick: (String) -> Unit) {
    // "+ Add account" opens the Add account page; on coming back the new account is picked here.
    var waiting by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(accounts) {
        val before = waiting ?: return@LaunchedEffect
        accounts.firstOrNull { it.id !in before }?.let { onPick(it.id); waiting = null }
    }
    val add = onAdd?.let { go -> { waiting = accounts.map { it.id }; go() } }
    if (accounts.isEmpty()) {
        if (add != null) androidx.compose.material3.AssistChip(onClick = add, label = { Text(t("Add an account")) },
            leadingIcon = { Icon(Icons.Filled.Add, null, Modifier.size(18.dp)) })
        else Text(t("No account yet"), color = MaterialTheme.colorScheme.error)
        return
    }
    // One scrolling row instead of rows of chips, in the app's account order (the default first, then your own, family
    // members' last: see AccountOrder); it opens scrolled to the chosen account.
    val ordered = accounts
    val state = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(Unit) { ordered.indexOfFirst { it.id == selected }.takeIf { it > 0 }?.let { state.scrollToItem(it) } }
    androidx.compose.foundation.lazy.LazyRow(state = state, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(ordered.size, key = { ordered[it].id }) { i ->
            val a = ordered[i]
            FilterChip(
                selected = a.id == selected, onClick = { onPick(a.id) }, label = { Text(a.name, maxLines = 1) },
                leadingIcon = { Icon(KIcons.forAccount(a.kind, a.subtype), null, Modifier.size(18.dp)) },
            )
        }
        if (add != null) item(key = "add") {
            androidx.compose.material3.AssistChip(onClick = add, label = { Text(t("Account")) },
                leadingIcon = { Icon(Icons.Filled.Add, t("Add"), Modifier.size(18.dp)) })
        }
    }
}

@Composable
internal fun CategoryTile(cat: CategoryEntity?, all: Map<String, CategoryEntity>, onClick: () -> Unit) {
    val parent = cat?.parentId?.let { all[it] }
    val tint = colorOf(cat?.color ?: parent?.color, MaterialTheme.colorScheme.outline)
    // Foundation only (no Surface): see the crash note on the form's list item.
    Column(
        Modifier.width(84.dp).clip(MaterialTheme.shapes.medium).background(tint.copy(alpha = 0.10f))
            .clickable(onClickLabel = t("Choose category"), onClick = onClick).padding(vertical = 12.dp, horizontal = 6.dp)
            .semantics { contentDescription = t("Category, {0}", cat?.name ?: t("not chosen")) },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        IconBadge(KIcons.of(cat?.icon), tint, size = 44.dp)
        Spacer(Modifier.height(6.dp))
        Text(cat?.name ?: t("Category"), style = MaterialTheme.typography.labelMedium, maxLines = 2, textAlign = TextAlign.Center,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            color = if (cat == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
internal fun CategoryField(cat: CategoryEntity?, all: Map<String, CategoryEntity>, onClick: () -> Unit) {
    val parent = cat?.parentId?.let { all[it] }
    Surface(onClick = onClick, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBadge(KIcons.of(cat?.icon), colorOf(cat?.color ?: parent?.color, MaterialTheme.colorScheme.outline))
            Spacer(Modifier.width(12.dp))
            Column {
                Text(cat?.name ?: t("Choose category"), style = MaterialTheme.typography.titleMedium)
                parent?.let { Text(it.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
}

@Composable
private fun SplitEditor(
    s: EditTxnUi, vm: EditTxnViewModel, cats: Map<String, CategoryEntity>, ccy: app.khutru.core.money.Currency,
    amountColor: androidx.compose.ui.graphics.Color, focused: String?, onFocusLine: (String) -> Unit, onRemoveLine: (String) -> Unit,
    onPickCategory: (String) -> Unit,
) {
    val d = LocalDisplay.current
    val total = vm.amountMinor(s) ?: 0
    val allocated = s.lines.sumOf { vm.lineMinor(it) ?: 0 }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Label(t("Split into items"), Modifier.weight(1f))
        TextButton(onClick = vm::toggleSplit) { Text(t("Unsplit")) }
    }
    s.lines.forEachIndexed { i, l ->
        val cat = l.categoryId?.let { cats[it] }
        val parent = cat?.parentId?.let { cats[it] }
        Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).clip(MaterialTheme.shapes.medium).clickable { onPickCategory(l.id) }.padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    IconBadge(KIcons.of(cat?.icon), colorOf(cat?.color ?: parent?.color, MaterialTheme.colorScheme.outline), size = 32.dp)
                    Spacer(Modifier.width(10.dp))
                    Column {
                        // The line's note (e.g. who was paid, from a combined SMS) shows too, so lines can be told apart.
                        val note = l.note.trim()
                        Text(cat?.name ?: note.ifEmpty { t("Item {0}: choose category", i + 1) }, style = MaterialTheme.typography.titleSmall, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, color = if (cat == null && note.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
                        val sub = if (cat == null) note.takeIf { it.isNotEmpty() }?.let { t("Choose category") }
                            else listOfNotNull(parent?.name, note.takeIf { it.isNotEmpty() }).joinToString(" · ").ifEmpty { null }
                        sub?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
                // Amount: tap to type it on the calculator keypad.
                val isFocused = focused == l.id
                Surface(onClick = { onFocusLine(l.id) }, shape = MaterialTheme.shapes.small,
                    color = if (isFocused) MaterialTheme.colorScheme.surfaceContainerHighest else androidx.compose.ui.graphics.Color.Transparent,
                    border = if (isFocused) androidx.compose.foundation.BorderStroke(1.dp, amountColor) else null,
                    modifier = Modifier.widthIn(min = 88.dp)) {
                    Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), horizontalAlignment = Alignment.End) {
                        Text(l.expr.ifEmpty { "0" }, style = MaterialTheme.typography.titleMedium, color = amountColor, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        if (CalcInput.isExpression(l.expr)) vm.lineMinor(l)?.let {
                            Text("= " + d.money(it, ccy), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                IconButton(onClick = { onRemoveLine(l.id) }, enabled = s.lines.size > 2) { Icon(Icons.Filled.Close, t("Remove item")) }
            }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { vm.addLine(); vm.ui.value.lines.lastOrNull()?.let { onFocusLine(it.id) } }) { Text(t("+ Add item")) }
        Spacer(Modifier.weight(1f))
        val left = total - allocated
        Text(if (left == 0L) t("Balanced") else t(if (left > 0) "Left: {0}" else "Over: {0}", d.money(kotlin.math.abs(left), ccy)),
            color = if (left == 0L) MoneyColors.income() else MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.labelLarge)
    }
    HorizontalDivider()
}

/** Who changed this entry and how, newest first. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HistorySheet(
    vm: EditTxnViewModel, accounts: List<AccountEntity>, cats: Map<String, CategoryEntity>,
    people: List<app.khutru.data.db.PersonEntity>, onDismiss: () -> Unit,
) {
    val raw by vm.history.collectAsStateWithLifecycle()
    val me by vm.myUserId.collectAsStateWithLifecycle()
    val d = LocalDisplay.current
    val accName = accounts.associate { it.id to it.name }
    val personName = (people + app.khutru.data.SpentBy.shared()).associate { it.id to it.name }
    val ccy = vm.currencyOf(vm.ui.value.accountId)
    val names = app.khutru.data.HistoryNames(
        account = { it?.let { id -> accName[id] ?: t("removed account") } ?: "—" },
        category = { it?.let { id -> cats[id]?.name ?: t("removed category") } ?: t("Uncategorised") },
        person = { it?.let { id -> personName[id] ?: t("removed person") } ?: "—" },
        money = { d.money(it, ccy) }, date = { d.date(it) },
    )
    val timeFmt = remember { java.time.format.DateTimeFormatter.ofPattern("h:mm a", java.util.Locale.ENGLISH) }
    KSheet(t("History"), onDismiss = onDismiss) {
        Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (raw.isEmpty()) Text(t("No changes recorded yet."),
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            raw.forEach { a ->
                val after = app.khutru.data.EntryHistory.decode(a.after) ?: return@forEach
                val (action, changes) = app.khutru.data.EntryHistory.describe(app.khutru.data.EntryHistory.decode(a.before), after, names)
                val at = java.time.Instant.ofEpochMilli(a.at).atZone(java.time.ZoneId.systemDefault())
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(action, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(t(if (a.userId == me) "You" else "Family member") + " · " + d.date(at.toLocalDate()) + ", " + at.format(timeFmt),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    changes.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
                }
            }
        }
    }
}

/** Pick which recurring rule, and which of its scheduled payments, this entry pays. */
@Composable
private fun RecurringPicker(vm: EditTxnViewModel, rules: List<app.khutru.data.db.RecurringRuleEntity>, s: EditTxnUi, onDismiss: () -> Unit) {
    val d = LocalDisplay.current
    var rule by remember { mutableStateOf(rules.firstOrNull { it.id == s.recurringId }) }
    var payments by remember { mutableStateOf<List<app.khutru.data.ScheduledPayment>?>(null) }
    androidx.compose.runtime.LaunchedEffect(rule?.id) { payments = null; rule?.let { payments = vm.paymentsFor(it.id) } }
    val r = rule
    KSheet(
        title = r?.let { t("Which {0} payment?", it.name) } ?: t("Recurring payment"),
        onDismiss = onDismiss,
        secondaryLabel = when {
            r != null -> t("Other rule")
            s.recurringId != null -> t("Not a recurring payment")
            else -> null
        },
        onSecondary = { if (r != null) rule = null else { vm.setRecurring(null, null); onDismiss() } },
    ) {
        if (r == null) {
            Text(t("Count this entry as a payment of:"), Modifier.padding(start = 4.dp),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            KSheetOptions {
                rules.forEach { x -> KSheetOption(x.name, x.id == s.recurringId, onClick = { rule = x }) }
            }
        } else when (val list = payments) {
            null -> Text(t("Loading…"), Modifier.padding(start = 4.dp))
            else -> {
                if (list.isEmpty()) Text(t("No open payments for this rule."), Modifier.padding(start = 4.dp))
                KSheetOptions {
                    list.forEach { p ->
                        val tag = t(when (p.state) {
                            app.khutru.data.PaymentState.MISSING -> "missing"
                            app.khutru.data.PaymentState.DUE -> "due"
                            app.khutru.data.PaymentState.UPCOMING -> "pay early"
                            app.khutru.data.PaymentState.PAID -> "this entry"
                            app.khutru.data.PaymentState.SKIPPED -> "skipped"
                        })
                        KSheetOption(d.shortDate(p.date), p.state == app.khutru.data.PaymentState.PAID,
                            onClick = { vm.setRecurring(r.id, p.date); onDismiss() }, detail = tag,
                            detailColor = if (p.state == app.khutru.data.PaymentState.MISSING) MaterialTheme.colorScheme.error else null)
                    }
                }
            }
        }
    }
}

/**
 * Receipt photos: the ML Kit document scanner finds the receipt's edges, straightens it and lets the user adjust
 * the crop (no camera permission needed). Without Google Play services it falls back to picking a photo.
 */
@Composable
private fun ReceiptsRow(vm: EditTxnViewModel, onClose: () -> Unit, autoStart: Boolean = false) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var autoStarted by rememberSaveable { mutableStateOf(false) }
    val saved by vm.receipts.collectAsStateWithLifecycle()
    val pending by vm.pendingReceipts.collectAsStateWithLifecycle()
    val busy by vm.receiptBusy.collectAsStateWithLifecycle()
    var viewing by remember { mutableStateOf<Any?>(null) } // AttachmentEntity or ReceiptImage
    val pick = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.addReceipt(context, uri)
    }
    val scan = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartIntentSenderForResult()) { r ->
        val uri = com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult.fromActivityResultIntent(r.data)?.pages?.firstOrNull()?.imageUri
        if (uri != null) vm.addReceipt(context, uri)
    }
    fun start() {
        onClose()
        val activity = context.findActivity() ?: return
        val options = com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(true).setPageLimit(1)
            .setResultFormats(com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
            .setScannerMode(com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions.SCANNER_MODE_FULL).build()
        val scanner = com.google.mlkit.vision.documentscanner.GmsDocumentScanning.getClient(options)
        fun pickPhoto() = pick.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly))
        // The scanner is a Play services module fetched on first use. If it is not on the phone yet, ask for it in the
        // background and let the user pick a photo now instead of waiting on a download screen.
        val modules = com.google.android.gms.common.moduleinstall.ModuleInstall.getClient(context)
        modules.areModulesAvailable(scanner).addOnSuccessListener { r ->
            if (r.areModulesAvailable()) scanner.getStartScanIntent(activity)
                .addOnSuccessListener { scan.launch(androidx.activity.result.IntentSenderRequest.Builder(it).build()) }
                .addOnFailureListener { pickPhoto() }
            else {
                modules.deferredInstall(scanner)
                android.widget.Toast.makeText(context, t("The receipt scanner is downloading. Pick a photo for now."), android.widget.Toast.LENGTH_LONG).show()
                pickPhoto()
            }
        }.addOnFailureListener { pickPhoto() }
    }
    LaunchedEffect(Unit) { if (autoStart && !autoStarted) { autoStarted = true; start() } }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(t("Receipt"), style = MaterialTheme.typography.labelLarge)
        androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(saved.size) { i -> ReceiptThumb(vm, saved[i]) { viewing = saved[i] } }
            items(pending.size) { i -> ReceiptThumb(pending[i].bitmap()) { viewing = pending[i] } }
            item {
                androidx.compose.material3.OutlinedCard(onClick = ::start, enabled = !busy, modifier = Modifier.size(72.dp, 96.dp)) {
                    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                        if (busy) androidx.compose.material3.CircularProgressIndicator(Modifier.size(24.dp))
                        else Icon(Icons.Filled.DocumentScanner, null)
                        Text(t(if (saved.isEmpty() && pending.isEmpty()) "Scan" else "Add"), style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
    viewing?.let { v ->
        androidx.compose.ui.window.Dialog(onDismissRequest = { viewing = null }, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
            androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = androidx.compose.ui.graphics.Color.Black) {
                Column {
                    Row(Modifier.fillMaxWidth().padding(8.dp)) {
                        IconButton(onClick = { viewing = null }) { Icon(Icons.Filled.Close, t("Close"), tint = androidx.compose.ui.graphics.Color.White) }
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = {
                            when (v) { is app.khutru.data.db.AttachmentEntity -> vm.removeReceipt(v); is app.khutru.data.ReceiptImage -> vm.dropPending(v) }
                            viewing = null
                        }) { Text(t("Remove"), color = androidx.compose.ui.graphics.Color.White) }
                    }
                    val bmp = when (v) {
                        is app.khutru.data.ReceiptImage -> v.bitmap()
                        is app.khutru.data.db.AttachmentEntity -> rememberReceiptBitmap(vm, v)
                        else -> null
                    }
                    if (bmp != null) androidx.compose.foundation.Image(bmp, t("Receipt"), Modifier.fillMaxSize().padding(8.dp),
                        contentScale = androidx.compose.ui.layout.ContentScale.Fit)
                    else Text(t("Receipt not available offline yet."), Modifier.padding(24.dp), color = androidx.compose.ui.graphics.Color.White)
                }
            }
        }
    }
}

@Composable
private fun rememberReceiptBitmap(vm: EditTxnViewModel, a: app.khutru.data.db.AttachmentEntity): androidx.compose.ui.graphics.ImageBitmap? {
    val bmp by androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, a.id) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            vm.receiptFile(a)?.let(app.khutru.data.ReceiptCompressor::load)?.asImageBitmap()
        }
    }
    return bmp
}

@Composable
private fun ReceiptThumb(vm: EditTxnViewModel, a: app.khutru.data.db.AttachmentEntity, onClick: () -> Unit) = ReceiptThumb(rememberReceiptBitmap(vm, a), onClick)

@Composable
private fun ReceiptThumb(bmp: androidx.compose.ui.graphics.ImageBitmap?, onClick: () -> Unit) {
    androidx.compose.material3.Card(onClick = onClick, modifier = Modifier.size(72.dp, 96.dp)) {
        if (bmp != null) androidx.compose.foundation.Image(bmp, t("Receipt"), Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Icon(Icons.Filled.Receipt, null) }
    }
}

private fun app.khutru.data.ReceiptImage.bitmap(): androidx.compose.ui.graphics.ImageBitmap? =
    android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()

private fun android.content.Context.findActivity(): android.app.Activity? {
    var c: android.content.Context? = this
    while (c is android.content.ContextWrapper) { if (c is android.app.Activity) return c; c = c.baseContext }
    return null
}

/**
 * A bank charge taken with this payment (the Rs 8 on a connectIPS transfer, an ATM fee). Saved as its own expense
 * under Fees & Charges so a year's charges can be seen by kind.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChargeRow(s: EditTxnUi, vm: EditTxnViewModel, ccy: app.khutru.core.money.Currency, onFocus: () -> Unit) {
    val d = LocalDisplay.current
    if (!s.chargeOn) {
        TextButton(onClick = { vm.setChargeOn(true) }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp)) {
            Icon(Icons.Filled.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text(t("Bank charge"))
        }
        return
    }
    androidx.compose.material3.Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.large) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(t("Bank charge"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                IconButton(onClick = { vm.setChargeOn(false) }) { Icon(Icons.Filled.Close, t("Remove bank charge")) }
            }
            s.chargeFromTotal?.let { total ->
                Text(t("The SMS showed {0}; the extra {1} looks like a charge. Remove it if it is not.",
                    d.money(total, ccy), d.money(total - (vm.amountMinor(s) ?: total), ccy)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                app.khutru.core.sms.ChargeKind.entries.forEach { k ->
                    FilterChip(selected = s.chargeKind == k, onClick = { vm.setChargeKind(k) }, label = { Text(t(k.label)) })
                }
            }
            OutlinedTextField(value = s.chargeExpr, onValueChange = vm::setChargeExpr, singleLine = true,
                label = { Text(t("Charge ({0})", ccy.code)) }, prefix = { Text(ccy.symbol + " ") },
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth().onFocusChanged { if (it.isFocused) onFocus() })
            val charge = vm.evalMinor(s.chargeExpr, ccy) ?: 0
            vm.amountMinor(s)?.let { amt ->
                if (charge > 0) Text(t("Total taken from the account: {0}", d.money(amt + charge, ccy)), style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** Tags on this entry (a trip, an event); "Add tag" picks one or creates it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagsRow(s: EditTxnUi, vm: EditTxnViewModel, openPicker: Boolean, onFocus: () -> Unit) {
    val all by vm.allTags.collectAsStateWithLifecycle()
    val active by vm.activeTagId.collectAsStateWithLifecycle()
    var picking by remember { mutableStateOf(openPicker) }
    val byId = remember(all) { all.associateBy { it.id } }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(t("Tags"), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            s.tagIds.forEach { id ->
                val name = byId[id]?.name ?: return@forEach
                androidx.compose.material3.InputChip(selected = true, onClick = { vm.toggleTag(id) },
                    label = { Text("#" + name) },
                    trailingIcon = { Icon(Icons.Filled.Close, t("Remove {0}", name), Modifier.size(16.dp)) })
            }
            androidx.compose.material3.AssistChip(onClick = { onFocus(); picking = true }, label = { Text(t(if (s.tagIds.isEmpty()) "Add tag" else "Tag")) },
                leadingIcon = { Icon(Icons.Filled.Add, null, Modifier.size(18.dp)) })
        }
        active?.let { id -> byId[id]?.takeIf { id in s.tagIds && s.isNew }?.let {
            Text(t("Added because \"{0}\" is on for new entries (More → Tags).", it.name), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        } }
    }
    if (picking) TagPickerSheet(
        all = all, selected = s.tagIds, active = active,
        onToggle = vm::toggleTag, onCreate = { vm.addTag(it) }, onSetActive = { vm.setActiveTag(it) },
        onDismiss = { picking = false },
    )
}

/** Most tags drawn at once; typing finds the rest. Keeps the sheet quick with hundreds of tags. */
private const val TAGS_SHOWN = 40

/**
 * Pick an entry's tags: a find-or-create field on top, tags as chips below (ticked when on this entry), filtered as you
 * type, a "Create" row when no tag has that name, and a switch to put the last picked tag on every new entry.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun TagPickerSheet(
    all: List<app.khutru.data.db.TagEntity>, selected: List<String>, active: String?,
    onToggle: (String) -> Unit, onCreate: (String) -> Unit, onSetActive: (String?) -> Unit, onDismiss: () -> Unit,
) {
    var q by rememberSaveable { mutableStateOf("") }
    val query = q.trim().removePrefix("#").trim().replace(Regex("""\s+"""), " ")
    // Order fixed for the sheet's life, so chips do not jump while tapping: tags already on the entry, the one on for
    // new entries, then the most recently made or renamed.
    val pickedAtOpen = remember { selected.toSet() }
    val ordered = remember(all, active) {
        all.sortedWith(compareByDescending<app.khutru.data.db.TagEntity> { it.id in pickedAtOpen }
            .thenByDescending { it.id == active }.thenByDescending { it.updatedAt })
    }
    val matches = remember(ordered, query) {
        if (query.isEmpty()) ordered else ordered.filter { it.name.contains(query, ignoreCase = true) }
    }
    val exact = remember(all, query) { all.firstOrNull { it.name.equals(query, ignoreCase = true) } }
    val selectedSet = selected.toSet()
    fun submit() {
        if (query.isEmpty()) return
        if (exact == null) onCreate(query) else if (exact.id !in selectedSet) onToggle(exact.id)
        q = ""
    }

    KSheet(t("Tags"), onDismiss = onDismiss, primaryLabel = t("Done"), onPrimary = onDismiss) {
            OutlinedTextField(
                value = q, onValueChange = { q = it }, singleLine = true, shape = MaterialTheme.shapes.small,
                label = { Text(t("Find or create a tag")) }, placeholder = { Text(t("e.g. Pokhara trip")) },
                leadingIcon = { Icon(Icons.Filled.Tag, null) },
                trailingIcon = if (q.isNotEmpty()) { { IconButton(onClick = { q = "" }) { Icon(Icons.Filled.Close, t("Clear search")) } } } else null,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { submit() }),
                modifier = Modifier.fillMaxWidth(),
            )
            if (query.isNotEmpty() && exact == null) {
                Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(onClickLabel = t("Create tag")) { submit() }
                    .heightIn(min = 48.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Add, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(12.dp))
                    Text(t("Create \"{0}\"", "#$query"), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            when {
                all.isEmpty() && query.isEmpty() -> Text(t("Type a name to make a tag."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                matches.isEmpty() && query.isNotEmpty() -> Text(t("No tag named like that yet."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else -> {
                    FlowRow(Modifier.fillMaxWidth().heightIn(max = 240.dp).verticalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        matches.take(TAGS_SHOWN).forEach { tag ->
                            val on = tag.id in selectedSet
                            FilterChip(
                                selected = on, onClick = { onToggle(tag.id) }, label = { Text("#" + tag.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                leadingIcon = if (on) { { Icon(Icons.Filled.Check, null, Modifier.size(18.dp)) } } else null,
                            )
                        }
                    }
                    if (matches.size > TAGS_SHOWN) Text(t("{0} more: type to find them.", matches.size - TAGS_SHOWN),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            // "On for new entries" for the tag picked last (a trip in progress): the same switch as on the tag's page.
            selected.lastOrNull()?.let { id -> all.firstOrNull { it.id == id } }?.let { tag ->
                val other = active?.takeIf { it != tag.id }?.let { a -> all.firstOrNull { it.id == a } }
                KDivider()
                KToggleRow(t("Add {0} to new entries", "#" + tag.name), active == tag.id, { on -> onSetActive(if (on) tag.id else null) },
                    subtitle = other?.let { t("Instead of {0}", "#" + it.name) } ?: t("Until you switch it off"))
            }
    }
}

/**
 * The entry's day, large: Today, Yesterday, Tomorrow or the date. Swiping it works like a carousel (as in Cashew): the
 * day follows the finger with the day before or after sliding in beside it; let go past a third of the width, or fling,
 * and it springs on to that day, otherwise it springs back. Tapping opens the calendar. Screen readers get the same as
 * "Previous day" / "Next day" actions. The slide is drawn in the graphics layer only, so a drag never recomposes.
 */
@Composable
private fun DaySwiper(date: java.time.LocalDate, modifier: Modifier, onPick: () -> Unit, onSet: (java.time.LocalDate) -> Unit) {
    val set by androidx.compose.runtime.rememberUpdatedState(onSet)
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val off = remember { androidx.compose.animation.core.Animatable(0f) }
    // The day shown at the centre. It moves on the moment a slide lands, so the new day is already centred when the
    // offset snaps back to 0 (no flash of the old day while the view model catches up).
    var shown by remember { androidx.compose.runtime.mutableStateOf(date) }
    androidx.compose.runtime.LaunchedEffect(date) { if (date != shown && !off.isRunning) shown = date }
    var width by remember { androidx.compose.runtime.mutableIntStateOf(1) }
    val fling = with(androidx.compose.ui.platform.LocalDensity.current) { 400.dp.toPx() }
    fun go(dir: Int) { val to = shown.plusDays(dir.toLong()); shown = to; set(to) }
    fun settle(velocity: Float) = scope.launch {
        val x = off.value; val w = width.toFloat()
        val dir = when {
            x > w / 3 || (velocity > fling && x > 0) -> -1
            x < -w / 3 || (velocity < -fling && x < 0) -> 1
            else -> 0
        }
        if (dir == 0) { off.animateTo(0f, androidx.compose.animation.core.spring(dampingRatio = 0.8f, stiffness = 500f), velocity); return@launch }
        try {
            off.animateTo(-dir * w, androidx.compose.animation.core.spring(dampingRatio = 1f, stiffness = 700f), velocity)
        } finally {
            // Landed, or a new drag grabbed it mid-slide: either way the day has moved on.
            go(dir); kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { off.snapTo(0f) }
        }
    }
    val prev = t("Previous day"); val next = t("Next day")
    Row(
        modifier.clip(MaterialTheme.shapes.medium)
            .pointerInput(Unit) {
                val tracker = androidx.compose.ui.input.pointer.util.VelocityTracker()
                detectHorizontalDragGestures(
                    onDragStart = { tracker.resetTracking() },
                    onDragCancel = { settle(0f) },
                    onDragEnd = { settle(tracker.calculateVelocity().x) },
                ) { change, dx ->
                    change.consume()
                    tracker.addPosition(change.uptimeMillis, change.position)
                    scope.launch { off.snapTo(off.value + dx) }
                }
            }
            .clickable(onClickLabel = t("Change date"), onClick = onPick)
            .semantics {
                customActions = listOf(
                    androidx.compose.ui.semantics.CustomAccessibilityAction(prev) { go(-1); true },
                    androidx.compose.ui.semantics.CustomAccessibilityAction(next) { go(1); true },
                )
            }
            .heightIn(min = 64.dp).padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconBadge(Icons.Filled.CalendarMonth, MaterialTheme.colorScheme.primary, size = 44.dp)
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f).clipToBounds().onSizeChanged { width = maxOf(1, it.width) }) {
            for (i in -1..1) {
                DayLabel(shown.plusDays(i.toLong()), Modifier.fillMaxWidth().graphicsLayer {
                    val x = off.value + i * width
                    translationX = x
                    // Days fade and shrink a little as they slide off centre, like a carousel.
                    val f = (kotlin.math.abs(x) / width).coerceIn(0f, 1f)
                    alpha = 1f - 0.7f * f
                    scaleX = 1f - 0.08f * f; scaleY = scaleX
                })
            }
        }
    }
}

@Composable
private fun DayLabel(date: java.time.LocalDate, modifier: Modifier) {
    val d = LocalDisplay.current
    val rel = d.relativeDay(date)
    Column(modifier) {
        Text(rel ?: d.shortDate(date), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(if (rel != null) d.date(date) + " · " + d.altShortDate(date) else d.weekday(date) + " · " + d.altShortDate(date),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

/** The entry's time, large, beside the date; tapping opens the clock. */
@Composable
private fun TimeButton(text: String, onClick: () -> Unit) {
    androidx.compose.material3.OutlinedButton(onClick = onClick, shape = MaterialTheme.shapes.medium,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp),
        modifier = Modifier.heightIn(min = 56.dp).semantics { contentDescription = t("Time, {0}", text) }) {
        Text(text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
    }
}
