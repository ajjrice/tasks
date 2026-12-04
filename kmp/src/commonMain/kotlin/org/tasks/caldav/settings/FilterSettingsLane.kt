package org.tasks.caldav.settings

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import org.tasks.data.NO_ORDER
import org.tasks.data.dao.FilterDao
import org.tasks.data.entity.Filter
import org.tasks.time.DateTimeUtils2

/**
 * Filter-settings lane (M1d.1; SPEC D2 scope item #1). Saved custom filters travel as an
 * ENTRIES blob keyed by filter `uuid` (DD3), with per-entry LWW `ts` = row modified time
 * (DD6), a drawer `order` array (D8 entries/sequence split), and local tombstones for
 * deletions (G1 doctrine: deletions travel only as tombstones).
 *
 * Reference re-encoding goes through [FilterRefCodec]: closed-world and fail-closed — one
 * unclassifiable `values` key or criterion identifier refuses the WHOLE lane serialize (G5)
 * and lands a WARN in [SettingsSyncLog]. Dangling list refs land hollow (DD7), also logged.
 *
 * Apply-side ts discipline (DD5 echo suppression): upserts write the SERVER's `ts` explicitly,
 * and order application re-stamps each row with its OWN unchanged `ts` — so a pure adoption
 * leaves the local model byte-identical to the server blob and the lane never re-pushes it.
 * This is why row stamping lives at Kotlin write sites and not in a DB trigger: a trigger
 * cannot distinguish "user edit" from "applier reproducing server content".
 */
