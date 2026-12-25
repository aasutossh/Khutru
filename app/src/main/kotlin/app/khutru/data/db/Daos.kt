package app.khutru.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/*
 * Sign convention used by every balance query:
 *   INCOME +amount, EXPENSE -amount, ADJUSTMENT +amount (ADJUSTMENT amount is signed),
 *   TRANSFER -amount on accountId and +COALESCE(toAmount, amount) on toAccountId.
 * Only POSTED, non-deleted rows count. DUE/SKIPPED never touch balances.
 */
private const val SIGNED_AMOUNT = """
    CASE t.type WHEN 'INCOME' THEN t.amount WHEN 'EXPENSE' THEN -t.amount
                WHEN 'ADJUSTMENT' THEN t.amount WHEN 'TRANSFER' THEN -t.amount ELSE 0 END"""

data class AccountBalance(val accountId: String, val balance: Long, val clearedBalance: Long)

/** Marks the hidden accounts that hold money owed to me (one per currency). */
const val OWED_INSTITUTION = "khutru:owed"

/** What one person owes me in one currency: shares paid for them less what they paid back. */
data class OwedRow(val personId: String?, val payeeId: String?, val currency: String, val balance: Long, val lastDate: Long, val n: Int)

@Dao
interface AccountDao {
    /** Every account people see: the hidden "Owed to me" accounts (see OwedRepository) are left out. */
    @Query("SELECT * FROM account WHERE deleted = 0 AND (institution IS NULL OR institution != '$OWED_INSTITUTION') ORDER BY archived, sort, name")
    fun observeAll(): Flow<List<AccountEntity>>

    /** My accounts held for person [from] are held for [to] (null: nobody) instead. */
    @Query("UPDATE account SET holderPersonId = :to, updatedAt = :at, updatedBy = :me, dirty = 1 WHERE holderPersonId = :from AND ownerId = :me")
    suspend fun moveHolder(from: String, to: String?, me: String, at: Long)

    /** The hidden account that holds what people owe me in [currency], if made yet. */
    // Owner too: only my own account marked as owed counts, never one another user synced (sign-in moves my rows to my id).
    @Query("SELECT * FROM account WHERE deleted = 0 AND institution = '$OWED_INSTITUTION' AND ownerId = :ownerId AND currency = :currency LIMIT 1")
    suspend fun owedAccount(currency: String, ownerId: String): AccountEntity?

    @Query("SELECT * FROM account WHERE id = :id")
    suspend fun get(id: String): AccountEntity?

    @Upsert suspend fun upsert(account: AccountEntity)

    // One pass over entries per side (grouped), not one per account: stays fast with years of history.
    @Query(
        """
        SELECT a.id AS accountId,
          a.openingBalance + COALESCE(o.total, 0) + COALESCE(i.total, 0) AS balance,
          a.openingBalance + COALESCE(o.cleared, 0) + COALESCE(i.cleared, 0) AS clearedBalance
        FROM account a
        LEFT JOIN (SELECT t.accountId AS id, SUM($SIGNED_AMOUNT) AS total,
                          SUM(CASE WHEN t.cleared = 1 THEN $SIGNED_AMOUNT ELSE 0 END) AS cleared
                   FROM txn t WHERE t.status = 'POSTED' AND t.deleted = 0 GROUP BY t.accountId) o ON o.id = a.id
        LEFT JOIN (SELECT t.toAccountId AS id, SUM(COALESCE(t.toAmount, t.amount)) AS total,
                          SUM(CASE WHEN t.cleared = 1 THEN COALESCE(t.toAmount, t.amount) ELSE 0 END) AS cleared
                   FROM txn t WHERE t.type = 'TRANSFER' AND t.status = 'POSTED' AND t.deleted = 0 GROUP BY t.toAccountId) i ON i.id = a.id
        WHERE a.deleted = 0
        """
    )
    fun observeBalances(): Flow<List<AccountBalance>>

    /** Each account's balance from entries dated before [before] (opening balance included); for windowed reports. */
    @Query(
        """
        SELECT a.id AS accountId, a.openingBalance + COALESCE(o.total, 0) + COALESCE(i.total, 0) AS balance, 0 AS clearedBalance
        FROM account a
        LEFT JOIN (SELECT t.accountId AS id, SUM($SIGNED_AMOUNT) AS total FROM txn t
                   WHERE t.status = 'POSTED' AND t.deleted = 0 AND t.date < :before GROUP BY t.accountId) o ON o.id = a.id
        LEFT JOIN (SELECT t.toAccountId AS id, SUM(COALESCE(t.toAmount, t.amount)) AS total FROM txn t
                   WHERE t.type = 'TRANSFER' AND t.status = 'POSTED' AND t.deleted = 0 AND t.date < :before GROUP BY t.toAccountId) i ON i.id = a.id
        WHERE a.deleted = 0
        """
    )
    fun observeBalancesBefore(before: Long): Flow<List<AccountBalance>>

