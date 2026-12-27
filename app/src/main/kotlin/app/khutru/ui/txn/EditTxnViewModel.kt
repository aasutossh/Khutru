package app.khutru.ui.txn

import app.khutru.data.everydayAccountId

import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.distinctUntilChanged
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
import app.khutru.ui.i18n.t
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
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** Loan entries from the Add page: start a loan (borrow/lend) or record a payment on an existing one. */
enum class LoanMode { BORROW, LEND, REPAY }

data class SplitLineUi(val id: String = newId(), val categoryId: String? = null, val expr: String = "", val note: String = "")

/** One other person on a bill paid for others: a person, a known name ([payeeId]) or a newly typed [name]. */
data class ShareUi(val key: String, val personId: String?, val payeeId: String?, val name: String, val expr: String = "")

/** A bill's division: my own share (the expense) and each other person's, in minor units, in [EditTxnUi.shares] order. */
data class ShareSplit(val mine: Long, val others: List<Long>)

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
    /** Time of day: now for a new entry, the saved time when editing, the SMS time for a bank message. */
    val time: LocalTime = LocalTime.now().withSecond(0).withNano(0),
    val split: Boolean = false,
    val lines: List<SplitLineUi> = emptyList(),
    val suggestedCategoryId: String? = null,
    /** ADJUSTMENT amounts are signed; the editor shows the absolute value and keeps the sign here. */
    val adjustmentNegative: Boolean = false,
    /** Non-null when the "Loan" tab is chosen (new entries only). [title] holds the lender/borrower for a new loan. */
    val loanMode: LoanMode? = null,
    val loanId: String? = null,
    val interestExpr: String = "",
    /** Person who spent it (expenses only). */
    val spentBy: String? = null,
    /** The recurring rule and scheduled payment this entry pays (e.g. rent for 1 Poush). */
    val recurringId: String? = null,
    val occurrence: LocalDate? = null,
    /** A bank charge recorded with this entry as its own expense (e.g. the Rs 8 on a connectIPS transfer). */
    val tagIds: List<String> = emptyList(),
    val chargeOn: Boolean = false,
    val chargeExpr: String = "",
    val chargeKind: app.khutru.core.sms.ChargeKind = app.khutru.core.sms.ChargeKind.TRANSFER,
    /** The SMS total when the charge was split off it automatically, to explain the suggestion. */
    val chargeFromTotal: Long? = null,
    /** Paid for others (expenses only): the amount is the whole bill; only [includeMe]'s share is spending. */
    val forOthers: Boolean = false,
    val includeMe: Boolean = true,
    val shares: List<ShareUi> = emptyList(),
    /** Shares typed by hand; otherwise they are equal and follow the amount. */
    val customShares: Boolean = false,
    val error: String? = null,
    val saved: Boolean = false,
)

class EditTxnViewModel(private val c: AppContainer, handle: SavedStateHandle) : ViewModel() {
    private val editId: String? = handle.get<String>("id")
    private val presetAccount: String? = handle.get<String>("accountId")
    /** Captured messages this entry is made from: one, or several payments added as one split entry. */
    private val inboxIds: List<String> = handle.get<String>("inboxId")?.split(',')?.filter { it.isNotBlank() }.orEmpty()
    private val inboxId: String? = inboxIds.firstOrNull()
    private suspend fun markInboxPosted(txnId: String) = inboxIds.forEach { c.capture.markPosted(it, txnId) }
    private fun everydayAccount(accs: List<AccountEntity>): String? = accs.everydayAccountId()
    private val payTo: String? = handle.get<String>("payTo")
    private val presetAmount: Long? = handle.get<String>("amount")?.toLongOrNull()
    private val presetLoan: String? = handle.get<String>("loanId")
    private val presetRecurring: String? = handle.get<String>("recurringId")
    private val presetOccurrence: LocalDate? = handle.get<String>("occurrence")?.toLongOrNull()?.let(LocalDate::ofEpochDay)
    /** From a launcher shortcut: open a new entry as income or a transfer instead of an expense. */
    private val presetType: TxnType? = handle.get<String>("type")?.let { n -> TxnType.entries.firstOrNull { it.name == n } }
    /** From the "Scan receipt" shortcut: the receipt scanner opens with the new entry. */
    val scanFirst: Boolean = handle.get<String>("scan") == "1" && handle.get<String>("id") == null
    /** What the entry was linked to when opened, to know whether to relink on save. */
    private var linkedAtOpen: Pair<String?, LocalDate?> = null to null

    /** A plain new entry (not from an SMS, a bill, a loan or a card): quick entries are offered. */
    val plainNew: Boolean = editId == null && inboxId == null && presetRecurring == null && presetLoan == null && payTo == null
    /** The questions a plain new entry asks step by step (Settings → Quick add steps); null until read (in memory, at once). */
    val addSteps: StateFlow<AddSteps?> = c.settings.addSteps.map { AddSteps.parse(it) }.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val quickEntries: StateFlow<List<app.khutru.data.QuickEntry>> =
        c.templates.all.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Fills the form from a quick entry; the date stays today. */
    fun applyQuick(q: app.khutru.data.QuickEntry) {
        val t = q.template
        if (accounts.value.none { it.id == t.accountId && !it.archived }) return fail("The account of \"{0}\" no longer exists", q.name)
        val ccy = currencyOf(t.accountId)
        fun fmt(minor: Long) = if (minor > 0) minor.toMajorUnits(ccy).stripTrailingZeros().toPlainString() else ""
        _ui.update {
            it.copy(type = t.type, accountId = t.accountId, toAccountId = t.toAccountId, expr = fmt(t.amount), toExpr = t.toAmount?.let(::fmt) ?: "",
                title = t.title, note = t.note ?: "", categoryId = t.lines.singleOrNull()?.categoryId, suggestedCategoryId = null,
                split = t.lines.size > 1,
                lines = if (t.lines.size > 1) t.lines.map { l -> SplitLineUi(app.khutru.data.newId(), l.categoryId, fmt(l.amount), l.note ?: "") } else emptyList(),
                error = null)
        }
        if (t.type == TxnType.EXPENSE && !spentByTouched) t.lines.singleOrNull()?.categoryId?.let { id -> _ui.update { it.copy(spentBy = defaultPersonFor(id)) } }
    }

