package org.tasks.caldav.settings

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.tasks.caldav.settings.LaneMerge.EntryState

class LaneGuardsTest {

    private fun json(s: String) = Json.parseToJsonElement(s) as JsonObject

    private fun present(ts: Long): EntryState.Present =
        EntryState.Present(json("""{"ts":$ts}"""))

    // ---- DD9 schema refusal ----

    @Test fun currentAndOlderSchemaProceed() {
        assertEquals(LaneGuards.Verdict.Proceed, LaneGuards.checkSchema(json("""{"version":1}""")))
    }

    @Test fun newerSchemaRefuses() {
        val verdict = LaneGuards.checkSchema(json("""{"version":2}"""))
        assertTrue(verdict is LaneGuards.Verdict.Refuse)
        assertTrue((verdict as LaneGuards.Verdict.Refuse).reason.contains("DD9"))
    }

    @Test fun missingVersionRefuses() =
        assertTrue(LaneGuards.checkSchema(json("""{}""")) is LaneGuards.Verdict.Refuse)

    // ---- size cap ----

    @Test fun oversizedPayloadRefuses() {
        val verdict = LaneGuards.checkSize(ByteArray(LaneGuards.MAX_PAYLOAD_BYTES + 1))
        assertTrue(verdict is LaneGuards.Verdict.Refuse)
    }

    @Test fun normalPayloadProceeds() =
        assertEquals(LaneGuards.Verdict.Proceed, LaneGuards.checkSize(ByteArray(1024)))

    // ---- G1 mass-deletion tripwire ----

    @Test fun noLossProceeds() {
        val base = mapOf("a" to present(1), "b" to present(1))
        val ours = mapOf("a" to present(2), "b" to present(1))
        assertEquals(LaneGuards.Verdict.Proceed, LaneGuards.checkMassDeletion(base, ours))
    }

    @Test fun tombstoneProvenMassDeletionProceeds() {
        val base = (1..10).associate { "k$it" to present(1) }
        val ours = (1..10).associate { "k$it" to EntryState.Tomb(2) }
        assertEquals(LaneGuards.Verdict.Proceed, LaneGuards.checkMassDeletion(base, ours))
    }

    @Test fun unprovenMassWipeRefuses() {
        // cold-start race signature: base full, snapshot nearly empty, no tombstones
        val base = (1..10).associate { "k$it" to present(1) }
        val ours = mapOf("k1" to present(1))
        val verdict = LaneGuards.checkMassDeletion(base, ours)
        assertTrue(verdict is LaneGuards.Verdict.Refuse)
        assertTrue((verdict as LaneGuards.Verdict.Refuse).reason.contains("G1"))
    }

    @Test fun mixedProvenAndUnprovenLossRefuses() {
        val base = (1..10).associate { "k$it" to present(1) }
        val ours = (1..4).associate { "k$it" to present(1) } +
            mapOf("k5" to EntryState.Tomb(2)) // k6..k10 vanish unproven, kept < 50%
        assertTrue(LaneGuards.checkMassDeletion(base, ours) is LaneGuards.Verdict.Refuse)
    }

    @Test fun smallUnprovenDeltaBelowThresholdProceeds() {
        // single-entry loss with >50% kept = amnesia territory (merge handles), not a push block
        val base = (1..10).associate { "k$it" to present(1) }
        val ours = (2..10).associate { "k$it" to present(1) }
        assertEquals(LaneGuards.Verdict.Proceed, LaneGuards.checkMassDeletion(base, ours))
    }

    @Test fun emptyBaseProceeds() =
        assertEquals(
            LaneGuards.Verdict.Proceed,
            LaneGuards.checkMassDeletion(emptyMap(), mapOf("k1" to present(1))),
        )

}
