package app.khutru.capture

import android.content.Context
import android.provider.Telephony
import app.khutru.core.sms.HintKind
import app.khutru.core.sms.ParsedTxn
import app.khutru.core.sms.SmsParser
import app.khutru.data.toRule
import app.khutru.data.db.AccountEntity
import app.khutru.data.db.AccountKind
import app.khutru.data.db.AccountSubtype
import app.khutru.data.db.InboxItemEntity
import app.khutru.core.sms.Direction
import app.khutru.data.db.TxnType
import app.khutru.data.db.TxnEntity
import app.khutru.data.db.KhutruDatabase
import app.khutru.data.db.TxnSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.security.MessageDigest

/** An inbox row with its decoded parse result. */
data class InboxEntry(val item: InboxItemEntity, val parsed: ParsedTxn)

/**
 * Turns bank SMS into review-inbox items. Nothing is posted to the ledger here: the user reviews each item.
 * Item ids are a hash of sender + body, so the live receiver and the backfill never create the same item twice.
 */
class CaptureRepository(private val db: KhutruDatabase) {
    private val parser by lazy { SmsParser() }
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    val inbox = db.inbox().observeNew()

    fun decode(item: InboxItemEntity): ParsedTxn? =
        item.parsedJson?.let { runCatching { json.decodeFromString(ParsedTxn.serializer(), it) }.getOrNull() }

    /** Returns true when a new inbox item was created. */
    suspend fun ingestSms(sender: String, body: String, receivedAt: Long): Boolean = ingest(sender, body, receivedAt) != null

    /** Stores a bank SMS for review; returns its id and parse, or null for noise/duplicates. */
    suspend fun ingest(sender: String, body: String, receivedAt: Long): Pair<String, ParsedTxn>? {
        val id = "sms:" + sha256("$sender\u0000$body")
        if (db.inbox().get(id) != null) return null
        if (db.txns().findBySourceRef(id) != null) return null
        val parsed = parser.parse(sender, body, receivedAt) ?: return null
        val dup = sameAsRecent(parsed, receivedAt, TxnSource.SMS)
        val ignored = !dup && ignoredByRule(parsed, sender, body)
        db.inbox().upsert(
            InboxItemEntity(id, TxnSource.SMS, sender, body, json.encodeToString(ParsedTxn.serializer(), parsed), receivedAt,
                status = if (dup) "DUPLICATE" else if (ignored) "DISMISSED" else "NEW"),
        )
        return if (dup || ignored) null else id to parsed
    }

    /**
     * Stores a wallet app notification (eSewa, Khalti) for review. Only allowlisted wallet packages are parsed. The
     * same payment often also arrives as an SMS: an item from the same wallet with the same amount and direction
     * within 10 minutes is stored as DUPLICATE (searchable, can be put back), not listed for review twice.
     */
    suspend fun ingestNotification(packageName: String, title: String?, text: String, postedAt: Long): Pair<String, ParsedTxn>? {
        val parsed = parser.parseNotification(packageName, title, text, postedAt) ?: return null
        val id = "ntf:" + sha256("$packageName\u0000$title\u0000$text")
        if (db.inbox().get(id) != null || db.txns().findBySourceRef(id) != null) return null
        val raw = listOfNotNull(title?.takeIf { it.isNotBlank() }, text).joinToString("\n")
        val dup = sameAsRecent(parsed, postedAt, TxnSource.NOTIFICATION)
        val ignored = !dup && ignoredByRule(parsed, packageName, raw)
        db.inbox().upsert(InboxItemEntity(id, TxnSource.NOTIFICATION, packageName, raw, json.encodeToString(ParsedTxn.serializer(), parsed), postedAt,
            status = if (dup) "DUPLICATE" else if (ignored) "DISMISSED" else "NEW"))
        return if (dup || ignored) null else id to parsed
    }

    /** A rule with "Ignore" set (e.g. text contains "cashback offer") files the message as dismissed; search still finds it. */
    private suspend fun ignoredByRule(p: ParsedTxn, sender: String, raw: String): Boolean {
        val rules = db.rules().enabled().map { it.toRule() }
        if (rules.isEmpty()) return false
        return app.khutru.core.rules.RuleEngine.apply(app.khutru.core.rules.Candidate(p.amountMinor, p.direction, merchant = p.merchant,
            rawText = raw, sender = sender, institution = p.institution), rules).ignore
    }

    /** Only across sources (SMS vs notification): two real Rs 500 payments from one source minutes apart both stay. */
    private suspend fun sameAsRecent(p: ParsedTxn, at: Long, source: TxnSource): Boolean = db.inbox().since(at - 10 * 60_000L).any { item ->
        item.source != source && item.status != "DISMISSED" && kotlin.math.abs(item.receivedAt - at) <= 10 * 60_000L && decode(item)?.let { q ->
            q.amountMinor == p.amountMinor && q.direction == p.direction && sameInstitution(q.institution, p.institution)
        } == true
    }

    suspend fun waitingCount(): Int = db.inbox().countNew()

