package app.khutru.ui.txn

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.CallSplit
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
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
import app.khutru.ui.components.KDatePickerDialog
import app.khutru.ui.components.KIcons
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.components.MoneyColors
import app.khutru.ui.components.colorOf

private enum class AmountTarget { MAIN, RECEIVED }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EditTxnScreen(onDone: () -> Unit, vm: EditTxnViewModel = viewModel(factory = EditTxnViewModel.Factory)) {
    val s by vm.ui.collectAsStateWithLifecycle()
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    val d = LocalDisplay.current
    var keypadFor by rememberSaveable { mutableStateOf<AmountTarget?>(AmountTarget.MAIN) }
    var pickCategoryFor by remember { mutableStateOf<String?>(null) } // "main" or split line id
    var showDate by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(s.saved) { if (s.saved) onDone() }
    if (!s.loaded) return

    val active = accounts.filter { !it.archived }
    val ccy = vm.currencyOf(s.accountId)
    val toCcy = vm.currencyOf(s.toAccountId)
    val crossCurrency = s.type == TxnType.TRANSFER && s.toAccountId != null && ccy.code != toCcy.code
    val catById = categories.associateBy { it.id }
    val typeColor = when (s.type) {
        TxnType.INCOME -> MoneyColors.income(); TxnType.EXPENSE -> MoneyColors.expense(); else -> MaterialTheme.colorScheme.primary
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = onDone) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                title = { Text(if (s.isNew) "New entry" else "Edit entry") },
                actions = {
                    if (!s.isNew) IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Filled.Delete, "Delete") }
                    TextButton(onClick = vm::save) { Text("Save", fontWeight = FontWeight.Bold) }
                },
            )
        },
    ) { inner ->
        Column(Modifier.fillMaxSize().padding(inner).imePadding()) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {

                if (s.type != TxnType.ADJUSTMENT) {
                    val types = listOf(TxnType.EXPENSE to "Expense", TxnType.INCOME to "Income", TxnType.TRANSFER to "Transfer")
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        types.forEachIndexed { i, (t, label) ->
                            SegmentedButton(selected = s.type == t, onClick = { vm.setType(t) },
                                shape = SegmentedButtonDefaults.itemShape(i, types.size)) { Text(label) }
                        }
                    }
                }

                // Amount display: tap to bring up the calculator keypad.
                AmountDisplay(
                    label = if (crossCurrency) "Sent (${ccy.code})" else ccy.code,
                    expr = s.expr, preview = vm.amountMinor(s)?.let { d.money(it, ccy) },
                    color = typeColor, focused = keypadFor == AmountTarget.MAIN,
                    onClick = { keypadFor = AmountTarget.MAIN },
                )
                if (crossCurrency) {
                    AmountDisplay(
                        label = "Received (${toCcy.code})", expr = s.toExpr,
                        preview = vm.evalMinor(s.toExpr, toCcy)?.let { d.money(it, toCcy) },
                        color = typeColor, focused = keypadFor == AmountTarget.RECEIVED,
                        onClick = { keypadFor = AmountTarget.RECEIVED },
                    )
                }

                Label(if (s.type == TxnType.TRANSFER) "From" else "Account")
                AccountChips(active, s.accountId, onPick = vm::setAccount)
                if (s.type == TxnType.TRANSFER) {
                    Label("To")
                    AccountChips(active.filter { it.id != s.accountId }, s.toAccountId, onPick = vm::setToAccount)
                }

                if (s.type == TxnType.EXPENSE || s.type == TxnType.INCOME) {
                    if (!s.split) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Label("Category", Modifier.weight(1f))
                            TextButton(onClick = vm::toggleSplit) {
                                Icon(Icons.AutoMirrored.Filled.CallSplit, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("Split")
                            }
                        }
                        CategoryField(catById[s.categoryId], catById) { pickCategoryFor = "main"; keypadFor = null }
                    } else {
                        SplitEditor(s, vm, catById, ccy) { lineId -> pickCategoryFor = lineId; keypadFor = null }
                    }
                }

                OutlinedTextField(
                    value = s.title, onValueChange = vm::setTitle, label = { Text("Title / payee") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
                val suggestion = s.suggestedCategoryId?.let { catById[it] }
                if (suggestion != null && !s.split && (s.type == TxnType.EXPENSE || s.type == TxnType.INCOME)) {
                    AssistChip(onClick = { vm.setCategory(suggestion.id) },
                        leadingIcon = { Icon(Icons.Filled.AutoAwesome, null, Modifier.size(18.dp)) },
                        label = { Text("Use ${suggestion.name}") })
                }

                Row(Modifier.fillMaxWidth().clickable { showDate = true; keypadFor = null }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.CalendarMonth, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(d.date(s.date), style = MaterialTheme.typography.titleMedium)
                        Text(d.altDate(s.date), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

                OutlinedTextField(value = s.note, onValueChange = vm::setNote, label = { Text("Note") },
                    modifier = Modifier.fillMaxWidth(), minLines = 2)

                s.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Spacer(Modifier.height(8.dp))
            }

            keypadFor?.let { target ->
                Surface(tonalElevation = 3.dp) {
                    CalculatorKeypad(
                        modifier = Modifier.navigationBarsPadding(),
                        onKey = { k ->
                            val cur = if (target == AmountTarget.MAIN) s.expr else s.toExpr
                            val next = applyKey(cur, k)
                            if (target == AmountTarget.MAIN) vm.setExpr(next) else vm.setToExpr(next)
                        },
                        onDone = { keypadFor = null },
                    )
                }
            }
        }
    }

    pickCategoryFor?.let { target ->
        CategoryPickerSheet(
            categories = categories.filter { it.type == vm.categoryTypeFor(s.type) && !it.archived },
            onDismiss = { pickCategoryFor = null },
            onPick = { id ->
                if (target == "main") vm.setCategory(id)
                else s.lines.firstOrNull { it.id == target }?.let { vm.updateLine(it.copy(categoryId = id)) }
                pickCategoryFor = null
            },
        )
    }
    if (showDate) KDatePickerDialog(s.date, onDismiss = { showDate = false }) { vm.setDate(it); showDate = false }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete this entry?") },
        text = { Text("It moves to the trash; you can restore it for 30 days.") },
        confirmButton = { TextButton(onClick = { confirmDelete = false; vm.delete() }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
    )
}

@Composable
private fun Label(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun AmountDisplay(label: String, expr: String, preview: String?, color: androidx.compose.ui.graphics.Color, focused: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick, shape = MaterialTheme.shapes.large,
        color = if (focused) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.End) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(expr.ifEmpty { "0" }, style = MaterialTheme.typography.displaySmall, color = color,
                fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End, maxLines = 2)
            val isExpression = expr.any { it in "+-×÷*/%()" }
            if (isExpression && preview != null) Text("= $preview", style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AccountChips(accounts: List<AccountEntity>, selected: String?, onPick: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        accounts.forEach { a ->
            FilterChip(
                selected = a.id == selected, onClick = { onPick(a.id) }, label = { Text(a.name) },
                leadingIcon = { Icon(KIcons.forAccount(a.kind, a.subtype), null, Modifier.size(18.dp)) },
            )
        }
        if (accounts.isEmpty()) Text("Add an account first", color = MaterialTheme.colorScheme.error)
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
                Text(cat?.name ?: "Choose category", style = MaterialTheme.typography.titleMedium)
                parent?.let { Text(it.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
}

@Composable
private fun SplitEditor(
    s: EditTxnUi, vm: EditTxnViewModel, cats: Map<String, CategoryEntity>, ccy: app.khutru.core.money.Currency,
    onPickCategory: (String) -> Unit,
) {
    val d = LocalDisplay.current
    val total = vm.amountMinor(s) ?: 0
    val allocated = s.lines.sumOf { vm.lineMinor(it) ?: 0 }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Label("Split into items", Modifier.weight(1f))
        TextButton(onClick = vm::toggleSplit) { Text("Unsplit") }
    }
    s.lines.forEach { l ->
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val cat = l.categoryId?.let { cats[it] }
            AssistChip(onClick = { onPickCategory(l.id) }, label = { Text(cat?.name ?: "Category", maxLines = 1) },
                leadingIcon = { Icon(KIcons.of(cat?.icon), null, Modifier.size(18.dp)) }, modifier = Modifier.weight(1f))
            OutlinedTextField(
                value = l.expr, onValueChange = { vm.updateLine(l.copy(expr = it)) }, singleLine = true,
                modifier = Modifier.width(130.dp), placeholder = { Text("0") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
            IconButton(onClick = { vm.removeLine(l.id) }, enabled = s.lines.size > 2) { Icon(Icons.Filled.Close, "Remove") }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = vm::addLine) { Text("+ Add item") }
        Spacer(Modifier.weight(1f))
        val left = total - allocated
        Text(if (left == 0L) "Balanced" else "Left: " + d.money(left, ccy),
            color = if (left == 0L) MoneyColors.income() else MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.labelLarge)
    }
    HorizontalDivider()
}

@Composable
private fun CalculatorKeypad(modifier: Modifier, onKey: (String) -> Unit, onDone: () -> Unit) {
    val rows = listOf(
        listOf("7", "8", "9", "⌫"),
        listOf("4", "5", "6", "÷"),
        listOf("1", "2", "3", "×"),
        listOf(".", "0", "%", "−"),
        listOf("(", ")", "+", "✓"),
    )
    Column(modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { k ->
                    val isOp = k in listOf("⌫", "÷", "×", "−", "+", "%", "(", ")")
                    val isDone = k == "✓"
                    Surface(
                        onClick = { if (isDone) onDone() else onKey(k) },
                        shape = MaterialTheme.shapes.medium,
                        color = when {
                            isDone -> MaterialTheme.colorScheme.primary
                            isOp -> MaterialTheme.colorScheme.secondaryContainer
                            else -> MaterialTheme.colorScheme.surfaceContainerHighest
                        },
                        modifier = Modifier.weight(1f).height(52.dp),
                    ) {
                        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                            Text(k, style = MaterialTheme.typography.titleLarge,
                                color = if (isDone) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            }
        }
    }
}

/** Keypad edits on the expression string. Operators are stored as ASCII-friendly symbols the parser accepts. */
internal fun applyKey(cur: String, k: String): String = when (k) {
    "⌫" -> cur.dropLast(1)
    "−" -> cur + "-"
    "." -> {
        val lastNumber = cur.takeLastWhile { it.isDigit() || it == '.' }
        if ('.' in lastNumber) cur else cur + (if (lastNumber.isEmpty()) "0." else ".")
    }
    else -> if (cur.length >= 40) cur else cur + k
}
