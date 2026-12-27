package app.khutru.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/*
 * Local schema. Every synced table carries the same audit/sync columns:
 *   createdAt/updatedAt (epoch ms), createdBy/updatedBy (user id or "local"),
 *   deleted (soft delete) and dirty (1 = not yet pushed to the server).
 * Money is always Long minor units (paisa). IDs are client-generated UUID strings.
 */

enum class AccountKind { NORMAL, CREDIT_CARD, LOAN }
enum class AccountSubtype { CASH, BANK, WALLET, COOPERATIVE, RETIREMENT_FUND, FIXED_DEPOSIT, OTHER }
/** BOTH: one category for money in and out (a relative, a side business), offered for income and for expenses. */
enum class CategoryType {
    EXPENSE, INCOME, BOTH;

    /** Whether this category can be picked where [kind] (EXPENSE or INCOME) categories are listed. */
    fun fits(kind: CategoryType): Boolean = this == BOTH || kind == BOTH || this == kind
}
enum class TxnType { EXPENSE, INCOME, TRANSFER, ADJUSTMENT }
enum class TxnStatus { POSTED, DUE, SKIPPED }
enum class TxnSource { MANUAL, SMS, NOTIFICATION, IMPORT, RECURRING }
enum class ShareRole { EDITOR, VIEWER }

@Entity(tableName = "account", indices = [Index("ownerId"), Index("institution")])
data class AccountEntity(
    @PrimaryKey val id: String,
    val ownerId: String,
    val name: String,
    val kind: AccountKind = AccountKind.NORMAL,
    val subtype: AccountSubtype = AccountSubtype.CASH,
    val icon: String? = null,
    val color: Int? = null,
    val currency: String = "NPR",
    val openingBalance: Long = 0,
    /** Counts toward net worth but not "available to spend" (share capital, FD, SSF, CIT...). */
    val locked: Boolean = false,
    val archived: Boolean = false,
    val excludeFromReports: Boolean = false,
    val sort: Int = 0,
    val institution: String? = null,
    /** Last digits of the account number, used to match SMS alerts. */
    val accountHint: String? = null,
    val notes: String? = null,
    val creditLimit: Long? = null,
    val statementDay: Int? = null,
    val dueDay: Int? = null,
    val interestRateBp: Int? = null,
    val maturityDate: Long? = null,
    val createdAt: Long, val updatedAt: Long,
    val createdBy: String, val updatedBy: String,
    val deleted: Boolean = false, val dirty: Boolean = true,
    /** Last reconciliation with the bank: when (epoch ms, the "as of" date) and the balance agreed. */
    val reconciledAt: Long? = null,
    val reconciledBalance: Long? = null,
    /**
     * Whose money it is ([PersonEntity]); null: the owner's. On each phone the accounts of that phone's person come
     * first, are picked for new entries and make up its totals.
     */
    val holderPersonId: String? = null,
)

@Entity(tableName = "account_share", primaryKeys = ["accountId", "userId"], indices = [Index("userId")])
data class AccountShareEntity(
    val accountId: String,
    val userId: String,
    val role: ShareRole,
    val createdAt: Long, val updatedAt: Long,
    val createdBy: String, val updatedBy: String,
    val deleted: Boolean = false, val dirty: Boolean = true,
)

@Entity(tableName = "category", indices = [Index("parentId"), Index("ownerId")])
data class CategoryEntity(
    @PrimaryKey val id: String,
    val ownerId: String,
    /** Null for top-level; subcategories are exactly one level deep. */
    val parentId: String? = null,
    val name: String,
    val type: CategoryType,
    val icon: String? = null,
    val color: Int? = null,
    val sort: Int = 0,
    val archived: Boolean = false,
    val createdAt: Long, val updatedAt: Long,
    val createdBy: String, val updatedBy: String,
    val deleted: Boolean = false, val dirty: Boolean = true,
    /** Person new expenses in this category are "spent by" unless changed. */
    val defaultSpentBy: String? = null,
)

/** Someone who spends from the family's money (Me, spouse, parents…); needs no app or account. */
@Entity(tableName = "person", indices = [Index("name")])
data class PersonEntity(
    @PrimaryKey val id: String,
    val ownerId: String,
    val name: String,
    val sortOrder: Int = 0,
    /** The family member (sync user id) this person is, once they have joined; null until linked. */
    val userId: String? = null,
    val createdAt: Long, val updatedAt: Long,
    val createdBy: String, val updatedBy: String,
    val deleted: Boolean = false, val dirty: Boolean = true,
)

@Entity(tableName = "payee", indices = [Index("name")])
data class PayeeEntity(
    @PrimaryKey val id: String,
    val ownerId: String,
    val name: String,
    val defaultCategoryId: String? = null,
    val createdAt: Long, val updatedAt: Long,
    val createdBy: String, val updatedBy: String,
    val deleted: Boolean = false, val dirty: Boolean = true,
)

