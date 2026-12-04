package app.khutru.ui.home

import app.khutru.settings.Feature
import app.khutru.settings.Features

/**
 * The ready-made widgets Home can show. Each can be shown or hidden and moved (Edit home); one tied to a feature
 * disappears with it. [defaultOn] is the layout a new user starts with.
 */
enum class HomeWidget(val title: String, val description: String, val feature: Feature?, val defaultOn: Boolean) {
    ATTENTION("Needs attention", "Entries and balances to fix", null, true),
    REVIEW("Bank SMS to review", "Bank messages waiting", Feature.SMS, true),
    PAYDAY("Payday", "Next payday and take-home", Feature.SALARY, true),
    FLOW("Spent & came in", "This month against last month", null, true),
    CATEGORIES("Where it went", "Spending by category", null, true),
    ACCOUNTS("Accounts", "Balances", null, true),
    BUDGETS("Budgets", "Each limit and what's left", Feature.BUDGETS, true),
    UPCOMING("Coming up", "Bills, EMIs and subscriptions due", Feature.RECURRING, true),
    PEOPLE("Who spent", "Spending by person", Feature.SPENT_BY, true),
    RECENT("Recent entries", "Latest entries", null, true),
    TAG("Active tag", "Total for the current trip or event", Feature.TAGS, false),
    TREND("6-month trend", "Came in and spent, month by month", null, false),
    HEATMAP("Daily spending", "This month as a calendar", null, false),
    NET_WORTH("Net worth", "What you have minus what you owe", null, false),
}

/**
 * Home's widgets in order, each on or off, and whether the greeting shows. Stored as "FLOW:1,BUDGETS:0,…,GREETING:0";
 * widgets added in later versions are appended.
 */
data class HomeLayout(val items: List<Pair<HomeWidget, Boolean>>, val greeting: Boolean = true) {
    fun encode(): String = items.joinToString(",") { (w, on) -> w.name + ":" + (if (on) 1 else 0) } + (if (greeting) "" else ",$GREETING:0")

    fun toggleGreeting() = copy(greeting = !greeting)

    /** Widgets to draw, in order: switched on, and their feature (if any) in use. */
    fun shown(features: Features): List<HomeWidget> = items.filter { (w, on) -> on && available(w, features) }.map { it.first }
    /** Widgets that could be added (off, feature in use). */
    fun addable(features: Features): List<HomeWidget> = items.filter { (w, on) -> !on && available(w, features) }.map { it.first }

    fun toggle(w: HomeWidget) = copy(items = items.map { if (it.first == w) w to !it.second else it })

    /** Moves [w] one place up (by -1) or down (by +1) among the widgets on Home, skipping hidden ones. */
    fun move(w: HomeWidget, by: Int, features: Features): HomeLayout {
        val shown = shown(features)
        val i = shown.indexOf(w); val j = i + by
        if (i < 0 || j !in shown.indices) return this
        val other = shown[j]
        val list = items.toMutableList()
        val a = list.indexOfFirst { it.first == w }; val b = list.indexOfFirst { it.first == other }
        val t = list[a]; list[a] = list[b]; list[b] = t
        return copy(items = list)
    }

    /** Puts [w] where [target] is (dragging [w] onto [target]'s place); the others shift by one. */
    fun moveTo(w: HomeWidget, target: HomeWidget): HomeLayout {
        if (w == target) return this
        val list = items.toMutableList()
        val from = list.indexOfFirst { it.first == w }; val to = list.indexOfFirst { it.first == target }
        if (from < 0 || to < 0) return this
        list.add(to, list.removeAt(from))
        return copy(items = list)
    }

    companion object {
        private fun available(w: HomeWidget, f: Features) = w.feature == null || f[w.feature]

        private const val GREETING = "GREETING"

        val DEFAULT = HomeLayout(HomeWidget.entries.map { it to it.defaultOn })

        fun parse(s: String?): HomeLayout {
            if (s.isNullOrBlank()) return DEFAULT
            val seen = LinkedHashMap<HomeWidget, Boolean>()
            var greeting = true
            s.split(',').forEach { part ->
                val (name, on) = part.split(':').let { it.getOrNull(0) to it.getOrNull(1) }
                if (name == GREETING) greeting = on == "1"
                HomeWidget.entries.firstOrNull { it.name == name }?.let { w -> if (w !in seen) seen[w] = on == "1" }
            }
            // Widgets added in later versions go to the end, except Needs attention, which belongs at the top.
            val attentionNew = HomeWidget.ATTENTION !in seen
            HomeWidget.entries.forEach { w -> if (w !in seen) seen[w] = w.defaultOn }
            val items = seen.map { it.key to it.value }
            return HomeLayout(if (attentionNew) items.sortedBy { it.first != HomeWidget.ATTENTION } else items, greeting)
        }
    }
}
