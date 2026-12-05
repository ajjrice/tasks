@file:Suppress("ClassName")

package com.todoroo.astrid.service

import co.touchlab.kermit.Logger
import org.tasks.data.dao.CaldavDao
import org.tasks.data.dao.FilterDao
import org.tasks.data.entity.Task
import org.tasks.preferences.FilterPreferences
import org.tasks.preferences.TasksPreferences
import org.tasks.service.Upgrade

/**
 * Settings-sync M2c GC: sweep per-list view settings keys whose owner is VERIFIABLY gone
 * (`custom_<uuid>` with no filter row, `list_<uuid>` with no calendar row). Legacy builds deleted
 * filters and lists without any teardown, so upgraded installs carry orphan keys that the
 * view-settings lane (shape-only validation, see ViewSettingsLane) would otherwise push as live
 * entries forever.
 *
 * Runs after [Upgrade_15_15_2] (version-ordered), so what remains in the `list_` namespace cannot
 * be rekeyed to a live calendar — it is residue. `place_`/`tag_`/`builtin_` keys pass through
 * untouched (no local owner row to verify against), and keys with unknown suffixes are invisible
 * to the sweep.
 *
 * Refuses to run when BOTH identity tables are empty (fresh/restore-in-progress database): sweeping
 * against empty uuid sets would delete every classified key — a deletion the lane would faithfully
 * propagate to the server (G1 class). Server-side residue is never touched by this step; dead
 * entries die through tombstones only.
 */
class Upgrade_15_15_3(
    private val caldavDao: CaldavDao,
    private val filterDao: FilterDao,
    private val preferences: TasksPreferences,
) : Upgrade {
    private val logger = Logger.withTag("Upgrade_15_15_3")

    override suspend fun run() {
        val calendarUuids = caldavDao.getCalendars()
            .mapNotNull { it.uuid }
            .filter { it != Task.NO_UUID && it.isNotBlank() }
            .toSet()
        val filterUuids = filterDao.getFilters().mapNotNull { it.uuid }.toSet()
        if (calendarUuids.isEmpty() && filterUuids.isEmpty()) {
            logger.i { "identity tables empty; sweep skipped (restore in progress?)" }
            return
        }
        val doomed = mutableListOf<String>()
        preferences.snapshot().keyNames().forEach { name ->
            if (!name.startsWith(PREFIX)) return@forEach
            val tail = name.removePrefix(PREFIX)
            split(tail)?.let { (filterKey, _) ->
                val orphaned = when {
                    filterKey.startsWith("custom_") ->
                        filterKey.removePrefix("custom_").takeIf { it.isNotEmpty() && it !in filterUuids } != null
                    filterKey.startsWith("list_") ->
                        filterKey.removePrefix("list_").takeIf { it.isNotEmpty() && it !in calendarUuids } != null
                    else -> false
                }
                if (orphaned) doomed.add(name)
            }
        }
        if (doomed.isNotEmpty()) {
            preferences.removeByPrefixes(doomed)
        }
        logger.i { "swept ${doomed.size} orphaned filter_sort keys" }
    }

    /** Splits `<filterKey>_<suffix>` using the closed suffix set. */
    private fun split(tail: String): Pair<String, String>? {
        for (suffix in FilterPreferences.VIEW_SUFFIXES + FilterPreferences.TS_SUFFIX) {
            val marker = "_$suffix"
            if (tail.endsWith(marker) && tail.length > marker.length) {
                return tail.removeSuffix(marker) to marker
            }
        }
        return null
    }

    companion object {
        const val VERSION = 151504
        private const val PREFIX = "${FilterPreferences.KEY_PREFIX}_"
    }
}
