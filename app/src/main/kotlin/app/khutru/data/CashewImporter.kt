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
import app.khutru.core.importer.PlannedEntry
import app.khutru.core.importer.PlannedKind
import app.khutru.core.money.Currencies
import app.khutru.data.db.AccountEntity
import app.khutru.data.db.AccountSubtype
import app.khutru.data.db.CategoryEntity
import app.khutru.data.db.CategoryType
import app.khutru.data.db.KhutruDatabase
import app.khutru.data.db.RecurringRuleEntity
import app.khutru.data.db.TxnEntity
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
    /** Recurring payments the import will add (not made by an earlier import). */
    val newRules: Int = 0,
    /** Existing one-way categories the import will make both-ways. */
    val toWiden: Int = 0,
    /** Entries imported before and changed in Cashew since: the import brings the change across. */
    val toUpdate: Int = 0,
    /** Entries changed in Cashew that were also changed here later: this app's version is kept. */
    val keptHere: Int = 0,
) {
    /** Anything for the import to do. */
    val hasWork: Boolean get() = plan.entries.size > alreadyImported || newRules > 0 || toWiden > 0 || toUpdate > 0

    /**
     * Top-level Cashew categories (pks) really used both ways, counting their subcategories: Cashew allows income and
     * expenses in one category, so these become both-ways categories here. A few refunds in a spending category do not
     * count: the smaller side needs at least [BOTH_WAYS_MIN] entries and [BOTH_WAYS_SHARE] of the larger side.
     */
    val bothWays: Set<String> by lazy {
        val parentOf = categories.associate { it.pk to it.parentPk }
        plan.entries.filter { it.categoryPk != null && (it.kind == PlannedKind.EXPENSE || it.kind == PlannedKind.INCOME) }
            .groupBy { parentOf[it.categoryPk] ?: it.categoryPk!! }.filterValues { v ->
                val inn = v.count { it.kind == PlannedKind.INCOME }; val out = v.size - inn
                minOf(inn, out) >= BOTH_WAYS_MIN && minOf(inn, out) >= BOTH_WAYS_SHARE * maxOf(inn, out)
            }.keys
    }

    companion object {
        const val BOTH_WAYS_MIN = 3
        const val BOTH_WAYS_SHARE = 0.2
    }
}

data class BalanceCheck(val account: String, val currency: String, val cashew: Long, val khutru: Long)

data class CashewResult(val created: Int, val failed: List<String>, val newAccounts: Int, val newCategories: Int, val checks: List<BalanceCheck>,
                        val rules: Int = 0, val updated: Int = 0)

/** What a re-import does with an entry it made before. */
private enum class Edit { SAME, TAKE, KEEP }