class FilterSettingsLane(
    private val filterDao: FilterDao,
    private val resolver: FilterRefResolver,
    private val tombstones: FilterTombstones,
    private val syncLog: SettingsSyncLog,
) : SettingsLane {

    override val wireName: String = LaneWire.FILTER_SETTINGS
    override val kind: LaneBlobs.Kind = LaneBlobs.Kind.ENTRIES

    override suspend fun localModel(): JsonObject? {
        val filters = filterDao.getFilters()
        val tombs = tombstones.load()
        if (filters.none { it.uuid != null } && tombs.isEmpty()) return null
        var refused: String? = null
        val entries = buildJsonArray {
            filters.forEach { f ->
                if (refused != null) return@forEach
                val uuid = f.uuid
                if (uuid == null) {
                    warn("filter '${f.title}' has no uuid (migration gap?) — excluded from lane")
                    return@forEach
                }
                FilterRefCodec.validateCriterion(f.criterion)?.let {
                    refused = it
                    return@forEach
                }
                when (val encoded = FilterRefCodec.encodeValues(f.values, resolver)) {
                    is RefEncode.Rejected -> refused = encoded.reason
                    is RefEncode.Encoded -> {
                        encoded.warnings.forEach { warn("filter '$uuid': $it") }
                        add(
                            buildJsonObject {
                                put("uuid", uuid)
                                f.title?.let { put("title", it) }
                                f.sql?.let { put("sql", it) }
                                if (encoded.values.isNotEmpty()) put("values", encoded.values)
                                f.criterion?.let { put("criterion", it) }
                                f.color?.takeIf { it != 0 }?.let { put("color", it) }
                                f.icon?.let { put("icon", it) }
                                put(LaneBlobs.TS_KEY, f.ts)
                            },
                        )
                    }
                }
            }
        }
        refused?.let {
            // G5 fail-closed: one unclassifiable key blocks the whole lane push.
            warn("lane serialize refused: $it")
            return null
        }
        val tombArray = buildJsonArray {
            tombs.entries.sortedBy { it.key }.forEach { (uuid, ts) ->
                add(
                    buildJsonObject {
                        put("uuid", uuid)
                        put(LaneBlobs.DELETED_KEY, true)
                        put(LaneBlobs.TS_KEY, ts)
                    },
                )
            }
        }
        val order = buildJsonArray {
            filters.flatMap { f -> listOfNotNull(f.uuid).map { uuid -> uuid to f } }
                .sortedWith(compareBy({ it.second.order }, { it.second.id }))
                .forEach { add(JsonPrimitive(it.first)) }
        }
        return buildJsonObject {
            put("version", supportedVersion)
            put(LaneBlobs.TS_KEY, maxTs(filters.map { it.ts } + tombs.values))
            put("order", order)
            put("entries", JsonArray(entries + tombArray))
        }
    }

    override suspend fun applyMerged(merged: JsonObject) {
        val live = LinkedHashMap<String, JsonObject>()
        val tombs = LinkedHashMap<String, Long>()
        asArray(merged["entries"]).forEach { element ->
            val entry = element as? JsonObject ?: return@forEach
            val uuid = (entry["uuid"] as? JsonPrimitive)?.contentOrNull ?: return@forEach
            val ts = (entry[LaneBlobs.TS_KEY] as? JsonPrimitive)?.longOrNull
                ?: DateTimeUtils2.currentTimeMillis()
            if (isTrueFlag(entry[LaneBlobs.DELETED_KEY])) tombs[uuid] = ts else live[uuid] = entry
        }

        // 1. Tombstones claim their local rows first (a live entry for the same uuid below
        //    may still resurrect — the engine merge already decided, this just applies).
        tombs.forEach { (uuid, ts) ->
            filterDao.getByUuid(uuid)?.let { filterDao.delete(it.id) }
            tombstones.put(uuid, ts)
        }

        // 2. Live upserts — server ts written explicitly so the row reproduces server content.
        live.forEach { (uuid, entry) ->
            val criterion = (entry["criterion"] as? JsonPrimitive)?.contentOrNull
            FilterRefCodec.validateCriterion(criterion)?.let {
                warn("entry $uuid: $it — entry skipped (fail closed)")
                return@forEach
            }
            when (val decoded = FilterRefCodec.decodeValues(entry["values"] as? JsonObject, resolver)) {
                is RefDecode.Rejected -> {
                    warn("entry $uuid: ${decoded.reason} — entry skipped (fail closed)")
                    return@forEach
                }
                is RefDecode.Decoded -> {
                    decoded.warnings.forEach { warn("entry $uuid: $it") }
                    val ts = (entry[LaneBlobs.TS_KEY] as? JsonPrimitive)?.longOrNull
                        ?: DateTimeUtils2.currentTimeMillis()
                    val title = (entry["title"] as? JsonPrimitive)?.contentOrNull
                    val sql = (entry["sql"] as? JsonPrimitive)?.contentOrNull
                    val color = (entry["color"] as? JsonPrimitive)?.intOrNull ?: 0
                    val icon = (entry["icon"] as? JsonPrimitive)?.contentOrNull
                    val existing = filterDao.getByUuid(uuid)
                    if (existing == null) {
                        filterDao.insert(
                            Filter(
                                id = 0,
                                title = title,
                                sql = sql,
                                values = decoded.valuesBlob,
                                criterion = criterion,
                                color = color,
                                icon = icon,
                                order = NO_ORDER,
                                uuid = uuid,
                                ts = ts,
                            ),
                        )
                    } else if (existing.ts > ts) {
                        warn("entry $uuid: local copy newer than merge decision — keeping local")
                    } else if (
                        contentDiffers(existing, title, sql, decoded.valuesBlob, criterion, color, icon) ||
                        existing.ts != ts
                    ) {
                        filterDao.update(
                            existing.copy(
                                title = title,
                                sql = sql,
                                values = decoded.valuesBlob,
                                criterion = criterion,
                                color = color,
                                icon = icon,
                                ts = ts,
                            ),
                        )
                    }
                    tombstones.remove(uuid) // merge chose live: tombstone is history
                }
            }
        }

        // 3. Reaps — keys the merge dropped entirely (deletion already converged everywhere).
        val mergedKeys = live.keys + tombs.keys
        filterDao.getFilters().forEach { f ->
            val uuid = f.uuid ?: return@forEach
            if (uuid !in mergedKeys) filterDao.delete(f.id)
        }
        tombstones.load().keys.forEach { uuid ->
            if (uuid !in mergedKeys) tombstones.remove(uuid)
        }

        // 4. Order — positions from the merged array, each row keeping its OWN ts so applying
        //    the server's order never dirties the lane (DD5 echo suppression).
        asArray(merged["order"]).forEachIndexed { position, element ->
            val uuid = (element as? JsonPrimitive)?.contentOrNull ?: return@forEachIndexed
            val row = filterDao.getByUuid(uuid) ?: return@forEachIndexed
            if (row.order != position) filterDao.setOrder(row.id, position, row.ts)
        }
    }

    private fun contentDiffers(
        existing: Filter,
        title: String?,
        sql: String?,
        valuesBlob: String,
        criterion: String?,
        color: Int,
        icon: String?,
    ): Boolean =
        existing.title != title ||
            existing.sql != sql ||
            existing.values.orEmpty() != valuesBlob ||
            existing.criterion != criterion ||
            (existing.color ?: 0) != color ||
            existing.icon != icon

    private fun maxTs(values: List<Long>): Long = values.maxOrNull() ?: 0L

    private fun isTrueFlag(v: JsonElement?): Boolean =
        v is JsonPrimitive && !v.isString && v.content == "true"

    private fun asArray(element: JsonElement?): JsonArray = element as? JsonArray ?: JsonArray(emptyList())

    private fun warn(text: String) = syncLog.warn(wireName, text)
}
