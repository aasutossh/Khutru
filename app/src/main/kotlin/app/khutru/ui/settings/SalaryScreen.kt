package app.khutru.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.khutru.AppContainer
import app.khutru.core.loan.EmployerShareMode
import app.khutru.core.loan.SalaryLineKind
import app.khutru.core.money.Currencies
import app.khutru.core.money.MoneyParser
import app.khutru.core.money.toMajorUnits
import app.khutru.data.SalaryException
import app.khutru.data.SalaryProfile
import app.khutru.data.db.AccountKind
import app.khutru.data.db.AccountSubtype
import app.khutru.ui.components.KDatePickerDialog
import app.khutru.ui.components.LocalDisplay
import app.khutru.ui.container
import app.khutru.ui.txn.AccountChips
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

class SalaryViewModel(private val c: AppContainer) : ViewModel() {
    val profile = MutableStateFlow<SalaryProfile?>(null)
    val currency = c.settings.display.map { it.homeCurrency }.stateIn(viewModelScope, SharingStarted.Eagerly, "NPR")
    val accounts = c.accounts.accounts.map { l -> l.filter { !it.archived && it.kind == AccountKind.NORMAL } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val message = MutableStateFlow<String?>(null)

    init { viewModelScope.launch { profile.value = c.salary.profile.first() } }

    fun update(f: (SalaryProfile) -> SalaryProfile) {
        val p = profile.value ?: return
        profile.value = f(p); message.value = null
        viewModelScope.launch { c.salary.save(profile.value!!) }
    }

    fun split(p: SalaryProfile) = runCatching { c.salary.split(p) }

    fun createFund(ssf: Boolean) = viewModelScope.launch {
        val id = c.salary.createFundAccount(if (ssf) "SSF" else "CIT", currency.value)
        update { if (ssf) it.copy(ssfAccountId = id) else it.copy(citAccountId = id) }
    }

    suspend fun alreadyRecorded(date: LocalDate) = c.salary.alreadyRecorded(date)

    fun record(date: LocalDate) = viewModelScope.launch {
        val p = profile.value ?: return@launch
        message.value = try { c.salary.record(p, date); "Salary recorded." } catch (e: SalaryException) { e.message }
    }

    companion object { val Factory: ViewModelProvider.Factory = viewModelFactory { initializer { SalaryViewModel(container()) } } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SalaryScreen(onBack: () -> Unit, vm: SalaryViewModel = viewModel(factory = SalaryViewModel.Factory)) {
    val p = vm.profile.collectAsStateWithLifecycle().value
    val code by vm.currency.collectAsStateWithLifecycle()
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val msg by vm.message.collectAsStateWithLifecycle()
    val d = LocalDisplay.current
    val ccy = Currencies.find(code) ?: Currencies.NPR
    var pick by remember { mutableStateOf(false) }
    var confirmDate by remember { mutableStateOf<LocalDate?>(null) }
    var duplicate by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    Scaffold(topBar = {
        TopAppBar(navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } }, title = { Text("Salary, SSF & CIT") })
    }) { inner ->
        if (p == null) return@Scaffold
        Column(Modifier.fillMaxSize().padding(inner).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            @Composable
            fun MoneyField(label: String, value: Long, onChange: (Long) -> Unit) {
                var text by remember(label) { mutableStateOf(if (value > 0) value.toMajorUnits(ccy).stripTrailingZeros().toPlainString() else "") }
                OutlinedTextField(text, { t -> text = t; onChange(if (t.isBlank()) 0 else MoneyParser.parse(t, ccy) ?: return@OutlinedTextField) },
                    label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            }
            MoneyField("Gross monthly salary ($code)", p.gross) { v -> vm.update { it.copy(gross = v) } }
            MoneyField("Basic salary (for SSF %, blank = gross)", p.basic) { v -> vm.update { it.copy(basic = v) } }
            Text("Salary comes into", style = MaterialTheme.typography.labelLarge)
            AccountChips(accounts.filter { it.subtype != AccountSubtype.RETIREMENT_FUND && it.currency == code }, p.bankAccountId) { id -> vm.update { it.copy(bankAccountId = id) } }

            ListItem(headlineContent = { Text("Social Security Fund (SSF)") }, supportingContent = { Text("Employee 11% + employer 20% of basic") },
                trailingContent = { Switch(p.ssf, { on -> vm.update { it.copy(ssf = on) } }) })
            if (p.ssf) {
                val modes = listOf(EmployerShareMode.ON_TOP to "Employer 20% paid on top", EmployerShareMode.INCLUDED_IN_GROSS to "Included in my gross")
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    modes.forEachIndexed { i, (m, l) ->
                        SegmentedButton(p.employerMode == m.name, { vm.update { it.copy(employerMode = m.name) } }, SegmentedButtonDefaults.itemShape(i, modes.size)) {
                            Text(l, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                FundPicker("SSF account", p.ssfAccountId, accounts.filter { it.subtype == AccountSubtype.RETIREMENT_FUND }, { id -> vm.update { it.copy(ssfAccountId = id) } }) { vm.createFund(true) }
            }
            MoneyField("CIT per month (0 = none)", p.citAmount) { v -> vm.update { it.copy(citAmount = v) } }
            if (p.citAmount > 0) FundPicker("CIT account", p.citAccountId, accounts.filter { it.subtype == AccountSubtype.RETIREMENT_FUND }, { id -> vm.update { it.copy(citAccountId = id) } }) { vm.createFund(false) }
            MoneyField("Income tax withheld (TDS) per month", p.tds) { v -> vm.update { it.copy(tds = v) } }

            val split = vm.split(p)
            Card {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    split.onSuccess { s ->
                        s.lines.forEach { l ->
                            Row {
                                Text((if (l.kind == SalaryLineKind.TRANSFER) "  → " else "") + l.name, Modifier.weight(1f),
                                    fontWeight = if (l.kind == SalaryLineKind.TRANSFER) FontWeight.Normal else FontWeight.SemiBold)
                                Text(d.money(if (l.kind == SalaryLineKind.TAKE_HOME) l.amount - p.tds else l.amount, ccy))
                            }
                        }
                        if (p.tds > 0) Row { Text("  Income tax (TDS)", Modifier.weight(1f)); Text(d.money(-p.tds, ccy)) }
                        Text("Take-home shown after tax. Fund contributions go to locked accounts and count in net worth.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }.onFailure { Text(it.message ?: "Incomplete", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
            Button(enabled = split.isSuccess && p.bankAccountId != null, onClick = { pick = true }) { Text("Record salary…") }
            msg?.let { Text(it, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold) }
        }
    }
    if (pick) KDatePickerDialog(LocalDate.now(), onDismiss = { pick = false }) { date ->
        pick = false
        scope.launch { if (vm.alreadyRecorded(date)) { confirmDate = date; duplicate = true } else vm.record(date) }
    }
    if (duplicate) confirmDate?.let { date ->
        AlertDialog(
            onDismissRequest = { duplicate = false },
            title = { Text("Salary already recorded") },
            text = { Text("This month already has a salary entry. Record another one anyway?") },
            confirmButton = { TextButton(onClick = { duplicate = false; vm.record(date) }) { Text("Record again") } },
            dismissButton = { TextButton(onClick = { duplicate = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun FundPicker(label: String, selected: String?, funds: List<app.khutru.data.db.AccountEntity>, onPick: (String) -> Unit, onCreate: () -> Unit) {
    Text(label, style = MaterialTheme.typography.labelLarge)
    if (funds.isEmpty()) TextButton(onClick = onCreate) { Text("Create $label") }
    else AccountChips(funds, selected, onPick)
}
