@file:Suppress("ClassName")

package com.todoroo.astrid.service

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.tasks.DatabaseTest
import org.tasks.InMemoryDataStore
import org.tasks.data.dao.CaldavDao
import org.tasks.data.dao.FilterDao
import org.tasks.data.entity.CaldavAccount
import org.tasks.data.entity.CaldavCalendar
import org.tasks.data.entity.Filter
import org.tasks.preferences.TasksPreferences

class Upgrade_15_15_3Test : DatabaseTest() {

    private class FakeFilterDao(private val filters: List<Filter>) : FilterDao {
        override suspend fun update(filter: Filter) = Unit
        override suspend fun delete(id: Long) = Unit
        override suspend fun delete(filter: Filter) = Unit
        override suspend fun getByName(title: String): Filter? = null
        override suspend fun insert(filter: Filter): Long = 0
        override suspend fun getFilters(): List<Filter> = filters.toList()
        override suspend fun getById(id: Long): Filter? = filters.firstOrNull { it.id == id }
        override suspend fun getByUuid(uuid: String): Filter? = filters.firstOrNull { it.uuid == uuid }
        override suspend fun resetOrders(ts: Long) = Unit
        override suspend fun setOrder(id: Long, order: Int, ts: Long) = Unit
    }

    private val store = InMemoryDataStore()
    private val prefs = TasksPreferences(store)
    private val dao get() = db.caldavDao()

    private suspend fun seed(vararg pairs: Pair<String, Any>) = pairs.forEach { (name, value) ->
        when (value) {
            is Int -> prefs.set(intPreferencesKey(name), value)
            is Boolean -> prefs.set(booleanPreferencesKey(name), value)
            is Long -> prefs.set(longPreferencesKey(name), value)
        }
    }

    private suspend fun calendar(accountUuid: String, uuid: String) {
        dao.insert(CaldavAccount(uuid = accountUuid, name = "acct", accountType = CaldavAccount.TYPE_CALDAV))
        dao.insert(CaldavCalendar(account = accountUuid, uuid = uuid, name = "cal-$uuid"))
    }

    private fun sweep(filters: List<Filter>) = Upgrade_15_15_3(dao, FakeFilterDao(filters), prefs)

    @Test
    fun deletesKeysWhoseOwnersAreVerifiablyGone() = runBlocking {
        calendar("acct-1", "live")
        seed(
            "filter_sort_list_live_sort_mode" to 2,
            "filter_sort_list_live_ts" to 500L,
            "filter_sort_list_dead_sort_mode" to 3, // calendar gone -> gone
            "filter_sort_list_dead_ts" to 500L,
            "filter_sort_custom_alive_sort_mode" to 1,
            "filter_sort_custom_gone_sort_mode" to 1,
            "filter_sort_custom_gone_completed_at_bottom" to true,
        )
        sweep(listOf(Filter(id = 1, uuid = "alive"))).run()
        val data = store.data.first()
        assertEquals(2, data[intPreferencesKey("filter_sort_list_live_sort_mode")])
        assertEquals(500L, data[longPreferencesKey("filter_sort_list_live_ts")])
        assertEquals(1, data[intPreferencesKey("filter_sort_custom_alive_sort_mode")])
        assertNull(data[intPreferencesKey("filter_sort_list_dead_sort_mode")])
        assertNull(data[longPreferencesKey("filter_sort_list_dead_ts")])
        assertNull(data[intPreferencesKey("filter_sort_custom_gone_sort_mode")])
        assertNull(data[booleanPreferencesKey("filter_sort_custom_gone_completed_at_bottom")])
    }

    @Test
    fun preRekeyResidueSweptAfterRekeyRunsFirst() = runBlocking {
        calendar("acct-1", "123456")
        seed(
            "filter_sort_list_acct-1_123456_sort_mode" to 4, // rekeyable
            "filter_sort_list_acct-9_deaddead_sort_mode" to 4, // un-rekeyable residue
        )
        Upgrade_15_15_2(dao, prefs).run()
        sweep(listOf()).run()
        val data = store.data.first()
        assertEquals(4, data[intPreferencesKey("filter_sort_list_123456_sort_mode")])
        assertNull(data[intPreferencesKey("filter_sort_list_acct-9_deaddead_sort_mode")])
    }

    @Test
    fun placeTagBuiltinAndUnknownShapesPassThrough() = runBlocking {
        calendar("acct-1", "live")
        seed(
            "filter_sort_place_uid7_sort_mode" to 1,
            "filter_sort_tag_remote9_sort_mode" to 1,
            "filter_sort_builtin_today_sort_mode" to 1,
            "filter_sort_My Debug Filter_sort_mode" to 1,
            "filter_sort_last_viewed_list" to 3, // not a view-suffix key at all
        )
        sweep(listOf()).run()
        val data = store.data.first()
        assertEquals(1, data[intPreferencesKey("filter_sort_place_uid7_sort_mode")])
        assertEquals(1, data[intPreferencesKey("filter_sort_tag_remote9_sort_mode")])
        assertEquals(1, data[intPreferencesKey("filter_sort_builtin_today_sort_mode")])
        assertEquals(1, data[intPreferencesKey("filter_sort_My Debug Filter_sort_mode")])
        assertEquals(3, data[intPreferencesKey("filter_sort_last_viewed_list")])
    }

    @Test
    fun refusesToSweepAgainstEmptyIdentityTables() = runBlocking {
        seed(
            "filter_sort_list_dead_sort_mode" to 3,
            "filter_sort_custom_gone_sort_mode" to 1,
        )
        sweep(listOf()).run() // no calendars AND no filters: restore-in-progress posture
        val data = store.data.first()
        assertEquals(3, data[intPreferencesKey("filter_sort_list_dead_sort_mode")])
        assertEquals(1, data[intPreferencesKey("filter_sort_custom_gone_sort_mode")])
    }

    @Test
    fun emptyTailKeysUntouched() = runBlocking {
        calendar("acct-1", "live")
        seed("filter_sort_custom_" to 1, "filter_sort_list_" to 2)
        sweep(listOf()).run()
        val data = store.data.first()
        assertEquals(1, data[intPreferencesKey("filter_sort_custom_")])
        assertEquals(2, data[intPreferencesKey("filter_sort_list_")])
    }
}
