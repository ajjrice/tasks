package org.tasks.caldav.settings

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Engine-level canonicalization layer (canonical-json-rules.md §5, §7): lane-structural
 * normalizations applied to a lane model before [CanonicalJson] encodes it.
 *
 * Entry arrays are sorted by stable key and tombstones stripped to the minimal
 * {uuid,deleted,ts} form — user-visible order NEVER lives in entry-array position (it lives in
 * the lane's dedicated order array), which is what makes a pure reorder hash as an order-lane
 * change and not as N entry changes (D8 entries/sequence split).
 */
object LaneBlobs {

    enum class Kind { ENTRIES, SETTINGS_MAP, SEQUENCE }

    const val DELETED_KEY = "deleted"
    const val TS_KEY = "ts"

    /** Lane models parsed from untrusted blobs re-enter here; encode is guarded separately. */
    fun canonicalize(model: JsonObject, kind: Kind): JsonObject = when (kind) {
        Kind.ENTRIES -> canonicalizeEntries(model)
        Kind.SETTINGS_MAP -> canonicalizeSettingsMap(model)
        Kind.SEQUENCE -> canonicalizeSequence(model)
    }

    fun hashOf(canonical: JsonObject): String =
        PureSha256.hashHex(CanonicalJson.encode(canonical).encodeToByteArray())

    private fun canonicalizeEntries(model: JsonObject): JsonObject {
        val entries = (model["entries"] as? JsonArray) ?: JsonArray(emptyList())
        val sorted = entries
            .map { it as JsonObject }
            .sortedWith(Comparator { a, b ->
                CanonicalJson.CODE_POINT_ORDER.compare(a["uuid"]?.toString() ?: "", b["uuid"]?.toString() ?: "")
            })
            .map { entry -> if (isTrueFlag(entry[DELETED_KEY])) stripToTombstone(entry) else entry }
        return buildJsonObject {
            model["version"]?.let { put("version", it) }
            model["ts"]?.let { put(TS_KEY, it) }
            put("entries", buildJsonArray { sorted.forEach { add(it) } })
            model["order"]?.let { put("order", it) }
        }
    }

    private fun canonicalizeSettingsMap(model: JsonObject): JsonObject {
        val settings = (model["settings"] as? JsonObject) ?: JsonObject(emptyMap())
        val sortedEntries = settings.entries
            .sortedWith { a, b -> CanonicalJson.CODE_POINT_ORDER.compare(a.key, b.key) }
            .map { (key, value) ->
                val obj = value as JsonObject
                key to if (isTrueFlag(obj[DELETED_KEY])) {
                    stripToTombstone(obj, uuidKey = false)
                } else {
                    obj
                }
            }
        return buildJsonObject {
            model["version"]?.let { put("version", it) }
            put("settings", JsonObject(sortedEntries.toMap()))
        }
    }

    private fun canonicalizeSequence(model: JsonObject): JsonObject {
        val deleted = (model["deleted"] as? JsonArray) ?: JsonArray(emptyList())
        val sortedDeleted = deleted
            .map { it as JsonObject }
            .sortedWith(Comparator { a, b ->
                CanonicalJson.CODE_POINT_ORDER.compare(a["ref"]?.toString() ?: "", b["ref"]?.toString() ?: "")
            })
        return buildJsonObject {
            model["version"]?.let { put("version", it) }
            model["ts"]?.let { put(TS_KEY, it) }
            model["items"]?.let { put("items", it) } // rule 4: user-visible order preserved verbatim
            put("deleted", buildJsonArray { sortedDeleted.forEach { add(it) } })
        }
    }

    /**
     * JSON boolean true test. NOT `== JsonPrimitive(true)`: kotlinx JsonLiteral.equals also
     * compares the internal `primitive` field, which the parser leaves null — parsed `true`
     * never equals JsonPrimitive(true).
     */
    private fun isTrueFlag(v: JsonElement?): Boolean =
        v is JsonPrimitive && !v.isString && v.content == "true"

    /** Rule 7: tombstones carry no stale payload fields — anti-resurrection hygiene. */
    private fun stripToTombstone(entry: JsonObject, uuidKey: Boolean = true): JsonObject =
        buildJsonObject {
            if (uuidKey) (entry["uuid"] as? JsonPrimitive)?.let { put("uuid", it) }
            put(DELETED_KEY, true)
            entry[TS_KEY]?.let { put(TS_KEY, it) }
        }
}