    @Query(
        """
        SELECT a.openingBalance
          + COALESCE((SELECT SUM($SIGNED_AMOUNT) FROM txn t
                      WHERE t.accountId = a.id AND t.status = 'POSTED' AND t.deleted = 0 AND t.date <= :at), 0)
          + COALESCE((SELECT SUM(COALESCE(t.toAmount, t.amount)) FROM txn t
                      WHERE t.toAccountId = a.id AND t.type = 'TRANSFER' AND t.status = 'POSTED' AND t.deleted = 0 AND t.date <= :at), 0)
        FROM account a WHERE a.id = :accountId
        """
    )
    suspend fun balanceAt(accountId: String, at: Long): Long

    @Query("SELECT * FROM account WHERE dirty = 1") suspend fun dirty(): List<AccountEntity>
}

@Dao
interface AccountShareDao {
    @Query("SELECT * FROM account_share WHERE accountId = :accountId AND deleted = 0")
    fun observeForAccount(accountId: String): Flow<List<AccountShareEntity>>
    @Query("SELECT * FROM account_share WHERE deleted = 0") fun observeAll(): Flow<List<AccountShareEntity>>
    @Upsert suspend fun upsert(share: AccountShareEntity)
    @Query("SELECT * FROM account_share WHERE dirty = 1") suspend fun dirty(): List<AccountShareEntity>
}

@Dao
interface CategoryDao {
    @Query("SELECT * FROM category WHERE deleted = 0 ORDER BY type, sort, name")
    fun observeAll(): Flow<List<CategoryEntity>>
    @Query("SELECT * FROM category WHERE deleted = 0") suspend fun all(): List<CategoryEntity>
    @Query("SELECT COUNT(*) FROM category WHERE deleted = 0") suspend fun count(): Int
    @Upsert suspend fun upsert(category: CategoryEntity)
    @Upsert suspend fun upsertAll(categories: List<CategoryEntity>)
    @Query("SELECT * FROM category WHERE dirty = 1") suspend fun dirty(): List<CategoryEntity>
    @Query("SELECT categoryId AS id, COUNT(*) AS n FROM txn_line WHERE deleted = 0 AND categoryId IS NOT NULL GROUP BY categoryId")
    fun observeUsage(): Flow<List<CategoryUsage>>
    @Query("UPDATE txn_line SET categoryId = :to, updatedAt = :at, dirty = 1 WHERE categoryId = :from AND deleted = 0")
    suspend fun reassignLines(from: String, to: String, at: Long)
    @Query("UPDATE category SET parentId = :to, updatedAt = :at, dirty = 1 WHERE parentId = :from AND deleted = 0")
    suspend fun reparent(from: String, to: String, at: Long)
}

data class CategoryUsage(val id: String, val n: Int)

@Dao
interface PayeeDao {
    @Query("SELECT * FROM payee WHERE deleted = 0 ORDER BY name") fun observeAll(): Flow<List<PayeeEntity>>
    @Query("SELECT * FROM payee WHERE deleted = 0 AND name LIKE :prefix || '%' ORDER BY name LIMIT 20")
    suspend fun search(prefix: String): List<PayeeEntity>
    @Upsert suspend fun upsert(payee: PayeeEntity)
    @Query("SELECT * FROM payee WHERE deleted = 0 AND name = :name COLLATE NOCASE LIMIT 1") suspend fun byName(name: String): PayeeEntity?
}

@Dao
interface PersonDao {
    @Query("SELECT * FROM person WHERE deleted = 0 ORDER BY sortOrder, name COLLATE NOCASE") fun observeAll(): Flow<List<PersonEntity>>
    @Query("SELECT * FROM person WHERE id = :id") suspend fun get(id: String): PersonEntity?
    @Query("SELECT * FROM person WHERE deleted = 0 AND userId = :userId LIMIT 1") suspend fun forUser(userId: String): PersonEntity?
    /** Posted or due expenses in [categoryIds] (by any split line), optionally only those without a person. */
    @Query("SELECT DISTINCT t.id FROM txn t JOIN txn_line l ON l.txnId = t.id AND l.deleted = 0 WHERE t.deleted = 0 AND t.type = 'EXPENSE' " +
        "AND l.categoryId IN (:categoryIds) AND (:onlyUnset = 0 OR t.spentBy IS NULL)")
    suspend fun expensesIn(categoryIds: List<String>, onlyUnset: Boolean): List<String>
    @Query("SELECT id FROM txn WHERE deleted = 0 AND spentBy = :personId") suspend fun txnsOf(personId: String): List<String>
    @Query("UPDATE category SET defaultSpentBy = :personId, updatedAt = :at, updatedBy = :by, dirty = 1 WHERE id IN (:categoryIds)")
    suspend fun setCategoryDefault(categoryIds: List<String>, personId: String?, at: Long, by: String)
    @Query("UPDATE category SET defaultSpentBy = NULL, updatedAt = :at, updatedBy = :by, dirty = 1 WHERE defaultSpentBy = :personId")
    suspend fun clearCategoryDefaults(personId: String, at: Long, by: String)
    @Query("UPDATE category SET defaultSpentBy = :intoId, updatedAt = :at, updatedBy = :by, dirty = 1 WHERE defaultSpentBy = :fromId")
    suspend fun clearCategoryDefaultsInto(fromId: String, intoId: String, at: Long, by: String)
    @Upsert suspend fun upsert(p: PersonEntity)
}

