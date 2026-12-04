@file:Suppress("ClassName")

package com.todoroo.astrid.service

import co.touchlab.kermit.Logger
import org.tasks.data.dao.FilterDao
import org.tasks.preferences.TasksPreferences
import org.tasks.service.Upgrade

/**
 * Settings-sync DD3 rekey: per-list view settings (`filter_sort_custom_<localId>_<suffix>`) move to
 * the filter's immutable uuid, matching the new [org.tasks.filters.key] shape. Runs once per install
 * via the Upgrader (versionCode-gated); idempotent — a second run finds no numeric-segment keys.
 * Keys whose filter row is gone or uuid-less are left untouched (pre-existing orphans, no data loss).
 */
class Upgrade_15_15_1(
    private val filterDao: FilterDao,
    private val preferences: TasksPreferences,
) : Upgrade {
    private val logger = Logger.withTag("Upgrade_15_15_1")

    override suspend fun run() {
        val byLocalId = filterDao.getFilters()
            .mapNotNull { f -> f.uuid?.let { f.id.toString() to it } }
            .toMap()
        if (byLocalId.isEmpty()) return
        var moved = 0
        preferences.rekey { name ->
            REKEY.matchEntire(name)?.let { match ->
                val uuid = byLocalId[match.groupValues[1]]
                if (uuid == null) {
                    null
                } else {
                    moved++
                    PREFIX + uuid + match.groupValues[2]
                }
            }
        }
        logger.i { "rekeyed $moved filter_sort keys to uuid" }
    }

    companion object {
        const val VERSION = 151501
        private const val PREFIX = "filter_sort_custom_"
        private val REKEY = Regex("^${PREFIX}(\\d+)(_.+)$")
    }
}
