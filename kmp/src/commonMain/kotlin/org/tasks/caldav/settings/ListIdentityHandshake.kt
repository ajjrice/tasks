package org.tasks.caldav.settings

/**
 * D9 identity handshake — pure decision table for adopting/seeding the per-collection
 * `{http://org.tasks/ns/}list-uuid` dead property. Execution lives in CaldavSynchronizer
 * (thin interpreter of [Action]); the decision itself is resource-free so it can be tested
 * exhaustively without DAV mocks.
 *
 * Steady state (server copy present and matching, synced) returns [Action.None] — the
 * handshake costs zero writes and zero requests once complete. Confirmation of a pushed seed
 * arrives for free on the next home PROPFIND ride (read-back via the existing calendars loop).
 */
object ListIdentityHandshake {

    sealed interface Action {
        /** Nothing to do — identity established and confirmed. */
        data object None : Action

        /**
         * Server copy exists: make it ours (syncUuid = uuid, synced = true). Covers first
         * adoption, read-back confirmation of our own seed, and divergence (warn = a different
         * local seed is being replaced; the loser adopts the server-arbitrated winner).
         */
        data class Adopt(val uuid: String, val warn: Boolean) : Action

        /**
         * No server copy and the collection is writable: PROPPATCH uuid (existing seed when
         * present — identity is stable across property loss — else the local uuid). Synced is
         * left untouched: seeds confirm via next-pass read-back; an already-synced row repairing
         * a vanished property keeps its flag (identity never changes).
         */
        data class Push(val uuid: String) : Action

        /** No server copy and NOT writable: seed locally only (synced = true, no push possible). */
        data class SeedLocal(val uuid: String) : Action
    }

    fun decide(
        serverUuid: String?,
        localUuid: String,
        syncUuid: String?,
        synced: Boolean,
        readOnly: Boolean,
    ): Action {
        val seed = syncUuid?.takeIf { it.isNotBlank() } ?: localUuid
        if (serverUuid != null) {
            val current = syncUuid?.takeIf { it.isNotBlank() }
            return when {
                current == serverUuid && synced -> Action.None
                current != null && current != serverUuid -> Action.Adopt(serverUuid, warn = true)
                else -> Action.Adopt(serverUuid, warn = false)
            }
        }
        if (readOnly) {
            return if (synced) Action.None else Action.SeedLocal(seed)
        }
        return Action.Push(seed)
    }
}
