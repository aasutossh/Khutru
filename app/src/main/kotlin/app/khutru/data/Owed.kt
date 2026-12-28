package app.khutru.data

import androidx.room.withTransaction
import app.khutru.data.db.AccountEntity
import app.khutru.data.db.AccountSubtype
import app.khutru.data.db.KhutruDatabase
import app.khutru.data.db.OWED_INSTITUTION
import app.khutru.data.db.PayeeEntity
import app.khutru.data.db.TxnEntity
import app.khutru.data.db.TxnType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map

/** Who a share is for: a person (as in "Spent by") or anyone else, by name (kept as a payee: no account needed). */
data class OwedParty(val personId: String?, val payeeId: String?, val name: String) {
    /** Stable key for routes and lists: "p:<person id>" or "y:<payee id>". */
    val key: String get() = personId?.let { "p:$it" } ?: "y:$payeeId"
}

/** What [party] owes me in [currency] (negative: I owe them back), from [n] entries, the last on [lastDate]. */
data class OwedView(val party: OwedParty, val currency: String, val balance: Long, val lastDate: Long, val n: Int)

/** One share paid for someone ([billId]: the bill it came from, if any) and how much of it is still to come back. */
data class ShareStatus(val shareId: String, val billId: String?, val personId: String?, val payeeId: String?, val currency: String,
                       val amount: Long, val left: Long) {
    val party: OwedParty get() = OwedParty(personId, if (personId == null) payeeId else null, "")
}

/** A bill's shares for others: [others] in all, [left] of it still to come back. */
data class BillOwed(val shares: List<ShareStatus>) {
    val others: Long get() = shares.sumOf { it.amount }
    val left: Long get() = shares.sumOf { it.left }
}

/** What is paid back, by bill id and by share entry id. */
data class OwedBook(val bills: Map<String, BillOwed> = emptyMap(), val shares: Map<String, ShareStatus> = emptyMap()) {
    companion object {
        val EMPTY = OwedBook()

        /**
         * Works out which shares are paid back from [rows] (shares into and paybacks out of owed accounts, oldest first).
         * Per person and currency, a payback saved on a bill goes to that bill's share first; the rest, and any payback
         * from Settle up, pays the oldest shares first.
         */
        fun of(rows: List<TxnEntity>): OwedBook {
            data class Pay(val bill: String?, var amount: Long)
            val shares = HashMap<Pair<String, String>, MutableList<ShareStatus>>()
            val pays = HashMap<Pair<String, String>, MutableList<Pay>>()
            for (t in rows) {
                val who = t.spentBy ?: t.payeeId ?: continue
                if (OwedRepository.isOwed(t.toAccountId)) {
                    val bill = t.sourceRef?.takeIf { it.startsWith(OwedRepository.REF) }?.removePrefix(OwedRepository.REF)
                    val ccy = OwedRepository.currencyOf(t.toAccountId!!)
                    shares.getOrPut(who to ccy) { ArrayList() } += ShareStatus(t.id, bill, t.spentBy, t.payeeId, ccy, t.amount, t.amount)
                } else if (OwedRepository.isOwed(t.accountId)) {
                    val bill = t.sourceRef?.takeIf { it.startsWith(OwedRepository.SETTLE_BILL) }?.removePrefix(OwedRepository.SETTLE_BILL)
                    pays.getOrPut(who to OwedRepository.currencyOf(t.accountId)) { ArrayList() } += Pay(bill, t.amount)
                }
            }
            val out = ArrayList<ShareStatus>()
            for ((key, list) in shares) {
                val left = list.map { it.amount }.toLongArray()
                val p = pays[key].orEmpty()
                fun pay(i: Int, x: Pay) { val n = minOf(left[i], x.amount); left[i] -= n; x.amount -= n }
                p.filter { it.bill != null }.forEach { x -> list.indices.filter { list[it].billId == x.bill }.forEach { pay(it, x) } }
                p.forEach { x -> for (i in list.indices) { if (x.amount == 0L) break; pay(i, x) } }
                list.forEachIndexed { i, s -> out += s.copy(left = left[i]) }
            }
            return OwedBook(out.filter { it.billId != null }.groupBy { it.billId!! }.mapValues { BillOwed(it.value) }, out.associateBy { it.shareId })
        }
    }
}

/**
 * Money coming in that matches what someone owes me: one share, a whole bill's shares, or a person's whole balance.
 * [shares] are paid back one by one; with none, [party]'s balance is settled. [label] names who.
 */
data class PaybackGuess(val label: String, val shares: List<ShareStatus>, val party: OwedParty?)

