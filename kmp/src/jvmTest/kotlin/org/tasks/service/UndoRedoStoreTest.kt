package org.tasks.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UndoRedoStoreTest {

    private fun action(id: Long) = UndoAction.Restore(listOf(id), "list", 0L, "trash")

    @Test
    fun emptyStoreCantUndoOrRedo() {
        val store = UndoRedoStore()
        assertFalse(store.canUndo)
        assertFalse(store.canRedo)
        assertNull(store.peekUndo())
        assertNull(store.peekRedo())
        assertEquals(emptyList<UndoStep>(), store.undoableSteps())
    }

    @Test
    fun pushThenUndoWalksBackOneStep() {
        val store = UndoRedoStore()
        val second = store.push("two", UndoVerb.DELETED, action(2))
        store.push("one", UndoVerb.DELETED, action(1))
        assertEquals(second.id + 1, store.peekUndo()!!.id)

        store.commitUndo()
        assertEquals(second.id, store.peekUndo()!!.id)
        assertTrue(store.canRedo)
        assertEquals(1, store.redoableCount)
    }

    @Test
    fun pushAfterUndoDropsTheRedoTail() {
        val store = UndoRedoStore()
        store.push("a", UndoVerb.DELETED, action(1))
        store.push("b", UndoVerb.DELETED, action(2))
        store.commitUndo()
        assertTrue(store.canRedo)

        store.push("c", UndoVerb.DELETED, action(3))
        assertFalse(store.canRedo)
        assertEquals("c", store.peekUndo()!!.title)
        store.commitUndo()
        assertEquals("a", store.peekUndo()!!.title)
    }

    @Test
    fun popUndoThroughReturnsNewestFirstAndParksCursor() {
        val store = UndoRedoStore()
        val a = store.push("a", UndoVerb.DELETED, action(1))
        store.push("b", UndoVerb.DELETED, action(2))
        val c = store.push("c", UndoVerb.DELETED, action(3))

        val popped = store.popUndoThrough(a.id)
        assertEquals(listOf("c", "b", "a"), popped.map { it.title })
        assertFalse(store.canUndo)
        assertEquals(3, store.redoableCount)
        // redo replays oldest-first: the first thing to redo is 'a'
        assertEquals(a.id, store.peekRedo()!!.id)
    }

    @Test
    fun popUndoThroughRejectsUnknownAndRedoableIds() {
        val store = UndoRedoStore()
        val a = store.push("a", UndoVerb.DELETED, action(1))
        store.push("b", UndoVerb.DELETED, action(2))
        store.commitUndo() // b is now redoable

        assertEquals(emptyList<UndoStep>(), store.popUndoThrough(9999L))
        assertEquals(emptyList<UndoStep>(), store.popUndoThrough(a.id + 1))
        assertTrue(store.canUndo) // cursor unmoved
    }

    @Test
    fun redoWalksForwardOneStepAtATime() {
        val store = UndoRedoStore()
        store.push("a", UndoVerb.DELETED, action(1))
        store.push("b", UndoVerb.DELETED, action(2))
        store.popUndoThrough(1L)

        store.commitRedo()
        assertEquals("a", store.peekUndo()!!.title)
        store.commitRedo()
        assertEquals("b", store.peekUndo()!!.title)
        assertFalse(store.canRedo)
    }

    @Test
    fun capEvictsOldestAndKeepsCursorSane() {
        val store = UndoRedoStore(maxEntries = 3, visibleCount = 5)
        val ids = (1..4L).map { store.push("t$it", UndoVerb.DELETED, action(it)).id }

        assertEquals(listOf("t4", "t3", "t2"), store.undoableSteps().map { it.title })
        store.popUndoThrough(ids[1]) // oldest retained is t2
        assertFalse(store.canUndo)
        assertEquals(3, store.redoableCount)
    }

    @Test
    fun visibleCountLimitsTheMenuNotTheHistory() {
        val store = UndoRedoStore(maxEntries = 20, visibleCount = 5)
        (1..8L).forEach { store.push("t$it", UndoVerb.DELETED, action(it)) }
        assertEquals(5, store.undoableSteps().size)
        assertEquals("t8", store.undoableSteps().first().title)
        assertEquals("t4", store.undoableSteps().last().title)
    }

    @Test
    fun markInvalidKeepsStepInPlace() {
        val store = UndoRedoStore()
        val a = store.push("a", UndoVerb.DELETED, action(1))
        store.push("b", UndoVerb.DELETED, action(2))

        store.markInvalid(a.id)
        assertTrue(store.undoableSteps().last().invalid)
        assertTrue(store.canUndo)
        assertEquals(2, store.popUndoThrough(a.id).size)
    }

    @Test
    fun clearResetsEverything() {
        val store = UndoRedoStore()
        store.push("a", UndoVerb.DELETED, action(1))
        store.clear()
        assertFalse(store.canUndo)
        assertFalse(store.canRedo)
        // ids stay unique across clear
        val after = store.push("b", UndoVerb.DELETED, action(2))
        assertEquals(2L, after.id)
    }
}
