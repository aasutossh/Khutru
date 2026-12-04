package app.khutru.ui

import app.khutru.settings.Feature
import app.khutru.settings.Features
import app.khutru.ui.home.HomeLayout
import app.khutru.ui.home.HomeWidget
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

    @Test fun aSwitchedOffFeatureHidesItsWidgetEverywhere() {
        val noBudgets = Features(setOf(Feature.BUDGETS))
        assertFalse(HomeWidget.BUDGETS in HomeLayout.DEFAULT.shown(noBudgets))
        assertFalse(HomeWidget.BUDGETS in HomeLayout.DEFAULT.toggle(HomeWidget.BUDGETS).addable(noBudgets))
    }
}
