package org.tasks.caldav.settings

import androidx.datastore.preferences.core.longPreferencesKey
import org.tasks.preferences.TasksPreferences

/**
 * Per-device lane store designations (SPEC D5, DD2).
 *
 * Each lane has exactly one store: a local CalDAV account on THIS device that the user has
 * designated via the CalDAV settings switches (M1d.2). 0/unset = the lane hosts nowhere on this
 * device and stays silent here — there is deliberately no silent default host, because devices
 * disagreeing about which principal carries a lane is the cross-device split-brain failure the
 * designation exists to prevent.
 *
 * Designations are local-only and never synced: a designation describing itself would be a
 * chicken-and-egg bootstrap (it would live on the lane it designates).
 */
class LaneDesignations(private val tasksPreferences: TasksPreferences) {

    /** Local account id hosting [wireName] on this device, or 0 when the lane is unhosted. */
    suspend fun storeAccountId(wireName: String): Long =
        tasksPreferences.get(key(wireName), 0L)

    suspend fun setStoreAccountId(wireName: String, accountId: Long) {
        tasksPreferences.set(key(wireName), accountId)
    }

    companion object {
        // Exposed for the M1d.2 designation UI.
        fun key(wireName: String) = longPreferencesKey("lane.store.$wireName")
    }
}