@Dao
interface TagDao {
    @Query("SELECT * FROM tag WHERE deleted = 0 ORDER BY name") fun observeAll(): Flow<List<TagEntity>>
    @Upsert suspend fun upsert(tag: TagEntity)
    @Query("SELECT tagId FROM txn_tag WHERE txnId = :txnId AND deleted = 0") suspend fun tagIdsFor(txnId: String): List<String>
    /** Entries carrying any of [tagIds] (Activity's tag filter). */
    @Query("SELECT DISTINCT txnId FROM txn_tag WHERE deleted = 0 AND tagId IN (:tagIds)") fun observeTxnIdsWith(tagIds: List<String>): Flow<List<String>>
    @Query("SELECT * FROM tag WHERE id = :id") suspend fun get(id: String): TagEntity?
    @Query("UPDATE txn_tag SET deleted = 1, dirty = 1, updatedAt = :now WHERE tagId = :tagId AND deleted = 0")
    suspend fun unlinkAll(tagId: String, now: Long)

    /** Each tag with its posted entries' totals (all time), most recently used first. */
    @Query(
        """SELECT g.id AS tagId, g.name AS name, COUNT(t.id) AS count,
                  COALESCE(SUM(CASE WHEN t.type = 'EXPENSE' THEN t.amount ELSE 0 END), 0) AS spent,
                  COALESCE(SUM(CASE WHEN t.type = 'INCOME' THEN t.amount ELSE 0 END), 0) AS received,
                  MIN(t.date) AS firstDate, MAX(t.date) AS lastDate
           FROM tag g
           LEFT JOIN txn_tag x ON x.tagId = g.id AND x.deleted = 0
           LEFT JOIN txn t ON t.id = x.txnId AND t.deleted = 0 AND t.status = 'POSTED'
           WHERE g.deleted = 0 GROUP BY g.id ORDER BY COALESCE(MAX(t.date), g.createdAt) DESC"""
    )
    fun observeSummaries(): Flow<List<TagSummary>>

    /** Tag totals for entries dated in [from]..[to] (Reports). */
    @Query(
        """SELECT g.id AS tagId, g.name AS name, COUNT(t.id) AS count,
                  COALESCE(SUM(CASE WHEN t.type = 'EXPENSE' THEN t.amount ELSE 0 END), 0) AS spent,
                  COALESCE(SUM(CASE WHEN t.type = 'INCOME' THEN t.amount ELSE 0 END), 0) AS received,
                  MIN(t.date) AS firstDate, MAX(t.date) AS lastDate
           FROM tag g JOIN txn_tag x ON x.tagId = g.id AND x.deleted = 0
           JOIN txn t ON t.id = x.txnId AND t.deleted = 0 AND t.status = 'POSTED' AND t.date BETWEEN :from AND :to
           WHERE g.deleted = 0 GROUP BY g.id ORDER BY spent DESC"""
    )
    fun observeTotalsIn(from: Long, to: Long): Flow<List<TagSummary>>

    /** Entries carrying [tagId], newest first. */
    @Transaction
    @Query(
        """SELECT t.* FROM txn t JOIN txn_tag x ON x.txnId = t.id AND x.deleted = 0 AND x.tagId = :tagId
           WHERE t.deleted = 0 AND t.status = 'POSTED' ORDER BY t.date DESC, t.createdAt DESC"""
    )
    fun observeEntries(tagId: String): Flow<List<TxnWithLines>>
}

data class KeyAmount(val groupId: String?, val amount: Long)

data class TagSummary(val tagId: String, val name: String, val count: Int, val spent: Long, val received: Long,
    val firstDate: Long?, val lastDate: Long?)

data class TxnWithLines(
    @androidx.room.Embedded val txn: TxnEntity,
    @androidx.room.Relation(parentColumn = "id", entityColumn = "txnId")
    val lines: List<TxnLineEntity>,
)

@Dao
interface TxnDao {
    @Transaction
    @Query(
        """SELECT * FROM txn WHERE deleted = 0 AND status = 'POSTED'
           AND (:accountId IS NULL OR accountId = :accountId OR toAccountId = :accountId)
           AND date BETWEEN :from AND :to ORDER BY date DESC, createdAt DESC"""
    )
    fun observeRange(accountId: String?, from: Long, to: Long): Flow<List<TxnWithLines>>

