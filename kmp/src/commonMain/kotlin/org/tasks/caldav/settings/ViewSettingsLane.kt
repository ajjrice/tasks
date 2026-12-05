package org.tasks.caldav.settings

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import org.tasks.data.dao.CaldavDao
import org.tasks.data.dao.FilterDao
import org.tasks.data.entity.Task
import org.tasks.preferences.FilterPreferences
import org.tasks.preferences.TasksPreferences

/**
 * Live-DAO snapshot of the identities view entries may reference. Refreshed once per sync pass
 * (membership is stable within a pass), mirroring [DaoFilterRefResolver]'s pattern — the codec
 * surface here stays non-suspend.
 */
interface ViewKeyValidator {
    /** uuids of existing custom filters (identity-bearing rows only). */
    val filterUuids: Set<String>

    /** uuids of existing CalDAV lists (identity-bearing rows only). */
    val calendarUuids: Set<String>

    suspend fun refresh()
}

class DaoViewKeyValidator(
    private val caldavDao: CaldavDao,
    private val filterDao: FilterDao,
) : ViewKeyValidator {
    override var filterUuids: Set<String> = emptySet()
    override var calendarUuids: Set<String> = emptySet()

    override suspend fun refresh() {
        filterUuids = filterDao.getFilters().mapNotNull { it.uuid }.toSet()
        calendarUuids = caldavDao.getCalendars()
            .mapNotNull { it.uuid }
            .filter { it != Task.NO_UUID }
            .toSet()
    }
}

/**
 * List view-settings lane (SPEC D2 scope item #2, M2). Per-list sort/group state travels as an
 * ENTRIES blob keyed by the DataStore filter key (`custom_<uuid>`, `list_<uuid>`, `place_<uid>`,
 * `tag_<remoteId>`, `builtin_<name>`), one whole-list entry with a single `ts` — the sort sheet's
 * multi-key taps stay LWW-atomic per list (R6 §3/§6).
 *
 * Absence is data (R6 §1): a key the user never changed inherits the GLOBAL preference, so the
 * payload carries only keys actually present — never materialised defaults — and entries with no
 * stored keys at all are omitted (ts=0/absent means "adopt server", R6 §6 hard-problem 2).
 *
 * Deletions travel as tombstones (G1): the teardown choke point [FilterPreferences.delete]
 * stamps a [ViewTombstones] sidecar entry before dropping keys (list/account/filter/place
 * deletion — all user intent), localModel emits them inline (`deleted: true`), and the applier
 * mirrors server tombstones into the local sidecar. A vanished owner without a tombstone is a
 * reap (converged deletion), never deletion intent.
 *
 * Echo suppression (DD5): the applier writes through [TasksPreferences.edit] directly — never
 * through [FilterPreferences] — and writes the entry's server `ts` as the local stamp, so adopting
 * server content leaves the re-derived model byte-identical to the blob.
 *
 * Shapes outside the allowlist (debug-filter titles, `unknown_<hash>`, pre-rekey `list_<account>_…`
 * orphans) are refused on both sides: never pushed, never applied, and cleaned up locally when
 * their owner is verifiably gone.
 */
