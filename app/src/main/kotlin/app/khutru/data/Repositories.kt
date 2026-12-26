package app.khutru.data

import androidx.room.withTransaction
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import app.khutru.ui.i18n.t
import app.khutru.data.db.AccountEntity
import app.khutru.data.db.AuditLogEntity
import app.khutru.data.db.CategoryEntity
import app.khutru.data.db.CategoryType
import app.khutru.data.db.KhutruDatabase
import app.khutru.data.db.TxnEntity
import app.khutru.data.db.TxnLineEntity
import app.khutru.data.db.TxnStatus
import app.khutru.data.db.TxnTagEntity
import app.khutru.data.db.TxnType
import app.khutru.data.db.TxnWithLines
import app.khutru.settings.SettingsRepository
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

fun newId(): String = UUID.randomUUID().toString()
fun now(): Long = System.currentTimeMillis()

/** Who is acting: the signed-in server user, or this install's local id. */
class Session(internal val settings: SettingsRepository) {
    @Volatile private var cached: String? = null
    suspend fun userId(): String = cached ?: settings.localUserId().also { cached = it }
    /** Switches to the signed-in server user id. */
    suspend fun adopt(id: String) { settings.setLocalUserId(id); cached = id }
}

/** The order accounts are listed and offered in. */
object AccountOrder {
    /**
     * Open accounts before archived ones; among them [defaultId] (this phone's default) first, then [me]'s own, then
     * family members' shared with me. Within each, the saved order ([list] comes sorted by it) stays.
     */
    fun sort(list: List<AccountEntity>, me: String, defaultId: String?, myPersons: Set<String> = emptySet(),
             livePersons: Set<String>? = null): List<AccountEntity> =
        list.sortedWith(compareBy<AccountEntity>({ it.archived }, { it.id != defaultId }, { !isMine(it, me, myPersons, livePersons) }))

    /**
     * My money: an account held for my person ([myPersons]: people linked to me), or one I own that nobody holds. A
     * holder that is no longer a person ([livePersons], when known) counts as none: the account is its owner's again.
     */
    fun isMine(a: AccountEntity, me: String, myPersons: Set<String>, livePersons: Set<String>? = null): Boolean {
        val holder = a.holderPersonId?.takeIf { livePersons == null || it in livePersons }
        return holder?.let { it in myPersons } ?: (a.ownerId == me)
    }
}

class AccountRepository(private val db: KhutruDatabase, private val session: Session) {
    /** Every account, in the order every list and picker shows them: see [AccountOrder]. */
    val accounts: kotlinx.coroutines.flow.Flow<List<AccountEntity>> =
        kotlinx.coroutines.flow.combine(db.accounts().observeAll(), session.settings.defaultAccountId, persons()) { l, d, p ->
            AccountOrder.sort(l, session.userId(), d, p.first, p.second)
        }

    /** Ids of my own money's accounts (see [AccountOrder.isMine]): they make up my totals. */
    val mineIds: kotlinx.coroutines.flow.Flow<Set<String>> =
        kotlinx.coroutines.flow.combine(db.accounts().observeAll(), persons()) { l, p ->
            val me = session.userId(); l.filter { AccountOrder.isMine(it, me, p.first, p.second) }.mapTo(HashSet()) { it.id }
        }

    /** People linked to me, and every live person (a holder no longer among them falls back to the owner). */
    private fun persons() = db.people().observeAll().map { ps ->
        val me = session.userId()
        ps.filter { it.userId == me }.mapTo(HashSet()) { it.id } to ps.mapTo(HashSet()) { it.id }
    }.distinctUntilChanged()
    val balances = db.accounts().observeBalances()

    suspend fun get(id: String) = db.accounts().get(id)

    suspend fun save(account: AccountEntity): AccountEntity {
        val user = session.userId()
        val t = now()
        val existing = db.accounts().get(account.id)
        val row = if (existing == null) account.copy(ownerId = user, createdAt = t, createdBy = user, updatedAt = t, updatedBy = user, dirty = true)
        else account.copy(createdAt = existing.createdAt, createdBy = existing.createdBy, updatedAt = t, updatedBy = user, dirty = true)
        db.accounts().upsert(row)
        return row
    }

    /** Creates an ADJUSTMENT so the account balance becomes [target] (the account's own currency). */
    suspend fun correctBalance(accountId: String, target: Long, note: String?, txns: TxnRepository) {
        val current = db.accounts().balanceAt(accountId, Long.MAX_VALUE)
        val diff = target - current
        if (diff == 0L) return
        txns.save(
            TxnDraft(type = TxnType.ADJUSTMENT, accountId = accountId, amount = diff, date = now(),
                title = "Balance correction", note = note, lines = listOf(LineDraft(null, diff))),
        )
    }
}