    /**
     * Activity's filtered list, newest [limit] first: entries between [from] and [to] of a type in [types], on or into
     * an account in [accs], with a line in [cats], a tag in [tags], and an amount within [min]..[max] (each skipped when
     * its any- flag is set or the bound is null). The rest of Activity's filters run on the result.
     */
    @Transaction
    @Query(
        """SELECT * FROM txn t WHERE t.deleted = 0 AND t.status = 'POSTED' AND t.date BETWEEN :from AND :to
           AND (:anyType OR t.type IN (:types))
           AND (:anyAcc OR t.accountId IN (:accs) OR t.toAccountId IN (:accs))
           AND (:anyCat OR EXISTS (SELECT 1 FROM txn_line l WHERE l.txnId = t.id AND l.deleted = 0 AND l.categoryId IN (:cats)))
           AND (:anyTag OR EXISTS (SELECT 1 FROM txn_tag x WHERE x.txnId = t.id AND x.deleted = 0 AND x.tagId IN (:tags)))
           AND (:min IS NULL OR t.amount >= :min) AND (:max IS NULL OR t.amount <= :max)
           ORDER BY t.date DESC, t.createdAt DESC LIMIT :limit"""
    )
    fun observeFiltered(from: Long, to: Long, anyType: Boolean, types: List<String>, anyAcc: Boolean, accs: List<String>,
                        anyCat: Boolean, cats: List<String>, anyTag: Boolean, tags: List<String>, min: Long?, max: Long?,
                        limit: Int): Flow<List<TxnWithLines>>

    @Transaction
    @Query("SELECT * FROM txn WHERE deleted = 0 AND status = 'POSTED' ORDER BY date")
    fun observePosted(): Flow<List<TxnWithLines>>

    /** Entries whose title, note, category, account or person contains [like] (a LIKE pattern), newest first. */
    @Transaction
    @Query(
        """SELECT * FROM txn t WHERE t.deleted = 0 AND t.status = 'POSTED' AND (
             t.title LIKE :like OR t.note LIKE :like
             OR EXISTS (SELECT 1 FROM txn_line l JOIN category c ON c.id = l.categoryId WHERE l.txnId = t.id AND l.deleted = 0 AND c.name LIKE :like)
             OR EXISTS (SELECT 1 FROM account a WHERE a.id = t.accountId AND a.name LIKE :like)
             OR EXISTS (SELECT 1 FROM person p WHERE p.id = t.spentBy AND p.name LIKE :like)
             OR EXISTS (SELECT 1 FROM txn_tag x JOIN tag g ON g.id = x.tagId WHERE x.txnId = t.id AND x.deleted = 0 AND g.deleted = 0 AND g.name LIKE :like))
           ORDER BY t.date DESC, t.createdAt DESC LIMIT :limit"""
    )
    fun observeSearch(like: String, limit: Int): Flow<List<TxnWithLines>>

    @Query("SELECT MIN(date) FROM txn WHERE deleted = 0 AND status = 'POSTED'")
    fun firstDate(): Flow<Long?>

    /** Entries added (on any day's date) since [since]: the daily reminder stays quiet once something was added today. */
    @Query("SELECT EXISTS(SELECT 1 FROM txn WHERE deleted = 0 AND createdAt >= :since)")
    suspend fun addedSince(since: Long): Boolean

    @Query("SELECT COUNT(*) FROM txn WHERE deleted = 0 AND status = 'POSTED' AND (accountId = :accountId OR toAccountId = :accountId) AND date < :before")
    fun countBefore(accountId: String, before: Long): Flow<Int>

    /** Spending per category line between [from] and [to] on accounts in [currency] (Home's summary). */
    @Query("""SELECT l.categoryId AS groupId, SUM(l.amount) AS amount FROM txn t
        JOIN txn_line l ON l.txnId = t.id AND l.deleted = 0 JOIN account a ON a.id = t.accountId
        WHERE t.deleted = 0 AND t.status = 'POSTED' AND t.type = 'EXPENSE' AND t.date BETWEEN :from AND :to AND a.currency = :currency AND a.excludeFromReports = 0
        GROUP BY l.categoryId""")
    fun observeSpendByCategory(from: Long, to: Long, currency: String): Flow<List<KeyAmount>>

    /** As [observeSpendByCategory], for entries of [type] (EXPENSE or INCOME); Home's summary card with its options. */
    @Query("""SELECT l.categoryId AS groupId, SUM(l.amount) AS amount FROM txn t
        JOIN txn_line l ON l.txnId = t.id AND l.deleted = 0 JOIN account a ON a.id = t.accountId
        WHERE t.deleted = 0 AND t.status = 'POSTED' AND t.type = :type AND t.date BETWEEN :from AND :to AND a.currency = :currency AND a.excludeFromReports = 0
        GROUP BY l.categoryId""")
    fun observeByCategory(from: Long, to: Long, currency: String, type: String): Flow<List<KeyAmount>>