    /** Saves the form as a quick entry (amount optional: blank means "ask each time"). */
    fun saveAsQuick(name: String) = viewModelScope.launch {
        val s = _ui.value
        val account = s.accountId ?: return@launch fail("Choose an account first")
        val amount = amountMinor(s) ?: 0
        val lines = when {
            s.type == TxnType.TRANSFER -> emptyList()
            s.split -> s.lines.map { l -> app.khutru.data.TemplateLine(l.categoryId, lineMinor(l) ?: 0, l.note.ifBlank { null }) }
            else -> listOf(app.khutru.data.TemplateLine(s.categoryId, amount))
        }
        c.templates.save(name, app.khutru.data.TxnTemplate(s.type, account, s.toAccountId.takeIf { s.type == TxnType.TRANSFER }, amount,
            title = s.title, note = s.note.ifBlank { null }, lines = lines))
        quickSaved.value = name
    }
    val quickSaved = MutableStateFlow<String?>(null)

    /** Saved receipts of this entry, plus photos taken on a new entry that are stored when it is saved. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val receipts: StateFlow<List<app.khutru.data.db.AttachmentEntity>> by lazy {
        _ui.map { it.id }.distinctUntilChanged()
            .flatMapLatest { c.receipts.observeFor(it) }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    }
    val pendingReceipts = MutableStateFlow<List<app.khutru.data.ReceiptImage>>(emptyList())
    val receiptBusy = MutableStateFlow(false)

    fun addReceipt(context: android.content.Context, uri: android.net.Uri) = viewModelScope.launch {
        receiptBusy.value = true
        val img = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { app.khutru.data.ReceiptCompressor.compress(context, uri) }
        receiptBusy.value = false
        if (img == null) return@launch fail("Could not read that image")
        // An entry that already exists gets the receipt at once; a new one when it is saved.
        if (_ui.value.isNew) pendingReceipts.value = pendingReceipts.value + img else c.receipts.attach(_ui.value.id, img)
    }
    fun dropPending(img: app.khutru.data.ReceiptImage) { pendingReceipts.value = pendingReceipts.value - img }
    fun removeReceipt(a: app.khutru.data.db.AttachmentEntity) = viewModelScope.launch { c.receipts.remove(a) }
    /** The receipt's file, downloaded first when it was added on another phone; null when it cannot be fetched. */
    suspend fun receiptFile(a: app.khutru.data.db.AttachmentEntity): java.io.File? =
        c.receipts.fileFor(a).takeIf { it.exists() } ?: c.sync.downloadReceipt(a)

    val allTags: StateFlow<List<app.khutru.data.db.TagEntity>> = c.tags.tags.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val activeTagId: StateFlow<String?> = c.tags.activeTagId.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    /** Puts tag [id] on every new entry (null: none), like the switch on the tag's own page. */
    fun setActiveTag(id: String?) = viewModelScope.launch { c.tags.setActive(id) }
    fun toggleTag(id: String) = _ui.update { it.copy(tagIds = if (id in it.tagIds) it.tagIds - id else it.tagIds + id) }
    fun addTag(name: String) = viewModelScope.launch {
        if (name.isBlank()) return@launch
        val id = c.tags.findOrCreate(name)
        _ui.update { if (id in it.tagIds) it else it.copy(tagIds = it.tagIds + id) }
    }

    val recurringRules: StateFlow<List<app.khutru.data.db.RecurringRuleEntity>> =
        c.recurring.rules.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Payments of [ruleId] this entry can pay: missing, due, the next few, and the one it already pays. */
    suspend fun paymentsFor(ruleId: String): List<app.khutru.data.ScheduledPayment> {
        val r = c.recurring.get(ruleId) ?: return emptyList()
        val entries = c.recurring.entries(ruleId).first()
        return runCatching { app.khutru.data.RecurringTimeline.build(c.recurring.ruleOf(r), r.id, entries, LocalDate.now(zone), zone, upcoming = 3) }
            .getOrDefault(emptyList())
            .filter { it.state != app.khutru.data.PaymentState.PAID && it.state != app.khutru.data.PaymentState.SKIPPED || it.entry?.id == _ui.value.id }
            .reversed()
    }

    /** Links this entry to a scheduled payment; a new, empty entry is filled from the rule. */
    fun setRecurring(ruleId: String?, occurrence: LocalDate?) = viewModelScope.launch {
        _ui.update { it.copy(recurringId = ruleId, occurrence = occurrence.takeIf { ruleId != null }) }
        val r = ruleId?.let { c.recurring.get(it) } ?: return@launch
        val s = _ui.value
        if (s.isNew && s.expr.isBlank()) fillFromRule(r, occurrence)
    }

