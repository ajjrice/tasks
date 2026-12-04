package org.tasks.caldav.settings

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * Three-way lane merge (DD6 + D8 sequence amendment, G1 doctrine).
 *
 * Inputs: base = our mirror of the last-seen server blob; theirs = current server blob;
 * ours = local snapshot. Output: merged blob to apply locally and (if changed) push.
 *
 * Doctrine (binding):
 *  - Deletion is PROVEN by tombstones ({"deleted":true,"ts":…}), never implied by omission.
 *    Absence of an entry from a blob is interpreted via the BASE mirror:
 *      base LIVE   + absent  => server-side loss/reap — only clobbers local entries the user
 *                              did NOT change (server amnesia must not eat local edits;
 *                              unchanged local entries do follow the server, else reaps never
 *                              converge).
 *      base TOMB   + absent  => reaped tombstone: deletion stands.
 *      base ABSENT + absent  => entry simply doesn't exist there (local-only add stays).
 *  - Live-vs-live and live-vs-tomb conflicts resolve by per-entry ts; ties go to THEIRS
 *    (deterministic, server-arbitrated).
 *  - A later local edit legitimately recreates a remotely-deleted entry (DD6: edit-after-delete
 *    is resurrection-by-design; clock skew accepted, documented G6).
 */
object LaneMerge {

    class Result(
        val entries: Map<String, EntryState>,
        val stats: MergeStats,
    )

    data class MergeStats(
        val live: Int = 0,
        val tombstones: Int = 0,
        val adoptedFromServer: Int = 0,
        val keptLocal: Int = 0,
        val deleted: Int = 0,
    )

    /**
     * Merge entries-collection lanes (DD6 per-entry granularity): filter-settings ("entries"
     * array keyed by "uuid") and per-list-view-settings ("settings" object keyed by uuid).
     * [keyExtractor] pulls the stable key from an entry element. Non-entry envelope keys are
     * taken from OURS except "version" (checked upstream, DD9).
     */
    fun mergeEntries(
        base: Map<String, EntryState>,
        theirs: Map<String, EntryState>,
        ours: Map<String, EntryState>,
    ): Result {
        val keys = buildSet {
            addAll(base.keys); addAll(theirs.keys); addAll(ours.keys)
        }
        var stats = MergeStats()
        val merged = LinkedHashMap<String, EntryState>()
        for (key in keys) {
            val b = base[key] ?: EntryState.Absent
            val t = theirs[key] ?: EntryState.Absent
            val o = ours[key] ?: EntryState.Absent
            val (state, outcome) = resolve(b, t, o)
            merged[key] = state
            stats = when (outcome) {
                Outcome.ADOPT -> stats.copy(adoptedFromServer = stats.adoptedFromServer + 1)
                Outcome.KEEP_LOCAL -> stats.copy(keptLocal = stats.keptLocal + 1)
                Outcome.REAP -> stats.copy(deleted = stats.deleted + 1)
                else -> stats
            }
        }
        val live = merged.values.count { it is EntryState.Present }
        val tomb = merged.values.count { it is EntryState.Tomb }
        return Result(
            entries = merged,
            stats = stats.copy(live = live, tombstones = tomb),
        )
    }

    /** Per-key three-way decision. Exposed for exhaustive unit testing. */
    fun resolve(
        base: EntryState,
        theirs: EntryState,
        ours: EntryState,
    ): Pair<EntryState, Outcome> = when {
        theirs == ours -> theirs to Outcome.FOLLOW // agreement incl. both-absent

        // --- server silent (absent) ---
        theirs is EntryState.Absent -> when {
            ours is EntryState.Absent ->
                tombstoneOrAbsent(base) to Outcome.REAP // both gone locally+server: drop
            base is EntryState.Tomb && ours.ts() <= base.ts ->
                base to Outcome.REAP // stale local copy predates the deletion: reap stands
            changed(base, ours) ->
                ours to Outcome.KEEP_LOCAL // local edits (incl. new local-only adds and
                // post-tombstone recreations with newer ts) outrank server amnesia
            base is EntryState.Tomb ->
                base to Outcome.REAP // reaped tombstone: deletion stands
            else ->
                theirs to Outcome.ADOPT // unchanged local follows server (reap convergence)
        }

        // --- we silent (absent): server state wins (local reap is not a proven deletion;
        // deletion intent must travel as a tombstone, G1 doctrine) ---
        ours is EntryState.Absent -> theirs to Outcome.ADOPT

        // --- both present-ish: LWW by ts, ties to theirs ---
        else -> {
            val ots = ours.ts()
            val tts = theirs.ts()
            when {
                tts > ots -> theirs to Outcome.ADOPT
                ots > tts -> ours to Outcome.KEEP_LOCAL
                else -> theirs to Outcome.ADOPT
            }
        }
    }

    /**
     * Sequence-lane order merge (D8 amendment): per-entry add/remove is already handled by
     * [mergeEntries] over the membership set; the ORDER array itself is whole-array LWW —
     * interleaving two independent reorders produces mush, and reorders are low-frequency.
     * Returns the changed side, or [ours] when both changed and [oursNewer].
     */
    fun mergeOrder(
        base: List<String>,
        theirs: List<String>,
        ours: List<String>,
        oursNewer: Boolean,
    ): List<String> {
        val survivors = when {
            ours == base -> theirs
            theirs == base -> ours
            else -> if (oursNewer) ours else theirs
        }
        return survivors // membership pruning happens after entry merge (callers)
    }

    sealed interface EntryState {
        data class Present(val json: JsonObject) : EntryState
        data class Tomb(val ts: Long) : EntryState
        data object Absent : EntryState
    }

    enum class Outcome { FOLLOW, ADOPT, KEEP_LOCAL, REAP }

    private fun tombstoneOrAbsent(base: EntryState): EntryState =
        if (base is EntryState.Tomb) base else EntryState.Absent

    private fun EntryState.ts(): Long = when (this) {
        is EntryState.Present -> json["ts"]?.let { (it as? JsonPrimitive)?.longOrNull } ?: -1
        is EntryState.Tomb -> ts
        EntryState.Absent -> -1
    }

    /** "changed" compares canonical content (ts included): any edit bumps ts anyway. */
    private fun changed(a: EntryState, b: EntryState): Boolean = when {
        a is EntryState.Present && b is EntryState.Present ->
            CanonicalJson.encode(a.json) != CanonicalJson.encode(b.json)
        else -> a != b
    }
}
