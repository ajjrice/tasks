package org.tasks.compose.split

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.tasks.filters.Filter
import org.tasks.filters.FilterListItem

/**
 * The pure drawer transitions of split-screen lists (SPEC-split-screen-lists.md P1). Kept as
 * plain state tests - the whole point of [SplitTransitions] being pure functions is that the
 * two-pane contract (and the N-pane unlock that reuses it) needs no Compose tree to prove.
 */
class SplitTransitionsTest {

    private class TestFilter(val name: String, val sameKey: String) : Filter() {
        override val sql: String? = null
        override val title: String get() = name
        override fun areItemsTheSame(other: FilterListItem): Boolean =
            other is TestFilter && other.sameKey == sameKey
    }

    private val inbox = TestFilter("Inbox", "inbox")
    private val today = TestFilter("Today", "today")
    private val work = TestFilter("Work", "work")
    // Same identity as [inbox] under a different instance/contents.
    private val inboxCopy = TestFilter("Inbox (copy)", "inbox")

    @Test
    fun ctrlClickWithNoFilterIsInert() {
        assertNull(SplitTransitions.afterCtrlClick(inbox, null, null))
        assertEquals(today, SplitTransitions.afterCtrlClick(inbox, today, null))
    }

    @Test
    fun ctrlClickOnPrimaryLeavesSecondaryUntouched() {
        assertNull(SplitTransitions.afterCtrlClick(inbox, null, inbox))
        assertEquals(today, SplitTransitions.afterCtrlClick(inbox, today, inbox))
        // Identity, not instance: clicking the primary's own row copy is still the primary.
        assertEquals(today, SplitTransitions.afterCtrlClick(inbox, today, inboxCopy))
    }

    @Test
    fun ctrlClickOnCurrentSecondaryRemovesIt() {
        assertNull(SplitTransitions.afterCtrlClick(inbox, today, today))
        assertNull(SplitTransitions.afterCtrlClick(inbox, today, TestFilter("Other", "today")))
    }

    @Test
    fun ctrlClickOnOtherFilterBecomesOrReplacesTheSecondary() {
        assertEquals(today, SplitTransitions.afterCtrlClick(inbox, null, today))
        // Two-pane cap: a third list replaces the secondary rather than adding a pane (P3
        // unlocks N-wide; the container changes, these rules do not).
        assertEquals(work, SplitTransitions.afterCtrlClick(inbox, today, work))
    }

    @Test
    fun primaryTapOnSecondaryCollapsesTheSplit() {
        // The tap promoted that list to primary anyway; keeping it secondary would show the
        // same list twice.
        assertNull(SplitTransitions.afterPrimaryTap(today, today))
        assertNull(SplitTransitions.afterPrimaryTap(inboxCopy, inboxCopy))
    }

    @Test
    fun primaryTapElsewhereKeepsTheSplit() {
        assertEquals(work, SplitTransitions.afterPrimaryTap(work, inbox))
        assertEquals(work, SplitTransitions.afterPrimaryTap(work, null))
        assertNull(SplitTransitions.afterPrimaryTap(null, inbox))
    }

    @Test
    fun dividerDragScalesToTheContainerWidth() {
        // A 100px drag in a 1000px container moves the fraction by exactly 0.1.
        assertEquals(0.6f, SplitLayout.dragFraction(0.5f, 100f, 1000f), 0.0001f)
        assertEquals(0.4f, SplitLayout.dragFraction(0.5f, -100f, 1000f), 0.0001f)
        // An unmeasured container (0 width) must never move the divider.
        assertEquals(0.5f, SplitLayout.dragFraction(0.5f, 500f, 0f), 0.0001f)
    }

    @Test
    fun dividerDragClampsSoNeitherPaneIsStarved() {
        assertEquals(SplitLayout.MAX_FRACTION, SplitLayout.dragFraction(0.5f, 100_000f, 1000f), 0.0001f)
        assertEquals(SplitLayout.MIN_FRACTION, SplitLayout.dragFraction(0.5f, -100_000f, 1000f), 0.0001f)
        assertEquals(SplitLayout.DEFAULT_FRACTION, SplitLayout.clamp(SplitLayout.DEFAULT_FRACTION), 0.0001f)
    }
}
