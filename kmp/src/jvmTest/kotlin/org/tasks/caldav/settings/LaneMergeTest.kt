package org.tasks.caldav.settings

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.tasks.caldav.settings.LaneMerge.EntryState

class LaneMergeTest {

    private fun present(ts: Long, title: String = "t$ts"): EntryState.Present =
        Present(ts, title)

    private fun Present(ts: Long, title: String) =
        EntryState.Present(
            Json.parseToJsonElement("""{"ts":$ts,"title":"$title"}""") as JsonObject,
        )

    private fun tomb(ts: Long) = EntryState.Tomb(ts)

    private fun resolve(base: EntryState, theirs: EntryState, ours: EntryState) =
        LaneMerge.resolve(base, theirs, ours).first

    // ---- agreement ----

    @Test fun identicalStatesWinRegardlessOfBase() {
        assertEquals(present(5), resolve(present(1), present(5), present(5)))
        assertEquals(EntryState.Absent, resolve(present(1), EntryState.Absent, EntryState.Absent))
        assertEquals(tomb(3), resolve(EntryState.Absent, tomb(3), tomb(3)))
    }

    // ---- one-sided changes ----

    @Test fun serverChangeWinsWhenLocalUntouched() =
        assertEquals(present(9, "server"), resolve(present(1), present(9, "server"), present(1)))

    @Test fun localChangeWinsWhenServerUntouched() =
        assertEquals(present(7, "local"), resolve(present(1), present(1), present(7, "local")))

    // ---- conflicts: LWW by ts, ties to theirs ----

    @Test fun divergentEditsNewerTsWins() {
        assertEquals(present(8, "server"), resolve(present(1), present(8, "server"), present(5, "local")))
        assertEquals(present(9, "local"), resolve(present(1), present(8, "server"), present(9, "local")))
    }

    @Test fun tieGoesToTheirs() =
        assertEquals(present(5, "server"), resolve(present(1), present(5, "server"), present(5, "local")))

    // ---- tombstone doctrine (G1) ----

    @Test fun serverTombstoneDeletesUntouchedLocal() =
        assertEquals(tomb(6), resolve(present(1), tomb(6), present(1)))

    @Test fun localTombstonePropagatesAgainstLiveServer() =
        assertEquals(tomb(6), resolve(present(1), present(4), tomb(6)))

    @Test fun laterLocalEditRecreatesServerDeletedEntry() =
        assertEquals(present(9, "local"), resolve(present(1), tomb(5), present(9, "local")))

    @Test fun laterServerTombstoneDeletesLocalEdit() =
        assertEquals(tomb(9), resolve(present(1), tomb(9), present(5, "local")))

    @Test fun bothDeletedNewerTombstoneWins() =
        assertEquals(tomb(8), resolve(present(1), tomb(4), tomb(8)))

    // ---- server amnesia (absent WITHOUT tombstone) ----

    @Test fun localOnlyAddSurvivesServerAmnesia() =
        assertEquals(present(3, "local"), resolve(EntryState.Absent, EntryState.Absent, present(3, "local")))

    @Test fun editedLocalSurvivesServerAmnesia() =
        assertEquals(present(7, "local"), resolve(present(1), EntryState.Absent, present(7, "local")))

    @Test fun unchangedLocalFollowsServerReap() =
        assertEquals(EntryState.Absent, resolve(present(1), EntryState.Absent, present(1)))

    @Test fun reapedTombstoneStands() =
        assertEquals(tomb(4), resolve(tomb(4), EntryState.Absent, present(1)))

    @Test fun reapedTombstoneDoesNotReviveUnchangedAbsence() {
        // base tomb + we pruned it too + server silent -> stays gone
        assertEquals(tomb(4), resolve(tomb(4), EntryState.Absent, tomb(4)))
    }

    // ---- our absence: server wins (local prune is not a proven deletion) ----

    @Test fun serverNewEntryAdoptedDespiteOurAbsence() =
        assertEquals(present(4, "server"), resolve(EntryState.Absent, present(4, "server"), EntryState.Absent))

    @Test fun liveServerEntrySurvivesSilentLocalPrune() =
        assertEquals(present(9, "server"), resolve(present(1), present(9, "server"), EntryState.Absent))

    @Test fun ourTombstoneStillOutranksSilentPruneComparison() {
        // ours tombstone is a PROVEN deletion -> competes by ts, not by absence rules
        assertEquals(tomb(6), resolve(present(1), present(4), tomb(6)))
    }

    // ---- whole-set merge sanity ----

    @Test fun mergeAcrossKeyUnions() {
        val base = mapOf("a" to present(1), "b" to present(1))
        val theirs = mapOf("a" to present(5), "b" to tomb(2))
        val ours = mapOf("a" to present(1), "c" to present(2, "local"))
        val result = LaneMerge.mergeEntries(base, theirs, ours)
        assertEquals(present(5), result.entries["a"])
        assertEquals(tomb(2), result.entries["b"])
        assertEquals(present(2, "local"), result.entries["c"])
        assertEquals(2, result.stats.live)
        assertEquals(1, result.stats.tombstones)
    }

    // ---- sequence order merge (D8 whole-array LWW) ----

    @Test fun orderOnlyOneSideChangedAdoptsThatSide() {
        val base = listOf("x", "y", "z")
        assertEquals(listOf("z", "y", "x"), LaneMerge.mergeOrder(base, listOf("z", "y", "x"), base, oursNewer = false))
        assertEquals(listOf("y", "x", "z"), LaneMerge.mergeOrder(base, base, listOf("y", "x", "z"), oursNewer = false))
    }

    @Test fun orderBothChangedHigherTsWins() {
        val base = listOf("x", "y", "z")
        val theirs = listOf("z", "y", "x")
        val ours = listOf("y", "x", "z")
        assertEquals(ours, LaneMerge.mergeOrder(base, theirs, ours, oursNewer = true))
        assertEquals(theirs, LaneMerge.mergeOrder(base, theirs, ours, oursNewer = false))
    }
}
