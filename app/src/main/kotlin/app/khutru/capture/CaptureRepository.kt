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
import app.khutru.core.sms.PatternLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.security.MessageDigest

/** An inbox row with its decoded parse result. */
data class InboxEntry(val item: InboxItemEntity, val parsed: ParsedTxn)

/**
 * Turns bank SMS into review-inbox items. Nothing is posted to the ledger here: the user reviews each item.
 * Item ids are a hash of sender + body, so the live receiver and the backfill never create the same item twice.
 */
class CaptureRepository(
    private val db: KhutruDatabase,
    /** The user's taught patterns as PatternFile JSON (SettingsRepository.smsPatternsJson). */
    private val userPatterns: Flow<String?> = flowOf(null),
) {
    private val bundled by lazy { PatternLoader.loadBundled() }
    private val parserLock = Mutex()
    /** The parser and the taught-patterns JSON it was built from; rebuilt (off the main thread) when that changes. */
    @Volatile private var cached: Pair<String?, SmsParser>? = null
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /** The built-in formats shipped with the app (all of them, switched off or not). */
    fun bundledPatterns(): List<app.khutru.core.sms.SmsPattern> = bundled.patterns

    /** Bundled patterns plus the user's taught ones (first, so they win for their sender). Regexes compile once per change. */
    suspend fun parser(): SmsParser {
        val user = userPatterns.first()
        cached?.let { (j, p) -> if (j == user) return p }
        return parserLock.withLock {
            cached?.takeIf { it.first == user }?.second ?: withContext(Dispatchers.Default) {
                SmsParser(PatternLoader.userFirst(bundled, SmsPatternStore.decode(user)))
            }.also { cached = user to it }
        }
    }

    val inbox = db.inbox().observeNew()

    fun decode(item: InboxItemEntity): ParsedTxn? =
        item.parsedJson?.let { runCatching { json.decodeFromString(ParsedTxn.serializer(), it) }.getOrNull() }

    /** Returns true when a new inbox item was created. */
    suspend fun ingestSms(sender: String, body: String, receivedAt: Long): Boolean = ingest(sender, body, receivedAt) != null

    /** Stores a bank SMS for review; returns its id and parse, or null for noise/duplicates. */
    suspend fun ingest(sender: String, body: String, receivedAt: Long, using: SmsParser? = null): Pair<String, ParsedTxn>? {
        val id = smsId(sender, body)
        if (db.inbox().get(id) != null) return null
        if (db.txns().findAnyBySourceRef(id) != null) return null // deleted entries too: a deleted message stays gone
        val parsed = (using ?: parser()).parse(sender, body, receivedAt) ?: return null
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
        val parsed = parser().parseNotification(packageName, title, text, postedAt) ?: return null
        val id = "ntf:" + sha256("$packageName\u0000$title\u0000$text")
        if (db.inbox().get(id) != null || db.txns().findAnyBySourceRef(id) != null) return null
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
        val p = parser()
        context.contentResolver.query(
            Telephony.Sms.Inbox.CONTENT_URI,
            arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE),
            "${Telephony.Sms.DATE} >= ?", arrayOf(since.toString()), "${Telephony.Sms.DATE} ASC",
        )?.use { c ->
            while (c.moveToNext()) {
                val address = c.getString(0) ?: continue
                val body = c.getString(1) ?: continue
                if (ingest(address, body, c.getLong(2), p) != null) added++
            }
        }
        added
    }

    /** A message from the phone's SMS inbox (or the app's own inbox, [inboxId] set). */
    data class PhoneSms(val sender: String, val body: String, val at: Long, val inboxId: String? = null)

    /** The phone's SMS from the last [days] days, newest first; empty without READ_SMS. */
    suspend fun phoneSms(context: Context, days: Int, limit: Int = 3000): List<PhoneSms> = withContext(Dispatchers.IO) {
        if (androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.READ_SMS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED) return@withContext emptyList()
        val since = System.currentTimeMillis() - days * 86_400_000L
        val out = ArrayList<PhoneSms>()
        runCatching {
            context.contentResolver.query(
                Telephony.Sms.Inbox.CONTENT_URI,
                arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE),
                "${Telephony.Sms.DATE} >= ?", arrayOf(since.toString()), "${Telephony.Sms.DATE} DESC",
            )?.use { c ->
                while (c.moveToNext() && out.size < limit) {
                    out += PhoneSms(c.getString(0) ?: continue, c.getString(1) ?: continue, c.getLong(2))
                }
            }
        }
        out
    }

    /**
     * Messages from the sender(s) [senderRegex] matches, from the app's inbox and the phone's SMS (last [days] days),
     * one per text, for checking a taught pattern.
     */
    suspend fun messagesFrom(context: Context, senderRegex: String, days: Int = 180): List<PhoneSms> = withContext(Dispatchers.IO) {
        val re = runCatching { senderRegex.toRegex(RegexOption.IGNORE_CASE) }.getOrNull() ?: return@withContext emptyList()
        val inbox = db.inbox().latestSms(2000).filter { re.containsMatchIn(it.sender.trim()) }
            .map { PhoneSms(it.sender, it.raw, it.receivedAt, it.id) }
        val phone = phoneSms(context, days).filter { re.containsMatchIn(it.sender.trim()) }
        (inbox + phone).distinctBy { it.body }.sortedByDescending { it.at }
    }

    /**
     * Recent bank-looking messages Khutru could not read with a known format: no pattern matched (the generic
     * reader guessed, or nothing was read). From the phone's SMS (last [days] days) and the inbox; newest first, one
     * per text. Ordinary phone numbers, OTPs and offers are left out.
     */
    suspend fun unrecognised(context: Context, days: Int = 90, max: Int = 50): List<PhoneSms> = withContext(Dispatchers.IO) {
        val p = parser()
        val inbox = db.inbox().latestSms(500).filter { it.status == "NEW" || it.status == "DISMISSED" }
            .map { PhoneSms(it.sender, it.raw, it.receivedAt, it.id) }
        val all = (inbox + phoneSms(context, days)).distinctBy { it.sender.trim() + "\u0000" + it.body }.sortedByDescending { it.at }
        withContext(Dispatchers.Default) {
            all.asSequence()
                .filter { !SmsParser.isPhoneNumber(it.sender) && !SmsParser.isNoise(it.body) && MONEY.containsMatchIn(it.body) }
                .filter { p.parse(it.sender, it.body, it.at)?.patternId == null }
                .distinctBy { it.body }
                .take(max).toList()
        }
    }

    /**
     * After teaching: inbox items from the taught sender that only the generic reader understood are read again with
     * the new pattern, and (with SMS access) the last [days] days of the phone's SMS are scanned for messages that
     * could not be read at all before. Returns how many items changed or were added.
     */
    suspend fun readAgain(context: Context, senderRegex: String, days: Int = 90): Int = withContext(Dispatchers.IO) {
        val re = runCatching { senderRegex.toRegex(RegexOption.IGNORE_CASE) }.getOrNull() ?: return@withContext 0
        val p = parser()
        var changed = 0
        for (item in db.inbox().latestSms(5000)) {
            if (item.status != "NEW" || !re.containsMatchIn(item.sender.trim())) continue
            val old = decode(item) ?: continue
            if (old.patternId != null) continue
            val now = withContext(Dispatchers.Default) { p.parse(item.sender, item.raw, item.receivedAt) } ?: continue
            if (now.patternId == null) continue
            db.inbox().setParsed(item.id, json.encodeToString(ParsedTxn.serializer(), now))
            changed++
        }
        changed + backfill(context, days)
    }

    suspend fun dismiss(id: String) = db.inbox().setStatus(id, "DISMISSED")
    suspend fun markPosted(id: String, txnId: String) = db.inbox().setStatus(id, "POSTED", txnId)
    suspend fun get(id: String) = db.inbox().get(id)

    private fun smsId(sender: String, body: String) = "sms:" + sha256("$sender\u0000$body")

    private fun sha256(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).take(16).joinToString("") { "%02x".format(it) }

    companion object {
        /** An amount with a currency, or a debit/credit word: worth offering to teach. */
        private val MONEY = Regex("""(?:NPR|NRs|Rs|रु)\.?\s*[0-9]|\b(?:debited|credited|withdrawn|deposited|dr|cr)\b""", RegexOption.IGNORE_CASE)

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