    /** Spending per person ("spent by") between [from] and [to] on accounts in [currency]. */
    @Query("""SELECT t.spentBy AS groupId, SUM(t.amount) AS amount FROM txn t JOIN account a ON a.id = t.accountId
        WHERE t.deleted = 0 AND t.status = 'POSTED' AND t.type = 'EXPENSE' AND t.date BETWEEN :from AND :to AND a.currency = :currency AND a.excludeFromReports = 0
        GROUP BY t.spentBy""")
    fun observeSpendByPerson(from: Long, to: Long, currency: String): Flow<List<KeyAmount>>

    /** The newest [limit] posted entries since [from], with their lines (Home's "Recent"). */
    @Transaction
    @Query("SELECT * FROM txn WHERE deleted = 0 AND status = 'POSTED' AND date >= :from ORDER BY date DESC, createdAt DESC LIMIT :limit")
    fun observeLatest(from: Long, limit: Int): Flow<List<TxnWithLines>>

    @Transaction
    @Query("SELECT * FROM txn WHERE deleted = 0 AND status = 'POSTED' AND date >= :from ORDER BY date")
    fun observePostedFrom(from: Long): Flow<List<TxnWithLines>>

    @Transaction
    @Query("SELECT * FROM txn WHERE deleted = 0 AND status = 'DUE' ORDER BY date")
    fun observeDue(): Flow<List<TxnWithLines>>

    @Transaction
    @Query("SELECT * FROM txn WHERE id = :id") suspend fun get(id: String): TxnWithLines?
    @Transaction
    @Query("SELECT * FROM txn WHERE sourceRef = :ref AND deleted = 0 LIMIT 1") suspend fun bySourceRef(ref: String): TxnWithLines?
    /** Every live entry saved with [ref] (the shares of one bill paid for others). */
    @Query("SELECT * FROM txn WHERE sourceRef = :ref AND deleted = 0 ORDER BY createdAt") suspend fun allBySourceRef(ref: String): List<TxnEntity>

    /** Per person and currency: shares paid for them (into the owed account) less paybacks (out of it). */
    @Query("""SELECT t.spentBy AS personId, t.payeeId AS payeeId, a.currency AS currency,
        SUM(CASE WHEN t.toAccountId = a.id THEN t.amount ELSE -t.amount END) AS balance, MAX(t.date) AS lastDate, COUNT(*) AS n
        FROM account a JOIN txn t ON t.toAccountId = a.id OR t.accountId = a.id
        WHERE a.institution = '$OWED_INSTITUTION' AND a.ownerId = :ownerId AND a.deleted = 0 AND t.deleted = 0 AND t.status = 'POSTED' AND t.type = 'TRANSFER'
        GROUP BY t.spentBy, t.payeeId, a.currency""")
    fun observeOwed(ownerId: String): Flow<List<OwedRow>>

    /** One person's shares and paybacks, newest first. */
    @Query("""SELECT t.* FROM account a JOIN txn t ON t.toAccountId = a.id OR t.accountId = a.id
        WHERE a.institution = '$OWED_INSTITUTION' AND a.ownerId = :ownerId AND a.deleted = 0 AND a.currency = :currency AND t.deleted = 0 AND t.type = 'TRANSFER'
          AND ((:personId IS NOT NULL AND t.spentBy = :personId) OR (:payeeId IS NOT NULL AND t.payeeId = :payeeId))
        ORDER BY t.date DESC""")
    fun observeOwedEntries(personId: String?, payeeId: String?, currency: String, ownerId: String): Flow<List<TxnEntity>>

    /** Every share and payback in my own owed accounts, oldest first (to see which bills are paid back). */
    @Query("""SELECT t.* FROM account a JOIN txn t ON t.toAccountId = a.id OR t.accountId = a.id
        WHERE a.institution = '$OWED_INSTITUTION' AND a.ownerId = :ownerId AND a.deleted = 0 AND t.deleted = 0 AND t.status = 'POSTED' AND t.type = 'TRANSFER'
        ORDER BY t.date, t.createdAt""")
    fun observeOwedBook(ownerId: String): Flow<List<TxnEntity>>

    /** Ids of my own owed accounts (Home adds their balances to net worth). */
    @Query("SELECT id FROM account WHERE deleted = 0 AND institution = '$OWED_INSTITUTION' AND ownerId = :ownerId")
    fun observeOwedAccountIds(ownerId: String): Flow<List<String>>

    @Upsert suspend fun upsertTxn(txn: TxnEntity)

    /** Marks every posted entry touching [accountId] up to [upTo] as cleared (agreed with the bank). */
    @Query("""UPDATE txn SET cleared = 1, dirty = 1, updatedAt = :now, updatedBy = :user
        WHERE deleted = 0 AND status = 'POSTED' AND cleared = 0 AND date <= :upTo AND (accountId = :accountId OR toAccountId = :accountId)""")
    suspend fun markCleared(accountId: String, upTo: Long, now: Long, user: String): Int

