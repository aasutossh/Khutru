package app.khutru.core.rules

import app.khutru.core.sms.Direction
import app.khutru.core.sms.ParsedTxn
import app.khutru.core.sms.PatternKind
import kotlin.math.abs

/** A pending candidate or an existing transaction, reduced to what matching needs. */
data class MatchEntry(
    val id: String,
    val amountMinor: Long,
    val direction: Direction,
    val occurredAt: Long,
    val accountId: String? = null,
    val institution: String? = null,
    val kind: PatternKind? = null,
    val ref: String? = null,
)

enum class SuggestionType { DUPLICATE, TRANSFER }

/**
 * For DUPLICATE: [fromId] is the new entry and [toId] the existing one it duplicates.
 * For TRANSFER: [fromId] is the debited side and [toId] the credited side.
 * [autoMerge] is true only when [score] reaches the matcher threshold; callers must otherwise ask the user.
 */
data class MatchSuggestion(
    val type: SuggestionType,
    val fromId: String,
    val toId: String,
    val score: Double,
    val autoMerge: Boolean,
    val reason: String,
)

class TxnMatcher(
    val windowMillis: Long = 10 * 60_000L,
    val autoMergeThreshold: Double = 0.9,
) {
    /** Suggestions for [candidate] against [recent], best first. Never mutates or merges anything. */
    fun suggest(candidate: MatchEntry, recent: List<MatchEntry>): List<MatchSuggestion> =
        recent.asSequence()
            .filter { it.id != candidate.id && it.amountMinor == candidate.amountMinor }
            .flatMap { listOfNotNull(duplicate(candidate, it), transfer(candidate, it)) }
            .sortedByDescending { it.score }
            .toList()

    private fun duplicate(c: MatchEntry, o: MatchEntry): MatchSuggestion? {
        if (c.direction != o.direction) return null
        val refMatch = !c.ref.isNullOrBlank() && c.ref.equals(o.ref, ignoreCase = true)
        if (refMatch) return suggestion(SuggestionType.DUPLICATE, c.id, o.id, 0.97, "same reference ${c.ref}")
        val dt = abs(c.occurredAt - o.occurredAt)
        if (dt > windowMillis) return null
        val sameAccount = c.accountId != null && c.accountId == o.accountId
        val sameInstitution = c.institution != null && c.institution.equals(o.institution, ignoreCase = true)
        if (!sameAccount && !sameInstitution) return null
        val score = 0.55 + 0.3 * (1 - dt.toDouble() / windowMillis) + if (sameAccount) 0.05 else 0.0
        return suggestion(SuggestionType.DUPLICATE, c.id, o.id, score, "same amount and account/institution within ${dt / 1000}s")
    }

    private fun transfer(c: MatchEntry, o: MatchEntry): MatchSuggestion? {
        if (c.direction == o.direction) return null
        val dt = abs(c.occurredAt - o.occurredAt)
        if (dt > windowMillis) return null
        val differentAccount = c.accountId != null && o.accountId != null && c.accountId != o.accountId
        val differentInstitution = c.institution != null && o.institution != null &&
            !c.institution.equals(o.institution, ignoreCase = true)
        if (!differentAccount && !differentInstitution) return null
        val (from, to) = if (c.direction == Direction.DEBIT) c to o else o to c
        val pairBonus = when {
            from.kind == PatternKind.BANK && to.kind == PatternKind.WALLET -> 0.3
            from.kind == PatternKind.WALLET && to.kind == PatternKind.BANK -> 0.2
            else -> 0.1
        }
        // Capped at 0.85 so a transfer proposal always needs the user's confirmation at the default threshold.
        val score = 0.4 + pairBonus + 0.15 * (1 - dt.toDouble() / windowMillis)
        return suggestion(
            SuggestionType.TRANSFER, from.id, to.id, score,
            "debit and credit of the same amount on different accounts within ${dt / 1000}s",
        )
    }

    private fun suggestion(type: SuggestionType, from: String, to: String, score: Double, reason: String) =
        MatchSuggestion(type, from, to, score, score >= autoMergeThreshold, reason)
}

fun ParsedTxn.toMatchEntry(id: String, accountId: String? = null): MatchEntry =
    MatchEntry(id, amountMinor, direction, occurredAt, accountId, institution, kind, ref)
