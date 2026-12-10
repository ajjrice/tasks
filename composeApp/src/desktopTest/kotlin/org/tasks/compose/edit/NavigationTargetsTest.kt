package org.tasks.compose.edit

import kotlinx.coroutines.runBlocking
import org.tasks.data.entity.Task
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Oracle-table coverage for the edit-pane Navigation section
 * (SPEC-edit-pane-navigation.md 2.3 + tests section).
 */
class NavigationTargetsTest {

    private fun rows(vararg ids: Long): Map<Long, Task> =
        ids.associateWith { id ->
            Task().also { it.id = id; it.uuid = "uuid-$id" }
        }


    private fun fetchFor(vararg ids: Long): suspend (Long) -> Task? {
        val table = rows(*ids)
        return { table[it] }
    }

    @Test
    fun middleSiblingGetsBothDirectionsPlusParentAndChild() = runBlocking {
        val targets = navigationTargets(
            siblings = listOf(10, 11, 12),
            selfId = 11,
            parent = 5,
            children = listOf(20, 21),
            fetch = fetchFor(10, 11, 12, 5, 20, 21),
        )
        assertEquals(10L, targets.previousSibling?.id)
        assertEquals(12L, targets.nextSibling?.id)
        assertEquals(5L, targets.parent?.id)
        assertEquals(20L, targets.firstChild?.id)
    }

    @Test
    fun firstSiblingGreysUp() = runBlocking {
        val targets = navigationTargets(
            siblings = listOf(10, 11, 12),
            selfId = 10,
            parent = 5,
            children = emptyList(),
            fetch = fetchFor(10, 11, 12, 5),
        )
        assertNull(targets.previousSibling)
        assertEquals(11L, targets.nextSibling?.id)
    }

    @Test
    fun lastSiblingGreysDown() = runBlocking {
        val targets = navigationTargets(
            siblings = listOf(10, 11, 12),
            selfId = 12,
            parent = 5,
            children = emptyList(),
            fetch = fetchFor(10, 11, 12, 5),
        )
        assertEquals(11L, targets.previousSibling?.id)
        assertNull(targets.nextSibling)
    }

    @Test
    fun onlyChildGreysBothSiblings() = runBlocking {
        val targets = navigationTargets(
            siblings = listOf(11),
            selfId = 11,
            parent = 5,
            children = emptyList(),
            fetch = fetchFor(11, 5),
        )
        assertNull(targets.previousSibling)
        assertNull(targets.nextSibling)
        assertEquals(5L, targets.parent?.id)
        assertNull(targets.firstChild)
    }

    @Test
    fun topLevelWithoutListOnlyGetsFirstChild() = runBlocking {
        // parentless + no list context: siblings empty -> up/down greyed,
        // left greyed (no parent row), right follows children.
        val targets = navigationTargets(
            siblings = emptyList(),
            selfId = 7,
            parent = 0,
            children = listOf(30),
            fetch = fetchFor(7, 30),
        )
        assertNull(targets.previousSibling)
        assertNull(targets.nextSibling)
        assertNull(targets.parent)
        assertEquals(30L, targets.firstChild?.id)
    }

    @Test
    fun topLevelWalksListOrderSiblings() = runBlocking {
        val targets = navigationTargets(
            siblings = listOf(7, 8, 9),
            selfId = 8,
            parent = 0,
            children = emptyList(),
            fetch = fetchFor(7, 8, 9),
        )
        assertEquals(7L, targets.previousSibling?.id)
        assertEquals(9L, targets.nextSibling?.id)
        assertNull(targets.parent)
    }

    @Test
    fun leafGreysRight() = runBlocking {
        val targets = navigationTargets(
            siblings = listOf(10, 11),
            selfId = 10,
            parent = 5,
            children = emptyList(),
            fetch = fetchFor(10, 11, 5),
        )
        assertNull(targets.firstChild)
    }

    @Test
    fun selfMissingFromSiblingsGreysBothDirections() = runBlocking {
        // stale walk list (e.g. task just moved): indexOf == -1 -> no walk.
        val targets = navigationTargets(
            siblings = listOf(10, 11),
            selfId = 99,
            parent = 5,
            children = emptyList(),
            fetch = fetchFor(10, 11, 5),
        )
        assertNull(targets.previousSibling)
        assertNull(targets.nextSibling)
    }

    @Test
    fun missingRowGreysDirectionNotStrands() = runBlocking {
        // sibling id present in the walk list but fetch returns null
        val targets = navigationTargets(
            siblings = listOf(10, 11),
            selfId = 10,
            parent = 5,
            children = listOf(20),
            fetch = fetchFor(10, 5), // 11 and 20 unresolvable
        )
        assertNull(targets.nextSibling)
        assertNull(targets.firstChild)
        assertEquals(5L, targets.parent?.id)
    }

    @Test
    fun draftHasNothing() = runBlocking {
        val targets = navigationTargets(
            siblings = emptyList(),
            selfId = 0,
            parent = 0,
            children = emptyList(),
            fetch = fetchFor(),
        )
        assertEquals(true, targets.isEmpty)
    }
}