class CategoryRepository(private val db: KhutruDatabase, private val session: Session, private val settings: SettingsRepository) {
    val categories = db.categories().observeAll()

    suspend fun save(category: CategoryEntity) {
        val user = session.userId(); val t = now()
        db.categories().upsert(category.copy(updatedAt = t, updatedBy = user, dirty = true))
    }

    val usage = db.categories().observeUsage()

    suspend fun create(name: String, type: CategoryType, parentId: String?, icon: String?, color: Int?): String {
        val user = session.userId(); val t = now()
        val sort = db.categories().all().count { it.parentId == parentId && it.type == type }
        val e = CategoryEntity(newId(), user, parentId, name.trim(), type, icon, color, sort, false, t, t, user, user)
        db.categories().upsert(e)
        return e.id
    }

    /** Soft-deletes a category with no entries (and its subcategories, which must be unused too). */
    /**
     * The category for each kind of bank charge, under "Fees & Charges" (created if missing, e.g. on phones set up
     * before charges were tracked). Matched by name, so renamed ones are recreated rather than guessed.
     */
    suspend fun chargeCategories(): Map<app.khutru.core.sms.ChargeKind, String> {
        val all = db.categories().all().filter { it.type == CategoryType.EXPENSE }
        val parent = all.firstOrNull { it.parentId == null && it.name.equals(FEES, ignoreCase = true) }?.id
            ?: create(FEES, CategoryType.EXPENSE, null, "receipt", 0xFF9E9E9E.toInt())
        val children = db.categories().all().filter { it.parentId == parent }
        return app.khutru.core.sms.ChargeKind.entries.associateWith { kind ->
            val name = CHARGE_NAMES.getValue(kind)
            children.firstOrNull { it.name.equals(name, ignoreCase = true) }?.id
                ?: create(name, CategoryType.EXPENSE, parent, "receipt", 0xFF9E9E9E.toInt())
        }
    }

    /** Sets a top-level category's kind; its subcategories follow, so they are offered in the same pickers. */
    suspend fun setType(id: String, type: CategoryType) = db.withTransaction {
        db.categories().all().filter { (it.id == id || it.parentId == id) && it.type != type }.forEach { save(it.copy(type = type)) }
    }

    suspend fun deleteUnused(id: String) {
        val all = db.categories().all()
        val victims = all.filter { it.id == id || it.parentId == id }
        victims.forEach { save(it.copy(deleted = true)) }
    }

    /**
     * Moves every entry from [fromId] to [toId] and removes [fromId]. Subcategories of a merged top-level category move
     * under [toId] when it is top-level, otherwise their entries go to [toId] as well.
     */
    suspend fun merge(fromId: String, toId: String) = db.withTransaction {
        require(fromId != toId)
        val all = db.categories().all().associateBy { it.id }
        val from = all[fromId] ?: return@withTransaction
        val to = all[toId] ?: return@withTransaction
        require(from.type == to.type || to.type == CategoryType.BOTH) { t("Cannot merge income and expense categories") }
        val t = now()
        db.categories().reassignLines(fromId, toId, t)
        val children = all.values.filter { it.parentId == fromId }
        if (to.parentId == null) db.categories().reparent(fromId, toId, t)
        else children.forEach { c -> db.categories().reassignLines(c.id, toId, t); save(c.copy(deleted = true)) }
        save(from.copy(deleted = true))
        // Budgets and recurring templates keep category ids as JSON; ids are UUIDs, so a quoted replace is exact.
        val gone = listOf(fromId) + if (to.parentId != null) children.map { it.id } else emptyList()
        fun fix(json: String): String = gone.fold(json) { acc, id -> acc.replace("\"$id\"", "\"$toId\"") }
        db.budgets().observeAll().first().forEach { b ->
            val ids = fix(b.categoryIds)
            if (ids != b.categoryIds) {
                val dedup = Json.encodeToString(ListSerializer(String.serializer()), Json.decodeFromString(ListSerializer(String.serializer()), ids).distinct())
                db.budgets().upsert(b.copy(categoryIds = dedup, updatedAt = t, dirty = true))
            }
        }
        db.recurring().observeAll().first().forEach { r ->
            val j = fix(r.templateJson)
            if (j != r.templateJson) db.recurring().upsert(r.copy(templateJson = j, updatedAt = t, dirty = true))
        }
    }

