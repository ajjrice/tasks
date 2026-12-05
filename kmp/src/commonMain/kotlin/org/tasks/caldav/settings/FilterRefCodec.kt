package org.tasks.caldav.settings

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.tasks.filters.mapFromSerializedString
import org.tasks.filters.mapToSerializedString

/**
 * Closed-world reference re-encode codec for the filter-settings lane (SPEC DD7, gate G5,
 * per the R1 audit `recon/R1-filter-reference-audit.md` §6).
 *
 * The persisted `values` blob (pipe-joined `key|svalue|` segments, FilterValuesSerializer) is
 * parsed and every key classified against the audit's closed table. Anything unclassified
 * refuses the whole lane's serialization — fail closed (G5), because the G5 failure mode is a
 * filter that "works" locally but files tasks into the wrong list on the peer device.
 *
 * Classification (R1 §6):
 *  - `caldav` → list reference: re-encoded as `{"ref":"list","acct":<account uuid>,"uuid":<calendar uuid>}`
 *    — account uuid + calendar remote-id, never local row ids (DD7). Unpaired on the encoding
 *    device: still encoded (without `acct`) plus a warning — reference-tolerant.
 *  - `tags-tag` → tag identity by name string (the app's existing cross-device contract).
 *  - `dueDate` / `hideUntil` / `importance` → literals or PermaSql tokens (`EODT()` …): portable
 *    verbatim; must NOT be numerically pre-resolved at export.
 *  - `place` / `gtasks` → device-local uid / legacy Google list id: dropped with a warning —
 *    no cross-device meaning (R1 §6 ruling "drop or null-out in payload").
 *  - anything else → [RefEncode.Rejected]. Non-string segment types (`i/d/l/b`) → Rejected too:
 *    no current writer produces them (R1 §4) and Int/Long row-id smuggling is the named G5 risk.
 *
 * The `sql` and `criterion` columns carry the same references embedded as pre-materialized text;
 * R1 §Q4 verified no persisted filter kind embeds local row ids there, so they pass through as
 * text — but [validateCriterion] still closes the identifier universe (G5).
 *
 * Decoding is reference-tolerant in the other direction too: a list ref whose calendar is absent
 * on this device lands anyway and warns (hollow filter, heals when the account/list appears —
 * DD7). Only malformed or unclassifiable wire shapes reject at apply.
 */
sealed class RefEncode {
    data class Encoded(val values: JsonObject, val warnings: List<String> = emptyList()) : RefEncode()
    data class Rejected(val reason: String) : RefEncode()
}

sealed class RefDecode {
    data class Decoded(val valuesBlob: String, val warnings: List<String> = emptyList()) : RefDecode()
    data class Rejected(val reason: String) : RefDecode()
}

/** Device-side lookups the codec needs; DI binds it to FilterDao/CaldavDao in M1d. */
interface FilterRefResolver {
    /** Account uuid owning [calendarUuid] on this device, or null when unknown/dangling. */
    fun accountUuidForCalendar(calendarUuid: String): String?

    /** Whether a calendar with this uuid exists locally (hollow-ref warning at apply). */
    fun calendarExists(calendarUuid: String): Boolean

    /**
     * D9/DD11: the adopted cross-device identity for local calendar [calendarUuid], or null
     * while the identity handshake is incomplete. List references carry the SYNC uuid on the
     * wire — the per-install local uuid is meaningless on peers (RISK-1).
     */
    fun syncUuidForCalendar(calendarUuid: String): String? = null

    /** D9/DD11: local calendar uuid adopted for wire [syncUuid], or null when unknown here. */
    fun calendarUuidForSyncUuid(syncUuid: String): String? = null
}

object FilterRefCodec {

    const val REF_KEY = "ref"
    const val REF_LIST = "list"
    const val ACCT_KEY = "acct"
    const val UUID_KEY = "uuid"

    private const val KEY_CALDAV = "caldav" // CaldavTask.KEY — value is CaldavCalendar.uuid
    private const val KEY_TAG = "tags-tag" // Tag.KEY — value is the tag NAME (name identity)
    private const val KEY_DUE_DATE = "dueDate" // Task.DUE_DATE.name — LIT or PermaSql token
    private const val KEY_HIDE_UNTIL = "hideUntil" // Task.HIDE_UNTIL.name — same token set
    private const val KEY_IMPORTANCE = "importance" // Task.IMPORTANCE.name — "0".."3"

    /** Classified but not portable across devices: dropped with a warning (R1 §6). */
    private val DROP_KEYS = setOf("place", "gtasks")

    /**
     * Closed criterion identifier catalog — the union of the Android and compose criterion
     * catalogs (R1 §2, byte-compatible by stated intent). `gtaskslist` is the legacy alias of
     * the caldav criterion (`FilterCriteriaProvider.kt:108`).
     */
    val CRITERION_CATALOG: Set<String> = setOf(
        "active", "title", "importance", "startDate", "dueDate",
        "gtaskslist", "caldavlist", "tag_is", "tag_contains",
        "recur", "completed", "hidden", "parent", "subtask", "reminders",
    )

