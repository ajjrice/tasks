package org.tasks.caldav

import org.junit.Test
import java.util.TimeZone

/** Due/hideUntil divergence matrix (SPEC-due-divergence) under hostile time zones. */
class DueDivergenceTimeZoneTest {
    private fun inEachTimeZone(block: () -> Unit) {
        val default = TimeZone.getDefault()
        try {
            for (id in ZONES) {
                TimeZone.setDefault(TimeZone.getTimeZone(id))
                try {
                    block()
                } catch (e: AssertionError) {
                    throw AssertionError("in $id: ${e.message}", e)
                }
            }
        } finally {
            TimeZone.setDefault(default)
        }
    }

    @Test
    fun unchangedPullIsALiteralNoOp() = inEachTimeZone { DueDivergenceMatrix.unchangedPullIsALiteralNoOp() }

    @Test
    fun remoteDueChangeIsAdoptedOnEveryRowShape() =
        inEachTimeZone { DueDivergenceMatrix.remoteDueChangeIsAdoptedOnEveryRowShape() }

    @Test
    fun remoteDueChangeKeepsRowDateSemantics() =
        inEachTimeZone { DueDivergenceMatrix.remoteDueChangeKeepsRowDateSemantics() }

    @Test
    fun localDueEditKeepsLocalAgainstRemoteChange() =
        inEachTimeZone { DueDivergenceMatrix.localDueEditKeepsLocalAgainstRemoteChange() }

    @Test
    fun remoteHideUntilChangeIsAdoptedAndGuardsHold() =
        inEachTimeZone { DueDivergenceMatrix.remoteHideUntilChangeIsAdoptedAndGuardsHold() }

    @Test
    fun sameDayRepresentationFlipIsInvisible() =
        inEachTimeZone { DueDivergenceMatrix.sameDayRepresentationFlipIsInvisible() }

    companion object {
        // NOTE: Pacific/Chatham and Australia/Lord_Howe are deliberately
        // absent: the JVM parser (ical4j registry) resolves those half-hour
        // DST zones with the STANDARD offset (verified 2026-12-09: wire
        // "20261202T000000 Australia/Lord_Howe" parses 30 min off). That is a
        // pre-existing wire-fidelity defect of the parser, orthogonal to the
        // merge guards pinned here — see SPEC-due-divergence.md “found while
        // testing”. St_Johns (-3:30 but 1h DST jump) round-trips fine.
        private val ZONES = listOf(
            "UTC",
            "Europe/London",
            "America/New_York",
            "America/St_Johns",
            "Europe/Berlin",
            "Asia/Kolkata",
            "Pacific/Kiritimati",
            "America/Adak",
        )
    }
}