    /** Posted entries touching [accountId] in [from]..[to], oldest first. */
    @Query("""SELECT * FROM txn WHERE deleted = 0 AND status = 'POSTED' AND date BETWEEN :from AND :to
        AND (accountId = :accountId OR toAccountId = :accountId) ORDER BY date""")
    suspend fun postedFor(accountId: String, from: Long, to: Long): List<TxnEntity>
    @Upsert suspend fun upsertLines(lines: List<TxnLineEntity>)
    @Upsert suspend fun upsertTags(tags: List<TxnTagEntity>)

    @Query("UPDATE txn_line SET deleted = 1, dirty = 1, updatedAt = :now WHERE txnId = :txnId AND id NOT IN (:keep)")
    suspend fun softDeleteLinesExcept(txnId: String, keep: List<String>, now: Long)
    @Query("UPDATE txn_tag SET deleted = 1, dirty = 1, updatedAt = :now WHERE txnId = :txnId AND deleted = 0 AND tagId NOT IN (:keep)")
    suspend fun softDeleteTagsExcept(txnId: String, keep: List<String>, now: Long)

    /** Saves header + lines atomically; lines must sum to the header amount (checked by the repository). */
    @Transaction
    suspend fun save(txn: TxnEntity, lines: List<TxnLineEntity>, tags: List<TxnTagEntity>? = null) {
        upsertTxn(txn)
        softDeleteLinesExcept(txn.id, lines.map { it.id }, txn.updatedAt)
        upsertLines(lines)
        // null: tags not edited here (kept as they are); a list: exactly these tags.
        if (tags != null) {
            softDeleteTagsExcept(txn.id, tags.map { it.tagId }, txn.updatedAt)
            if (tags.isNotEmpty()) upsertTags(tags)
        }
    }

    @Query("UPDATE txn SET deleted = 1, dirty = 1, updatedAt = :now, updatedBy = :user WHERE id = :id")
    suspend fun softDelete(id: String, now: Long, user: String)

    @Query("UPDATE txn SET deleted = 0, dirty = 1, updatedAt = :now, updatedBy = :user WHERE id = :id")
    suspend fun restore(id: String, now: Long, user: String)

    @Query("SELECT * FROM txn WHERE deleted = 1 AND updatedAt > :since ORDER BY updatedAt DESC")
    fun observeTrash(since: Long): Flow<List<TxnEntity>>

    @Query("SELECT * FROM txn WHERE deleted = 0 AND status = 'POSTED' AND date >= :since ORDER BY date")
    fun observePostedSince(since: Long): Flow<List<TxnEntity>>

    @Query("SELECT * FROM txn WHERE deleted = 0 AND status = 'POSTED' AND loanId IS NOT NULL ORDER BY date")
    fun observeLoanTxns(): Flow<List<TxnEntity>>

    /** Entries [user] made from a source (an import): never a family member's entries in a shared account. */
    @Query("SELECT id FROM txn WHERE deleted = 0 AND sourceRef LIKE :prefix || '%' AND createdBy = :user")
    suspend fun idsBySourcePrefix(prefix: String, user: String): List<String>

    @Query("SELECT * FROM txn WHERE deleted = 0 AND sourceRef = :ref LIMIT 1")
    suspend fun findBySourceRef(ref: String): TxnEntity?

    /** Also a deleted entry: an import must not bring back what was deleted here. */
    @Query("SELECT * FROM txn WHERE sourceRef = :ref ORDER BY deleted LIMIT 1")
    suspend fun findAnyBySourceRef(ref: String): TxnEntity?

    /** Deleted entries from [prefix] give up their source id, so the same source can bring them in again. */
    @Query("UPDATE txn SET sourceRef = :mark || sourceRef, dirty = 1, updatedAt = :now, updatedBy = :user WHERE deleted = 1 AND sourceRef LIKE :prefix || '%' AND createdBy = :user")
    suspend fun releaseDeletedSourceRefs(prefix: String, mark: String, user: String, now: Long)

    @Query("SELECT * FROM txn WHERE deleted = 0 AND sourceRef LIKE :prefix || '%' AND date BETWEEN :from AND :to")
    suspend fun bySourcePrefixBetween(prefix: String, from: Long, to: Long): List<TxnEntity>

    @Query("SELECT * FROM txn WHERE deleted = 0 AND date BETWEEN :from AND :to")
    suspend fun inRange(from: Long, to: Long): List<TxnEntity>

    @Query("SELECT title, (SELECT categoryId FROM txn_line l WHERE l.txnId = t.id AND l.deleted = 0 LIMIT 1) AS categoryId FROM txn t WHERE deleted = 0 AND type IN ('EXPENSE','INCOME') AND title != '' ORDER BY date DESC LIMIT 2000")
    suspend fun titleHistory(): List<TitleCategory>

    @Query("SELECT * FROM txn WHERE dirty = 1") suspend fun dirtyTxns(): List<TxnEntity>
    @Query("SELECT * FROM txn_line WHERE dirty = 1") suspend fun dirtyLines(): List<TxnLineEntity>
}

data class TitleCategory(val title: String, val categoryId: String?)

/** One posted expense line, for budgets and reports. */
data class LineSpend(val date: Long, val categoryId: String?, val amount: Long)

