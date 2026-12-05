package org.tasks.preferences

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import kotlinx.coroutines.runBlocking
import org.tasks.caldav.settings.ViewTombstones
import org.tasks.time.DateTimeUtils2

/**
 * Per-list sort/group preferences for one filter key. User writes stamp a per-list timestamp
 * (the view-settings lane's LWW clock); reads silently fall back to the global preference when a
 * key was never set — absence is inheritance, never a value.
 */
class FilterPreferences(
    private val globalPreferences: QueryPreferences,
    private val tasksPreferences: TasksPreferences,
    private val filterKey: String,
) : QueryPreferences by globalPreferences {

    private fun getInt(suffix: String, default: Int): Int {
        return runBlocking { tasksPreferences.get(intPreferencesKey(getKey(suffix)), default) }
    }

    private fun setInt(suffix: String, value: Int) {
        runBlocking {
            tasksPreferences.edit {
                it[intPreferencesKey(getKey(suffix))] = value
                it[longPreferencesKey(tsKey())] = DateTimeUtils2.currentTimeMillis()
            }
        }
    }

    private fun getBoolean(suffix: String, default: Boolean): Boolean {
        return runBlocking { tasksPreferences.get(booleanPreferencesKey(getKey(suffix)), default) }
    }

    private fun setBoolean(suffix: String, value: Boolean) {
        runBlocking {
            tasksPreferences.edit {
                it[booleanPreferencesKey(getKey(suffix))] = value
                it[longPreferencesKey(tsKey())] = DateTimeUtils2.currentTimeMillis()
            }
        }
    }

    private fun tsKey() = "${KEY_PREFIX}_${filterKey}_$TS_SUFFIX"

    private fun getKey(suffix: String) = "${KEY_PREFIX}_${filterKey}_$suffix"

    override var sortMode: Int
        get() = getInt(KEY_SORT_MODE, globalPreferences.sortMode)
        set(value) = setInt(KEY_SORT_MODE, value)

    override var groupMode: Int
        get() = getInt(KEY_GROUP_MODE, globalPreferences.groupMode)
        set(value) = setInt(KEY_GROUP_MODE, value)

    override var completedMode: Int
        get() = getInt(KEY_COMPLETED_MODE, globalPreferences.completedMode)
        set(value) = setInt(KEY_COMPLETED_MODE, value)

    override var subtaskMode: Int
        get() = getInt(KEY_SUBTASK_MODE, globalPreferences.subtaskMode)
        set(value) = setInt(KEY_SUBTASK_MODE, value)

    override var isManualSort: Boolean
        get() = getBoolean(KEY_MANUAL_SORT, globalPreferences.isManualSort)
        set(value) = setBoolean(KEY_MANUAL_SORT, value)

    override var isAstridSort: Boolean
        get() = getBoolean(KEY_ASTRID_SORT, globalPreferences.isAstridSort)
        set(value) = setBoolean(KEY_ASTRID_SORT, value)

    override var sortAscending: Boolean
        get() = getBoolean(KEY_SORT_ASCENDING, globalPreferences.sortAscending)
        set(value) = setBoolean(KEY_SORT_ASCENDING, value)

    override var groupAscending: Boolean
        get() = getBoolean(KEY_GROUP_ASCENDING, globalPreferences.groupAscending)
        set(value) = setBoolean(KEY_GROUP_ASCENDING, value)

    override var completedAscending: Boolean
        get() = getBoolean(KEY_COMPLETED_ASCENDING, globalPreferences.completedAscending)
        set(value) = setBoolean(KEY_COMPLETED_ASCENDING, value)

    override var subtaskAscending: Boolean
        get() = getBoolean(KEY_SUBTASK_ASCENDING, globalPreferences.subtaskAscending)
        set(value) = setBoolean(KEY_SUBTASK_ASCENDING, value)

    override var completedTasksAtBottom: Boolean
        get() = getBoolean(KEY_COMPLETED_AT_BOTTOM, globalPreferences.completedTasksAtBottom)
        set(value) = setBoolean(KEY_COMPLETED_AT_BOTTOM, value)

    override var showCompletedSubtasks: Boolean
        get() = getBoolean(KEY_SHOW_COMPLETED_SUBTASKS, globalPreferences.showCompletedSubtasks)
        set(value) = setBoolean(KEY_SHOW_COMPLETED_SUBTASKS, value)

    companion object {
        const val KEY_SORT_MODE = "sort_mode"
        const val KEY_GROUP_MODE = "group_mode"
        const val KEY_COMPLETED_MODE = "completed_mode"
        const val KEY_SUBTASK_MODE = "subtask_mode"
        const val KEY_MANUAL_SORT = "manual_sort"
        const val KEY_ASTRID_SORT = "astrid_sort"
        const val KEY_SORT_ASCENDING = "sort_ascending"
        const val KEY_GROUP_ASCENDING = "group_ascending"
        const val KEY_COMPLETED_ASCENDING = "completed_ascending"
        const val KEY_SUBTASK_ASCENDING = "subtask_ascending"
        const val KEY_COMPLETED_AT_BOTTOM = "completed_at_bottom"
        const val KEY_SHOW_COMPLETED_SUBTASKS = "show_completed_subtasks"
        const val KEY_PREFIX = "filter_sort"

        /** Per-list last-user-change stamp (Long millis); written with every user edit, never read back by getters. */
        const val TS_SUFFIX = "ts"

        /** Closed set of syncable per-list view keys (R6 §1); the lane payload enumerates by these. */
        val VIEW_SUFFIXES = setOf(
            KEY_SORT_MODE,
            KEY_GROUP_MODE,
            KEY_COMPLETED_MODE,
            KEY_SUBTASK_MODE,
            KEY_MANUAL_SORT,
            KEY_ASTRID_SORT,
            KEY_SORT_ASCENDING,
            KEY_GROUP_ASCENDING,
            KEY_COMPLETED_ASCENDING,
            KEY_SUBTASK_ASCENDING,
            KEY_COMPLETED_AT_BOTTOM,
            KEY_SHOW_COMPLETED_SUBTASKS,
        )

        /** Int-typed members of [VIEW_SUFFIXES]; the rest are Boolean. */
        val INT_SUFFIXES = setOf(
            KEY_SORT_MODE,
            KEY_GROUP_MODE,
            KEY_COMPLETED_MODE,
            KEY_SUBTASK_MODE,
        )

        fun tsKeyOf(filterKey: String) = "${KEY_PREFIX}_${filterKey}_$TS_SUFFIX"

        /**
         * View-settings teardown choke point: deleting a filter key's per-list state. Stamps the
         * view-lane tombstone first (G1 doctrine — deletions travel only as tombstones; every
         * caller here is user-intent: list/account deletion teardown, filter deletion, place
         * deletion). The lane applier must NEVER route through this — it removes keys inside its
         * own atomic entry writes.
         */
        suspend fun TasksPreferences.delete(filterKey: String) {
            ViewTombstones(this).put(filterKey, DateTimeUtils2.currentTimeMillis())
            removeByPrefix("${KEY_PREFIX}_${filterKey}_")
        }

        suspend fun TasksPreferences.delete(filterKeys: Collection<String>) {
            if (filterKeys.isNotEmpty()) {
                val ts = DateTimeUtils2.currentTimeMillis()
                val tombstones = ViewTombstones(this)
                filterKeys.forEach { tombstones.put(it, ts) }
            }
            removeByPrefixes(filterKeys.map { "${KEY_PREFIX}_${it}_" })
        }
    }
}
