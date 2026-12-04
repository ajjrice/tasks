package org.tasks.caldav.settings

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/**
 * Push/pull guards — the pre-mortem tripwires as code. Each guard answers with a refusal +
 * human-readable reason destined for the debug-pane sync log (D4); none of them throw, refusal
 * is a normal outcome.
 */
object LaneGuards {

    /** Rule 9 payload cap (policy, not server limit — Radicale verified uncapped for PROPPATCH). */
    const val MAX_PAYLOAD_BYTES = 256 * 1024

    /** Highest blob schema this build understands (DD9). */
    const val CURRENT_SCHEMA_VERSION = 1

    sealed interface Verdict {
        data object Proceed : Verdict
        data class Refuse(val reason: String) : Verdict
    }

    /** DD9: unknown NEWER schema ⇒ refuse to apply AND refuse to push (anti-clobber). */
    fun checkSchema(blob: JsonObject): Verdict {
        val version = (blob["version"] as? JsonPrimitive)?.intOrNull
            ?: return Verdict.Refuse("lane blob missing 'version' field")
        return if (version > CURRENT_SCHEMA_VERSION) {
            Verdict.Refuse(
                "lane blob schema v$version is newer than this build (v$CURRENT_SCHEMA_VERSION); " +
                    "refusing to apply or push — upgrade required (DD9 anti-clobber)",
            )
        } else {
            Verdict.Proceed
        }
    }

    /** Rule 9: size guard before push. */
    fun checkSize(canonicalBytes: ByteArray): Verdict =
        if (canonicalBytes.size > MAX_PAYLOAD_BYTES) {
            Verdict.Refuse(
                "lane payload ${canonicalBytes.size}B exceeds ${MAX_PAYLOAD_BYTES}B cap; " +
                    "refusing push (lane may need VJOURNAL transport, see D7 fallback)",
            )
        } else {
            Verdict.Proceed
        }

    /**
     * G1 empty-blob / mass-deletion tripwire: a snapshot that would wipe live entries the base
     * mirror had is refused unless EVERY removal is proven by an explicit tombstone. Mass
     * deletion must be implied by intent, never by omission (transient empty state, cold-start
     * race, mid-migration empties all produce confident-but-wrong blobs).
     */
    fun checkMassDeletion(
        base: Map<String, LaneMerge.EntryState>,
        ours: Map<String, LaneMerge.EntryState>,
    ): Verdict {
        val baseLive = base.filterValues { it is LaneMerge.EntryState.Present }.keys
        val oursLive = ours.filterValues { it is LaneMerge.EntryState.Present }.keys
        val vanished = baseLive - oursLive
        if (vanished.isEmpty()) return Verdict.Proceed
        val proven = vanished.filter { ours[it] is LaneMerge.EntryState.Tomb }.toSet()
        val unproven = vanished - proven
        val liveFraction = oursLive.size.toFloat() / baseLive.size.coerceAtLeast(1)
        // Any unproven removal blocks when the payload also lost the majority of entries
        // (mass-wipe signature); individually-unproven-but-small deltas are server-amnesia
        // territory handled at merge, not push. Threshold: payload keeps < 50% of base live set.
        return if (liveFraction < 0.5f && unproven.isNotEmpty()) {
            Verdict.Refuse(
                "push would delete ${unproven.size}/${baseLive.size} live entries without " +
                    "tombstones (kept ${oursLive.size}); refusing mass deletion (G1). " +
                    "If this deletion was real, delete entries individually so tombstones exist.",
            )
        } else {
            Verdict.Proceed
        }
    }
}
