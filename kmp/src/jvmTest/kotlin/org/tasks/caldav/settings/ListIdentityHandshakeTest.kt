package org.tasks.caldav.settings

import org.junit.Assert.assertEquals
import org.junit.Test

/** D9 handshake decision table — every branch, no DAV mocks needed. */
class ListIdentityHandshakeTest {

    private fun decide(
        server: String?,
        sync: String?,
        synced: Boolean,
        readOnly: Boolean = false,
        local: String = LOCAL,
    ) = ListIdentityHandshake.decide(
        serverUuid = server,
        localUuid = local,
        syncUuid = sync,
        synced = synced,
        readOnly = readOnly,
    )

    @Test fun steadyStateDoesNothing() {
        assertEquals(
            ListIdentityHandshake.Action.None,
            decide(server = "s1", sync = "s1", synced = true),
        )
    }

    @Test fun firstAdoptTakesServerIdentitySilently() {
        assertEquals(
            ListIdentityHandshake.Action.Adopt("s1", warn = false),
            decide(server = "s1", sync = "", synced = false),
        )
    }

    @Test fun readBackConfirmsOwnSeedSilently() {
        // We pushed our seed last pass (synced still false); server now echoes it back.
        assertEquals(
            ListIdentityHandshake.Action.Adopt("s1", warn = false),
            decide(server = "s1", sync = "s1", synced = false),
        )
    }

    @Test fun divergenceAdoptsServerIdentityWithWarning() {
        // Our seed lost the seed race (or a collection was restored from a divergent copy):
        // server value wins, loudly.
        assertEquals(
            ListIdentityHandshake.Action.Adopt("s1", warn = true),
            decide(server = "s1", sync = "other", synced = true),
        )
        // Same decision on a not-yet-synced row.
        assertEquals(
            ListIdentityHandshake.Action.Adopt("s1", warn = true),
            decide(server = "s1", sync = "other", synced = false),
        )
    }

    @Test fun missingServerCopySeedsFromLocalUuid() {
        assertEquals(
            ListIdentityHandshake.Action.Push(LOCAL),
            decide(server = null, sync = "", synced = false),
        )
    }

    @Test fun pushPreservesExistingSeedIdentityIsStable() {
        // Property vanished (legacy re-create) — re-push the SAME seed, never a fresh one.
        assertEquals(
            ListIdentityHandshake.Action.Push("seed-1"),
            decide(server = null, sync = "seed-1", synced = true),
        )
        // Seed not yet confirmed — push it again.
        assertEquals(
            ListIdentityHandshake.Action.Push("seed-1"),
            decide(server = null, sync = "seed-1", synced = false),
        )
    }

    @Test fun readOnlySeedLocallyWithoutPush() {
        assertEquals(
            ListIdentityHandshake.Action.SeedLocal(LOCAL),
            decide(server = null, sync = "", synced = false, readOnly = true),
        )
    }

    @Test fun readOnlyWithServerValueStillAdopts() {
        assertEquals(
            ListIdentityHandshake.Action.Adopt("s1", warn = false),
            decide(server = "s1", sync = "", synced = false, readOnly = true),
        )
    }

    @Test fun readOnlySteadyStateDoesNothing() {
        // SeedLocal set synced=true without a server copy; decision must not loop.
        assertEquals(
            ListIdentityHandshake.Action.None,
            decide(server = null, sync = "seed-1", synced = true, readOnly = true),
        )
    }

    private companion object {
        const val LOCAL = "local-uuid"
    }
}