@Dao
interface BudgetDao {
    @Query(
        """SELECT t.date AS date, l.categoryId AS categoryId, l.amount AS amount
           FROM txn_line l JOIN txn t ON t.id = l.txnId JOIN account a ON a.id = t.accountId
           WHERE t.deleted = 0 AND l.deleted = 0 AND t.status = 'POSTED' AND t.type = 'EXPENSE'
             AND a.currency = :currency AND a.excludeFromReports = 0 AND t.date BETWEEN :from AND :to"""
    )
    fun observeSpends(currency: String, from: Long, to: Long): Flow<List<LineSpend>>
    @Query("SELECT * FROM budget WHERE id = :id") suspend fun get(id: String): BudgetEntity?
    @Query("SELECT * FROM budget WHERE deleted = 0 AND archived = 0") fun observeAll(): Flow<List<BudgetEntity>>
    @Query("SELECT * FROM budget_limit WHERE budgetId = :budgetId AND deleted = 0") suspend fun limits(budgetId: String): List<BudgetLimitEntity>
    @Upsert suspend fun upsert(budget: BudgetEntity)
    @Upsert suspend fun upsertLimits(limits: List<BudgetLimitEntity>)
}

@Dao
interface RecurringDao {
    @Query("SELECT * FROM recurring_rule WHERE deleted = 0 ORDER BY name") fun observeAll(): Flow<List<RecurringRuleEntity>>
    @Query("SELECT * FROM recurring_rule WHERE deleted = 0 AND active = 1") suspend fun active(): List<RecurringRuleEntity>
    @Query("SELECT * FROM recurring_rule WHERE id = :id") suspend fun get(id: String): RecurringRuleEntity?
    /** Every entry linked to a rule (any status, not deleted). */
    @Query("SELECT * FROM txn WHERE deleted = 0 AND recurringId = :ruleId ORDER BY date")
    fun observeEntries(ruleId: String): Flow<List<TxnEntity>>
    @Query("SELECT * FROM txn WHERE deleted = 0 AND recurringId IS NOT NULL")
    fun observeAllLinked(): Flow<List<TxnEntity>>
    @Query("SELECT * FROM txn WHERE deleted = 0 AND recurringId = :ruleId AND occurrence = :occurrence LIMIT 1")
    suspend fun entryFor(ruleId: String, occurrence: Long): TxnEntity?
    /** Posted entries of [type] with no rule, in a date window: candidates for "this was an earlier payment". */
    @Query("SELECT * FROM txn WHERE deleted = 0 AND status = 'POSTED' AND recurringId IS NULL AND type = :type AND date BETWEEN :from AND :to")
    suspend fun unlinkedBetween(type: String, from: Long, to: Long): List<TxnWithLines>
    @Upsert suspend fun upsert(rule: RecurringRuleEntity)
}

@Dao
interface TemplateDao {
    @Query("SELECT * FROM template WHERE deleted = 0 ORDER BY sort, name") fun observeAll(): Flow<List<TemplateEntity>>
    @Upsert suspend fun upsert(template: TemplateEntity)
    @Query("SELECT * FROM template WHERE id = :id") suspend fun get(id: String): TemplateEntity?
}

@Dao
interface RuleDao {
    @Query("SELECT * FROM rule WHERE deleted = 0 ORDER BY priority") fun observeAll(): Flow<List<RuleEntity>>
    @Query("SELECT * FROM rule WHERE deleted = 0 AND enabled = 1 ORDER BY priority") suspend fun enabled(): List<RuleEntity>
    @Upsert suspend fun upsert(rule: RuleEntity)
    @Query("SELECT * FROM rule WHERE id = :id") suspend fun get(id: String): RuleEntity?
    @Query("SELECT MAX(priority) FROM rule WHERE deleted = 0") suspend fun maxPriority(): Int?
}

@Dao
interface LoanDao {
    @Query("SELECT * FROM loan WHERE deleted = 0 ORDER BY closed, startDate DESC") fun observeAll(): Flow<List<LoanEntity>>
    @Query("SELECT * FROM loan WHERE id = :id") suspend fun get(id: String): LoanEntity?
    @Upsert suspend fun upsert(loan: LoanEntity)
}

@Dao
interface GoalDao {
    @Query("SELECT * FROM goal WHERE deleted = 0 ORDER BY archived, COALESCE(targetDate, 9223372036854775807), createdAt")
    fun observeAll(): Flow<List<GoalEntity>>
    @Query("SELECT * FROM goal WHERE id = :id") suspend fun get(id: String): GoalEntity?
    @Query("SELECT COUNT(*) FROM goal WHERE deleted = 0 AND archived = 0") fun observeCount(): Flow<Int>
    @Upsert suspend fun upsert(goal: GoalEntity)
}

@Dao
interface FxRateDao {
    @Query("SELECT * FROM fx_rate WHERE deleted = 0 AND fromCcy = :from AND toCcy = :to AND date <= :at ORDER BY date DESC LIMIT 1")
    suspend fun latestOnOrBefore(from: String, to: String, at: Long): FxRateEntity?
    @Upsert suspend fun upsert(rate: FxRateEntity)
}

