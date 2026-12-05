package app.khutru.ui.txn

import app.khutru.ui.i18n.t

/**
 * A question a new entry can ask, one at a time, before the full form (Settings → Quick add steps). The English is
 * written here; [title], [description] and [prompt] give it in the app's language.
 */
enum class AddStep(private val titleEn: String, private val descriptionEn: String, private val promptEn: String) {
    TITLE("Title", "Momo, Rent, Salary…", "Enter title"),
    CATEGORY("Category", "Skipped when the title already tells", "Select category"),
    AMOUNT("Amount", "With the account it was paid from", "Enter amount"),
    ACCOUNT("Account", "The account on its own", "Choose account"),
    DATE("Date", "Today, yesterday or another day", "Pick the day"),
    TIME("Time", "Now or another time", "Pick the time"),
    NOTE("Note", "A line of detail", "Add a note"),
    SPENT_BY("Spent by", "Who in the family spent it", "Who spent it");

    val title: String get() = t(titleEn)
    val description: String get() = t(descriptionEn)
    val prompt: String get() = t(promptEn)
}

/**
 * Which steps a new entry asks for, in order. [enabled] off: + opens the full form. [addImmediately]: the entry is
 * saved after the last step; otherwise the full form opens, filled in, to check and Save.
 * Stored as "TITLE,CATEGORY,AMOUNT|1|1" (steps | add immediately | enabled).
 */
data class AddSteps(
    val steps: List<AddStep> = DEFAULT_STEPS,
    val addImmediately: Boolean = true,
    val enabled: Boolean = true,
) {
    fun encode(): String = steps.joinToString(",") { it.name } + "|" + (if (addImmediately) 1 else 0) + "|" + (if (enabled) 1 else 0)

    /** Steps that are not asked now and could be added. */
    val available: List<AddStep> get() = AddStep.entries.filter { it !in steps }

    /** Adds [s] at the end, or removes it. */
    fun toggle(s: AddStep) = copy(steps = if (s in steps) steps - s else steps + s)

    /** Moves [s] one place up (-1) or down (+1). */
    fun move(s: AddStep, by: Int): AddSteps {
        val i = steps.indexOf(s); val j = i + by
        if (i < 0 || j !in steps.indices) return this
        return copy(steps = steps.toMutableList().apply { add(j, removeAt(i)) })
    }

    /** Puts [s] where [target] is (dragging [s] onto [target]'s place); the others shift by one. */
    fun moveTo(s: AddStep, target: AddStep): AddSteps {
        val from = steps.indexOf(s); val to = steps.indexOf(target)
        if (s == target || from < 0 || to < 0) return this
        return copy(steps = steps.toMutableList().apply { add(to, removeAt(from)) })
    }

    /** "1) Title › 2) Category › 3) Amount". */
    fun summary(): String = steps.mapIndexed { i, s -> "${i + 1}) ${s.title}" }.joinToString(" › ")

    /** The step to ask after [current] (the first one when null) that [applies] now; null when none is left. */
    fun next(current: AddStep?, applies: (AddStep) -> Boolean): AddStep? {
        val from = current?.let { steps.indexOf(it) + 1 } ?: 0
        return steps.drop(from).firstOrNull(applies)
    }

    /** Whether [current] is the last step that [applies] now. */
    fun isLast(current: AddStep, applies: (AddStep) -> Boolean): Boolean = next(current, applies) == null

    companion object {
        val DEFAULT_STEPS = listOf(AddStep.TITLE, AddStep.CATEGORY, AddStep.AMOUNT)
        val DEFAULT = AddSteps()

        fun parse(s: String?): AddSteps {
            if (s.isNullOrBlank()) return DEFAULT
            val parts = s.split('|')
            val steps = parts[0].split(',').mapNotNull { n -> AddStep.entries.firstOrNull { it.name == n } }.distinct()
            return AddSteps(steps, addImmediately = parts.getOrNull(1) != "0", enabled = parts.getOrNull(2) != "0")
        }
    }
}