    /** Inserts the Nepal starter set once per install. */
    suspend fun seedDefaultsIfNeeded() {
        if (settings.defaultsSeeded() || db.categories().count() > 0) { settings.markDefaultsSeeded(); return }
        val user = session.userId(); val t = now()
        val rows = mutableListOf<CategoryEntity>()
        DefaultCategories.all().forEachIndexed { i, (type, seed) ->
            val parentId = newId()
            rows += CategoryEntity(parentId, user, null, seed.name, type, seed.icon, seed.color.toInt(), i, false, t, t, user, user)
            seed.children.forEachIndexed { j, child ->
                rows += CategoryEntity(newId(), user, parentId, child, type, seed.icon, seed.color.toInt(), j, false, t, t, user, user)
            }
        }
        db.categories().upsertAll(rows)
        settings.markDefaultsSeeded()
    }
}

data class LineDraft(val categoryId: String?, val amount: Long, val note: String? = null, val id: String = newId())

data class TxnDraft(
    val id: String = newId(),
    val type: TxnType,
    val accountId: String,
    val toAccountId: String? = null,
    /** Positive except for ADJUSTMENT, which is signed. */
    val amount: Long,
    val toAmount: Long? = null,
    val date: Long,
    val title: String = "",
    val payeeId: String? = null,
    val note: String? = null,
    val spentBy: String? = null,
    /** Scheduled payment (epoch day) of [recurringId] this entry pays (new entries only; use linkRecurring to change). */
    val occurrence: Long? = null,
    val status: TxnStatus = TxnStatus.POSTED,
    /** null keeps the entry's tags as they are; a list sets exactly these. */
    val tagIds: List<String>? = null,
    val lines: List<LineDraft> = emptyList(),
    /** Where a NEW entry came from; ignored when editing (the original source is kept). */
    val source: app.khutru.data.db.TxnSource = app.khutru.data.db.TxnSource.MANUAL,
    val sourceRef: String? = null,
    /** Recurring rule that produced this entry (new entries only). */
    val recurringId: String? = null,
    /** Loan this entry pays or disburses (new entries only). */
    val loanId: String? = null,
)

class TxnValidationException(message: String) : IllegalArgumentException(message)

class TxnRepository(private val db: KhutruDatabase, private val session: Session) {
    private val json = Json { encodeDefaults = true }

    fun observeRange(accountId: String?, from: Long, to: Long) = db.txns().observeRange(accountId, from, to)
    val due = db.txns().observeDue()

    suspend fun get(id: String) = db.txns().get(id)

    /** Validates and saves a transaction with its split lines, writing a local audit entry. */
    suspend fun save(draft: TxnDraft): String {
        validate(draft)
        val user = session.userId(); val t = now()
        val existing = db.txns().get(draft.id)
        val lines = when {
            draft.type == TxnType.TRANSFER -> emptyList()
            draft.lines.isEmpty() -> listOf(LineDraft(null, draft.amount))
            else -> draft.lines
        }
        val txn = TxnEntity(
            id = draft.id, type = draft.type, accountId = draft.accountId, toAccountId = draft.toAccountId,
            amount = draft.amount, toAmount = draft.toAmount, date = draft.date, title = draft.title.trim(),
            payeeId = draft.payeeId, note = draft.note?.trim()?.ifEmpty { null }, status = draft.status,
            cleared = existing?.txn?.cleared ?: false, recurringId = existing?.txn?.recurringId ?: draft.recurringId,
            loanId = existing?.txn?.loanId ?: draft.loanId, source = existing?.txn?.source ?: draft.source,
            sourceRef = existing?.txn?.sourceRef ?: draft.sourceRef, fxRateToHome = existing?.txn?.fxRateToHome,
            spentBy = draft.spentBy,
            occurrence = existing?.txn?.occurrence ?: draft.occurrence,
            createdAt = existing?.txn?.createdAt ?: t, updatedAt = t,
            createdBy = existing?.txn?.createdBy ?: user, updatedBy = user,
        )
        val lineRows = lines.mapIndexed { i, l ->
            TxnLineEntity(l.id, draft.id, l.categoryId, l.amount, l.note, null, i, t, t, user, user)
        }
        val tagRows = draft.tagIds?.distinct()?.map { TxnTagEntity(draft.id, it, t, t, user, user) }
        db.withTransaction {
            db.txns().save(txn, lineRows, tagRows)
            audit(draft.id, existing?.let { EntrySnapshot.of(it.txn, it.lines) }, EntrySnapshot.of(txn, lineRows), user, t)
        }
        return draft.id
    }