    private fun fillFromRule(r: app.khutru.data.db.RecurringRuleEntity, occurrence: LocalDate?) {
        val t = c.recurring.template(r) ?: return
        val ccy = currencyOf(t.accountId)
        fun fmt(minor: Long) = minor.toMajorUnits(ccy).stripTrailingZeros().toPlainString()
        val today = LocalDate.now(zone)
        _ui.update {
            it.copy(
                type = t.type, accountId = t.accountId, toAccountId = t.toAccountId, expr = fmt(t.amount),
                toExpr = t.toAmount?.let(::fmt) ?: "", title = t.title.ifBlank { r.name }, note = t.note ?: "",
                categoryId = t.lines.singleOrNull()?.categoryId,
                split = t.lines.size > 1,
                lines = if (t.lines.size > 1) t.lines.map { l -> SplitLineUi(app.khutru.data.newId(), l.categoryId, fmt(l.amount), l.note ?: "") } else emptyList(),
                // A past payment recorded now is dated on its day; paying ahead is dated today.
                date = occurrence?.takeIf { d -> d.isBefore(today) } ?: today,
                recurringId = r.id, occurrence = occurrence,
            )
        }
        if (t.type == TxnType.EXPENSE && !spentByTouched) t.lines.singleOrNull()?.categoryId?.let { id -> _ui.update { it.copy(spentBy = defaultPersonFor(id)) } }
    }
    private val zone = ZoneId.systemDefault()

    private val _ui = MutableStateFlow(EditTxnUi())
    val ui: StateFlow<EditTxnUi> = _ui.asStateFlow()

    /** The form as it opened, once loaded: leaving with anything different asks first. */
    private val baseline = MutableStateFlow<EditTxnUi?>(null)
    /** What the user can change, without the editor's own bookkeeping. */
    private fun EditTxnUi.form() = copy(loaded = false, error = null, saved = false, suggestedCategoryId = null, chargeFromTotal = null)
    val unsaved: StateFlow<Boolean> = combine(_ui, baseline) { u, b -> b != null && !u.saved && u.form() != b.form() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)
    /** A change the editor makes by itself after opening (a default, a suggestion) is not the user's: it moves the baseline too. */
    private inline fun quietly(block: () -> Unit) {
        val clean = baseline.value?.let { it.form() == _ui.value.form() } ?: false
        block()
        if (clean) baseline.value = _ui.value
    }

