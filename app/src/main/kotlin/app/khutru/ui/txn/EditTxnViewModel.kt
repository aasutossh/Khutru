package app.khutru.ui.txn

import androidx.lifecycle.SavedStateHandle
import app.khutru.data.db.AccountKind
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.khutru.AppContainer
import app.khutru.capture.CaptureRepository
import app.khutru.core.sms.Direction
import app.khutru.core.sms.HintKind
import app.khutru.core.money.AmountExpression
import app.khutru.core.money.Currencies
import app.khutru.core.money.Currency
import app.khutru.core.money.ExprResult
import app.khutru.core.money.toMajorUnits
import app.khutru.core.rules.CategoryLearner
import app.khutru.data.LineDraft
import app.khutru.data.TxnDraft
import app.khutru.data.TxnValidationException
import app.khutru.data.db.AccountEntity
import app.khutru.data.db.CategoryEntity
import app.khutru.data.db.CategoryType
import app.khutru.data.db.TxnType
import app.khutru.data.newId
import app.khutru.ui.container
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

data class SplitLineUi(val id: String = newId(), val categoryId: String? = null, val expr: String = "", val note: String = "")

data class EditTxnUi(
    val loaded: Boolean = false,
    val isNew: Boolean = true,
    val id: String = newId(),
    val type: TxnType = TxnType.EXPENSE,
    val expr: String = "",
    val toExpr: String = "",
    val accountId: String? = null,
    val toAccountId: String? = null,
    val categoryId: String? = null,
    val title: String = "",
    val note: String = "",
    val date: LocalDate = LocalDate.now(),
    val split: Boolean = false,
    val lines: List<SplitLineUi> = emptyList(),
    val suggestedCategoryId: String? = null,
    /** ADJUSTMENT amounts are signed; the editor shows the absolute value and keeps the sign here. */
    val adjustmentNegative: Boolean = false,
    val error: String? = null,
    val saved: Boolean = false,
)

class EditTxnViewModel(private val c: AppContainer, handle: SavedStateHandle) : ViewModel() {
    private val editId: String? = handle.get<String>("id")
    private val presetAccount: String? = handle.get<String>("accountId")
    private val inboxId: String? = handle.get<String>("inboxId")
    private val payTo: String? = handle.get<String>("payTo")
    private val presetAmount: Long? = handle.get<String>("amount")?.toLongOrNull()
    private val zone = ZoneId.systemDefault()

    private val _ui = MutableStateFlow(EditTxnUi())
    val ui: StateFlow<EditTxnUi> = _ui.asStateFlow()

    val accounts: StateFlow<List<AccountEntity>> =
        c.accounts.accounts.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val categories: StateFlow<List<CategoryEntity>> =
        c.categories.categories.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private var learner = CategoryLearner()

    init {
        // The suggester loads separately: the form shows at once and suggestions start when it is ready.
        viewModelScope.launch {
            learner = c.txns.learner()
            _ui.value.title.takeIf { it.isNotBlank() && _ui.value.isNew }?.let(::setTitle)
        }
        viewModelScope.launch {
            val accs = c.accounts.accounts.first().filter { !it.archived }
            val existing = editId?.let { c.txns.get(it) }
            val fromInbox = if (existing == null) inboxId?.let { prefillFromInbox(it, accs) } else null
            if (fromInbox != null) {
                _ui.value = fromInbox
                setTitle(fromInbox.title)
            } else if (existing == null && payTo != null) {
                val card = accs.firstOrNull { it.id == payTo }
                val from = accs.firstOrNull { it.id != payTo && it.kind != AccountKind.CREDIT_CARD && it.kind != AccountKind.LOAN && it.currency == card?.currency }
                _ui.update {
                    it.copy(loaded = true, type = TxnType.TRANSFER, accountId = from?.id, toAccountId = payTo,
                        expr = presetAmount?.takeIf { a -> a > 0 }?.toMajorUnits(card?.currency?.let { Currencies.find(it) } ?: Currencies.NPR)?.stripTrailingZeros()?.toPlainString() ?: "",
                        title = card?.let { c -> "${c.name} bill" } ?: "")
                }
            } else if (existing == null) {
                _ui.update { it.copy(loaded = true, accountId = presetAccount ?: accs.firstOrNull()?.id) }
            } else {
                val t = existing.txn
                val ccy = currencyOf(t.accountId)
                val live = existing.lines.filter { !it.deleted }
                fun fmt(minor: Long) = minor.toMajorUnits(ccy).stripTrailingZeros().toPlainString()
                _ui.value = EditTxnUi(
                    loaded = true, isNew = false, id = t.id, type = t.type,
                    expr = fmt(kotlin.math.abs(t.amount)),
                    adjustmentNegative = t.type == TxnType.ADJUSTMENT && t.amount < 0,
                    toExpr = t.toAmount?.let { fmt(it) } ?: "",
                    accountId = t.accountId, toAccountId = t.toAccountId,
                    categoryId = live.singleOrNull()?.categoryId,
                    title = t.title, note = t.note ?: "",
                    date = java.time.Instant.ofEpochMilli(t.date).atZone(zone).toLocalDate(),
                    split = live.size > 1,
                    lines = if (live.size > 1) live.map { SplitLineUi(it.id, it.categoryId, fmt(it.amount), it.note ?: "") } else emptyList(),
                )
            }
        }
    }