    suspend fun delete(id: String) = changed(id) { db.txns().softDelete(id, now(), session.userId()) }

    /**
     * Adds entry [id] again, dated [at]: same kind, accounts, amounts, title, note, person and category split, as a
     * new hand-made entry (not linked to its bill, loan or SMS). Returns the new id, or null if [id] is gone.
     */
    suspend fun duplicate(id: String, at: Long = now()): String? {
        val src = db.txns().get(id) ?: return null
        val x = src.txn
        return save(TxnDraft(type = x.type, accountId = x.accountId, toAccountId = x.toAccountId, amount = x.amount, toAmount = x.toAmount,
            date = at, title = x.title, note = x.note, spentBy = x.spentBy,
            lines = src.lines.filter { !it.deleted }.map { LineDraft(it.categoryId, it.amount, it.note) }))
    }

    /** The bank-charge entry saved with entry [txnId], if any. */
    suspend fun chargeFor(txnId: String): TxnWithLines? = db.txns().bySourceRef(CHARGE_REF + txnId)

    /**
     * Keeps entry [txnId]'s bank charge in step: [charge] is (amount, category) or null to remove it. The charge is
     * an expense of its own on the same account and date, so a year's transfer or ATM charges add up by category.
     */
    suspend fun saveCharge(txnId: String, charge: Pair<Long, String>?, title: String) {
        val existing = chargeFor(txnId)
        if (charge == null) { existing?.let { delete(it.txn.id) }; return }
        val main = db.txns().get(txnId)?.txn ?: return
        val (amount, category) = charge
        save(TxnDraft(
            id = existing?.txn?.id ?: newId(), type = TxnType.EXPENSE, accountId = main.accountId, amount = amount,
            date = main.date, title = title, lines = listOf(LineDraft(category, amount, id = existing?.lines?.firstOrNull { !it.deleted }?.id ?: newId())),
            source = main.source, sourceRef = CHARGE_REF + txnId,
        ))
    }
    suspend fun restore(id: String) = changed(id) { db.txns().restore(id, now(), session.userId()) }

    suspend fun post(id: String) = changed(id) {
        db.txns().get(id)?.let { t -> db.txns().upsertTxn(t.txn.copy(status = TxnStatus.POSTED, updatedAt = now(), updatedBy = session.userId(), dirty = true)) }
    }

    suspend fun skip(id: String) = changed(id) {
        db.txns().get(id)?.let { t -> db.txns().upsertTxn(t.txn.copy(status = TxnStatus.SKIPPED, updatedAt = now(), updatedBy = session.userId(), dirty = true)) }
    }

    /** Sets (or clears) who spent each of [ids]; one history record per changed entry. Returns how many changed. */
    suspend fun setSpentBy(ids: Collection<String>, personId: String?): Int = db.withTransaction {
        var n = 0
        for (id in ids) {
            val t = db.txns().get(id) ?: continue
            if (t.txn.spentBy == personId || t.txn.type != TxnType.EXPENSE) continue
            changed(id) { db.txns().upsertTxn(t.txn.copy(spentBy = personId, updatedAt = now(), updatedBy = session.userId(), dirty = true)) }
            n++
        }
        n
    }

    /**
     * Bulk edit: [edit] gives each of [ids] its new header and, if they change, its new lines (null skips the entry).
     * One history record per changed entry. Returns how many changed.
     */
    private suspend fun bulk(ids: Collection<String>, edit: suspend (TxnWithLines, List<TxnLineEntity>) -> Pair<TxnEntity, List<TxnLineEntity>?>?): Int = db.withTransaction {
        var n = 0
        val user = session.userId(); val at = now()
        for (id in ids) {
            val t = db.txns().get(id) ?: continue
            if (t.txn.deleted) continue
            val (txn, lines) = edit(t, t.lines.filter { !it.deleted }) ?: continue
            val newTxn = txn.copy(updatedAt = at, updatedBy = user, dirty = true)
            val newLines = lines?.map { it.copy(updatedAt = at, updatedBy = user, dirty = true) }
            if (newTxn.copy(updatedAt = t.txn.updatedAt, updatedBy = t.txn.updatedBy, dirty = t.txn.dirty) == t.txn && newLines == null) continue
            changed(id) { db.txns().upsertTxn(newTxn); newLines?.let { db.txns().upsertLines(it) } }
            n++
        }
        n
    }

