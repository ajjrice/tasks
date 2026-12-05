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
import org.tasks.preferences.FilterPreferences
import org.tasks.preferences.TasksPreferences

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
 * Validation is SHAPE-only, never owner-existence (M2c live finding, 2026-12-05): an entry whose
 * filter/calendar is not (yet) present locally stays inert keys — harmless — while refusing it
 * would open a zero-loss violation: the applier's refusal makes the re-derived local model differ
 * from the merge result, the engine pushes the pruned model, and a device holding a one-pass-stale
 * identity snapshot DELETES another device's live entry (identity lives in the rekeyed uuid keys,
 * not in validator membership; Upgrade_15_15_3 sweeps owner-verified-gone legacy keys at migration).
 * Only corruption is refused: unknown suffix, wrong value type, empty key tail.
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
 * Shapes outside the allowlist (pre-rekey `list_<account>_…` residue is rekeyed or swept by
 * Upgrade_15_15_3; keys under other prefixes never carry the `filter_sort_` namespace) are
 * invisible: never pushed, never applied.
 *
 * DD11 identity translation (M3c): `list_` owner keys embed the calendar's LOCAL uuid
 * (per-install random — RISK-1). When a [listIdentity] resolver is supplied, `list_<cdl>` keys
 * travel on the wire as `list_<sync>` (the D9 adopted identity) and are translated back at
 * apply; un-adopted or unknown tails stand untranslated (inert on peers, heals after the
 * handshake). All other owner prefixes (`custom_`, `tag_`, `place_`, `builtin_`) already carry
 * stable identity and pass through untouched.
 */
class ViewSettingsLane(
    private val tasksPreferences: TasksPreferences,
    private val tombstones: ViewTombstones,
    private val syncLog: SettingsSyncLog,
    private val listIdentity: FilterRefResolver? = null,
) : SettingsLane {

    override val wireName: String = LaneWire.LIST_VIEW_SETTINGS
    override val kind: LaneBlobs.Kind = LaneBlobs.Kind.ENTRIES
    override val pullBefore: List<String> = listOf(LaneWire.FILTER_SETTINGS, LaneWire.LIST_ORDERING)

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
                if (!isAcceptedShape(filterKey)) return@forEach
                add(
                    buildJsonObject {
                        put("uuid", toWireKey(filterKey))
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
                        put("uuid", toWireKey(filterKey))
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
        tombs.forEach { (wireKey, ts) ->
            val filterKey = toLocalKey(wireKey)
            tasksPreferences.removeByPrefix("${FilterPreferences.KEY_PREFIX}_${filterKey}_")
            tombstones.put(filterKey, ts)
        }
        // 2. Live entries
        (merged["entries"] as? JsonArray ?: return).forEach { element ->
            val entry = element as? JsonObject ?: return@forEach
            val filterKey = toLocalKey((entry["uuid"] as? JsonPrimitive)?.contentOrNull ?: return@forEach)
            if (isTrueFlag(entry[LaneBlobs.DELETED_KEY])) return@forEach
            if (!isAcceptedShape(filterKey)) {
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
            .map { toLocalKey(it) }
            .toSet()
        tombstones.load().keys.forEach { filterKey ->
            if (filterKey !in mergedKeys) tombstones.remove(filterKey)
        }
    }

    private fun isTrueFlag(element: JsonElement?): Boolean =
        element is JsonPrimitive && !element.isString && element.content == "true"

    /**
     * Allowlist (R6 §4): the five stable filter-key shapes, tail non-empty. No owner-existence
     * check — see class kdoc for the zero-loss argument; migration (Upgrade_15_15_3) owns
     * owner-verified cleanup. Suffix/type validation elsewhere refuses corruption.
     */
    private fun isAcceptedShape(filterKey: String): Boolean =
        (filterKey.startsWith("custom_") ||
            filterKey.startsWith("list_") ||
            filterKey.startsWith("place_") ||
            filterKey.startsWith("tag_") ||
            filterKey.startsWith("builtin_")) &&
            filterKey.substringAfter('_').isNotEmpty()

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

    /**
     * DD11 encode side: `list_<cdl>` → `list_<sync>` when this device has adopted the D9
     * identity; everything else (no resolver, other owner prefixes, un-adopted calendar)
     * stands as-is — an inert local `list_<sync>` key (landed before adoption) also stands,
     * which is what keeps echo suppression byte-clean.
     */
    private fun toWireKey(filterKey: String): String {
        val identity = listIdentity ?: return filterKey
        if (!filterKey.startsWith(LIST_OWNER_PREFIX)) return filterKey
        val sync = identity.syncUuidForCalendar(filterKey.removePrefix(LIST_OWNER_PREFIX))
            ?: return filterKey
        return LIST_OWNER_PREFIX + sync
    }

    /** DD11 decode side: `list_<sync>` → `list_<cdl>` when this device owns the calendar. */
    private fun toLocalKey(filterKey: String): String {
        val identity = listIdentity ?: return filterKey
        if (!filterKey.startsWith(LIST_OWNER_PREFIX)) return filterKey
        val cdl = identity.calendarUuidForSyncUuid(filterKey.removePrefix(LIST_OWNER_PREFIX))
            ?: return filterKey
        return LIST_OWNER_PREFIX + cdl
    }

    companion object {
        private const val PREFIX = "${FilterPreferences.KEY_PREFIX}_"
        private const val LIST_OWNER_PREFIX = "list_"
    }
}
