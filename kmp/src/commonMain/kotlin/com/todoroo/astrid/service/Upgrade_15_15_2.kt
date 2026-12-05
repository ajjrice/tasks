@file:Suppress("ClassName")

package com.todoroo.astrid.service

import co.touchlab.kermit.Logger
import org.tasks.data.dao.CaldavDao
import org.tasks.data.entity.Task
import org.tasks.preferences.FilterPreferences
import org.tasks.preferences.TasksPreferences
import org.tasks.service.Upgrade

/**
 * Settings-sync M2 rekey: per-list view settings for CalDAV lists
 * (`filter_sort_list_<accountUuid>_<calendarUuid>_<suffix>`) drop the account component and move to
 * the calendar uuid alone (`filter_sort_list_<calendarUuid>_<suffix>`), matching the new
 * [org.tasks.filters.filterPreferencesKey] shape. The account component is device-dependent
 * (each device signs in separately with its own account uuid), so it must not leak into the
 * view-settings lane payload.
 *
 * Runs once per install via the Upgrader (versionCode-gated). Both segments of `<account>_<uuid>`
 * are opaque uuid strings (uuids may contain letters, dashes, or underscores), so the split point
 * is validated, not guessed: for every known view-settings suffix the head is checked against
 * `knownAccountUuid_<knownCalendarUuid>` exactly — the new-form key's head (`<uuid>` alone,
 * no underscore separator) can never satisfy the two-part pattern, making the step idempotent.
 * Orphan keys (calendar gone) and identity-less calendars (uuid absent/"0") are left untouched,
 * mirroring [Upgrade_15_15_1].
 */
class Upgrade_15_15_2(
    private val caldavDao: CaldavDao,
    private val preferences: TasksPreferences,
) : Upgrade {
    private val logger = Logger.withTag("Upgrade_15_15_2")

    override suspend fun run() {
        val calendarUuids = caldavDao.getCalendars()
            .mapNotNull { it.uuid }
            .filter { it != Task.NO_UUID && it.isNotBlank() }
            .toSet()
        if (calendarUuids.isEmpty()) return
        val accountUuids = caldavDao.getAccounts()
            .mapNotNull { it.uuid }
            .filter { it.isNotBlank() }
            .toSet()
        if (accountUuids.isEmpty()) return
        var moved = 0
        preferences.rekey { name ->
            if (!name.startsWith(PREFIX)) {
                null
            } else {
                val target = tailOf(name)?.let { (head, marker) ->
                    calendarOf(head, accountUuids, calendarUuids)?.let { PREFIX + it + marker }
                }
                if (target != null) {
                    moved++
                }
                target
            }
        }
        logger.i { "rekeyed $moved filter_sort list keys to calendar uuid" }
    }

    /** Splits `<account>_<uuid>_<suffix…>` into (`<account>_<uuid>`, `_<suffix>`) for known suffixes. */
    private fun tailOf(name: String): Pair<String, String>? {
        val tail = name.removePrefix(PREFIX)
        for (suffix in FilterPreferences.VIEW_SUFFIXES + FilterPreferences.TS_SUFFIX) {
            val marker = "_$suffix"
            if (tail.endsWith(marker) && tail.length > marker.length) {
                return tail.removeSuffix(marker) to marker
            }
        }
        return null
    }

    /**
     * Extracts the calendar uuid: `head` must be exactly `<account>_<calendar>`, validated against
     * the live uuid sets (an account uuid containing underscores cannot fake a split, because the
     * account side must itself be a known account uuid).
     */
    private fun calendarOf(
        head: String,
        accountUuids: Set<String>,
        calendarUuids: Set<String>,
    ): String? {
        for (calendar in calendarUuids) {
            val marker = "_$calendar"
            if (head.endsWith(marker) && head.removeSuffix(marker) in accountUuids) {
                return calendar
            }
        }
        return null
    }

    companion object {
        const val VERSION = 151503
        private const val PREFIX = "${FilterPreferences.KEY_PREFIX}_list_"
    }
}
