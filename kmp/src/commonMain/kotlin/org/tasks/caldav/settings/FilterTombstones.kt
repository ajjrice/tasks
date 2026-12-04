package org.tasks.caldav.settings

import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import org.tasks.preferences.TasksPreferences

/**
 * Local deletion tombstones for the filter-settings lane.
 *
 * G1 doctrine: deletions travel ONLY as tombstones — a DB row that silently vanishes is a reap
 * (converged deletion), never a deletion intent. User deletes therefore land here until the lane
 * pushes them; the engine merge then treats local tombstones exactly like server tombstones.
 *
 * Stored as one JSON map (`{"<filter-uuid>": <delete-ts>}`) in DataStore. Entries are bounded by
 * the number of deleted filters; v1 never prunes (tombstones must outlive any peer's base mirror,
 * and the blob-size guard bounds the lane overall).
 */
class FilterTombstones(private val tasksPreferences: TasksPreferences) {

    suspend fun load(): Map<String, Long> = parse(read())

    suspend fun put(uuid: String, ts: Long) {
        val map = load().toMutableMap()
        if ((map[uuid] ?: -1L) < ts) {
            map[uuid] = ts
            write(serialize(map))
        }
    }

    suspend fun remove(uuid: String) {
        val map = load().toMutableMap()
        if (map.remove(uuid) != null) write(serialize(map))
    }

    private suspend fun read(): String = tasksPreferences.get(KEY, "")

    private suspend fun write(value: String) = tasksPreferences.set(KEY, value)

    private fun parse(raw: String): Map<String, Long> {
        if (raw.isEmpty()) return emptyMap()
        return runCatching {
            Json.parseToJsonElement(raw).let { root ->
                (root as? kotlinx.serialization.json.JsonObject)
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
        buildJsonObject { map.forEach { (uuid, ts) -> put(uuid, ts) } }.toString()

    companion object {
        val KEY = stringPreferencesKey("lane.tombstones.filter-settings")
    }
}
