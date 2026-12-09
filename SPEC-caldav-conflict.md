# SPEC: CalDAV push conflict safety (conditional PUT + refetch-merge-retry)

Status: APPROVED v1 (Alex directed implementation 2026-12-09 18:17Z: "Update the
spec to include those improvements, then rebuild")
Line: `mcp-settings-sync` (all devices converge on this build)

## Problem

Task completions/edits are silently destroyed across devices. Observed live
2026-12-09: `P/ PM Self Care Checklist` — phone showed *due tomorrow*
(rolled over at 15:52, pushed android-151504), Mac showed *due 29 Nov* (its
row went dirty at 15:21 from a local no-op-ish save). At 18:12 the rebuilt Mac
app pushed its stale row over the phone's newer state: server file now reads
`PRODID: desktop-151504`, `DUE: 20261209→20261129`, `LAST-MODIFIED: 15:21` —
the phone's rollover is gone from the server.

## Root cause (three layers, all confirmed in code)

1. **Blind push.** `CaldavSynchronizer.pushTask` PUTs the serialized VTODO
   with no `If-Match`, whatever etag it holds. A stale client always wins by
   overwriting; the server cannot protect the newer state.
2. **Dirty-swallow disarms detection.** `iCalendar.fromVtodo` (pull path)
   skips the merge for locally-dirty rows (`if (dirty && local == null)`) but
   **adopts the remote etag** (`caldavTask.etag = eTag`). So even a well-timed
   pull leaves the client holding the *current* server etag while keeping
   *stale* content — the subsequent blind PUT then succeeds as far as the
   server is concerned.
3. **Spurious dirtiness.** Local no-op saves mark rows dirty (e.g. Mac's
   15:21 write), multiplying the windows where (1)+(2) can clobber. The
   TaskSaver no-op fix (reviewed on the tablet-perf line) reduces this; it is
   mitigation, not a fix — real concurrent edits must be safe regardless.

Why it surfaced "since the MCP work": the topology changed, not the code. The
Mac bench instance now actively syncs these lists, and every rebuild +
password-wait leaves hours-stale dirty rows queued for blind push.

## Design

### L0 — Quoted entity-tags (v1.1, found in the field 2026-12-09 18:49Z)
Radicale compares the raw `If-Match` header against its stored etag — which
is a QUOTED string by design (`item.etag` “Encoded as quoted-string, RFC
2616”; `put.py` does `item.etag != environ[HTTP_IF_MATCH]` with no
unquoting). dav4jvm strips quotes when parsing `ETag` responses, so the
client MUST re-quote when sending `If-Match`. An unquoted value never
matches: every conditional push false-412s, the merge retry false-412s the
same way, and the row is stuck dirty with a persistent account error.
MockWebServer cannot catch this (it does not evaluate preconditions) — the
exact-header form is pinned in tests instead.

### L1 — Conditional push (the fix)

`pushTask` update path (stored etag present):

- `PUT` with `If-Match: <stored etag>`.
- On `PreconditionFailedException` (412): **refetch-merge-retry, once**:
  1. `GET` the object; parse VTODO + fresh etag.
  2. `iCal.fromVtodo(...)` — the normal three-way merge (base =
     `vtodoCache` copy): fields we didn't touch take the remote; fields we
     genuinely changed keep ours (existing `applyRemote` semantics, already
     tested by RepeatFrom/ProjectRules/Rollover merge tests).
  3. Re-serialize the merged task and `PUT` again with `If-Match: <fresh etag>`.
  4. Second 412 → give up, surface the error (row stays dirty, retried next
     sync). No unguarded write, ever.
- Create path (no stored etag): unchanged — POST/PUT without `If-Match`
  (nothing to compare against).
- Servers that ignore `If-Match` behave exactly as today (accept the write);
  Radicale implements it.

### L2 — Dirty-swallow must not adopt the etag

In `iCalendar.fromVtodo`, the `dirty && local == null` early-return keeps the
local content decision but **no longer writes `eTag` into `caldavTask`**. The
stale stored etag is what makes the next push correctly 412, converting a
silent clobber into an L1 merge. (Stale etag cost: the row is re-fetched in a
later changed-ctag pass — harmless, idempotent.)

Known documented limitation (unchanged scope): in the *no-base* case (dirty
row with no cached base VTODO — rare, essentially fresh-install-with-pending-
edits), the L1 merge has no common ancestor; the merge then favours the
remote. This is last-writer-wins for that narrow case only, logged at W.

### L3 — Deletions stay unconditional (decision)

`deleteRemoteResource` does NOT gain `If-Match`. A local delete is an intent
(undo/trash design), and a 412-delete dance invites resurrection loops. If the
remote moved, the entity is deleted; the next pull merges the deletion.
Documented: delete-wins is deliberate.

## Tests

- Transport (CaldavSyncErrorTest-style harness, MockWebServer):
  - PUT carries `If-Match` when a stored etag exists; absent otherwise.
  - 412 → GET issued → merged → retry PUT carries the *fresh* etag.
  - Double-412 → error surfaced, row stays dirty (no stamp).
- Merge semantics reuse the existing field-merge tests (applyRemote suite);
  no new merge logic is introduced.

## Non-goals / follow-ups

- Spurious-dirty audit (L3 in earlier discussion): verify the TaskSaver no-op
  guard is on this line; separate change if not.
- Recovery of the already-clobbered PM checklist: phone-side truth must be
  re-asserted (device edit after this fix installs; conditional push keeps it
  stable thereafter).
