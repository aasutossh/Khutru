package app.khutru.data

import androidx.room.withTransaction
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.coroutines.flow.first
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
import app.khutru.settings.SettingsRepository
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

fun newId(): String = UUID.randomUUID().toString()
fun now(): Long = System.currentTimeMillis()

/** Who is acting: the signed-in server user, or this install's local id. */
class Session(private val settings: SettingsRepository) {
    @Volatile private var cached: String? = null
    suspend fun userId(): String = cached ?: settings.localUserId().also { cached = it }
    /** Switches to the signed-in server user id. */
    suspend fun adopt(id: String) { settings.setLocalUserId(id); cached = id }
}

class AccountRepository(private val db: KhutruDatabase, private val session: Session) {
    val accounts = db.accounts().observeAll()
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
        require(from.type == to.type) { "Cannot merge income and expense categories" }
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
    val status: TxnStatus = TxnStatus.POSTED,
    val tagIds: List<String> = emptyList(),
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
            createdAt = existing?.txn?.createdAt ?: t, updatedAt = t,
            createdBy = existing?.txn?.createdBy ?: user, updatedBy = user,
        )
        val lineRows = lines.mapIndexed { i, l ->
            TxnLineEntity(l.id, draft.id, l.categoryId, l.amount, l.note, null, i, t, t, user, user)
        }
        val tagRows = draft.tagIds.map { TxnTagEntity(draft.id, it, t, t, user, user) }
        db.withTransaction {
            db.txns().save(txn, lineRows, tagRows)
            db.audit().insert(
                AuditLogEntity(newId(), "txn", draft.id, user, t,
                    existing?.let { json.encodeToString(AuditSnapshot.of(it.txn)) },
                    json.encodeToString(AuditSnapshot.of(txn))),
            )
        }
        return draft.id
    }

    suspend fun delete(id: String) = db.txns().softDelete(id, now(), session.userId())
    suspend fun restore(id: String) = db.txns().restore(id, now(), session.userId())

    suspend fun post(id: String) {
        val t = db.txns().get(id) ?: return
        db.txns().upsertTxn(t.txn.copy(status = TxnStatus.POSTED, updatedAt = now(), updatedBy = session.userId(), dirty = true))
    }

    suspend fun skip(id: String) {
        val t = db.txns().get(id) ?: return
        db.txns().upsertTxn(t.txn.copy(status = TxnStatus.SKIPPED, updatedAt = now(), updatedBy = session.userId(), dirty = true))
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
            TxnType.ADJUSTMENT -> if (d.amount == 0L) throw TxnValidationException("Adjustment amount cannot be zero")
            else -> if (d.amount <= 0L) throw TxnValidationException("Amount must be greater than zero")
        }
        if (d.type == TxnType.TRANSFER) {
            if (d.toAccountId == null) throw TxnValidationException("Choose the account to transfer to")
            if (d.toAccountId == d.accountId) throw TxnValidationException("Cannot transfer to the same account")
            if (d.toAmount != null && d.toAmount <= 0L) throw TxnValidationException("Received amount must be positive")
        } else if (d.lines.isNotEmpty()) {
            val sum = d.lines.sumOf { it.amount }
            if (sum != d.amount) throw TxnValidationException("Split lines add up to $sum, not ${d.amount}")
            if (d.type != TxnType.ADJUSTMENT && d.lines.any { it.amount <= 0 }) throw TxnValidationException("Each split line must be positive")
        }
    }
}

@kotlinx.serialization.Serializable
private data class AuditSnapshot(
    val type: String, val accountId: String, val toAccountId: String?, val amount: Long, val toAmount: Long?,
    val date: Long, val title: String, val note: String?, val status: String,
) {
    companion object {
        fun of(t: TxnEntity) = AuditSnapshot(t.type.name, t.accountId, t.toAccountId, t.amount, t.toAmount, t.date, t.title, t.note, t.status.name)
    }
}