    val accounts: StateFlow<List<AccountEntity>> =
        c.accounts.accounts.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val categories: StateFlow<List<CategoryEntity>> =
        c.categories.categories.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val people: StateFlow<List<app.khutru.data.db.PersonEntity>> =
        c.people.people.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    /** "Spent by" choices: Shared and the people; empty with one person. */
    val spenders: StateFlow<List<app.khutru.data.db.PersonEntity>> =
        c.people.spenders.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** This entry's history, newest first (empty for a new entry). */
    val history: StateFlow<List<app.khutru.data.db.AuditLogEntity>> =
        (editId?.let { c.txns.history(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList()))
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val myUserId = MutableStateFlow("")
    /** The person linked to me: my own new expenses start as spent by them. */
    private var mePersonId: String? = null
    /** Once the user picks (or clears) a person, category defaults stop changing it. */
    private var spentByTouched = false

    /** Open loans, for recording a payment. */
    val loans: StateFlow<List<app.khutru.data.LoanView>> = c.loans.views
        .map { l -> l.filter { !it.loan.closed } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private var learner = CategoryLearner()

    init {
        val born = System.nanoTime()
        // A trip or event tag that is switched on goes onto every new entry.
        viewModelScope.launch {
            val st = _ui.first { it.loaded }
            if (st.isNew && c.settings.features.first()[app.khutru.settings.Feature.TAGS]) c.tags.activeTagId.first()?.let { id -> if (c.tags.get(id)?.deleted == false) quietly { _ui.update { if (id in it.tagIds) it else it.copy(tagIds = it.tagIds + id) } } }
        }
        viewModelScope.launch { _ui.first { it.loaded }; app.khutru.perf("editor ready ${(System.nanoTime() - born) / 1_000_000} ms after open") {} }
        viewModelScope.launch {
            myUserId.value = c.session.userId()
            mePersonId = c.people.me()?.id
            if (editId == null) quietly { _ui.update { if (it.spentBy == null && !spentByTouched) it.copy(spentBy = defaultPersonFor(it.categoryId)) else it } }
        }
        // The suggester loads separately: the form shows at once and suggestions start when it is ready.
        viewModelScope.launch {
            learner = c.txns.learner()
            _ui.value.title.takeIf { it.isNotBlank() && _ui.value.isNew }?.let { quietly { setTitle(it) } }
        }
        viewModelScope.launch {
            val accs = c.accounts.accounts.first().filter { !it.archived }
            // A share of a bill paid for others opens the bill itself, where the shares are edited together.
            // A bank charge opens the entry it was saved with too: the charge is edited there, with it.
            val existing = editId?.let { c.txns.get(it) }?.let { e ->
                val ref = e.txn.sourceRef
                val parent = when {
                    ref == null -> null
                    ref.startsWith(app.khutru.data.OwedRepository.REF) -> ref.removePrefix(app.khutru.data.OwedRepository.REF)
                    ref.startsWith(app.khutru.data.CHARGE_REF) -> ref.removePrefix(app.khutru.data.CHARGE_REF)
                    else -> null
                }
                parent?.let { c.txns.get(it) }?.takeIf { !it.txn.deleted } ?: e
            }
            if (existing != null && existing.txn.type == TxnType.TRANSFER) keptParty = existing.txn.spentBy to existing.txn.payeeId
            val fromInbox = if (existing != null) null
                else if (inboxIds.size > 1) prefillCombined(inboxIds, accs)
                else inboxId?.let { prefillFromInbox(it, accs) }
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
            } else if (existing == null && presetRecurring != null) {
                // "Pay" / "Pay early" / "Add payment" from a recurring rule.
                _ui.update { it.copy(accountId = everydayAccount(accs)) }
                c.recurring.get(presetRecurring)?.let { fillFromRule(it, presetOccurrence) }
                _ui.update { it.copy(loaded = true) }
            } else if (existing == null && presetLoan != null) {
                // "Pay EMI" from a loan page: open on the loan payment, filled in.
                _ui.update { it.copy(accountId = everydayAccount(accs), loanMode = LoanMode.REPAY) }
                setLoan(presetLoan, c.loans.views.first())
                _ui.update { it.copy(loaded = true) }
            } else if (existing == null) {
                _ui.update { it.copy(loaded = true, accountId = presetAccount?.takeIf { id -> accs.any { it.id == id && it.kind != AccountKind.LOAN } } ?: everydayAccount(accs), type = presetType ?: it.type) }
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
                    title = t.title, note = t.note ?: "", spentBy = t.spentBy,
                    recurringId = t.recurringId, occurrence = t.occurrence?.let(LocalDate::ofEpochDay),
                    date = java.time.Instant.ofEpochMilli(t.date).atZone(zone).toLocalDate(),
                    time = java.time.Instant.ofEpochMilli(t.date).atZone(zone).toLocalTime().withSecond(0).withNano(0),
                    split = live.size > 1,
                    lines = if (live.size > 1) live.map { SplitLineUi(it.id, it.categoryId, fmt(it.amount), it.note ?: "") } else emptyList(),
                )
                linkedAtOpen = t.recurringId to t.occurrence?.let(LocalDate::ofEpochDay)
                c.tags.tagIdsFor(t.id).takeIf { it.isNotEmpty() }?.let { ids -> _ui.update { it.copy(tagIds = ids) } }
                if (t.type == TxnType.EXPENSE) loadShares(t, ::fmt)
                c.txns.chargeFor(t.id)?.let { fee ->
                    val kinds = c.categories.chargeCategories().entries.associate { (k, v) -> v to k }
                    _ui.update { it.copy(chargeOn = true, chargeExpr = fmt(fee.txn.amount),
                        chargeKind = kinds[fee.lines.firstOrNull { l -> !l.deleted }?.categoryId] ?: app.khutru.core.sms.ChargeKind.OTHER) }
                }
            }
            baseline.value = _ui.value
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
            // No single match (e.g. two accounts with the same last digits): an account with those digits is a better
            // guess than the first account, which is often Cash.
            else -> (account?.id ?: p.accountHint?.let { h -> accs.firstOrNull { a -> a.accountHint?.let { it.endsWith(h) || h.endsWith(it) } == true }?.id }
                ?: everydayAccount(accs)) to counter?.id
        }
        val title = p.merchant ?: p.hint?.note ?: when (p.hint?.kind) {
            HintKind.LOAN_INSTALLMENT -> "Loan EMI"
            HintKind.LOAN_INTEREST -> "Loan interest"
            HintKind.ATM_WITHDRAWAL -> "ATM withdrawal"
            HintKind.CARD_PAYMENT -> "Credit card payment"
            HintKind.WALLET_LOAD -> "${p.hint?.counterparty ?: "Wallet"} load"
            else -> ""
        }
        // User rules win over the parser's guesses: category, title, account, or "this is a transfer to X".
        val r = c.rules.apply(app.khutru.core.rules.Candidate(p.amountMinor, p.direction, merchant = p.merchant, rawText = item.raw,
            sender = item.sender, institution = p.institution, accountId = from))
        val ruleTransfer = r.transferToAccountId?.takeIf { it != (r.accountId ?: from) && accs.any { a -> a.id == it } }
        // A message that is itself a bank charge goes to that charge's category; a transfer that carries one
        // (7,108 = 7,100 sent + Rs 8) is split, and the charge saved as its own expense.
        val chargeMsg = app.khutru.core.sms.BankCharges.chargeOf(p.remarks).takeIf { p.direction == Direction.DEBIT && ruleTransfer == null }
        val chargesOn = c.settings.features.first()[app.khutru.settings.Feature.CHARGES]
        val split = if (chargesOn && chargeMsg == null && r.categoryId == null) app.khutru.core.sms.BankCharges.suggestSplit(p.amountMinor, p.direction, p.hint) else null
        val ruleCategory = r.categoryId?.takeIf { ruleTransfer == null }
            ?: chargeMsg?.let { c.categories.chargeCategories()[it] }
        fun fmt(minor: Long) = minor.toMajorUnits(ccy).stripTrailingZeros().toPlainString()
        // A loan EMI the bank took: open as that loan's repayment (principal lowers the loan, interest is the expense),
        // unless a user rule says otherwise.
        val debited = r.accountId?.takeIf { id -> accs.any { it.id == id } } ?: from
        val emi = if (r.loanPayment != null || (ruleTransfer == null && r.categoryId == null))
            app.khutru.data.EmiMatcher.match(p, debited, accs.firstOrNull { it.id == debited }?.currency, c.loans.views.first(),
                rulePart = r.loanPayment, ruleLoanId = r.loanId) else null
        if (emi != null) return EditTxnUi(
            loaded = true, isNew = true, type = TxnType.EXPENSE, loanMode = LoanMode.REPAY, loanId = emi.loanId,
            expr = if (emi.principal > 0) fmt(emi.principal) else "", interestExpr = if (emi.interest > 0) fmt(emi.interest) else "",
            accountId = debited, title = r.title ?: "Loan EMI",
            // The whole message, as received: the entry keeps everything the bank said.
            note = item.raw.trim(),
            date = java.time.Instant.ofEpochMilli(p.occurredAt).atZone(zone).toLocalDate(),
            time = java.time.Instant.ofEpochMilli(p.occurredAt).atZone(zone).toLocalTime().withSecond(0).withNano(0),
        )
        return EditTxnUi(
            loaded = true, isNew = true, type = if (ruleTransfer != null) TxnType.TRANSFER else if (chargeMsg != null) TxnType.EXPENSE else type,
            expr = fmt(split?.principal ?: p.amountMinor),
            chargeOn = split != null, chargeExpr = split?.let { fmt(it.charge) } ?: "", chargeFromTotal = split?.let { p.amountMinor },
            accountId = r.accountId?.takeIf { id -> accs.any { it.id == id } } ?: from, toAccountId = ruleTransfer ?: to,
            title = r.title ?: chargeMsg?.label ?: title, categoryId = ruleCategory,
            // The whole message, as received: the entry keeps everything the bank said.
            note = item.raw.trim(),
            date = java.time.Instant.ofEpochMilli(p.occurredAt).atZone(zone).toLocalDate(),
            time = java.time.Instant.ofEpochMilli(p.occurredAt).atZone(zone).toLocalTime().withSecond(0).withNano(0),
        )
    }

