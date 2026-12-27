package app.khutru.data

import app.khutru.data.db.AccountEntity
import app.khutru.data.db.AccountKind

/**
 * The account a new entry, rule or payment starts on: the first one money is spent from, never a loan account or a
 * locked deposit (those sort wherever they were made and are worked from their own pages).
 */
fun List<AccountEntity>.everydayAccountId(): String? =
    (firstOrNull { it.kind != AccountKind.LOAN && !it.locked && !it.archived } ?: firstOrNull())?.id