@Dao
interface InboxDao {
    @Query("SELECT * FROM inbox_item WHERE status = 'NEW' ORDER BY receivedAt DESC") fun observeNew(): Flow<List<InboxItemEntity>>
    @Query("SELECT * FROM inbox_item WHERE receivedAt >= :since") suspend fun since(since: Long): List<InboxItemEntity>
    @Upsert suspend fun upsert(item: InboxItemEntity)
    @Query("SELECT * FROM inbox_item WHERE id = :id") suspend fun get(id: String): InboxItemEntity?
    @Query("SELECT COUNT(*) FROM inbox_item WHERE status = 'NEW'") suspend fun countNew(): Int
    /** Every captured message, newest first (for search and balance checks). */
    @Query("SELECT * FROM inbox_item ORDER BY receivedAt DESC") fun observeAll(): Flow<List<InboxItemEntity>>
    @Query("UPDATE inbox_item SET status = :status, txnId = :txnId WHERE id = :id")
    suspend fun setStatus(id: String, status: String, txnId: String? = null)
    /** The newest captured SMS (not wallet notifications), for teaching and re-reading formats. */
    @Query("SELECT * FROM inbox_item WHERE source = 'SMS' ORDER BY receivedAt DESC LIMIT :limit") suspend fun latestSms(limit: Int): List<InboxItemEntity>
    @Query("UPDATE inbox_item SET parsedJson = :json WHERE id = :id") suspend fun setParsed(id: String, json: String)
}

@Dao
interface AuditDao {
    @Query("SELECT * FROM audit_log WHERE entityId = :entityId ORDER BY at DESC") fun observeFor(entityId: String): Flow<List<AuditLogEntity>>
    @Upsert suspend fun insert(entry: AuditLogEntity)
}

@Dao
interface AttachmentDao {
    @Query("SELECT * FROM attachment WHERE txnId = :txnId AND deleted = 0") fun observeFor(txnId: String): Flow<List<AttachmentEntity>>
    /** Entries with a receipt photo (Activity's "Has a receipt" filter). */
    @Query("SELECT DISTINCT txnId FROM attachment WHERE deleted = 0") fun observeTxnIds(): Flow<List<String>>
    @Query("SELECT * FROM attachment WHERE deleted = 0 AND remotePath IS NULL") suspend fun pendingUpload(): List<AttachmentEntity>
    /** Removed receipts (here or on another phone), to delete their files and Storage objects. */
    @Query("SELECT * FROM attachment WHERE deleted = 1") suspend fun removed(): List<AttachmentEntity>
    @Upsert suspend fun upsert(attachment: AttachmentEntity)
}

/** Removes the sample household (ids start with "sample-"); soft deletes, so sync removes them too. */
@Dao
interface SampleDao {
    @Query("UPDATE txn SET deleted = 1, dirty = 1, updatedAt = :now WHERE deleted = 0 AND (sourceRef LIKE :ref || '%' OR accountId IN (:accounts) OR toAccountId IN (:accounts))")
    suspend fun removeTxns(ref: String, accounts: List<String>, now: Long)

    /** Stress-test rows (debug builds): bulk insert without syncing, and hard delete. */
    @Insert(onConflict = androidx.room.OnConflictStrategy.REPLACE) suspend fun insertTxns(rows: List<TxnEntity>)
    @Insert(onConflict = androidx.room.OnConflictStrategy.REPLACE) suspend fun insertLines(rows: List<TxnLineEntity>)
    @Query("DELETE FROM txn_line WHERE txnId IN (SELECT id FROM txn WHERE sourceRef LIKE 'stress:%')") suspend fun deleteStressLines()
    @Query("DELETE FROM txn WHERE sourceRef LIKE 'stress:%'") suspend fun deleteStressTxns()
    @Query("SELECT COUNT(*) FROM txn WHERE sourceRef LIKE 'stress:%'") suspend fun stressCount(): Int
    @Query("UPDATE account SET deleted = 1, dirty = 1, updatedAt = :now WHERE id IN (:ids)")
    suspend fun removeAccounts(ids: List<String>, now: Long)
    @Query("UPDATE loan SET deleted = 1, dirty = 1, updatedAt = :now WHERE id LIKE 'sample-%'") suspend fun removeLoans(now: Long)
    @Query("UPDATE recurring_rule SET deleted = 1, dirty = 1, updatedAt = :now WHERE id LIKE 'sample-%'") suspend fun removeRules(now: Long)
    @Query("UPDATE budget SET deleted = 1, dirty = 1, updatedAt = :now WHERE id LIKE 'sample-%'") suspend fun removeBudgets(now: Long)
    @Query("UPDATE person SET deleted = 1, dirty = 1, updatedAt = :now WHERE id LIKE 'sample-%'") suspend fun removePeople(now: Long)
}