    /**
     * Several captured payments as one entry: a split with a line per message (its amount, its own guess at a
     * category, and who was paid as the line's note), dated at the last one, with every message kept in the note.
     */
    private suspend fun prefillCombined(ids: List<String>, accs: List<AccountEntity>): EditTxnUi? {
        val parts = ids.mapNotNull { id ->
            val item = c.capture.get(id) ?: return@mapNotNull null
            val p = c.capture.decode(item) ?: return@mapNotNull null
            Triple(item, p, prefillFromInbox(id, accs))
        }.sortedBy { it.second.occurredAt }
        if (parts.isEmpty()) return null
        val base = parts.first().third ?: return null
        val accountId = base.accountId
        val ccy = accs.firstOrNull { it.id == accountId }?.currency?.let { Currencies.find(it) } ?: Currencies.NPR
        fun fmt(minor: Long) = minor.toMajorUnits(ccy).stripTrailingZeros().toPlainString()
        val lines = parts.map { (item, p, ui) ->
            SplitLineUi(categoryId = ui?.categoryId?.takeIf { ui.loanMode == null }, expr = fmt(p.amountMinor),
                note = (ui?.title?.takeIf { ui.loanMode == null } ?: p.merchant).orEmpty().ifBlank { item.sender })
        }
        val names = lines.map { it.note }.distinct()
        val last = java.time.Instant.ofEpochMilli(parts.last().second.occurredAt).atZone(zone)
        return EditTxnUi(
            loaded = true, isNew = true,
            type = if (parts.all { it.second.direction == Direction.CREDIT }) TxnType.INCOME else TxnType.EXPENSE,
            expr = fmt(parts.sumOf { it.second.amountMinor }), accountId = accountId,
            split = true, lines = lines,
            title = if (names.size == 1) names.single() else names.take(3).joinToString(", ") + if (names.size > 3) "…" else "",
            note = parts.joinToString("\n\n") { it.first.raw.trim() },
            date = last.toLocalDate(), time = last.toLocalTime().withSecond(0).withNano(0),
        )
    }

    fun currencyOf(accountId: String?): Currency =
        accounts.value.firstOrNull { it.id == accountId }?.currency?.let { Currencies.find(it) } ?: Currencies.NPR

    fun setLoanMode(m: LoanMode) = _ui.update {
        it.copy(loanMode = m, split = false, lines = emptyList(), error = null,
            loanId = if (m == LoanMode.REPAY) it.loanId else null)
    }.also { if (m == LoanMode.REPAY && _ui.value.loanId == null) loans.value.singleOrNull()?.let { l -> setLoan(l.loan.id) } }

    /** Picks the loan to pay and suggests the amount due, split interest-first like the bank does. */
    fun setLoan(id: String, from: List<app.khutru.data.LoanView> = loans.value) {
        val v = from.firstOrNull { it.loan.id == id } ?: return
        val ccy = Currencies.find(v.currency) ?: Currencies.NPR
        fun fmt(x: Long) = if (x > 0) x.toMajorUnits(ccy).stripTrailingZeros().toPlainString() else ""
        val st = v.state
        val total = st?.let { if (it.arrears > 0) it.arrears else it.nextDueAmount } ?: v.outstanding
        val interest = st?.let { if (it.unpaidInterest > 0) it.unpaidInterest else it.nextInterest } ?: 0
        val sameCcy = accounts.value.filter { it.currency == v.currency && !it.archived && it.kind != AccountKind.LOAN }
        _ui.update {
            // Principal and interest are entered separately; the total paid is their sum.
            val i = minOf(interest, total)
            it.copy(loanId = id, expr = fmt(total - i), interestExpr = fmt(i), error = null,
                accountId = v.loan.linkedAccountId?.takeIf { a -> sameCcy.any { x -> x.id == a } }
                    ?: it.accountId?.takeIf { a -> sameCcy.any { x -> x.id == a } } ?: sameCcy.firstOrNull()?.id)
        }
    }
    fun setInterestExpr(e: String) = _ui.update { it.copy(interestExpr = e, error = null) }
    fun setChargeOn(on: Boolean) = _ui.update { it.copy(chargeOn = on, chargeFromTotal = if (on) it.chargeFromTotal else null, error = null) }
    fun setChargeExpr(e: String) = _ui.update { it.copy(chargeExpr = e.filter { ch -> ch.isDigit() || ch == '.' }.take(9), error = null) }
    fun setChargeKind(k: app.khutru.core.sms.ChargeKind) = _ui.update { it.copy(chargeKind = k) }
    /** Whether this kind of entry can carry a bank charge. */
    fun chargeAllowed(s: EditTxnUi = _ui.value) = s.loanMode == null && (s.type == TxnType.EXPENSE || s.type == TxnType.TRANSFER)

