package org.tasks.caldav.settings

import androidx.datastore.preferences.core.stringPreferencesKey
import org.tasks.preferences.TasksPreferences

/**
 * DataStore-backed [LaneStateStore] (M1d). Engine keys arrive fully qualified
 * (account uuid + lane wire name + field), so a single flat prefix suffices.
 *
 * Null is encoded as the empty string: DataStore has no per-key delete through
 * [TasksPreferences], and an empty value is indistinguishable from "never written" for every
 * field the engine stores (twin revs, hashes, timestamps, JSON mirrors are never legitimately
 * empty).
 */
class DataStoreLaneStateStore(private val tasksPreferences: TasksPreferences) : LaneStateStore {

    override suspend fun get(key: String): String? =
        tasksPreferences.get(prefsKey(key), "").ifEmpty { null }

    override suspend fun set(key: String, value: String?) =
        tasksPreferences.set(prefsKey(key), value ?: "")

    companion object {
        private fun prefsKey(key: String) = stringPreferencesKey("lane.state.$key")
    }
}
