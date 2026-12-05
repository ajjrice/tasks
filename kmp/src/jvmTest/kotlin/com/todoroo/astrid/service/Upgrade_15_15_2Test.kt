package com.todoroo.astrid.service

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.tasks.DatabaseTest
import org.tasks.InMemoryDataStore
import org.tasks.data.entity.CaldavAccount
import org.tasks.data.entity.CaldavCalendar
import org.tasks.preferences.TasksPreferences

class Upgrade_15_15_2Test : DatabaseTest() {

    private val store = InMemoryDataStore()
    private val prefs = TasksPreferences(store)
    private val dao get() = db.caldavDao()

    private suspend fun seed(vararg pairs: Pair<String, Any>) = pairs.forEach { (name, value) ->
        when (value) {
            is Int -> prefs.set(intPreferencesKey(name), value)
            is Boolean -> prefs.set(booleanPreferencesKey(name), value)
            is Long -> prefs.set(longPreferencesKey(name), value)
            is String -> prefs.set(stringPreferencesKey(name), value)
        }
    }

    private suspend fun account(uuid: String) {
        dao.insert(CaldavAccount(uuid = uuid, name = "acct-$uuid", accountType = CaldavAccount.TYPE_CALDAV))
    }

    private suspend fun calendar(accountUuid: String, uuid: String) {
        dao.insert(CaldavCalendar(account = accountUuid, uuid = uuid, name = "cal-$uuid"))
    }

    @Test
    fun rekeysListKeysToCalendarUuidPreservingValues() = runBlocking {
        account("acct-1")
        calendar("acct-1", "123456")
        seed(
            "filter_sort_list_acct-1_123456_sort_mode" to 2,
            "filter_sort_list_acct-1_123456_completed_at_bottom" to true,
        )
        Upgrade_15_15_2(dao, prefs).run()
        val data = store.data.first()
        assertEquals(2, data[intPreferencesKey("filter_sort_list_123456_sort_mode")])
        assertEquals(true, data[booleanPreferencesKey("filter_sort_list_123456_completed_at_bottom")])
        assertNull(data[intPreferencesKey("filter_sort_list_acct-1_123456_sort_mode")])
    }

    @Test
    fun replayIsIdempotent() = runBlocking {
        account("acct-1")
        calendar("acct-1", "123456")
        seed("filter_sort_list_acct-1_123456_sort_mode" to 5)
        Upgrade_15_15_2(dao, prefs).run()
        Upgrade_15_15_2(dao, prefs).run()
        val data = store.data.first()
        assertEquals(5, data[intPreferencesKey("filter_sort_list_123456_sort_mode")])
        assertNull(data[intPreferencesKey("filter_sort_list_sort_mode")])
    }

    @Test
    fun hexAndUnderscoreUuidsSplitCorrectly() = runBlocking {
        // legacy Java accounts are RFC-4122 hex; google calendar uuids can contain '_'
        account("f47ac10b-58cc-4372-a567-0e02b2c3d479")
        calendar("f47ac10b-58cc-4372-a567-0e02b2c3d479", "MTVj_6g_iScy")
        seed("filter_sort_list_f47ac10b-58cc-4372-a567-0e02b2c3d479_MTVj_6g_iScy_sort_mode" to 3)
        Upgrade_15_15_2(dao, prefs).run()
        val data = store.data.first()
        assertEquals(3, data[intPreferencesKey("filter_sort_list_MTVj_6g_iScy_sort_mode")])
    }

    @Test
    fun replayOnUnderscoreUuidDoesNotSplitAgain() = runBlocking {
        account("f47ac10b-58cc-4372-a567-0e02b2c3d479")
        calendar("f47ac10b-58cc-4372-a567-0e02b2c3d479", "MTVj_6g_iScy")
        seed("filter_sort_list_f47ac10b-58cc-4372-a567-0e02b2c3d479_MTVj_6g_iScy_sort_mode" to 3)
        Upgrade_15_15_2(dao, prefs).run()
        Upgrade_15_15_2(dao, prefs).run()
        val data = store.data.first()
        // head "MTVj_6g_iScy" contains underscores but no known account uuid precedes a
        // known calendar uuid inside it — nothing moves further
        assertEquals(3, data[intPreferencesKey("filter_sort_list_MTVj_6g_iScy_sort_mode")])
    }

    @Test
    fun unknownCalendarAndNoIdentityCalendarsLeftUntouched() = runBlocking {
        account("acct-1")
        calendar("acct-1", "123456")
        seed(
            "filter_sort_list_acct-1_999999_sort_mode" to 1, // calendar gone (orphan)
            "filter_sort_list_acct-1_0_sort_mode" to 2, // uuid "0" carries no identity
        )
        Upgrade_15_15_2(dao, prefs).run()
        val data = store.data.first()
        assertEquals(1, data[intPreferencesKey("filter_sort_list_acct-1_999999_sort_mode")])
        assertEquals(2, data[intPreferencesKey("filter_sort_list_acct-1_0_sort_mode")])
    }

    @Test
    fun otherFilterKeyShapesUntouched() = runBlocking {
        account("acct-1")
        calendar("acct-1", "123456")
        seed(
            "filter_sort_custom_abc_sort_mode" to 1,
            "filter_sort_place_uid123_sort_mode" to 2,
            "filter_sort_tag_remote7_sort_mode" to 3,
            "filter_sort_builtin_today_sort_mode" to 4,
        )
        Upgrade_15_15_2(dao, prefs).run()
        val data = store.data.first()
        assertEquals(1, data[intPreferencesKey("filter_sort_custom_abc_sort_mode")])
        assertEquals(2, data[intPreferencesKey("filter_sort_place_uid123_sort_mode")])
        assertEquals(3, data[intPreferencesKey("filter_sort_tag_remote7_sort_mode")])
        assertEquals(4, data[intPreferencesKey("filter_sort_builtin_today_sort_mode")])
    }

    @Test
    fun rekeysTimestampKeyToo() = runBlocking {
        account("acct-1")
        calendar("acct-1", "123456")
        seed("filter_sort_list_acct-1_123456_ts" to 1700000000000L)
        Upgrade_15_15_2(dao, prefs).run()
        val data = store.data.first()
        assertEquals(1700000000000L, data[longPreferencesKey("filter_sort_list_123456_ts")])
    }

    @Test
    fun twoCalendarsUnderOneAccountBothMove() = runBlocking {
        account("acct-1")
        calendar("acct-1", "111111")
        calendar("acct-1", "222222")
        seed(
            "filter_sort_list_acct-1_111111_sort_mode" to 1,
            "filter_sort_list_acct-1_222222_sort_mode" to 2,
        )
        Upgrade_15_15_2(dao, prefs).run()
        val data = store.data.first()
        assertEquals(1, data[intPreferencesKey("filter_sort_list_111111_sort_mode")])
        assertEquals(2, data[intPreferencesKey("filter_sort_list_222222_sort_mode")])
    }
}