    /** Whether entry [t] is a plain income or expense in one category: a loan payment, transfer or split is not. */
    private suspend fun plain(t: TxnWithLines, lines: List<TxnLineEntity>) =
        (t.txn.type == TxnType.EXPENSE || t.txn.type == TxnType.INCOME) && t.txn.loanId == null && lines.size <= 1 &&
            !OwedRepository.isOwed(t.txn.accountId)

    /** Puts plain entries of a fitting kind into [category]. Splits, transfers and loan payments are skipped. */
    suspend fun setCategory(ids: Collection<String>, category: CategoryEntity): Int = bulk(ids) { t, lines ->
        val kind = if (t.txn.type == TxnType.INCOME) CategoryType.INCOME else CategoryType.EXPENSE
        if (!plain(t, lines) || !category.type.fits(kind)) return@bulk null
        val line = lines.firstOrNull() ?: TxnLineEntity(newId(), t.txn.id, null, t.txn.amount, createdAt = now(), updatedAt = now(),
            createdBy = session.userId(), updatedBy = session.userId())
        if (line.categoryId == category.id) null else t.txn to listOf(line.copy(categoryId = category.id))
    }

    /** Moves plain entries to [account] when it is in the same currency (the amount would mean something else otherwise). */
    suspend fun setAccount(ids: Collection<String>, account: AccountEntity): Int {
        val currency = HashMap<String, String?>()
        return bulk(ids) { t, lines ->
            val from = currency.getOrPut(t.txn.accountId) { db.accounts().get(t.txn.accountId)?.currency }
            if (!plain(t, lines) || t.txn.accountId == account.id || from != account.currency) null
            else t.txn.copy(accountId = account.id) to null
        }
    }

    /** Moves entries to [day], each keeping its time of day. */
    suspend fun setDay(ids: Collection<String>, day: java.time.LocalDate, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): Int = bulk(ids) { t, _ ->
        val time = java.time.Instant.ofEpochMilli(t.txn.date).atZone(zone).toLocalTime()
        t.txn.copy(date = day.atTime(time).atZone(zone).toInstant().toEpochMilli()) to null
    }

    suspend fun setTitle(ids: Collection<String>, title: String): Int = bulk(ids) { t, _ -> t.txn.copy(title = title.trim()) to null }

    suspend fun setNote(ids: Collection<String>, note: String?): Int = bulk(ids) { t, _ -> t.txn.copy(note = note?.trim()?.ifEmpty { null }) to null }

    /** Sets the amount of plain entries; a bill shared with others is skipped (its shares were split from the old amount). */
    suspend fun setAmount(ids: Collection<String>, amount: Long): Int = bulk(ids) { t, lines ->
        if (amount <= 0 || !plain(t, lines) || db.txns().bySourceRef(OwedRepository.REF + t.txn.id) != null) return@bulk null
        t.txn.copy(amount = amount) to lines.map { it.copy(amount = amount) }
    }

    /** Adds [tagId] to each of [ids] that lacks it. Returns how many got it. */
    suspend fun addTag(ids: Collection<String>, tagId: String): Int = db.withTransaction {
        val user = session.userId(); val at = now()
        val rows = ids.filter { tagId !in db.tags().tagIdsFor(it) }.map { TxnTagEntity(it, tagId, at, at, user, user) }
        if (rows.isNotEmpty()) db.txns().upsertTags(rows)
        rows.size
    }

    /**
     * Links an entry to the scheduled payment [occurrence] of rule [ruleId] (or unlinks with nulls). A DUE entry the
     * schedule created for that same payment is removed, since this entry now pays it. Recorded in history.
     */
    suspend fun linkRecurring(id: String, ruleId: String?, occurrence: Long?) = db.withTransaction {
        val t = db.txns().get(id) ?: return@withTransaction
        if (t.txn.recurringId == ruleId && t.txn.occurrence == occurrence) return@withTransaction
        if (ruleId != null && occurrence != null) {
            val scheduled = listOfNotNull(db.recurring().entryFor(ruleId, occurrence),
                db.txns().get(RecurringTimeline.dueId(ruleId, java.time.LocalDate.ofEpochDay(occurrence)))?.txn)
            scheduled.filter { it.id != id && it.status == TxnStatus.DUE && !it.deleted }.distinctBy { it.id }.forEach { delete(it.id) }
        }
        changed(id) { db.txns().upsertTxn(t.txn.copy(recurringId = ruleId, occurrence = occurrence.takeIf { ruleId != null },
            updatedAt = now(), updatedBy = session.userId(), dirty = true)) }
    }

