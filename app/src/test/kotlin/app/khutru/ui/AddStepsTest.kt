package app.khutru.ui

import app.khutru.ui.txn.AddStep
import app.khutru.ui.txn.AddSteps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AddStepsTest {
    @Test fun defaultsAreTitleCategoryAmountAddedAtOnce() {
        val d = AddSteps.parse(null)
        assertEquals(listOf(AddStep.TITLE, AddStep.CATEGORY, AddStep.AMOUNT), d.steps)
        assertTrue(d.enabled)
        assertTrue(d.addImmediately)
        assertEquals("1) Title › 2) Category › 3) Amount", d.summary())
    }

    @Test fun savedStepsSurviveAndUnknownOnesAreDropped() {
        val a = AddSteps(listOf(AddStep.AMOUNT, AddStep.NOTE), addImmediately = false, enabled = false)
        assertEquals(a, AddSteps.parse(a.encode()))
        assertEquals(listOf(AddStep.AMOUNT, AddStep.TITLE), AddSteps.parse("AMOUNT,GONE,TITLE,AMOUNT|1|1").steps)
        // All steps removed is kept as empty, not reset to the defaults.
        assertEquals(emptyList<AddStep>(), AddSteps.parse(AddSteps(emptyList()).encode()).steps)
    }

    @Test fun addRemoveAndMove() {
        var a = AddSteps.DEFAULT
        assertTrue(AddStep.DATE in a.available)
        a = a.toggle(AddStep.DATE)
        assertEquals(AddStep.DATE, a.steps.last())
        assertFalse(AddStep.DATE in a.available)
        a = a.toggle(AddStep.CATEGORY)
        assertEquals(listOf(AddStep.TITLE, AddStep.AMOUNT, AddStep.DATE), a.steps)
        assertEquals(listOf(AddStep.AMOUNT, AddStep.TITLE, AddStep.DATE), a.move(AddStep.AMOUNT, -1).steps)
        assertEquals(a, a.move(AddStep.TITLE, -1))
        assertEquals(a, a.move(AddStep.DATE, 1))
    }

    @Test fun draggingAStepOntoAnotherPutsItThere() {
        val a = AddSteps.DEFAULT
        assertEquals(listOf(AddStep.AMOUNT, AddStep.TITLE, AddStep.CATEGORY), a.moveTo(AddStep.AMOUNT, AddStep.TITLE).steps)
        assertEquals(listOf(AddStep.CATEGORY, AddStep.AMOUNT, AddStep.TITLE), a.moveTo(AddStep.TITLE, AddStep.AMOUNT).steps)
        assertEquals(a, a.moveTo(AddStep.TITLE, AddStep.NOTE))
    }

    @Test fun stepsThatDoNotApplyAreSkipped() {
        val a = AddSteps.DEFAULT
        val all: (AddStep) -> Boolean = { true }
        assertEquals(AddStep.TITLE, a.next(null, all))
        assertEquals(AddStep.CATEGORY, a.next(AddStep.TITLE, all))
        // The title set the category (or it is a transfer): straight to the amount, which is then the last step.
        val noCategory: (AddStep) -> Boolean = { it != AddStep.CATEGORY }
        assertEquals(AddStep.AMOUNT, a.next(AddStep.TITLE, noCategory))
        assertTrue(a.isLast(AddStep.AMOUNT, noCategory))
        assertFalse(a.isLast(AddStep.TITLE, noCategory))
        assertNull(AddSteps(emptyList()).next(null, all))
    }
}