class ViewSettingsLane(
    private val tasksPreferences: TasksPreferences,
    private val validator: ViewKeyValidator,
    private val tombstones: ViewTombstones,
    private val syncLog: SettingsSyncLog,
) : SettingsLane {

    override val wireName: String = LaneWire.LIST_VIEW_SETTINGS
    override val kind: LaneBlobs.Kind = LaneBlobs.Kind.ENTRIES
    override val pullBefore: List<String> = listOf(LaneWire.FILTER_SETTINGS)

    override suspend fun localModel(): JsonObject? {
        val snapshot = tasksPreferences.snapshot()
        val grouped = LinkedHashMap<String, MutableMap<String, JsonPrimitive>>()
        var stamps = mutableMapOf<String, Long>()
        val tombs = tombstones.load()
        snapshot.keyNames().forEach { name ->
            if (!name.startsWith(PREFIX)) return@forEach
            val tail = name.removePrefix(PREFIX)
            parse(tail)?.let { (filterKey, suffix) ->
                when (suffix) {
                    FilterPreferences.TS_SUFFIX ->
                        snapshot.raw(longPreferencesKey(name))?.let { stamps[filterKey] = it }
                    in FilterPreferences.VIEW_SUFFIXES -> {
                        val value: JsonPrimitive? =
                            if (suffix in FilterPreferences.INT_SUFFIXES) {
                                snapshot.raw(intPreferencesKey(name))?.let { JsonPrimitive(it) }
                            } else {
                                snapshot.raw(booleanPreferencesKey(name))?.let { JsonPrimitive(it) }
                            }
                        value?.let { grouped.getOrPut(filterKey) { LinkedHashMap() }[suffix] = it }
                    }
                }
            }
        }
        val entries = buildJsonArray {
            grouped.forEach { (filterKey, values) ->
                if (!isAcceptedKey(filterKey)) return@forEach
                add(
                    buildJsonObject {
                        put("uuid", filterKey)
                        put("values", JsonObject(values))
                        put(LaneBlobs.TS_KEY, stamps[filterKey] ?: 0L)
                    },
                )
            }
        }
        if (entries.isEmpty() && tombs.isEmpty()) return null
        val tombArray = buildJsonArray {
            tombs.entries.sortedBy { it.key }.forEach { (filterKey, ts) ->
                // live local state outranks a stale tombstone (re-created settings after a
                // delete, or a server tomb still in flight): emitting both would be ambiguous
                if (grouped.containsKey(filterKey)) return@forEach
                add(
                    buildJsonObject {
                        put("uuid", filterKey)
                        put(LaneBlobs.DELETED_KEY, true)
                        put(LaneBlobs.TS_KEY, ts)
                    },
                )
            }
        }
        return buildJsonObject {
            put("version", supportedVersion)
            put(LaneBlobs.TS_KEY, maxOf(stamps.values.maxOrNull() ?: 0L, tombs.values.maxOrNull() ?: 0L))
            put("entries", JsonArray(entries + tombArray))
        }
    }

    override suspend fun applyMerged(merged: JsonObject) {
        val tombs = LinkedHashMap<String, Long>()
        (merged["entries"] as? JsonArray ?: return).forEach { element ->
            val entry = element as? JsonObject ?: return@forEach
            val filterKey = (entry["uuid"] as? JsonPrimitive)?.contentOrNull ?: return@forEach
            // tombstones bypass shape validation: their whole point is to kill keys the validator
            // no longer accepts (the owner is gone)
            if (isTrueFlag(entry[LaneBlobs.DELETED_KEY])) {
                tombs[filterKey] = (entry[LaneBlobs.TS_KEY] as? JsonPrimitive)?.longOrNull ?: 0L
            }
        }
        // 1. Tombstones first: drop local keys (stamps included) and mirror into the sidecar so
        //    the next localModel re-derives the identical blob (DD5 echo suppression).
        tombs.forEach { (filterKey, ts) ->
            tasksPreferences.removeByPrefix("${FilterPreferences.KEY_PREFIX}_${filterKey}_")
            tombstones.put(filterKey, ts)
        }
        // 2. Live entries
        (merged["entries"] as? JsonArray ?: return).forEach { element ->
            val entry = element as? JsonObject ?: return@forEach
            val filterKey = (entry["uuid"] as? JsonPrimitive)?.contentOrNull ?: return@forEach
            if (isTrueFlag(entry[LaneBlobs.DELETED_KEY])) return@forEach
            if (!isAcceptedKey(filterKey)) {
                warn("entry '$filterKey': unaccepted key shape — skipped")
                return@forEach
            }
            val values = entry["values"] as? JsonObject
            if (values.isNullOrEmpty()) {
                warn("entry '$filterKey': empty values — skipped")
                return@forEach
            }
            val decoded = LinkedHashMap<String, Any>()
            var rejected: String? = null
            values.forEach { (suffix, element) ->
                if (rejected != null) return@forEach
                when {
                    suffix !in FilterPreferences.VIEW_SUFFIXES ->
                        rejected = "unknown suffix '$suffix'"
                    suffix in FilterPreferences.INT_SUFFIXES -> {
                        val int = (element as? JsonPrimitive)?.intOrNull
                        if (int == null) rejected = "non-int value for '$suffix'" else decoded[suffix] = int
                    }
                    else -> {
                        val bool = (element as? JsonPrimitive)?.booleanOrNull
                        if (bool == null) rejected = "non-boolean value for '$suffix'" else decoded[suffix] = bool
                    }
                }
            }
            rejected?.let {
                warn("entry '$filterKey': $it — entry skipped (fail closed)")
                return@forEach
            }
            val ts = (entry[LaneBlobs.TS_KEY] as? JsonPrimitive)?.longOrNull ?: 0L
            tombstones.remove(filterKey) // merge chose live: tombstone is history
            tasksPreferences.edit { editor ->
                FilterPreferences.VIEW_SUFFIXES.forEach { suffix ->
                    val key = valueKey(filterKey, suffix)
                    if (suffix in FilterPreferences.INT_SUFFIXES) {
                        (decoded[suffix] as? Int)?.let { editor[intPreferencesKey(key)] = it }
                            ?: editor.remove(intPreferencesKey(key))
                    } else {
                        (decoded[suffix] as? Boolean)?.let { editor[booleanPreferencesKey(key)] = it }
                            ?: editor.remove(booleanPreferencesKey(key))
                    }
                }
                if (ts > 0L) {
                    editor[longPreferencesKey(FilterPreferences.tsKeyOf(filterKey))] = ts
                } else {
                    editor.remove(longPreferencesKey(FilterPreferences.tsKeyOf(filterKey)))
                }
            }
        }
        // 3. Reap sidecar tombs the merge dropped entirely (deletion converged everywhere).
        val mergedKeys = (merged["entries"] as? JsonArray).orEmpty()
            .mapNotNull { ((it as? JsonObject)?.get("uuid") as? JsonPrimitive)?.contentOrNull }
            .toSet()
        tombstones.load().keys.forEach { filterKey ->
            if (filterKey !in mergedKeys) tombstones.remove(filterKey)
        }
    }

    private fun isTrueFlag(element: JsonElement?): Boolean =
        element is JsonPrimitive && !element.isString && element.content == "true"

    /**
     * Allowlist (R6 §4): stable filter-key shapes only, and for `custom_`/`list_` the owner must
     * exist right now — a reference to a deleted filter/calendar is garbage: never pushed, never
     * applied. Server-side residue dies in the entries merge (localModel absence = deletion, and
     * an entry nobody defends converges to removed); local residue is inert and inherits nothing.
     */
    private fun isAcceptedKey(filterKey: String): Boolean = when {
        filterKey.startsWith("custom_") ->
            filterKey.removePrefix("custom_") in validator.filterUuids
        filterKey.startsWith("list_") ->
            filterKey.removePrefix("list_") in validator.calendarUuids
        filterKey.startsWith("place_") || filterKey.startsWith("tag_") ->
            filterKey.length > 6
        filterKey.startsWith("builtin_") ->
            filterKey.removePrefix("builtin_") in BUILTIN_NAMES
        else -> false
    }

    /** Splits `<filterKey>_<suffix>` using the closed suffix set (filter keys may contain underscores). */
    private fun parse(tail: String): Pair<String, String>? {
        for (suffix in FilterPreferences.VIEW_SUFFIXES + FilterPreferences.TS_SUFFIX) {
            val marker = "_$suffix"
            if (tail.endsWith(marker) && tail.length > marker.length) {
                return tail.removeSuffix(marker) to suffix
            }
        }
        return null
    }

    private fun valueKey(filterKey: String, suffix: String) = "${FilterPreferences.KEY_PREFIX}_${filterKey}_$suffix"

    private fun warn(text: String) = syncLog.warn(wireName, text)

    companion object {
        private const val PREFIX = "${FilterPreferences.KEY_PREFIX}_"

        /** Static builtin filter names from org.tasks.filters.key() — identical on every device. */
        val BUILTIN_NAMES = setOf(
            "my_tasks",
            "pick_all",
            "today",
            "recently_modified",
            "timer",
            "snoozed",
            "notifications",
            "search",
            "pick_search",
            "empty",
        )
    }
}