@Entity(
    tableName = "txn",
    indices = [Index("accountId", "date"), Index("toAccountId"), Index("date"), Index("status"),
        Index("recurringId"), Index("loanId"), Index("sourceRef"), Index("spentBy")],
)
data class TxnEntity(
    @PrimaryKey val id: String,
    val type: TxnType,
    val accountId: String,
    /** Destination account for TRANSFER. */
    val toAccountId: String? = null,
    /** Header amount, always positive; direction comes from [type]. */
    val amount: Long,
    /** Amount arriving in [toAccountId] when currencies differ. */
    val toAmount: Long? = null,
    /** Epoch ms (AD). Displayed in BS or AD per settings. */
    val date: Long,
    val title: String = "",
    val payeeId: String? = null,
    val note: String? = null,
    val status: TxnStatus = TxnStatus.POSTED,
    val cleared: Boolean = false,
    val recurringId: String? = null,
    val loanId: String? = null,
    val source: TxnSource = TxnSource.MANUAL,
    val sourceRef: String? = null,
    /** Rate to the home currency on [date]; null = not yet known (flagged in reports). */
    val fxRateToHome: String? = null,
    /** Person who spent the money (optional, see [PersonEntity]). */
    val spentBy: String? = null,
    /** With [recurringId]: the scheduled payment (epoch day) this entry pays, e.g. 1 Poush rent paid on 28 Mangsir. */
    val occurrence: Long? = null,
    val createdAt: Long, val updatedAt: Long,
    val createdBy: String, val updatedBy: String,
    val deleted: Boolean = false, val dirty: Boolean = true,
)

/** Split lines. A non-split transaction has exactly one line; lines always sum to the header amount. */
@Entity(tableName = "txn_line", indices = [Index("txnId"), Index("categoryId")])
data class TxnLineEntity(
    @PrimaryKey val id: String,
    val txnId: String,
    val categoryId: String?,
    val amount: Long,
    val note: String? = null,
    /** For loan payments: PRINCIPAL / INTEREST; null otherwise. */
    val role: String? = null,
    val sort: Int = 0,
    val createdAt: Long, val updatedAt: Long,
    val createdBy: String, val updatedBy: String,
    val deleted: Boolean = false, val dirty: Boolean = true,
)

@Entity(tableName = "tag", indices = [Index(value = ["ownerId", "name"])])
data class TagEntity(
    @PrimaryKey val id: String,
    val ownerId: String,
    val name: String,
    val color: Int? = null,
    val createdAt: Long, val updatedAt: Long,
    val createdBy: String, val updatedBy: String,
    val deleted: Boolean = false, val dirty: Boolean = true,
)

@Entity(tableName = "txn_tag", primaryKeys = ["txnId", "tagId"], indices = [Index("tagId")])
data class TxnTagEntity(
    val txnId: String,
    val tagId: String,
    val createdAt: Long, val updatedAt: Long,
    val createdBy: String, val updatedBy: String,
    val deleted: Boolean = false, val dirty: Boolean = true,
)

@Entity(tableName = "attachment", indices = [Index("txnId")])
data class AttachmentEntity(
    @PrimaryKey val id: String,
    val txnId: String,
    val localPath: String?,
    val remotePath: String?,
    val bytes: Long,
    val width: Int,
    val height: Int,
    val createdAt: Long, val updatedAt: Long,
    val createdBy: String, val updatedBy: String,
    val deleted: Boolean = false, val dirty: Boolean = true,
)

@Entity(tableName = "budget", indices = [Index("ownerId")])
data class BudgetEntity(
    @PrimaryKey val id: String,
    val ownerId: String,
    val name: String,
    /** MONTH | FISCAL_YEAR | CUSTOM | EVENT | YEARLY_BS (festival) */
    val period: String,
    val calendar: String = "BS",
    val start: Long? = null,
    val end: Long? = null,
    val amount: Long,
    val rollover: Boolean = false,
    /** JSON arrays of ids; empty = all. */
    val accountIds: String = "[]",
    val categoryIds: String = "[]",
    val tagIds: String = "[]",
    val archived: Boolean = false,
    val createdAt: Long, val updatedAt: Long,
    val createdBy: String, val updatedBy: String,
    val deleted: Boolean = false, val dirty: Boolean = true,
)

@Entity(tableName = "budget_limit", primaryKeys = ["budgetId", "categoryId"])
data class BudgetLimitEntity(
    val budgetId: String,
    val categoryId: String,
    val amount: Long,
    val createdAt: Long, val updatedAt: Long,
    val createdBy: String, val updatedBy: String,
    val deleted: Boolean = false, val dirty: Boolean = true,
)

