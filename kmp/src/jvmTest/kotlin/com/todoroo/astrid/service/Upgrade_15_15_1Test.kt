package com.todoroo.astrid.service

import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.tasks.InMemoryDataStore
import org.tasks.data.dao.FilterDao
import org.tasks.data.entity.Filter
import org.tasks.preferences.TasksPreferences

class Upgrade_15_15_1Test {

    private class FakeFilterDao(private val filters: List<Filter>) : FilterDao {
        override suspend fun update(filter: Filter) = Unit
        override suspend fun delete(id: Long) = Unit
        override suspend fun delete(filter: Filter) = Unit
        override suspend fun getByName(title: String): Filter? = null
        override suspend fun insert(filter: Filter): Long = 0
        override suspend fun getFilters(): List<Filter> = filters
        override suspend fun getById(id: Long): Filter? = filters.firstOrNull { it.id == id }
        override suspend fun getByUuid(uuid: String): Filter? = filters.firstOrNull { it.uuid == uuid }
        override suspend fun resetOrders(ts: Long) = Unit
        override suspend fun setOrder(id: Long, order: Int, ts: Long) = Unit
    }

    private val sortMode = intPreferencesKey("filter_sort_custom_7_sort_mode")
    private val completedBottom = booleanPreferencesKey("filter_sort_custom_7_completed_at_bottom")

    private fun prefsStore(pairs: Map<String, Any>): Pair<TasksPreferences, InMemoryDataStore> {
        val store = InMemoryDataStore()
        val prefs = TasksPreferences(store)
        runBlocking {
            pairs.forEach { (name, value) ->
                when (value) {
                    is Int -> prefs.set(intPreferencesKey(name), value)
                    is Boolean -> prefs.set(booleanPreferencesKey(name), value)
                    is String -> prefs.set(stringPreferencesKey(name), value)
                }
            }
        }
        return prefs to store
    }

    @Test
    fun rekeysCustomKeysToUuidFormPreservingValues() = runBlocking {
        val (prefs, store) = prefsStore(
            mapOf(
                "filter_sort_custom_7_sort_mode" to 2,
                "filter_sort_custom_7_completed_at_bottom" to true,
            ),
        )
        val filter = Filter(id = 7, title = "Work", uuid = "abc-123")
        Upgrade_15_15_1(FakeFilterDao(listOf(filter)), prefs).run()

        val data = store.data.first()
        assertEquals(2, data[intPreferencesKey("filter_sort_custom_abc-123_sort_mode")])
        assertEquals(true, data[booleanPreferencesKey("filter_sort_custom_abc-123_completed_at_bottom")])
        assertNull(data[sortMode])
        assertNull(data[completedBottom])
    }

    @Test
    fun leavesNonCustomKeysAlone() = runBlocking {
        val (prefs, store) = prefsStore(
            mapOf(
                "filter_sort_builtin_today_sort_mode" to 3,
                "filter_sort_list_5_uuid-here_sort_mode" to 4,
                "current_version" to 151500,
            ),
        )
        Upgrade_15_15_1(FakeFilterDao(listOf(Filter(id = 5, uuid = "nope"))), prefs).run()
        val data = store.data.first()
        assertEquals(3, data[intPreferencesKey("filter_sort_builtin_today_sort_mode")])
        assertEquals(4, data[intPreferencesKey("filter_sort_list_5_uuid-here_sort_mode")])
        assertEquals(151500, data[intPreferencesKey("current_version")])
    }

    @Test
    fun skipsRowsWithoutUuid() = runBlocking {
        val key = intPreferencesKey("filter_sort_custom_8_sort_mode")
        val (prefs, store) = prefsStore(mapOf("filter_sort_custom_8_sort_mode" to 1))
        Upgrade_15_15_1(FakeFilterDao(listOf(Filter(id = 8, uuid = null))), prefs).run()
        val data = store.data.first()
        assertEquals(1, data[key]) // untouched, no data loss
    }

    @Test
    fun deletedFilterLeavesKeyUntouched() = runBlocking {
        val key = intPreferencesKey("filter_sort_custom_9_sort_mode")
        val (prefs, store) = prefsStore(mapOf("filter_sort_custom_9_sort_mode" to 1))
        Upgrade_15_15_1(FakeFilterDao(emptyList()), prefs).run()
        val data = store.data.first()
        assertEquals(1, data[key])
    }

    @Test
    fun secondRunIsANoOp() = runBlocking {
        val (prefs, store) = prefsStore(mapOf("filter_sort_custom_7_sort_mode" to 2))
        val filter = Filter(id = 7, uuid = "abc-123")
        Upgrade_15_15_1(FakeFilterDao(listOf(filter)), prefs).run()
        Upgrade_15_15_1(FakeFilterDao(listOf(filter)), prefs).run()
        val data = store.data.first()
        assertEquals(2, data[intPreferencesKey("filter_sort_custom_abc-123_sort_mode")])
        assertNull(data[sortMode])
    }

    @Test
    fun existingDestinationWinsOverOldKey() = runBlocking {
        // rekey ran, user changed the new key, then a replay of the old key appears (rollback):
        // newer destination state must survive the move
        val (prefs, store) = prefsStore(
            mapOf(
                "filter_sort_custom_7_sort_mode" to 1, // stale local-id value
                "filter_sort_custom_abc-123_sort_mode" to 9, // newer uuid-keyed value
            ),
        )
        Upgrade_15_15_1(FakeFilterDao(listOf(Filter(id = 7, uuid = "abc-123"))), prefs).run()
        val data = store.data.first()
        assertEquals(9, data[intPreferencesKey("filter_sort_custom_abc-123_sort_mode")])
        assertNull(data[sortMode])
    }
}
