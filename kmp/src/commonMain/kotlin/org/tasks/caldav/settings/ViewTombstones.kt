package org.tasks.caldav.settings

import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import org.tasks.preferences.TasksPreferences

/**
 * Local deletion tombstones for the list view-settings lane (M2b).
 *
 * G1 doctrine: deletions travel ONLY as tombstones. A view entry exists exactly as long as its
 * filter key holds stored settings, so the deletion event is the teardown call
 * [FilterPreferences.delete] — which stamps here before dropping the keys. Without these, a user
 * deleting the majority of their lists would trip the mass-deletion guard with nothing to prove
 * the intent, jamming the lane permanently.
 *
 * Same sidecar shape as [FilterTombstones]: one JSON map (`{"<filterKey>": <delete-ts>}`); the
 * engine merge treats local tombstones exactly like server tombstones. v1 never prunes —
 * tombstones must outlive any peer's base mirror.
 */
class ViewTombstones(private val tasksPreferences: TasksPreferences) {

    suspend fun load(): Map<String, Long> = parse(read())

    suspend fun put(filterKey: String, ts: Long) {
        val map = load().toMutableMap()
        if ((map[filterKey] ?: -1L) < ts) {
            map[filterKey] = ts
            write(serialize(map))
        }
    }

    suspend fun remove(filterKey: String) {
        val map = load().toMutableMap()
        if (map.remove(filterKey) != null) write(serialize(map))
    }

    private suspend fun read(): String = tasksPreferences.get(KEY, "")

    private suspend fun write(value: String) = tasksPreferences.set(KEY, value)

    private fun parse(raw: String): Map<String, Long> {
        if (raw.isEmpty()) return emptyMap()
        return runCatching {
            Json.parseToJsonElement(raw).let { root ->
                (root as? JsonObject)
                    ?.mapNotNull { (key, value) ->
                        val ts = (value as? JsonPrimitive)?.longOrNull
                        if (ts == null) null else key to ts
                    }
                    ?.toMap()
                    ?: emptyMap()
            }
        }.getOrDefault(emptyMap()) // corrupt sidecar: start clean (deletes re-record from now on)
    }

    private fun serialize(map: Map<String, Long>): String =
        buildJsonObject { map.forEach { (filterKey, ts) -> put(filterKey, ts) } }.toString()

    companion object {
        val KEY = stringPreferencesKey("lane.tombstones.view-settings")
    }
}