object Paybacks {
    /**
     * Up to three guesses for [amount] in [currency] coming in, by exact amount only (a share, a bill, or a balance
     * still to come back). A guess whose name is in [counterparty] (the bank's "from") comes first.
     */
    fun guess(amount: Long, currency: String, book: OwedBook, views: List<OwedView>, counterparty: String? = null): List<PaybackGuess> {
        if (amount <= 0) return emptyList()
        val names = views.associate { it.party.key to it.party.name }
        fun name(s: ShareStatus) = names[s.party.key]
        val out = ArrayList<PaybackGuess>()
        book.shares.values.filter { it.currency == currency && it.left == amount }
            .forEach { s -> name(s)?.let { out += PaybackGuess(it, listOf(s), null) } }
        book.bills.values.filter { b -> b.shares.size > 1 && b.left == amount && b.shares.all { it.currency == currency } }.forEach { b ->
            val open = b.shares.filter { it.left > 0 }
            val who = open.mapNotNull(::name).distinct()
            if (who.isNotEmpty()) out += PaybackGuess(who.joinToString(", "), open, null)
        }
        views.filter { it.currency == currency && it.balance == amount }.forEach { v -> out += PaybackGuess(v.party.name, emptyList(), v.party) }
        val from = counterparty?.lowercase()?.split(Regex("""\s+"""))?.filter { it.length >= 3 }.orEmpty()
        return out.distinctBy { it.label }
            .sortedByDescending { g -> from.any { w -> g.label.lowercase().contains(w) } }
            .take(3)
    }
}

/** One share of a bill paid for others: [personId] or a typed [name] (a new or known payee), and its amount. */
data class ShareDraft(val personId: String?, val payeeId: String?, val name: String, val amount: Long)

/**
 * Money I paid for other people and what they owe me, like Splitwise but one-sided. Each share is a transfer from the
 * account that paid into a hidden "Owed to me" account (one per currency), marked with who it is for ([TxnEntity.spentBy]
 * for a person, [TxnEntity.payeeId] for anyone else); paying back is a transfer out of it. So only my own share is
 * spending, the paying account's balance stays right, and the owed account's balance is the total owed to me.
 * A bill's shares carry sourceRef "owed:<bill id>", so they are kept in step with the bill like its bank charge.
 */
class OwedRepository(private val db: KhutruDatabase, private val session: Session, private val txns: TxnRepository) {

    /** Everyone with shares or paybacks, the biggest debt first; settled people stay listed (balance 0) for reuse. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val me: Flow<String> = kotlinx.coroutines.flow.flow { emit(session.userId()) }

    /** My own owed accounts' ids (an owed account synced from anyone else never counts). */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val accountIds: Flow<Set<String>> = me.flatMapLatest { db.txns().observeOwedAccountIds(it) }.map { it.toSet() }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val views: Flow<List<OwedView>> = combine(me.flatMapLatest { db.txns().observeOwed(it) }, db.people().observeAll(), db.payees().observeAll()) { rows, people, payees ->
        val pName = people.associate { it.id to it.name }; val yName = payees.associate { it.id to it.name }
        rows.mapNotNull { r ->
            val name = r.personId?.let { pName[it] } ?: r.payeeId?.let { yName[it] } ?: return@mapNotNull null
            OwedView(OwedParty(r.personId, if (r.personId == null) r.payeeId else null, name), r.currency, r.balance, r.lastDate, r.n)
        }.sortedWith(compareByDescending<OwedView> { it.balance }.thenByDescending { it.lastDate })
    }

    /** Which shares and bills are paid back (see [OwedBook.of]). */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val book: Flow<OwedBook> = me.flatMapLatest { db.txns().observeOwedBook(it) }.map { OwedBook.of(it) }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun entries(party: OwedParty, currency: String): Flow<List<TxnEntity>> =
        me.flatMapLatest { db.txns().observeOwedEntries(party.personId, party.payeeId, currency, it) }

    /** My hidden account for [currency], made on first use. Its id says what it is, so lists can name it. */
    suspend fun account(currency: String): String {
        val user = session.userId(); val t = now()
        db.accounts().owedAccount(currency, user)?.let { return it.id }
        val a = AccountEntity(id = owedId(currency), ownerId = user, name = "Owed to me", subtype = AccountSubtype.OTHER,
            currency = currency, institution = OWED_INSTITUTION, excludeFromReports = true,
            createdAt = t, updatedAt = t, createdBy = user, updatedBy = user)
        db.accounts().upsert(a)
        return a.id
    }

    /** The bill's shares (none for a plain expense). */
    suspend fun sharesFor(billId: String): List<TxnEntity> = db.txns().allBySourceRef(REF + billId)

    /** A typed name as a payee: the one with that name, or a new one. */
    suspend fun payeeFor(name: String): String {
        val n = name.trim()
        db.payees().byName(n)?.let { return it.id }
        val user = session.userId(); val t = now()
        val p = PayeeEntity(newId(), user, n, null, t, t, user, user)
        db.payees().upsert(p)
        return p.id
    }