    /** Encode one filter row's `values` blob for the wire. */
    fun encodeValues(valuesBlob: String?, resolver: FilterRefResolver): RefEncode {
        val parsed = mapFromSerializedString(valuesBlob)
        for ((key, value) in parsed) {
            if (value !is String) {
                return RefEncode.Rejected(
                    "values key '$key' serialized with a non-string type (${value::class.simpleName}) — " +
                        "local-id smuggling channel (G5); refusing lane",
                )
            }
        }
        val warnings = mutableListOf<String>()
        val out = mutableMapOf<String, JsonElement>()
        for (key in parsed.keys.sorted()) {
            val value = parsed[key] as String
            when {
                key == KEY_CALDAV -> {
                    val acct = resolver.accountUuidForCalendar(value)
                    if (acct == null) {
                        warnings += "list reference '$value' is not paired to a local account (dangling on the encoding device)"
                    }
                    // DD11: the wire carries the D9 sync uuid; an un-adopted reference falls back
                    // to the local id (hollow on peers, heals after the handshake + next push).
                    val sync = resolver.syncUuidForCalendar(value)
                    if (sync == null) {
                        warnings += "list reference '$value' has no adopted cross-device identity yet (D9) — encoding local id"
                    }
                    out[key] = buildJsonObject {
                        put(REF_KEY, REF_LIST)
                        if (acct != null) put(ACCT_KEY, acct)
                        put(UUID_KEY, sync ?: value)
                    }
                }
                key == KEY_TAG || key == KEY_DUE_DATE || key == KEY_HIDE_UNTIL || key == KEY_IMPORTANCE ->
                    out[key] = JsonPrimitive(value)
                key in DROP_KEYS ->
                    warnings += "dropped values key '$key' — device-local reference, no cross-device meaning (R1 §6)"
                else -> return RefEncode.Rejected("unclassified values key '$key' (closed-world, G5)")
            }
        }
        return RefEncode.Encoded(JsonObject(out), warnings.toList())
    }

    /** Decode one wire `values` object back to the app's serialized blob for apply. */
    fun decodeValues(values: JsonObject?, resolver: FilterRefResolver): RefDecode {
        if (values == null) return RefDecode.Decoded("")
        val warnings = mutableListOf<String>()
        val map = mutableMapOf<String, Any>()
        for ((key, element) in values) {
            if (key == KEY_CALDAV) {
                when (element) {
                    is JsonObject -> {
                        val ref = (element[REF_KEY] as? JsonPrimitive)?.content
                        if (ref != REF_LIST) {
                            return RefDecode.Rejected("values key '$key' has unknown ref type '$ref'")
                        }
                        val uuid = (element[UUID_KEY] as? JsonPrimitive)?.content
                            ?: return RefDecode.Rejected("list ref under '$key' has no uuid")
                        map[key] = translateToLocal(uuid, resolver, warnings)
                    }
                    // Tolerate a plain string (defensive; canonical writers emit the ref object).
                    is JsonPrimitive -> {
                        val uuid = element.content
                        map[key] = translateToLocal(uuid, resolver, warnings)
                    }
                    else -> return RefDecode.Rejected("malformed wire value under '$key'")
                }
            } else if (element is JsonPrimitive) {
                map[key] = element.content
            } else {
                return RefDecode.Rejected("malformed wire value under '$key' (untrusted blob)")
            }
        }
        return RefDecode.Decoded(mapToSerializedString(map), warnings.toList())
    }

    /**
     * DD11 payload-boundary translation: a wire list reference arrives as a D9 sync uuid (new
     * writers) or a bare local uuid (pre-D9 blobs). A known sync uuid resolves to THIS device's
     * local calendar uuid; anything else stands as-is and warns hollow when unmatched.
     */
    private fun translateToLocal(
        wireUuid: String,
        resolver: FilterRefResolver,
        warnings: MutableList<String>,
    ): String {
        val local = resolver.calendarUuidForSyncUuid(wireUuid)
        if (local != null) return local
        if (!resolver.calendarExists(wireUuid)) {
            warnings += "list reference '$wireUuid' not found on this device — filter applies hollow (DD7)"
        }
        return wireUuid
    }

    /**
     * Validate the `criterion` column against the closed identifier catalog.
     * Returns null when acceptable, otherwise the refusal reason. The column format is
     * newline-separated `identifier|value|text|type|sql` rows (`FilterCriteria.serialize`);
     * in-field pipes are `!PIPE!`-escaped for the first three fields only — the sql field is
     * raw template text and may itself contain pipes, so rows split with a limit of 5.
     */
    fun validateCriterion(criterion: String?): String? {
        if (criterion.isNullOrBlank()) return null
        criterion.split("\n").forEachIndexed { index, line ->
            val position = "criterion row ${index + 1}"
            if (line.isBlank()) return "$position is blank (malformed)"
            val fields = line.split("|", limit = 5)
            if (fields.size < 5) return "$position has ${fields.size} fields, expected 5"
            val identifier = fields[0].replace("!PIPE!", "|")
            if (identifier !in CRITERION_CATALOG) {
                return "$position uses unclassified identifier '$identifier' (closed-world, G5)"
            }
        }
        return null
    }
}