    /** Reads the phone's SMS inbox (needs READ_SMS) and ingests the last [days] days. Returns items added. */
    suspend fun backfill(context: Context, days: Int = 30): Int = withContext(Dispatchers.IO) {
        val since = System.currentTimeMillis() - days * 86_400_000L
        var added = 0
        context.contentResolver.query(
            Telephony.Sms.Inbox.CONTENT_URI,
            arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE),
            "${Telephony.Sms.DATE} >= ?", arrayOf(since.toString()), "${Telephony.Sms.DATE} ASC",
        )?.use { c ->
            while (c.moveToNext()) {
                val address = c.getString(0) ?: continue
                val body = c.getString(1) ?: continue
                if (ingestSms(address, body, c.getLong(2))) added++
            }
        }
        added
    }

    suspend fun dismiss(id: String) = db.inbox().setStatus(id, "DISMISSED")
    suspend fun markPosted(id: String, txnId: String) = db.inbox().setStatus(id, "POSTED", txnId)
    suspend fun get(id: String) = db.inbox().get(id)

    private fun sha256(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).take(16).joinToString("") { "%02x".format(it) }

    companion object {
        /**
         * The account an SMS belongs to: last digits + bank first, then digits alone, then a single
         * account at that bank. Card messages prefer credit-card accounts.
         */
        fun matchAccount(p: ParsedTxn, accounts: List<AccountEntity>): AccountEntity? {
            val live = accounts.filter { !it.archived }
            val isCard = p.patternId?.contains("card") == true
            val pool = if (isCard) live.filter { it.kind == AccountKind.CREDIT_CARD }.ifEmpty { live } else live
            val atBank = pool.filter { sameInstitution(it.institution, p.institution) }
            val hint = p.accountHint
            if (hint != null) {
                fun digitsMatch(a: AccountEntity) = a.accountHint?.let { it.endsWith(hint) || hint.endsWith(it) } == true
                atBank.filter(::digitsMatch).singleOrNull()?.let { return it }
                pool.filter(::digitsMatch).singleOrNull()?.let { return it }
            }
            return atBank.singleOrNull()
        }

        /**
         * An existing posted entry that already records this message: same amount, moving money the same way on
         * [accountId] (as expense/income or either side of a transfer), dated within [windowDays]. Catches a card bill
         * paid from the bank whose "payment posted" SMS arrives from the card side, in either order.
         */
        fun alreadyRecorded(p: ParsedTxn, accountId: String?, txns: List<TxnEntity>, windowDays: Long = 3): TxnEntity? {
            if (accountId == null) return null
            val window = windowDays * 86_400_000L
            val out = p.direction == Direction.DEBIT
            fun same(t: TxnEntity) = when (t.type) {
                TxnType.EXPENSE -> out && t.accountId == accountId && t.amount == p.amountMinor
                TxnType.INCOME -> !out && t.accountId == accountId && t.amount == p.amountMinor
                TxnType.TRANSFER -> if (out) t.accountId == accountId && t.amount == p.amountMinor
                    else t.toAccountId == accountId && (t.toAmount ?: t.amount) == p.amountMinor
                TxnType.ADJUSTMENT -> false
            }
            txns.firstOrNull { kotlin.math.abs(it.date - p.occurredAt) <= window && same(it) }?.let { return it }
            // A salary is recorded in one go on pay day; the bank credit and the SSF/CIT deposit SMS can come any time
            // that month, so salary entries match within 35 days.
            val salary = txns.filter { it.sourceRef?.startsWith("salary:") == true && kotlin.math.abs(it.date - p.occurredAt) <= 35 * 86_400_000L }
            salary.firstOrNull(::same)?.let { return it }
            // The bank credits the take-home only: salary income minus fund transfers and tax out of that account.
            if (!out) salary.groupBy { it.sourceRef!!.split(':').take(3).joinToString(":") }.values.forEach { g ->
                val net = g.sumOf { t ->
                    when {
                        t.type == TxnType.INCOME && t.accountId == accountId -> t.amount
                        (t.type == TxnType.TRANSFER || t.type == TxnType.EXPENSE) && t.accountId == accountId -> -t.amount
                        else -> 0L
                    }
                }
                if (net == p.amountMinor) return g.firstOrNull { it.type == TxnType.INCOME } ?: g.first()
            }
            return null
        }

        /** Where a transfer probably goes, from the remark hint. */
        fun matchCounterAccount(p: ParsedTxn, accounts: List<AccountEntity>, fromId: String?): AccountEntity? {
            val live = accounts.filter { !it.archived && it.id != fromId }
            val h = p.hint ?: return null
            return when (h.kind) {
                HintKind.ATM_WITHDRAWAL -> live.firstOrNull { it.subtype == AccountSubtype.CASH }
                HintKind.CARD_PAYMENT -> live.filter { it.kind == AccountKind.CREDIT_CARD }.let { cards ->
                    cards.firstOrNull { c -> h.reference != null && c.accountHint?.let { h.reference!!.endsWith(it) } == true }
                        ?: cards.singleOrNull()
                }
                HintKind.WALLET_LOAD -> live.filter { it.subtype == AccountSubtype.WALLET && sameInstitution(it.institution, h.counterparty) }
                    .let { wallets ->
                        val ref = h.reference
                        // Only your own wallet makes this a transfer; paying someone's wallet stays an expense.
                        if (ref != null) wallets.firstOrNull { w -> w.accountHint?.let { ref.endsWith(it) } == true }
                        else wallets.singleOrNull()
                    }
                else -> null
            }
        }

        fun sameInstitution(account: String?, parsed: String?): Boolean {
            if (account.isNullOrBlank() || parsed.isNullOrBlank()) return false
            val a = account.lowercase(); val b = parsed.lowercase()
            return a.contains(b) || b.contains(a) ||
                b.split(' ').firstOrNull { it.length >= 3 }?.let { a.contains(it) } == true
        }
    }
}