    fun setType(t: TxnType) = _ui.update {
        it.copy(type = t, loanMode = null, categoryId = if (t != it.type) null else it.categoryId, split = it.split && t != TxnType.TRANSFER, error = null)
    }
    fun setExpr(e: String) = _ui.update { it.copy(expr = e, error = null) }
    fun setToExpr(e: String) = _ui.update { it.copy(toExpr = e, error = null) }
    fun setAccount(id: String) = _ui.update {
        it.copy(accountId = id, toAccountId = if (it.toAccountId == id) null else it.toAccountId,
            spentBy = if (it.isNew && !spentByTouched && it.type == TxnType.EXPENSE) defaultPersonFor(it.categoryId, id) else it.spentBy)
    }
    fun setToAccount(id: String) = _ui.update { it.copy(toAccountId = id) }
    fun setCategory(id: String?) = _ui.update {
        it.copy(categoryId = id, suggestedCategoryId = null, error = null,
            spentBy = if (it.isNew && !spentByTouched) defaultPersonFor(id) else it.spentBy)
    }

    /** Category's default person (or its parent's), else whoever holds the account (their account, their spending), else me. */
    private fun defaultPersonFor(categoryId: String?, accountId: String? = _ui.value.accountId): String? {
        val all = categories.value
        val cat = all.firstOrNull { it.id == categoryId }
        return cat?.defaultSpentBy ?: cat?.parentId?.let { p -> all.firstOrNull { it.id == p }?.defaultSpentBy }
            ?: accounts.value.firstOrNull { it.id == accountId }?.holderPersonId?.takeIf { h -> people.value.any { it.id == h } } ?: mePersonId
    }
    fun setDate(d: LocalDate) = _ui.update { it.copy(date = d) }
    fun setTime(t: LocalTime) = _ui.update { it.copy(time = t) }
    fun setNote(n: String) = _ui.update { it.copy(note = n) }
    /** Tapping the selected person again clears it. */
    fun toggleSpentBy(id: String) { spentByTouched = true; _ui.update { it.copy(spentBy = if (it.spentBy == id) null else id) } }
    fun addPerson(name: String) = viewModelScope.launch {
        if (name.isBlank()) return@launch
        val id = c.people.add(name)
        spentByTouched = true
        _ui.update { it.copy(spentBy = id) }
    }
    /** Category from the user's rules for a typed title ("Bhatbhateni" → Groceries), refreshed as they type. */
    private var ruleSuggestJob: kotlinx.coroutines.Job? = null

    fun setTitle(t: String) {
        ruleSuggestJob?.cancel()
        ruleSuggestJob = viewModelScope.launch {
            val st = _ui.value
            if (t.length < 3 || st.categoryId != null) return@launch
            val dir = if (st.type == TxnType.INCOME) Direction.CREDIT else Direction.DEBIT
            val cat = c.rules.apply(app.khutru.core.rules.Candidate(amountMinor(st) ?: 0, dir, title = t, accountId = st.accountId)).categoryId
            if (cat != null) _ui.update { if (it.title == t && it.categoryId == null) it.copy(suggestedCategoryId = cat) else it }
        }
        val s = learner.suggest(t)?.takeIf { it.confidence >= 0.5 }?.categoryId
        _ui.update { it.copy(title = t, suggestedCategoryId = if (it.categoryId == null) s else null) }
    }

    /** A transfer's person or payee (a share or a payback): the form does not show them, so saving keeps them. */
    private var keptParty: Pair<String?, String?> = null to null

    /** Opens a bill paid for others as one: the amount is the whole bill, with each share. */
    private suspend fun loadShares(t: app.khutru.data.db.TxnEntity, fmt: (Long) -> String) {
        val shares = c.owed.sharesFor(t.id).takeIf { it.isNotEmpty() } ?: return
        hadShares = true
        val people = c.people.people.first().associate { it.id to it.name }
        val payees = c.db.payees().observeAll().first().associate { it.id to it.name }
        val ui = shares.map { x ->
            val name = x.spentBy?.let { people[it] } ?: x.payeeId?.let { payees[it] } ?: "?"
            ShareUi(x.spentBy?.let { "p:$it" } ?: "y:${x.payeeId}", x.spentBy, if (x.spentBy == null) x.payeeId else null, name, fmt(x.amount))
        }
        val total = t.amount + shares.sumOf { it.amount }
        val unit = generateSequence(1L) { it * 10 }.elementAt(currencyOf(t.accountId).decimals)
        val equal = app.khutru.core.money.Shares.equal(total, shares.size + 1, unit) == listOf(t.amount) + shares.map { it.amount }
        _ui.update { it.copy(forOthers = true, includeMe = true, shares = ui, customShares = !equal, expr = fmt(total)) }
    }

    /** This bill's saved shares and how much of each is paid back (none until the bill is saved with shares). */
    val billOwed: StateFlow<app.khutru.data.BillOwed?> = kotlinx.coroutines.flow.combine(c.owed.book, _ui.map { it.id }.distinctUntilChanged()) { b, id -> b.bills[id] }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Accounts a payback can come into: everyday accounts in [currency]. */
    fun paybackAccounts(currency: String): List<AccountEntity> = accounts.value.filter {
        !it.archived && !it.locked && it.kind == AccountKind.NORMAL && it.currency == currency && !app.khutru.data.OwedRepository.isOwed(it.id)
    }

    /** [share]'s person paid back [expr] into [accountId] today; false when the amount is not valid. Saved at once. */
    fun settleShare(share: app.khutru.data.ShareStatus, name: String, expr: String, accountId: String): Boolean {
        val minor = evalMinor(expr, currencyOf(accountId))?.takeIf { it > 0 } ?: return false
        viewModelScope.launch {
            c.owed.settleShare(share, minor, accountId, System.currentTimeMillis(), t("{0} paid back", name))
            app.khutru.ui.components.Notices.post(t("Saved"))
        }
        return true
    }

    /** People owed money before (anyone, settled too): offered as chips when paying for others. */
    val owedParties: StateFlow<List<app.khutru.data.OwedView>> =
        c.owed.views.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    /** The bill had shares when opened, so saving must update or remove them. */
    private var hadShares = false