    /** Builds the form from a captured SMS: account from its digits, transfer target from the remark hint. */
    private suspend fun prefillFromInbox(id: String, accs: List<AccountEntity>): EditTxnUi? {
        val item = c.capture.get(id) ?: return null
        val p = c.capture.decode(item) ?: return null
        val account = CaptureRepository.matchAccount(p, accs)
        val counter = CaptureRepository.matchCounterAccount(p, accs, account?.id)
        val isCardPaymentIn = p.patternId == "nic_asia_card_payment" || (p.direction == Direction.CREDIT && account?.kind == app.khutru.data.db.AccountKind.CREDIT_CARD && p.hint == null && p.merchant == null)
        val type = when {
            p.direction == Direction.DEBIT && counter != null -> TxnType.TRANSFER
            p.direction == Direction.DEBIT -> TxnType.EXPENSE
            isCardPaymentIn -> TxnType.TRANSFER
            else -> TxnType.INCOME
        }
        val ccy = account?.currency?.let { Currencies.find(it) } ?: Currencies.NPR
        val (from, to) = when {
            type == TxnType.TRANSFER && isCardPaymentIn -> null to account?.id // card is the destination; pick the bank
            else -> (account?.id ?: accs.firstOrNull()?.id) to counter?.id
        }
        val title = p.merchant ?: p.hint?.note ?: when (p.hint?.kind) {
            HintKind.LOAN_INSTALLMENT -> "Loan EMI"
            HintKind.LOAN_INTEREST -> "Loan interest"
            HintKind.ATM_WITHDRAWAL -> "ATM withdrawal"
            HintKind.CARD_PAYMENT -> "Credit card payment"
            HintKind.WALLET_LOAD -> "${p.hint?.counterparty ?: "Wallet"} load"
            else -> ""
        }
        return EditTxnUi(
            loaded = true, isNew = true, type = type,
            expr = p.amountMinor.toMajorUnits(ccy).stripTrailingZeros().toPlainString(),
            accountId = from, toAccountId = to, title = title,
            note = listOfNotNull(p.remarks, p.ref?.let { "Ref $it" }).joinToString(" · "),
            date = java.time.Instant.ofEpochMilli(p.occurredAt).atZone(zone).toLocalDate(),
        )
    }

    fun currencyOf(accountId: String?): Currency =
        accounts.value.firstOrNull { it.id == accountId }?.currency?.let { Currencies.find(it) } ?: Currencies.NPR

