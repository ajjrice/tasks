package org.tasks.data.entity

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The dirty gate for CalDAV pushes. A field that rides the VTODO but is missing from
 * caldavUpToDate never marks the row dirty, so a settings-only change never pushes —
 * the server keeps the stale value and unrelated pushes from other devices re-stamp
 * their own copies. This bit Alex on repeatFrom (X-TASKS-REPEAT-FROM kept reverting
 * across devices, 2026-12-08).
 */
class TaskCaldavDirtyTest {

    @Test
    fun repeatFromOnlyChangeIsDirty() {
        val original = Task().apply { repeatFrom = Task.RepeatFrom.DUE_DATE }
        val changed = original.copy().apply { repeatFrom = Task.RepeatFrom.COMPLETION_DATE }
        assertFalse(changed.caldavUpToDate(original))
    }

    @Test
    fun unchangedTaskIsUpToDate() {
        val original = Task().apply { repeatFrom = Task.RepeatFrom.COMPLETION_DATE }
        val same = original.copy()
        assertTrue(same.caldavUpToDate(original))
    }

    @Test
    fun projectRulesOnlyChangeIsDirty() {
        val original = Task()
        val changed = original.copy().apply { projectRules = "sequential" }
        assertFalse(changed.caldavUpToDate(original))
    }

    @Test
    fun nullOriginalIsDirty() {
        assertFalse(Task().caldavUpToDate(null))
    }
}
