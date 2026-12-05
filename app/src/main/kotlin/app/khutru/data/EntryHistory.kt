package app.khutru.data

import app.khutru.ui.i18n.t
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
        if (before == null) return (if (after.status == "DUE") t("Added as due") else t("Created")) to listOf(
            t("{0} of {1} on {2}", t(after.type.lowercase().replaceFirstChar { it.uppercase() }), n.money(after.amount), n.date(after.date)))
        if (!before.deleted && after.deleted) return t("Deleted") to emptyList()
        if (before.deleted && !after.deleted) return t("Restored") to emptyList()
        val c = mutableListOf<String>()
        fun <T> diff(label: String, a: T, b: T, show: (T) -> String) { if (a != b) c += "${t(label)}: ${show(a)} → ${show(b)}" }
        diff("Type", before.type, after.type) { t(it.lowercase()) }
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
            after.recurringId == null -> t("No longer a recurring payment")
            else -> t("Recurring payment for {0}", after.occurrence?.let { n.date(java.time.LocalDate.ofEpochDay(it).atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()) } ?: "—")
        }
        val action = when {
            before.status != after.status && after.status == "POSTED" -> t("Posted")
            before.status != after.status && after.status == "SKIPPED" -> t("Skipped")
            else -> t("Edited")
        }
        return action to c
    }
}
