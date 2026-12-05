package app.khutru.ui

import app.khutru.settings.Feature
import app.khutru.settings.Features
import app.khutru.ui.home.AccountSort
import app.khutru.ui.home.AccountsOptions
import app.khutru.ui.home.BalanceLineOptions
import app.khutru.ui.home.BudgetsOptions
import app.khutru.ui.home.CategoryOptions
import app.khutru.ui.home.HomeLayout
import app.khutru.ui.home.HomeWidget
import app.khutru.ui.home.LineTime
import app.khutru.ui.home.RecentOptions
import app.khutru.ui.home.SummaryPeriod
import app.khutru.ui.home.accountsOptions
import app.khutru.ui.home.balanceLine
import app.khutru.ui.home.budgetsOptions
import app.khutru.ui.home.categoryOptions
import app.khutru.ui.home.recentOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeLayoutTest {
    private val all = Features()

    @Test fun newUsersGetTheDefaultsAndUnknownOrLaterWidgetsAreHandled() {
        assertEquals(HomeLayout.DEFAULT, HomeLayout.parse(null))
        // Saved by an older version: only two widgets, one unknown. The rest come after, at their defaults, except
        // Needs attention, which goes first.
        val l = HomeLayout.parse("RECENT:1,GONE:1,FLOW:0")
        assertEquals(listOf(HomeWidget.ATTENTION, HomeWidget.RECENT, HomeWidget.FLOW), l.items.take(3).map { it.first })
        assertFalse(l.items[2].second)
        assertEquals(HomeWidget.entries.size, l.items.size)
        assertEquals(l, HomeLayout.parse(l.encode()))
    }

    @Test fun hideShowAndMoveAmongShownWidgets() {
        var l = HomeLayout.DEFAULT
        assertTrue(HomeWidget.NET_WORTH in l.addable(all))
        l = l.toggle(HomeWidget.NET_WORTH)
        assertTrue(HomeWidget.NET_WORTH in l.shown(all))
        // CATEGORIES moves above FLOW.
        l = l.move(HomeWidget.CATEGORIES, -1, all)
        val shown = l.shown(all)
        assertEquals(shown.indexOf(HomeWidget.FLOW) - 1, shown.indexOf(HomeWidget.CATEGORIES))
        // The first shown widget cannot move up.
        assertEquals(l, l.move(shown.first(), -1, all))
    }

    @Test fun draggingAWidgetOntoAnotherPutsItThere() {
        val l = HomeLayout.DEFAULT
        val shown = l.shown(all)
        // Drag the last shown widget onto the first: it becomes first, the rest move down one.
        val moved = l.moveTo(shown.last(), shown.first()).shown(all)
        assertEquals(listOf(shown.last()) + shown.dropLast(1), moved)
        // Dragging the first onto the last makes it last, and the order survives saving.
        val down = l.moveTo(shown.first(), shown.last())
        assertEquals(shown.drop(1) + shown.first(), down.shown(all))
        assertEquals(down, HomeLayout.parse(down.encode()))
    }

    @Test fun greetingSwitchSurvivesSavingAndMoves() {
        assertTrue(HomeLayout.DEFAULT.greeting)
        val off = HomeLayout.DEFAULT.toggleGreeting()
        assertFalse(HomeLayout.parse(off.encode()).greeting)
        assertFalse(off.toggle(HomeWidget.BUDGETS).greeting)
        assertTrue(HomeLayout.parse(HomeLayout.DEFAULT.encode()).greeting)
    }

    @Test fun cardOptionsAreSavedAfterTheFlagAndOldStringsStillRead() {
        // A string from before options existed reads with no options at all.
        val old = HomeLayout.parse("RECENT:1,FLOW:0,GREETING:0")
        assertTrue(old.options.isEmpty())
        assertFalse(old.greeting)
        // Cards as they come store nothing extra, so the standard layout's string is unchanged.
        assertFalse(HomeLayout.DEFAULT.encode().contains("="))

        val line = BalanceLineOptions(accounts = setOf("b", "a"), time = LineTime.RANGE,
            from = java.time.LocalDate.of(2026, 1, 1), to = java.time.LocalDate.of(2026, 3, 1))
        val l = HomeLayout.DEFAULT.withOptions(HomeWidget.BALANCE_LINE, line.toMap())
            .withOptions(HomeWidget.RECENT, RecentOptions(count = 10, hideTransfers = true).toMap())
            .toggle(HomeWidget.RECENT)
        val s = l.encode()
        assertTrue(s.contains("BALANCE_LINE:1:accts=a|b;time=range;from="))
        assertTrue(s.contains("RECENT:0:count=10;transfers=0"))
        val back = HomeLayout.parse(s)
        assertEquals(l, back)
        assertEquals(line, back.balanceLine())
        assertEquals(RecentOptions(10, true), back.recentOptions())
        // Moving and switching cards keeps their options.
        assertEquals(line, back.moveTo(HomeWidget.BALANCE_LINE, HomeWidget.FLOW).toggle(HomeWidget.BALANCE_LINE).balanceLine())
        // Back to defaults removes the entry.
        assertTrue(HomeWidget.BALANCE_LINE !in back.withOptions(HomeWidget.BALANCE_LINE, BalanceLineOptions().toMap()).options)
    }

    @Test fun unknownOrBadOptionValuesFallBackToDefaults() {
        val l = HomeLayout.parse("CATEGORIES:1:period=decade;kind=income;junk,RECENT:1:count=7,ACCOUNTS:1:sort=balance;accts=x")
        assertEquals(CategoryOptions(SummaryPeriod.MONTH, income = true), l.categoryOptions())
        assertEquals(RecentOptions(), l.recentOptions())
        assertEquals(AccountsOptions(setOf("x"), AccountSort.BALANCE), l.accountsOptions())
        assertEquals(BudgetsOptions(), l.budgetsOptions())
        assertEquals(BalanceLineOptions(), HomeLayout.parse("BALANCE_LINE:1:days=0").balanceLine().copy(days = 30))
        assertEquals(1, HomeLayout.parse("BALANCE_LINE:1:days=0").balanceLine().days)
    }

    @Test fun balanceLineRanges() {
        val today = java.time.LocalDate.of(2026, 12, 5)
        val ad = app.khutru.core.calendar.CalendarMode.AD
        assertEquals(java.time.LocalDate.of(2026, 11, 6), BalanceLineOptions().range(today, ad).start)
        assertEquals(java.time.LocalDate.of(2026, 12, 1), BalanceLineOptions(time = LineTime.MONTH).range(today, ad).start)
        assertEquals(java.time.LocalDate.of(2026, 6, 6), BalanceLineOptions(time = LineTime.MONTHS, months = 6).range(today, ad).start)
        // A range reaching past today stops today.
        val r = BalanceLineOptions(time = LineTime.RANGE, from = today.minusDays(3), to = today.plusDays(10)).range(today, ad)
        assertEquals(today, r.endInclusive)
    }

    @Test fun aSwitchedOffFeatureHidesItsWidgetEverywhere() {
        val noBudgets = Features(setOf(Feature.BUDGETS))
        assertFalse(HomeWidget.BUDGETS in HomeLayout.DEFAULT.shown(noBudgets))
        assertFalse(HomeWidget.BUDGETS in HomeLayout.DEFAULT.toggle(HomeWidget.BUDGETS).addable(noBudgets))
    }
}
