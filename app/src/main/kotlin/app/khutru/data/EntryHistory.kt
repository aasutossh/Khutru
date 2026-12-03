package app.khutru.data

import kotlinx.serialization.json.Json

/** Names and formatting used to describe changes in words. */
class HistoryNames(
    val account: (String?) -> String,
    val category: (String?) -> String,
    val person: (String?) -> String,
    val money: (Long) -> String,
    val date: (Long) -> String,
)

object EntryHistory {
    private val json = Json { ignoreUnknownKeys = true }

    fun decode(raw: String?): EntrySnapshot? = raw?.let { runCatching { json.decodeFromString(EntrySnapshot.serializer(), it) }.getOrNull() }

    /** Describes the change from [before] to [after]; [before] is null when the entry was created. */
    fun describe(before: EntrySnapshot?, after: EntrySnapshot, n: HistoryNames): Pair<String, List<String>> {
        if (before == null) return (if (after.status == "DUE") "Added as due" else "Created") to listOf(
            "${after.type.lowercase().replaceFirstChar { it.uppercase() }} of ${n.money(after.amount)} on ${n.date(after.date)}")
        if (!before.deleted && after.deleted) return "Deleted" to emptyList()
        if (before.deleted && !after.deleted) return "Restored" to emptyList()
        val c = mutableListOf<String>()
        fun <T> diff(label: String, a: T, b: T, show: (T) -> String) { if (a != b) c += "$label: ${show(a)} → ${show(b)}" }
        diff("Type", before.type, after.type) { it.lowercase() }
        diff("Amount", before.amount, after.amount, n.money)
        diff("Received", before.toAmount, after.toAmount) { it?.let(n.money) ?: "—" }
        diff("Account", before.accountId, after.accountId, n.account)
        diff("To account", before.toAccountId, after.toAccountId, n.account)
        diff("Date", before.date, after.date, n.date)
        diff("Title", before.title, after.title) { it.ifBlank { "—" } }
        diff("Note", before.note, after.note) { it?.ifBlank { null } ?: "—" }
        diff("Category", before.categories, after.categories) { l -> if (l.isEmpty()) "—" else l.joinToString(" + ") { n.category(it) } }
        diff("Spent by", before.spentBy, after.spentBy, n.person)
        if (before.recurringId != after.recurringId || before.occurrence != after.occurrence) c += when {
            after.recurringId == null -> "No longer a recurring payment"
            else -> "Recurring payment for " + (after.occurrence?.let { n.date(java.time.LocalDate.ofEpochDay(it).atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()) } ?: "—")
        }
        val action = when {
            before.status != after.status && after.status == "POSTED" -> "Posted"
            before.status != after.status && after.status == "SKIPPED" -> "Skipped"
            else -> "Edited"
        }
        return action to c
    }
}