    fun setForOthers(on: Boolean) = _ui.update {
        if (on) it.copy(forOthers = true, split = false, lines = emptyList()) else it.copy(forOthers = false, shares = emptyList(), customShares = false, includeMe = true)
    }
    fun toggleIncludeMe() = _ui.update { it.copy(includeMe = !it.includeMe) }
    /** Adds or removes a share; [key] is "p:<person>", "y:<payee>" or "n:<typed name>". */
    fun toggleShare(key: String, personId: String?, payeeId: String?, name: String) = _ui.update { s ->
        if (s.shares.any { it.key == key }) s.copy(shares = s.shares.filterNot { it.key == key })
        else s.copy(shares = s.shares + ShareUi(key, personId, payeeId, name))
    }
    /** A typed name: a person or someone owed before with that name is used; otherwise a new name. */
    fun addShareName(name: String) {
        val n = name.trim().ifEmpty { return }
        people.value.firstOrNull { it.name.equals(n, ignoreCase = true) }?.let { p ->
            if (_ui.value.shares.none { it.personId == p.id }) toggleShare("p:${p.id}", p.id, null, p.name); return
        }
        owedParties.value.firstOrNull { it.party.payeeId != null && it.party.name.equals(n, ignoreCase = true) }?.let { o ->
            if (_ui.value.shares.none { it.payeeId == o.party.payeeId }) toggleShare(o.party.key, null, o.party.payeeId, o.party.name); return
        }
        val key = "n:" + n.lowercase()
        if (_ui.value.shares.none { it.key == key }) toggleShare(key, null, null, n)
    }
    fun setShareExpr(key: String, expr: String) = _ui.update { s ->
        // Typing one share fixes the others at what they show now, so only that one changes.
        val fixed = if (s.customShares) s.shares else shareSplit(s)?.others?.let { o ->
            val ccy = currencyOf(s.accountId)
            s.shares.mapIndexed { i, sh -> sh.copy(expr = o.getOrNull(i)?.toMajorUnits(ccy)?.stripTrailingZeros()?.toPlainString() ?: "") }
        } ?: s.shares
        s.copy(customShares = true, shares = fixed.map { if (it.key == key) it.copy(expr = expr) else it })
    }
    fun equalShares() = _ui.update { it.copy(customShares = false) }
    /** Whether person [id] is me (my share is the "Me" chip, not a share owed to me). */
    fun isMe(id: String) = id == mePersonId
    /** "333" or "333.5" for [minor] in [ccy]: an amount as it is typed. */
    fun majorText(minor: Long, ccy: Currency): String = minor.toMajorUnits(ccy).stripTrailingZeros().toPlainString()