class CashewImporter(
    private val context: Context,
    private val db: KhutruDatabase,
    private val accounts: AccountRepository,
    private val categories: CategoryRepository,
    private val txns: TxnRepository,
    private val settings: SettingsRepository,
    private val session: Session,
    private val recurring: RecurringRepository,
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
            periodLength = c.int("period_length"), reoccurrence = c.int("reoccurrence"), endDate = c.raw("end_date"),
        )) } }
        val home = settings.display.first().homeCurrency
        val plan = CashewImport.plan(wallets, rows, { decimals(it, home) }, zone)
        val existing = accounts.accounts.first().filter { !it.archived }
        val match = wallets.mapNotNull { w ->
            existing.firstOrNull { it.name.equals(w.name.trim(), true) && it.currency == codeOf(w, home) }?.let { w.pk to it }
        }.toMap()
        var already = 0; var toUpdate = 0; var keptHere = 0
        for (e in plan.entries) {
            val ex = db.txns().findAnyBySourceRef(e.sourceRef) ?: continue
            already++
            when (edit(e, ex)) {
                Edit.TAKE -> toUpdate++; Edit.KEEP -> keptHere++; Edit.SAME -> Unit
            }
        }
        val b = CashewBackup(wallets, cats, plan, match, already, plan.entries.minOfOrNull { it.epochMillis }, plan.entries.maxOfOrNull { it.epochMillis })
        // What a re-import still adds besides entries: recurring payments not made yet, one-way categories to widen.
        val mine = db.categories().all().filter { !it.deleted && it.parentId == null }
        return b.copy(
            newRules = plan.rules.count { recurring.get(ruleId(it.key)) == null },
            toWiden = cats.count { c -> c.pk in b.bothWays && mine.any { it.name.equals(c.name.trim(), true) && it.type != CategoryType.BOTH && !it.archived } },
            toUpdate = toUpdate, keptHere = keptHere,
        )
    }

    private fun typeOf(k: PlannedKind) = when (k) {
        PlannedKind.EXPENSE -> TxnType.EXPENSE; PlannedKind.INCOME -> TxnType.INCOME
        PlannedKind.TRANSFER -> TxnType.TRANSFER; PlannedKind.ADJUSTMENT -> TxnType.ADJUSTMENT
    }

    /**
     * Entry [x], made from Cashew row [e] by an earlier import: unchanged ([Edit.SAME]), changed in Cashew after it last
     * changed here ([Edit.TAKE]), or changed here later ([Edit.KEEP], this app's version wins). An entry deleted here
     * stays deleted, and an entry split here over several categories is kept as it is.
     */
    private suspend fun edit(e: PlannedEntry, x: TxnEntity): Edit {
        if (x.deleted) return Edit.SAME
        // Accounts are not compared: an update never moves an entry to another account (it may be someone else's).
        val same = x.type == typeOf(e.kind) && x.amount == e.amount && x.toAmount == e.toAmount && x.date == e.epochMillis &&
            x.title == e.title.trim() && x.note == e.note?.trim()?.ifEmpty { null }
        if (same) return Edit.SAME
        val changedThere = e.modifiedMillis ?: return Edit.SAME // a row with no edit time: nothing to go by
        // Only this user's own imported entries are changed (a family member's entry in a shared account is theirs),
        // and an edit time in the future counts as now, so a backup with a wrong clock cannot always win.
        if (x.createdBy != session.userId()) return Edit.KEEP
        val split = (db.txns().get(x.id)?.lines?.count { !it.deleted } ?: 0) > 1
        return if (minOf(changedThere, now()) > x.updatedAt && !split) Edit.TAKE else Edit.KEEP
    }

    suspend fun import(b: CashewBackup): CashewResult {
        val home = settings.display.first().homeCurrency
        var newAccounts = 0; var newCats = 0
        val failed = mutableListOf<String>()
        var created = 0
        var rules = 0
        var updated = 0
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
            // Cashew lets a category hold income and expenses alike; those (with their subcategories) become both-ways here.
            val bothWays = b.bothWays
            suspend fun ensure(c: CashewCategory, parentId: String?): String {
                val top = c.parentPk ?: c.pk
                val type = when { top in bothWays -> CategoryType.BOTH; c.income -> CategoryType.INCOME; else -> CategoryType.EXPENSE }
                mine.firstOrNull { it.type.fits(type) && it.parentId == parentId && it.name.equals(c.name.trim(), true) && !it.archived }?.let { found ->
                    // An existing one-way top-level category that Cashew used both ways is widened (subcategories follow).
                    if (type == CategoryType.BOTH && found.type != CategoryType.BOTH && parentId == null) {
                        categories.setType(found.id, CategoryType.BOTH)
                        val widen = { e: CategoryEntity -> if (e.id == found.id || e.parentId == found.id) e.copy(type = CategoryType.BOTH) else e }
                        mine.replaceAll(widen); fresh.replaceAll(widen)
                    }
                    return found.id
                }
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
                val from = accountOf[e.walletPk] ?: continue
                val to = e.toWalletPk?.let { accountOf[it] }
                db.txns().findAnyBySourceRef(e.sourceRef)?.let { x ->
                    // Imported before: bring across a change made in Cashew since; keep what was changed here later.
                    if (edit(e, x) == Edit.TAKE) try {
                        val line = db.txns().get(x.id)?.lines?.firstOrNull { !it.deleted }
                        val type = typeOf(e.kind)
                        txns.save(TxnDraft(id = x.id, type = type, accountId = x.accountId, toAccountId = x.toAccountId.takeIf { type == TxnType.TRANSFER },
                            amount = e.amount, toAmount = e.toAmount, date = e.epochMillis, title = e.title, payeeId = x.payeeId,
                            note = e.note, spentBy = x.spentBy, status = x.status,
                            lines = if (type == TxnType.TRANSFER) emptyList()
                                else listOf(LineDraft(line?.categoryId ?: e.categoryPk?.let { categoryOf[it] }, e.amount, line?.note, id = line?.id ?: newId()))))
                        updated++
                    } catch (v: TxnValidationException) {
                        failed += "${e.title.ifBlank { "entry" }}: ${v.message}"
                    }
                    continue
                }
                try {
                    txns.save(TxnDraft(
                        type = typeOf(e.kind),
                        accountId = from, toAccountId = to,
                        amount = e.amount, toAmount = e.toAmount, date = e.epochMillis, title = e.title, note = e.note,
                        lines = e.categoryPk?.let { categoryOf[it] }?.let { listOf(LineDraft(it, e.amount)) } ?: emptyList(),
                        source = TxnSource.IMPORT, sourceRef = e.sourceRef,
                    ))
                    created++
                } catch (x: TxnValidationException) {
                    failed += "${e.title.ifBlank { "entry" }}: ${x.message}"
                }
            }

            // Repeating payments still running in Cashew become recurring payments, with their past payments linked,
            // so the schedule shows them paid and the next one comes up as due. Made once: a re-import (or a rule
            // deleted since) is left alone.
            for (p in b.plan.rules) {
                val id = ruleId(p.key)
                if (recurring.get(id) != null) continue
                val account = accountOf[p.walletPk] ?: continue
                val cat = p.categoryPk?.let { categoryOf[it] }
                val noon = { d: java.time.LocalDate -> d.atTime(12, 0).atZone(zone).toInstant().toEpochMilli() }
                val type = if (p.kind == PlannedKind.INCOME) TxnType.INCOME else TxnType.EXPENSE
                recurring.save(RecurringRuleEntity(
                    id = id, ownerId = "", name = p.name,
                    templateJson = recurring.encode(TxnTemplate(type, account, amount = p.amount, title = p.name,
                        lines = listOf(TemplateLine(cat, p.amount)), subscription = p.subscription && type == TxnType.EXPENSE)),
                    freq = p.freq.name, interval = p.interval, anchorDate = noon(p.anchor), endDate = p.endDate?.let(noon),
                    // Payments before the next one are history (paid in Cashew), not due.
                    generatedThrough = noon(p.next.minusDays(1)),
                    createdAt = 0, updatedAt = 0, createdBy = "", updatedBy = "",
                ))
                rules++
                for ((ref, day) in p.paid) db.txns().findBySourceRef(ref)?.let { txns.linkRecurring(it.id, id, day) }
            }
        }
        // Balance check: Cashew's sum vs this account's balance now (equal unless the account already had entries).
        val all = accounts.accounts.first().associateBy { it.id }
        val checks = b.wallets.mapNotNull { w ->
            val id = accountOf[w.pk] ?: return@mapNotNull null
            val acc = all[id] ?: return@mapNotNull null
            BalanceCheck(acc.name, acc.currency, b.plan.expectedBalance[w.pk] ?: 0, db.accounts().balanceAt(id, Long.MAX_VALUE))
        }
        return CashewResult(created, failed, newAccounts, newCats, checks, rules, updated)
    }

    /** A Cashew series' rule id: a UUID (the server's id type) derived from its key, so a re-import finds it. */
    private fun ruleId(key: String) = java.util.UUID.nameUUIDFromBytes(key.toByteArray()).toString()

    /**
     * Removes every entry this importer created, and the recurring payments it made (accounts and categories stay).
     * A rule's key is its first payment's row, so a rule is this importer's when its id comes from one of the imported rows.
     * Returns how many entries.
     */
    suspend fun undo(): Int = db.withTransaction {
        val user = session.userId()
        val ids = db.txns().idsBySourcePrefix("cashew:", user)
        val rules = ids.mapNotNull { db.txns().get(it)?.txn }.filter { it.recurringId != null && it.sourceRef != null }
            .filter { ruleId("cashew:rule:" + it.sourceRef!!.removePrefix("cashew:")) == it.recurringId }.mapNotNullTo(HashSet()) { it.recurringId }
        // Undone entries lose their Cashew id, so importing the file again adds them back (a deleted entry otherwise stays deleted).
        val t = now()
        ids.forEach { txns.delete(it) }
        db.txns().releaseDeletedSourceRefs("cashew:", "undone:", user, t)
        rules.forEach { recurring.delete(it) }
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