    fun setType(t: TxnType) = _ui.update {
        it.copy(type = t, categoryId = if (t != it.type) null else it.categoryId, split = it.split && t != TxnType.TRANSFER, error = null)
    }
    fun setExpr(e: String) = _ui.update { it.copy(expr = e, error = null) }
    fun setToExpr(e: String) = _ui.update { it.copy(toExpr = e, error = null) }
    fun setAccount(id: String) = _ui.update { it.copy(accountId = id, toAccountId = if (it.toAccountId == id) null else it.toAccountId) }
    fun setToAccount(id: String) = _ui.update { it.copy(toAccountId = id) }
    fun setCategory(id: String?) = _ui.update { it.copy(categoryId = id, suggestedCategoryId = null, error = null) }
    fun setDate(d: LocalDate) = _ui.update { it.copy(date = d) }
    fun setNote(n: String) = _ui.update { it.copy(note = n) }
    fun setTitle(t: String) {
        val s = learner.suggest(t)?.takeIf { it.confidence >= 0.5 }?.categoryId
        _ui.update { it.copy(title = t, suggestedCategoryId = if (it.categoryId == null) s else null) }
    }

    fun toggleSplit() = _ui.update {
        if (it.split) it.copy(split = false, lines = emptyList())
        else it.copy(split = true, lines = listOf(SplitLineUi(categoryId = it.categoryId, expr = it.expr), SplitLineUi()))
    }
    fun addLine() = _ui.update { it.copy(lines = it.lines + SplitLineUi()) }
    fun removeLine(id: String) = _ui.update { it.copy(lines = it.lines.filterNot { l -> l.id == id }) }
    fun updateLine(line: SplitLineUi) = _ui.update { it.copy(lines = it.lines.map { l -> if (l.id == line.id) line else l }) }

    /** Amount in minor units of the source account's currency, or null if the expression is invalid/empty. */
    fun amountMinor(s: EditTxnUi = _ui.value): Long? = evalMinor(s.expr, currencyOf(s.accountId))
    fun lineMinor(l: SplitLineUi): Long? = evalMinor(l.expr, currencyOf(_ui.value.accountId))
    fun evalMinor(expr: String, ccy: Currency): Long? {
        if (expr.isBlank()) return null
        return (AmountExpression.evaluate(expr) as? ExprResult.Success)?.toMinor(ccy)
    }

    fun categoryTypeFor(t: TxnType): CategoryType = if (t == TxnType.INCOME) CategoryType.INCOME else CategoryType.EXPENSE

    fun save() = viewModelScope.launch {
        val s = _ui.value
        val account = s.accountId ?: return@launch fail("Choose an account")
        val entered = amountMinor(s) ?: return@launch fail("Enter a valid amount")
        val amount = if (s.type == TxnType.ADJUSTMENT && s.adjustmentNegative) -entered else entered
        val fromCcy = currencyOf(account)
        val toCcy = currencyOf(s.toAccountId)
        val toAmount = if (s.type == TxnType.TRANSFER && fromCcy.code != toCcy.code)
            evalMinor(s.toExpr, toCcy) ?: return@launch fail("Enter the amount received in ${toCcy.code}") else null
        val lines = when {
            s.type == TxnType.TRANSFER -> emptyList()
            s.split -> s.lines.map { l -> LineDraft(l.categoryId, lineMinor(l) ?: return@launch fail("Fix the split amounts"), l.note.ifBlank { null }, l.id) }
            else -> listOf(LineDraft(s.categoryId, amount))
        }
        val time = if (s.date == LocalDate.now(zone)) LocalTime.now(zone) else LocalTime.NOON
        try {
            c.txns.save(TxnDraft(
                id = s.id, type = s.type, accountId = account, toAccountId = s.toAccountId.takeIf { s.type == TxnType.TRANSFER },
                amount = amount, toAmount = toAmount, date = s.date.atTime(time).atZone(zone).toInstant().toEpochMilli(),
                title = s.title, note = s.note, lines = lines,
                source = if (inboxId != null) app.khutru.data.db.TxnSource.SMS else app.khutru.data.db.TxnSource.MANUAL,
                sourceRef = inboxId,
            ))
            if (inboxId != null && s.isNew) c.capture.markPosted(inboxId, s.id)
            _ui.update { it.copy(saved = true) }
        } catch (e: TxnValidationException) {
            fail(e.message ?: "Cannot save")
        }
    }

    fun delete() = viewModelScope.launch {
        if (!_ui.value.isNew) c.txns.delete(_ui.value.id)
        _ui.update { it.copy(saved = true) }
    }

    private fun fail(msg: String) { _ui.update { it.copy(error = msg) } }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer { EditTxnViewModel(container(), createSavedStateHandle()) }
        }
    }
}
