package app.khutru.data

import android.content.Context
import app.khutru.ui.i18n.t
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.room.withTransaction
import app.khutru.core.importer.CashewCategory
import app.khutru.core.importer.CashewImport
import app.khutru.core.importer.CashewPlan
import app.khutru.core.importer.CashewTxn
import app.khutru.core.importer.CashewWallet
import app.khutru.core.importer.PlannedKind
import app.khutru.core.money.Currencies
import app.khutru.data.db.AccountEntity
import app.khutru.data.db.AccountSubtype
import app.khutru.data.db.CategoryEntity
import app.khutru.data.db.CategoryType
import app.khutru.data.db.KhutruDatabase
import app.khutru.data.db.TxnSource
import app.khutru.data.db.TxnType
import app.khutru.settings.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.time.ZoneId

/** A parsed Cashew backup, ready to preview. */
data class CashewBackup(
    val wallets: List<CashewWallet>,
    val categories: List<CashewCategory>,
    val plan: CashewPlan,
    /** Wallet pk → existing Khutru account it will merge into (same name and currency), absent = new account. */
    val existingMatch: Map<String, AccountEntity>,
    /** Entries already imported earlier (same Cashew id); they are left alone. */
    val alreadyImported: Int,
    val firstDate: Long?,
    val lastDate: Long?,
)

data class BalanceCheck(val account: String, val currency: String, val cashew: Long, val khutru: Long)

data class CashewResult(val created: Int, val failed: List<String>, val newAccounts: Int, val newCategories: Int, val checks: List<BalanceCheck>)

