package org.tasks.caldav.settings

import org.tasks.data.dao.CaldavDao

/**
 * CaldavDao-backed [FilterRefResolver] (M1d DI binding).
 *
 * The codec's resolver interface is deliberately non-suspend (encode/decode stays pure and
 * unit-testable without coroutines), so this implementation answers from a snapshot refreshed
 * once per lane pass by [SettingsSyncCoordinator] before the engine runs. Calendar membership
 * changing mid-pass is raced by design: the codec is reference-tolerant either way (DD7 — a
 * ref that just appeared lands hollow and heals; one that vanished still encodes with a
 * warning).
 */
class DaoFilterRefResolver(private val caldavDao: CaldavDao) : FilterRefResolver {

    private var accountByCalendar: Map<String, String> = emptyMap()

    suspend fun refresh() {
        accountByCalendar = caldavDao.getCalendars().mapNotNull { calendar ->
            val uuid = calendar.uuid?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val account = calendar.account?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            uuid to account
        }.toMap()
    }

    override fun accountUuidForCalendar(calendarUuid: String): String? =
        accountByCalendar[calendarUuid]

    override fun calendarExists(calendarUuid: String): Boolean =
        accountByCalendar.containsKey(calendarUuid)
}