    /**
     * Makes bill [billId]'s shares exactly [shares] (amounts above zero), paid from [fromAccountId] on [date]. Shares
     * that stay keep their entry (same id), so their history and sync stay one row. Returns the ids now deleted.
     */
    suspend fun saveShares(billId: String, fromAccountId: String, currency: String, date: Long, title: String, shares: List<ShareDraft>): List<String> =
        db.withTransaction {
            val old = sharesFor(billId).toMutableList()
            val owed = if (shares.isEmpty()) null else account(currency)
            shares.filter { it.amount > 0 }.forEach { s ->
                val payee = if (s.personId == null) s.payeeId ?: payeeFor(s.name) else null
                val reuse = old.firstOrNull { (s.personId != null && it.spentBy == s.personId) || (payee != null && it.payeeId == payee) }
                    ?.also { old.remove(it) }
                txns.save(TxnDraft(
                    id = reuse?.id ?: newId(), type = TxnType.TRANSFER, accountId = fromAccountId, toAccountId = owed,
                    // "Momo · Ram": the list shows whose share it is without looking anyone up.
                    amount = s.amount, date = date, title = listOf(title.trim(), s.name.trim()).filter { it.isNotEmpty() }.joinToString(" · "),
                    spentBy = s.personId, payeeId = payee, sourceRef = REF + billId,
                ))
            }
            old.forEach { txns.delete(it.id) }
            old.map { it.id }
        }

    /** Removes bill [billId]'s shares (the bill was deleted); returns their ids for Undo. */
    suspend fun deleteShares(billId: String): List<String> {
        val ids = sharesFor(billId).map { it.id }
        ids.forEach { txns.delete(it) }
        return ids
    }

    /** [party] paid back [amount] into [intoAccountId] on [date] (a transfer out of the owed account). */
    suspend fun settle(party: OwedParty, currency: String, amount: Long, intoAccountId: String, date: Long, title: String): String {
        require(amount > 0)
        return txns.save(TxnDraft(
            type = TxnType.TRANSFER, accountId = account(currency), toAccountId = intoAccountId, amount = amount, date = date,
            title = title, spentBy = party.personId, payeeId = party.payeeId, sourceRef = SETTLE_REF,
        ))
    }

    /** [share]'s person paid back [amount] of it into [intoAccountId] on [date]: a payback tied to that share's bill. */
    suspend fun settleShare(share: ShareStatus, amount: Long, intoAccountId: String, date: Long, title: String): String {
        require(amount > 0)
        return txns.save(TxnDraft(
            type = TxnType.TRANSFER, accountId = account(share.currency), toAccountId = intoAccountId, amount = amount, date = date,
            title = title, spentBy = share.personId, payeeId = if (share.personId == null) share.payeeId else null,
            sourceRef = share.billId?.let { SETTLE_BILL + it } ?: SETTLE_REF,
        ))
    }

    /** Records [g] as paid back into [intoAccountId] on [date]; returns the first entry's id. */
    suspend fun settle(g: PaybackGuess, currency: String, amount: Long, intoAccountId: String, date: Long, title: String): String =
        db.withTransaction {
            if (g.shares.isEmpty()) settle(g.party!!, currency, amount, intoAccountId, date, title)
            else g.shares.map { settleShare(it, it.left, intoAccountId, date, title) }.first()
        }

    /** Total owed to me in [currency] across everyone (what still counts toward net worth). */
    suspend fun total(currency: String): Long = views.first().filter { it.currency == currency }.sumOf { it.balance }

    companion object {
        const val REF = "owed:"
        const val SETTLE_REF = "owed-paid"
        /** sourceRef of a payback saved on a bill: this prefix and the bill's id. */
        const val SETTLE_BILL = "$SETTLE_REF:"
        /** Ids before 0.3.35 ("owed-NPR-<uuid>"): not UUIDs, so sync kept them and every share on the phone. */
        const val OWED_PREFIX = "owed-"
        private const val MARK = "00000eed-"
        /** 00000eed-HHHH-00HH-…: a valid UUID carrying the currency's letters in hex; never a v4 UUID (third group starts 4). */
        private val OWED_UUID = Regex("""^00000eed-[0-9a-f]{4}-00[0-9a-f]{2}-[0-9a-f]{4}-[0-9a-f]{12}$""")

        /** A new owed account id for [currency] (three letters), unique by its random tail. */
        fun owedId(currency: String): String {
            val h = currency.uppercase().padEnd(3, 'X').take(3).map { "%02x".format(it.code and 0xff) }
            val r = java.util.UUID.randomUUID().toString().replace("-", "").takeLast(16)
            return "$MARK${h[0]}${h[1]}-00${h[2]}-${r.take(4)}-${r.drop(4)}"
        }

        /** Whether [accountId] is a hidden "Owed to me" account. */
        fun isOwed(accountId: String?): Boolean = accountId != null && (OWED_UUID.matches(accountId) || accountId.startsWith(OWED_PREFIX))

        /** "NPR" from an owed account id. */
        fun currencyOf(accountId: String): String =
            if (accountId.startsWith(OWED_PREFIX)) accountId.removePrefix(OWED_PREFIX).substringBefore('-')
            else (accountId.substring(9, 13) + accountId.substring(16, 18)).chunked(2).map { it.toInt(16).toChar() }.joinToString("")
    }
}
