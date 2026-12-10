package org.tasks.widget

import com.todoroo.astrid.core.SortHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.tasks.InMemoryDataStore
import org.tasks.preferences.DataStoreQueryPreferences
import org.tasks.preferences.FilterPreferences
import org.tasks.preferences.TasksPreferences

/**
 * "Follow app settings" wiring: with the flag on (default) every sort/group/
 * visibility read delegates to the app preferences the consumer attached -
 * globally, or through the per-filter overrides when per-list sort is enabled.
 * With the flag off the widget's own keys are authoritative.
 */
class WidgetPreferencesFollowSortTest {

    private val tasksPreferences = TasksPreferences(InMemoryDataStore())
    private val appPreferences = DataStoreQueryPreferences(tasksPreferences)

    @Test
    fun `follow mode is the default`() {
        val widget = WidgetPreferences(tasksPreferences, 1)
        assertTrue(widget.followAppSort)
    }

    @Test
    fun `follow reads delegate to the attached app preferences`() {
        appPreferences.sortMode = SortHelper.SORT_ALPHA
        appPreferences.showCompleted = true
        val widget = WidgetPreferences(tasksPreferences, 1).apply {
            attachAppSort(appPreferences, perListSortEnabled = false)
        }
        assertEquals(SortHelper.SORT_ALPHA, widget.sortMode)
        assertTrue(widget.showCompleted)
    }

    @Test
    fun `without wiring follow falls back to the widget own keys`() {
        appPreferences.sortMode = SortHelper.SORT_ALPHA
        val widget = WidgetPreferences(tasksPreferences, 1)
        // follow on but nothing attached: safe fallback, no crash
        assertEquals(SortHelper.SORT_DUE, widget.sortMode)
    }

    @Test
    fun `own mode reads and writes the widget keys only`() {
        appPreferences.sortMode = SortHelper.SORT_ALPHA
        val widget = WidgetPreferences(tasksPreferences, 2).apply {
            attachAppSort(appPreferences, perListSortEnabled = false)
            followAppSort = false
            sortMode = SortHelper.SORT_START
        }
        assertEquals(SortHelper.SORT_START, widget.sortMode)
        // The widget write must not leak into the app preferences
        assertEquals(SortHelper.SORT_ALPHA, appPreferences.sortMode)
    }

    @Test
    fun `writing while following updates the app preferences`() {
        val widget = WidgetPreferences(tasksPreferences, 3).apply {
            attachAppSort(appPreferences, perListSortEnabled = false)
        }
        widget.sortMode = SortHelper.SORT_IMPORTANCE
        assertEquals(SortHelper.SORT_IMPORTANCE, appPreferences.sortMode)
    }

    @Test
    fun `per-list sort follows the widget filter overrides`() {
        appPreferences.sortMode = SortHelper.SORT_ALPHA
        val perFilter = FilterPreferences(appPreferences, tasksPreferences, "list:42")
        perFilter.sortMode = SortHelper.SORT_CREATED

        val widget = WidgetPreferences(tasksPreferences, 4).apply {
            attachAppSort(appPreferences, perListSortEnabled = true)
            attachFilter("list:42")
        }
        assertEquals(SortHelper.SORT_CREATED, widget.sortMode)

        // A different filter (no override yet) falls through to the global value
        widget.attachFilter("list:99")
        assertEquals(SortHelper.SORT_ALPHA, widget.sortMode)
    }

    @Test
    fun `settings state loads effective app values while following`() {
        appPreferences.sortMode = SortHelper.SORT_MODIFIED
        appPreferences.showHidden = true
        val widget = WidgetPreferences(tasksPreferences, 5).apply {
            attachAppSort(appPreferences, perListSortEnabled = false)
        }
        val state = kotlinx.coroutines.runBlocking { widget.loadSettingsState() }
        assertTrue(state.followAppSort)
        assertEquals(SortHelper.SORT_MODIFIED, state.sortMode)
        assertTrue(state.showHidden)
    }

    @Test
    fun `turning follow off through the settings state adopts the app values`() {
        appPreferences.sortMode = SortHelper.SORT_MODIFIED
        appPreferences.groupMode = SortHelper.SORT_LIST
        val widget = WidgetPreferences(tasksPreferences, 6).apply {
            attachAppSort(appPreferences, perListSortEnabled = false)
        }
        val state = kotlinx.coroutines.runBlocking { widget.loadSettingsState() }
        kotlinx.coroutines.runBlocking {
            widget.saveSettingsState(state.copy(followAppSort = false))
        }

        assertFalse(widget.followAppSort)
        // Own keys now carry the values the app was showing at switch time
        assertEquals(SortHelper.SORT_MODIFIED, widget.sortMode)
        assertEquals(SortHelper.SORT_LIST, widget.groupMode)
    }

    @Test
    fun `blocked visibility follows the app while following and defaults to shown in own mode`() {
        appPreferences.showBlocked = false
        val widget = WidgetPreferences(tasksPreferences, 7).apply {
            attachAppSort(appPreferences, perListSortEnabled = false)
        }
        assertFalse(widget.showBlocked)
        widget.followAppSort = false
        assertTrue(widget.showBlocked)
    }
}