    /** History of one entry, newest first. */
    fun history(id: String) = db.audit().observeFor(id)

    /** Runs [change] on one entry and records the before/after in its history. */
    private suspend fun changed(id: String, change: suspend () -> Unit) = db.withTransaction {
        val before = db.txns().get(id)
        change()
        val after = db.txns().get(id) ?: return@withTransaction
        audit(id, before?.let { EntrySnapshot.of(it.txn, it.lines) }, EntrySnapshot.of(after.txn, after.lines), session.userId(), now())
    }

    private suspend fun audit(id: String, before: EntrySnapshot?, after: EntrySnapshot, user: String, at: Long) {
        if (before == after) return
        db.audit().insert(AuditLogEntity(newId(), "txn", id, user, at,
            before?.let { json.encodeToString(EntrySnapshot.serializer(), it) }, json.encodeToString(EntrySnapshot.serializer(), after)))
    }

    suspend fun titleHistory() = db.txns().titleHistory()

    @Volatile private var learnerCache: Pair<Long, app.khutru.core.rules.CategoryLearner>? = null

    /**
     * Title → category suggester from past entries. Built off the main thread and reused for a minute, so opening the
     * entry editor does not wait on it; a just-saved entry is learned directly by the editor.
     */
    suspend fun learner(): app.khutru.core.rules.CategoryLearner = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
        learnerCache?.takeIf { System.currentTimeMillis() - it.first < 60_000 }?.second
            ?: app.khutru.core.rules.CategoryLearner(titleHistory().mapNotNull { h -> h.categoryId?.let { h.title to it } })
                .also { learnerCache = System.currentTimeMillis() to it }
    }

    private fun validate(d: TxnDraft) {
        when (d.type) {
            TxnType.ADJUSTMENT -> if (d.amount == 0L) throw TxnValidationException(t("Adjustment amount cannot be zero"))
            else -> if (d.amount <= 0L) throw TxnValidationException(t("Amount must be greater than zero"))
        }
        if (d.type == TxnType.TRANSFER) {
            if (d.toAccountId == null) throw TxnValidationException(t("Choose the account to transfer to"))
            if (d.toAccountId == d.accountId) throw TxnValidationException(t("Cannot transfer to the same account"))
            if (d.toAmount != null && d.toAmount <= 0L) throw TxnValidationException(t("Received amount must be positive"))
        } else if (d.lines.isNotEmpty()) {
            val sum = d.lines.sumOf { it.amount }
            if (sum != d.amount) throw TxnValidationException(t("Split lines add up to {0}, not {1}", sum, d.amount))
            if (d.type != TxnType.ADJUSTMENT && d.lines.any { it.amount <= 0 }) throw TxnValidationException(t("Each split line must be positive"))
        }
    }
}

/** What an entry looked like at one moment, as kept in its history (audit_log JSON). New fields need defaults. */
@kotlinx.serialization.Serializable
data class EntrySnapshot(
    val type: String, val accountId: String, val toAccountId: String?, val amount: Long, val toAmount: Long?,
    val date: Long, val title: String, val note: String?, val status: String,
    val categories: List<String?> = emptyList(),
    val spentBy: String? = null,
    val deleted: Boolean = false,
    val recurringId: String? = null,
    val occurrence: Long? = null,
) {
    companion object {
        fun of(t: TxnEntity, lines: List<TxnLineEntity>) = EntrySnapshot(
            t.type.name, t.accountId, t.toAccountId, t.amount, t.toAmount, t.date, t.title, t.note, t.status.name,
            lines.filter { !it.deleted }.sortedBy { it.sort }.map { it.categoryId }, t.spentBy, t.deleted, t.recurringId, t.occurrence,
        )
    }
}

private const val FEES = DefaultCategories.FEES
/** Category names for each kind of bank charge (see DefaultCategories). */
val CHARGE_NAMES: Map<app.khutru.core.sms.ChargeKind, String> = mapOf(
    app.khutru.core.sms.ChargeKind.TRANSFER to "Transfer charges",
    app.khutru.core.sms.ChargeKind.ATM to "ATM charges",
    app.khutru.core.sms.ChargeKind.CARD to "Card fees",
    app.khutru.core.sms.ChargeKind.OTHER to "Bank charges",
)

/** sourceRef of a bank-charge entry: this prefix and the id of the entry it was charged on. */
const val CHARGE_REF = "charge:"