/** Produces DUE transactions; never auto-posts. [templateJson] holds header + lines. */
@Entity(tableName = "recurring_rule")
data class RecurringRuleEntity(
    @PrimaryKey val id: String,
    val ownerId: String,
    val name: String,
    val templateJson: String,
    val freq: String,
    val interval: Int = 1,
    val anchorDate: Long,
    val calendar: String = "AD",
    val endDate: Long? = null,
    val remindDaysBefore: Int = 0,
    /** Last date up to which DUE items were generated. */
    val generatedThrough: Long? = null,
    val active: Boolean = true,
    val createdAt: Long, val updatedAt: Long,
    val createdBy: String, val updatedBy: String,
    val deleted: Boolean = false, val dirty: Boolean = true,
)

@Entity(tableName = "template")
data class TemplateEntity(
    @PrimaryKey val id: String,
    val ownerId: String,
    val name: String,
    val templateJson: String,
    val sort: Int = 0,
    val createdAt: Long, val updatedAt: Long,
    val createdBy: String, val updatedBy: String,
    val deleted: Boolean = false, val dirty: Boolean = true,
)

@Entity(tableName = "rule")
data class RuleEntity(
    @PrimaryKey val id: String,
    val ownerId: String,
    val name: String,
    val priority: Int,
    val enabled: Boolean = true,
    val conditionsJson: String,
    val actionsJson: String,
    val createdAt: Long, val updatedAt: Long,
    val createdBy: String, val updatedBy: String,
    val deleted: Boolean = false, val dirty: Boolean = true,
)

@Entity(tableName = "loan", indices = [Index("accountId")])
data class LoanEntity(
    @PrimaryKey val id: String,
    /** The LOAN-kind account that carries the outstanding balance. */
    val accountId: String,
    val direction: String,
    val counterparty: String,
    val principal: Long,
    val startDate: Long,
    val firstDueDate: Long?,
    val interestType: String,
    val annualRateBp: Int = 0,
    val compounding: String = "MONTHLY",
    val tenureMonths: Int? = null,
    val emiAmount: Long? = null,
    val linkedAccountId: String? = null,
    val closed: Boolean = false,
    /** A floating loan's fixed premium over the lender's base rate (basis points): lets a new base rate be typed as is. */
    val premiumBp: Int? = null,
    /** Later rates, oldest first: "2026-12-16=739;..." (from that day, annual basis points). See [app.khutru.data.LoanRates]. */
    val rateChanges: String? = null,
    val createdAt: Long, val updatedAt: Long,
    val createdBy: String, val updatedBy: String,
    val deleted: Boolean = false, val dirty: Boolean = true,
)

/**
 * A savings goal: a bike, a trip, Dashain. With [accountId] the saved amount is that account's balance (a savings
 * account kept for it); without, it is [saved], moved by hand with "Add money" and "Take out".
 */
@Entity(tableName = "goal")
data class GoalEntity(
    @PrimaryKey val id: String,
    val ownerId: String,
    val name: String,
    /** Minor units. */
    val target: Long,
    /** Epoch ms of the day to reach it by; null = no date. */
    val targetDate: Long? = null,
    val accountId: String? = null,
    /** Minor units; used only without [accountId]. */
    val saved: Long = 0,
    val color: Int? = null,
    /** Done with: kept, shown under "Finished". */
    val archived: Boolean = false,
    val createdAt: Long, val updatedAt: Long,
    val createdBy: String, val updatedBy: String,
    val deleted: Boolean = false, val dirty: Boolean = true,
)

@Entity(tableName = "fx_rate", primaryKeys = ["date", "fromCcy", "toCcy"])
data class FxRateEntity(
    val date: Long,
    val fromCcy: String,
    val toCcy: String,
    /** Decimal string to avoid float error. */
    val rate: String,
    val createdAt: Long, val updatedAt: Long,
    val createdBy: String, val updatedBy: String,
    val deleted: Boolean = false, val dirty: Boolean = true,
)

/** Parsed SMS / notification waiting for review. Local only, never synced. */
@Entity(tableName = "inbox_item", indices = [Index("status"), Index("receivedAt")])
data class InboxItemEntity(
    @PrimaryKey val id: String,
    val source: TxnSource,
    val sender: String,
    val raw: String,
    val parsedJson: String?,
    val receivedAt: Long,
    /** NEW | POSTED | DISMISSED | DUPLICATE */
    val status: String = "NEW",
    val txnId: String? = null,
)

@Entity(tableName = "audit_log", indices = [Index("entityId"), Index("at")])
data class AuditLogEntity(
    @PrimaryKey val id: String,
    val entity: String,
    val entityId: String,
    val userId: String,
    val at: Long,
    @ColumnInfo(name = "beforeJson") val before: String?,
    @ColumnInfo(name = "afterJson") val after: String?,
    val dirty: Boolean = true,
)
