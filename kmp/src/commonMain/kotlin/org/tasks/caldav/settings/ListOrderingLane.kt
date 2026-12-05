package org.tasks.caldav.settings

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import org.tasks.data.dao.CaldavDao

/**
 * Sidebar list-ordering lane (SPEC D8 + D9, M3). The user's drawer LIST-section order travels
 * as an ENTRIES blob whose entry ids are `list_<sync_uuid>` — the D9 cross-device calendar
 * identity, never the per-install local `cdl_uuid` (RISK-1: local uuids are random per install).
 *
 * Presence-only, NO tombstones: calendar deletion is not drawer intent, so a vanished entry is
 * a converged deletion (reap), never a proven deletion the way filter deletion is. A re-created
 * or re-adopted calendar simply reappears in [localModel] and the entry merge revives it.
 *
 * The server blob is the master mirror: every device contributes the order of the calendars it
 * knows; the engine's whole-array LWW order merge (D8 amendment) composes them; the applier
 * writes positions back into `cdl_order` (a render cache) with the entry's server `ts` as the
 * local stamp, so a pure adoption re-derives byte-identical content (DD5 echo suppression).
 *
 * Push readiness gate: the model is a mirror only when every local calendar of the account has
 * completed the D9 identity handshake. While any row has `cdl_synced = 0`, its entry would carry
 * no stable identity — push is skipped (pull still adopts server content) until the handshake
 * pass catches up.
 */
class ListOrderingLane(
    private val caldavDao: CaldavDao,
    private val accountUuid: String,
    private val syncLog: SettingsSyncLog,
) : SettingsLane {

    override val wireName: String = LaneWire.LIST_ORDERING
    override val kind: LaneBlobs.Kind = LaneBlobs.Kind.ENTRIES
    override val pullBefore: List<String> = listOf(LaneWire.FILTER_SETTINGS)

    override suspend fun localModel(): JsonObject? {
        val rows = knownCalendars()
        if (rows.isEmpty()) return null
        // Mirror the drawer's display order: manual order first (NO_ORDER = -1 sorts ahead,
        // matching the pre-drag state), then name, then sync uuid for full determinism.
        val ordered = rows.sortedWith(
            compareBy({ it.order }, { it.name?.lowercase() ?: "" }, { it.syncUuid }),
        )
        return buildJsonObject {
            put("version", supportedVersion)
            put(LaneBlobs.TS_KEY, ordered.maxOf { it.ts })
            put("order", JsonArray(ordered.map { JsonPrimitive(idOf(it.syncUuid)) }))
            put(
                "entries",
                buildJsonArray {
                    ordered.forEach { row ->
                        add(
                            buildJsonObject {
                                put("uuid", idOf(row.syncUuid))
                                put(LaneBlobs.TS_KEY, row.ts)
                            },
                        )
                    }
                },
            )
        }
    }

    override suspend fun applyMerged(merged: JsonObject) {
        val rows = knownCalendars().associateBy { idOf(it.syncUuid) }
        val tsById = LinkedHashMap<String, Long>()
        (merged["entries"] as? JsonArray).orEmpty().forEach { element ->
            val entry = element as? JsonObject ?: return@forEach
            if (isTrueFlag(entry[LaneBlobs.DELETED_KEY])) return@forEach // reap-only lane: ignores tombs
            val id = (entry["uuid"] as? JsonPrimitive)?.contentOrNull ?: return@forEach
            tsById[id] = (entry[LaneBlobs.TS_KEY] as? JsonPrimitive)?.longOrNull ?: 0L
        }
        val applied = HashSet<String>()
        var position = 0
        (merged["order"] as? JsonArray).orEmpty().forEach { element ->
            val id = (element as? JsonPrimitive)?.contentOrNull ?: return@forEach
            val row = rows[id]
            // Unknown ids stay inert (zero-loss: refusing/pruning here would make the re-derived
            // model differ from the merge and the push phase would clobber other devices' mirror).
            if (row != null && applied.add(id)) {
                val ts = tsById[id] ?: row.ts
                if (row.order != position || row.ts != ts) {
                    caldavDao.setOrder(row.id, position, ts)
                }
                position++
            }
        }
        // Live entries the order array lost (defensive; the engine prunes order to live
        // membership, so this only fires on hand-crafted blobs): append in uuid order.
        tsById.keys.filter { it !in applied }.sorted().forEach { id ->
            val row = rows[id] ?: return@forEach
            val ts = tsById[id] ?: row.ts
            if (row.order != position || row.ts != ts) {
                caldavDao.setOrder(row.id, position, ts)
            }
            position++
        }
    }

    override suspend fun pushEnabled(): Boolean =
        caldavDao.countUnsyncedCalendars(accountUuid) == 0

    private suspend fun knownCalendars() =
        caldavDao.getCalendarsByAccount(accountUuid).filter { it.synced && it.syncUuid.isNotEmpty() }

    private fun idOf(syncUuid: String) = PREFIX + syncUuid

    companion object {
        /** Shares the view lane's `list_` owner vocabulary; here the tail is the D9 sync uuid. */
        const val PREFIX = "list_"

        private fun isTrueFlag(v: JsonElement?): Boolean =
            v is JsonPrimitive && !v.isString && v.content == "true"
    }
}
