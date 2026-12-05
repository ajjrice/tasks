package org.tasks.preferences

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.tasks.InMemoryDataStore

class FilterPreferencesTest {

    private val store = InMemoryDataStore()
    private val tasksPreferences = TasksPreferences(store)
    private val global = DataStoreQueryPreferences(tasksPreferences)
    private val filterKey = "custom_abc-123"
    private val prefs = FilterPreferences(global, tasksPreferences, filterKey)

    @Test
    fun userWriteStoresValueAndStampsTimestampAtomically() = runBlocking {
        val before = System.currentTimeMillis()
        prefs.sortMode = 3
        val data = store.data.first()
        assertEquals(3, data[intPreferencesKey("filter_sort_custom_abc-123_sort_mode")])
        val ts = data[longPreferencesKey("filter_sort_custom_abc-123_ts")]
        assertTrue("ts must be written with the value", ts != null && ts >= before)
    }

    @Test
    fun booleanWriteStampsToo() = runBlocking {
        prefs.completedTasksAtBottom = false
        val data = store.data.first()
        assertEquals(false, data[booleanPreferencesKey("filter_sort_custom_abc-123_completed_at_bottom")])
        assertTrue(data[longPreferencesKey("filter_sort_custom_abc-123_ts")] != null)
    }

    @Test
    fun gettersFallBackToGlobalWhenPerListKeyAbsent() = runBlocking {
        global.sortMode = 7
        assertEquals(7, prefs.sortMode)
        // reading must never create keys or stamps
        val data = store.data.first()
        assertNull(data[intPreferencesKey("filter_sort_custom_abc-123_sort_mode")])
        assertNull(data[longPreferencesKey("filter_sort_custom_abc-123_ts")])
    }

    @Test
    fun perListValueShadowsGlobal() = runBlocking {
        global.sortMode = 7
        prefs.sortMode = 2
        assertEquals(2, prefs.sortMode)
    }

    @Test
    fun deleteRemovesValuesAndTimestamp() = runBlocking {
        prefs.sortMode = 2
        with(FilterPreferences) { tasksPreferences.delete(filterKey) }
        val data = store.data.first()
        assertNull(data[intPreferencesKey("filter_sort_custom_abc-123_sort_mode")])
        assertNull(data[longPreferencesKey("filter_sort_custom_abc-123_ts")])
    }

    @Test
    fun applierStyleDirectWriteLeavesNoTimestamp() = runBlocking {
        // the lane applier writes through TasksPreferences.edit directly — reproducing
        // server content must not self-dirty the entry with a fresh user timestamp
        tasksPreferences.edit {
            it[intPreferencesKey("filter_sort_${filterKey}_sort_mode")] = 4
        }
        val data = store.data.first()
        assertEquals(4, data[intPreferencesKey("filter_sort_custom_abc-123_sort_mode")])
        assertNull(data[longPreferencesKey("filter_sort_custom_abc-123_ts")])
    }
}