class CashewImporter(
    private val context: Context,
    private val db: KhutruDatabase,
    private val accounts: AccountRepository,
    private val categories: CategoryRepository,
    private val txns: TxnRepository,
    private val settings: SettingsRepository,
    private val session: Session,
) {
    private val zone get() = ZoneId.systemDefault()

    private fun decimals(w: CashewWallet, home: String): Int = Currencies.find(codeOf(w, home))?.decimals ?: 2
    private fun codeOf(w: CashewWallet, home: String) = w.currency?.trim()?.uppercase()?.takeIf { Currencies.find(it) != null } ?: home

    /** Copies the picked file and reads it. Throws [BackupException] with a readable message on a wrong file. */
    suspend fun read(uri: Uri): CashewBackup = withContext(Dispatchers.IO) {
        val tmp = File(context.cacheDir, "cashew-import.sqlite")
        try {
            context.contentResolver.openInputStream(uri)?.use { i -> tmp.outputStream().use { i.copyTo(it) } } ?: throw BackupException(t("Could not open the file."))
            val head = tmp.inputStream().use { it.readNBytes(16) }
            if (String(head, Charsets.US_ASCII) != "SQLite format 3\u0000") {
                throw BackupException(t("This is not a Cashew backup. In Cashew use Settings → Backup → Export data file (.sql). CSV import is not supported yet."))
            }
            val sql = SQLiteDatabase.openDatabase(tmp.path, null, SQLiteDatabase.OPEN_READONLY)
            sql.use { parse(it) }
        } finally {
            tmp.delete()
        }
    }

    private suspend fun parse(s: SQLiteDatabase): CashewBackup {
        val tables = s.rawQuery("SELECT name FROM sqlite_master WHERE type='table'", null).use { c -> buildSet { while (c.moveToNext()) add(c.getString(0)) } }
        if (!tables.containsAll(listOf("wallets", "categories", "transactions"))) throw BackupException(t("This file has no Cashew wallets or transactions."))
        val wallets = s.rawQuery("SELECT * FROM wallets", null).use { c -> buildList { while (c.moveToNext()) add(CashewWallet(
            c.str("wallet_pk")!!, c.str("name") ?: "Account", c.str("currency"), c.int("decimals") ?: 2, c.int("order") ?: 0)) } }
        val cats = s.rawQuery("SELECT * FROM categories", null).use { c -> buildList { while (c.moveToNext()) add(CashewCategory(
            c.str("category_pk")!!, c.str("name") ?: "Category", c.bool("income"), c.str("main_category_pk"), c.str("colour"), c.int("order") ?: 0)) } }
        val rows = s.rawQuery("SELECT * FROM transactions", null).use { c -> buildList { while (c.moveToNext()) add(CashewTxn(
            pk = c.str("transaction_pk")!!, pairedPk = c.str("paired_transaction_fk"), name = c.str("name").orEmpty(),
            amount = c.dbl("amount"), note = c.str("note").orEmpty(), categoryPk = c.str("category_fk").orEmpty(),
            subCategoryPk = c.str("sub_category_fk"), walletPk = c.str("wallet_fk") ?: "0", date = c.raw("date_created"),
            income = c.bool("income"), type = c.int("type"), paid = c.bool("paid"), skipPaid = c.bool("skip_paid"),
            modified = c.raw("date_time_modified"),
        )) } }
        val home = settings.display.first().homeCurrency
        val plan = CashewImport.plan(wallets, rows, { decimals(it, home) }, zone)
        val existing = accounts.accounts.first().filter { !it.archived }
        val match = wallets.mapNotNull { w ->
            existing.firstOrNull { it.name.equals(w.name.trim(), true) && it.currency == codeOf(w, home) }?.let { w.pk to it }
        }.toMap()
        val already = plan.entries.count { db.txns().findBySourceRef(it.sourceRef) != null }
        return CashewBackup(wallets, cats, plan, match, already, plan.entries.minOfOrNull { it.epochMillis }, plan.entries.maxOfOrNull { it.epochMillis })
    }

    suspend fun import(b: CashewBackup): CashewResult {
        val home = settings.display.first().homeCurrency
        var newAccounts = 0; var newCats = 0
        val failed = mutableListOf<String>()
        var created = 0
        val accountOf = HashMap<String, String>()
        val categoryOf = HashMap<String, String>()
        db.withTransaction {
            // Accounts.
            for (w in b.wallets.sortedBy { it.order }) {
                val acc = b.existingMatch[w.pk] ?: run {
                    newAccounts++
                    accounts.save(AccountEntity(id = newId(), ownerId = "", name = w.name.trim().ifEmpty { "Cashew account" },
                        subtype = AccountSubtype.OTHER, currency = codeOf(w, home), sort = w.order, notes = "Imported from Cashew",
                        createdAt = 0, updatedAt = 0, createdBy = "", updatedBy = ""))
                }
                accountOf[w.pk] = acc.id
            }
            // Categories: top-level first, matched by name and type.
            val mine = db.categories().observeAll().first().toMutableList()
            val fresh = mutableListOf<CategoryEntity>()
            val user = session.userId(); val t = now()
            fun ensure(c: CashewCategory, parentId: String?): String {
                val type = if (c.income) CategoryType.INCOME else CategoryType.EXPENSE
                mine.firstOrNull { it.type == type && it.parentId == parentId && it.name.equals(c.name.trim(), true) && !it.archived }?.let { return it.id }
                val e = CategoryEntity(newId(), user, parentId, c.name.trim().ifEmpty { "Category" }, type, null,
                    c.colour?.let(::parseColour), c.order, false, t, t, user, user)
                newCats++; mine += e; fresh += e
                return e.id
            }
            val byPk = b.categories.associateBy { it.pk }
            for (c in b.categories.filter { it.parentPk == null && it.pk != CashewImport.BALANCE_CORRECTION_PK }) categoryOf[c.pk] = ensure(c, null)
            for (c in b.categories.filter { it.parentPk != null }) {
                val parent = byPk[c.parentPk]?.let { p -> categoryOf[p.pk] } ?: continue
                categoryOf[c.pk] = ensure(c, parent)
            }
            fresh.forEach { categories.save(it) }

            for (e in b.plan.entries) {
                if (db.txns().findBySourceRef(e.sourceRef) != null) continue
                val from = accountOf[e.walletPk] ?: continue
                try {
                    txns.save(TxnDraft(
                        type = when (e.kind) { PlannedKind.EXPENSE -> TxnType.EXPENSE; PlannedKind.INCOME -> TxnType.INCOME
                            PlannedKind.TRANSFER -> TxnType.TRANSFER; PlannedKind.ADJUSTMENT -> TxnType.ADJUSTMENT },
                        accountId = from, toAccountId = e.toWalletPk?.let { accountOf[it] },
                        amount = e.amount, toAmount = e.toAmount, date = e.epochMillis, title = e.title, note = e.note,
                        lines = e.categoryPk?.let { categoryOf[it] }?.let { listOf(LineDraft(it, e.amount)) } ?: emptyList(),
                        source = TxnSource.IMPORT, sourceRef = e.sourceRef,
                    ))
                    created++
                } catch (x: TxnValidationException) {
                    failed += "${e.title.ifBlank { "entry" }}: ${x.message}"
                }
            }
        }
        // Balance check: Cashew's sum vs this account's balance now (equal unless the account already had entries).
        val all = accounts.accounts.first().associateBy { it.id }
        val checks = b.wallets.mapNotNull { w ->
            val id = accountOf[w.pk] ?: return@mapNotNull null
            val acc = all[id] ?: return@mapNotNull null
            BalanceCheck(acc.name, acc.currency, b.plan.expectedBalance[w.pk] ?: 0, db.accounts().balanceAt(id, Long.MAX_VALUE))
        }
        return CashewResult(created, failed, newAccounts, newCats, checks)
    }

    /** Removes every entry this importer created (accounts and categories stay). Returns how many. */
    suspend fun undo(): Int = db.withTransaction {
        val ids = db.txns().idsBySourcePrefix("cashew:")
        ids.forEach { txns.delete(it) }
        ids.size
    }

    private fun parseColour(s: String): Int? = runCatching {
        val hex = s.removePrefix("0x").removePrefix("#")
        (if (hex.length == 6) "FF$hex" else hex).toLong(16).toInt()
    }.getOrNull()

    private fun Cursor.idx(name: String) = getColumnIndex(name)
    private fun Cursor.str(name: String): String? = idx(name).takeIf { it >= 0 && !isNull(it) }?.let { getString(it) }
    private fun Cursor.int(name: String): Int? = idx(name).takeIf { it >= 0 && !isNull(it) }?.let { getInt(it) }
    private fun Cursor.dbl(name: String): Double = idx(name).takeIf { it >= 0 && !isNull(it) }?.let { getDouble(it) } ?: 0.0
    private fun Cursor.bool(name: String): Boolean = (int(name) ?: 0) != 0
    private fun Cursor.raw(name: String): Any? = idx(name).takeIf { it >= 0 }?.let { i ->
        when (getType(i)) { Cursor.FIELD_TYPE_INTEGER -> getLong(i); Cursor.FIELD_TYPE_FLOAT -> getDouble(i).toLong(); Cursor.FIELD_TYPE_STRING -> getString(i); else -> null }
    }
}