    /** The bill divided as the form stands: equal (whole units, the odd amount on me) or as typed. Null without a valid amount. */
    fun shareSplit(s: EditTxnUi = _ui.value): ShareSplit? {
        val total = amountMinor(s) ?: return null
        val ccy = currencyOf(s.accountId)
        if (!s.customShares) {
            val n = s.shares.size + if (s.includeMe) 1 else 0
            if (n == 0) return ShareSplit(total, emptyList())
            val unit = generateSequence(1L) { it * 10 }.elementAt(ccy.decimals)
            val eq = app.khutru.core.money.Shares.equal(total, n, unit)
            return if (s.includeMe) ShareSplit(eq.first(), eq.drop(1)) else ShareSplit(0, eq)
        }
        val others = s.shares.map { evalMinor(it.expr, ccy) ?: 0L }
        return ShareSplit(app.khutru.core.money.Shares.mine(total, others), others)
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

    fun save(label: String? = null) = viewModelScope.launch {
        val s = _ui.value
        if (s.loanMode != null) return@launch saveLoan(s)
        val account = s.accountId ?: return@launch fail("Choose an account")
        val entered = amountMinor(s) ?: return@launch fail("Enter a valid amount")
        val amount = if (s.type == TxnType.ADJUSTMENT && s.adjustmentNegative) -entered else entered
        val fromCcy = currencyOf(account)
        val toCcy = currencyOf(s.toAccountId)
        val toAmount = if (s.type == TxnType.TRANSFER && fromCcy.code != toCcy.code)
            evalMinor(s.toExpr, toCcy) ?: return@launch fail("Enter the amount received in {0}", toCcy.code) else null
        val lines = when {
            s.type == TxnType.TRANSFER -> emptyList()
            s.split -> s.lines.map { l -> LineDraft(l.categoryId, lineMinor(l) ?: return@launch fail("Fix the split amounts"), l.note.ifBlank { null }, l.id) }
            else -> listOf(LineDraft(s.categoryId, amount))
        }
        val time = s.time
        val charge = if (s.chargeOn && chargeAllowed(s)) evalMinor(s.chargeExpr, fromCcy)?.takeIf { it > 0 } ?: return@launch fail("Enter the bank charge, or remove it") else null
        // Paid for others: the expense is my share only; each other share is owed to me (see OwedRepository).
        val sharing = s.forOthers && s.shares.isNotEmpty() && s.type == TxnType.EXPENSE && !s.split && s.loanMode == null
        val split = if (sharing) shareSplit(s) ?: return@launch fail("Enter a valid amount") else null
        if (split != null) {
            if (split.others.any { it <= 0 }) return@launch fail("Each person's share must be more than zero")
            if (split.mine < 0) return@launch fail("The shares add up to more than the amount")
            if (!s.includeMe && split.mine != 0L) return@launch fail("The shares must add up to the amount")
            if (s.includeMe && split.mine == 0L) return@launch fail("Your share is zero: turn off Me, or change the shares")
        }
        val when_ = s.date.atTime(time).atZone(zone).toInstant().toEpochMilli()
        try {
            if (split == null || split.mine > 0) c.txns.save(TxnDraft(
                id = s.id, type = s.type, accountId = account, toAccountId = s.toAccountId.takeIf { s.type == TxnType.TRANSFER },
                amount = split?.mine ?: amount, toAmount = toAmount, date = when_,
                title = s.title, note = s.note, lines = if (split != null) listOf(LineDraft(s.categoryId, split.mine, id = lines.firstOrNull()?.id ?: newId())) else lines,
                spentBy = s.spentBy.takeIf { s.type == TxnType.EXPENSE } ?: keptParty.first.takeIf { s.type == TxnType.TRANSFER },
                payeeId = keptParty.second.takeIf { s.type == TxnType.TRANSFER },
                source = inboxId?.let { c.capture.get(it)?.source } ?: app.khutru.data.db.TxnSource.MANUAL,
                sourceRef = inboxId, tagIds = s.tagIds,
            )) else if (!s.isNew) c.txns.delete(s.id)
            if (split != null || hadShares) c.owed.saveShares(s.id, account, fromCcy.code, when_, s.title,
                if (split == null) emptyList() else s.shares.mapIndexed { i, sh -> app.khutru.data.ShareDraft(sh.personId, sh.payeeId, sh.name, split.others[i]) })
            if (s.recurringId to s.occurrence != linkedAtOpen)
                c.txns.linkRecurring(s.id, s.recurringId, s.occurrence?.toEpochDay())
            c.txns.saveCharge(s.id, charge?.let { it to c.categories.chargeCategories().getValue(s.chargeKind) }, s.chargeKind.label)
            if (s.isNew) markInboxPosted(s.id)
            pendingReceipts.value.forEach { c.receipts.attach(s.id, it) }
            pendingReceipts.value = emptyList()
            // A new hand-made entry can be taken back at once (not one from a bank SMS: that would leave the message
            // marked as added).
            // One notice per save: [label] (e.g. "Added: Momo · Rs. 200") when given, else "Saved".
            val text = label ?: t("Saved")
            if (s.isNew && inboxId == null) {
                val id = s.id
                app.khutru.ui.components.Notices.undoable(text) { c.txns.saveCharge(id, null, ""); c.owed.deleteShares(id); c.txns.delete(id) }
            } else if (label != null) app.khutru.ui.components.Notices.post(text)
            _ui.update { it.copy(saved = true) }
        } catch (e: TxnValidationException) {
            fail(e.message ?: "Cannot save")
        }
    }

    private suspend fun saveLoan(s: EditTxnUi) {
        val account = s.accountId ?: return fail("Choose an account")
        val ccy = currencyOf(account)
        val entered = amountMinor(s) ?: if (s.loanMode == LoanMode.REPAY && s.expr.isBlank()) 0L else return fail("Enter the amount")
        val noon = s.date.atTime(s.time).atZone(zone).toInstant().toEpochMilli()
        try {
            when (s.loanMode) {
                LoanMode.BORROW, LoanMode.LEND -> {
                    val total = entered.takeIf { it > 0 } ?: return fail("Enter the amount")
                    val who = s.title.trim().ifEmpty { return fail(if (s.loanMode == LoanMode.LEND) "Who did you lend to?" else "Who lent you the money?") }
                    c.loans.create(app.khutru.data.db.LoanEntity(
                        id = newId(), accountId = "", direction = if (s.loanMode == LoanMode.LEND) "LENT" else "BORROWED",
                        counterparty = who, principal = total, startDate = noon, firstDueDate = null,
                        interestType = app.khutru.core.loan.InterestType.NONE.name, linkedAccountId = account,
                        createdAt = 0, updatedAt = 0, createdBy = "", updatedBy = "",
                    ), ccy.code, recordDisbursement = true)
                }
                LoanMode.REPAY -> {
                    val loanId = s.loanId ?: return fail("Choose the loan")
                    val interest = if (s.interestExpr.isBlank()) 0 else evalMinor(s.interestExpr, ccy)?.takeIf { it >= 0 } ?: return fail("Fix the interest amount")
                    if (entered < 0) return fail("Fix the principal amount")
                    if (entered + interest <= 0) return fail("Enter the principal, the interest or both")
                    val src = inboxId?.let { c.capture.get(it)?.source }
                    val first = c.loans.recordPayment(loanId, account, s.date, principal = entered, interest = interest,
                        source = src ?: app.khutru.data.db.TxnSource.MANUAL, sourceRef = inboxId, note = s.note.trim().ifBlank { null })
                    if (first != null) markInboxPosted(first)
                }
                null -> {}
            }
            _ui.update { it.copy(saved = true) }
        } catch (e: Exception) {
            fail(e.message ?: "Cannot save")
        }
    }

    /** Deletes the entry (and its bank charge) at once, with Undo; nothing is asked first. */
    fun delete() = viewModelScope.launch {
        if (!_ui.value.isNew) {
            val id = _ui.value.id
            val chargeId = c.txns.chargeFor(id)?.txn?.id
            c.txns.delete(id); c.txns.saveCharge(id, null, "")
            val shareIds = c.owed.deleteShares(id)
            app.khutru.ui.components.Notices.undoable(t("Deleted")) { c.txns.restore(id); chargeId?.let { c.txns.restore(it) }; shareIds.forEach { c.txns.restore(it) } }
        }
        _ui.update { it.copy(saved = true) }
    }

    /** Shows [en] (the English, with {0} for [args]) under the form, in the app's language. */
    private fun fail(en: String, vararg args: Any?) { val msg = t(en, *args); _ui.update { it.copy(error = msg) } }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer { EditTxnViewModel(container(), createSavedStateHandle()) }
        }
    }
}
