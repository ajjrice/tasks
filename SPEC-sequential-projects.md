# SPEC — Project rules: `sequential` & `dependent` subtask gating (single property design)

**Branch:** `sequential-projects` (started 2026-11-30 at `dbdeb41f75` = bench tip)
**Status:** **spec v10** — v8 design LOCKED (Alex: "Agreed, go!"); v9 (blocked propagates down) amended by v10 (guard/display split, 2026-12-09 — see tail).
One new property/column, rule-token grammar covering today's two booleans
AND the deferred cross-list kind 3.

## Motivation

Prototypical case (Alex): "Put new batteries in meds alarm clock" is only actionable
*after* "Buy batteries" exists and is done. Today the parent shows, goes overdue,
and can be completed while its children are still open. The user wants projects
where **subtasks gate their parent** — either all-at-once (`dependent`: the
parent is blocked by the existence of any incomplete subtask) or one at a time
in my-order (`sequential`: the subtasks complete only in strict order).

## The rules (two independent booleans today, one token set in v5)

| Token | Name (Alex's) | Semantics |
|---|---|---|
| `sequential` | **sequential** | The subtasks of this task are completed only in strict my-order: only the top (next-in-order) *uncompleted* subtask is unhidden; all subsequent subtasks are blocked — each subtask gates the ones after it. |
| `children` | **dependent** | This task is blocked while *any* subtask is incomplete (the parent waits on the whole subtree; completion is refused until all subtasks are done). |
| `task:<id>` | (kind 3, deferred) | This task is blocked while task `<id>` (possibly in another list) is incomplete. |

`sequential` and `children` are **independent** (Alex 00:43): a task may carry
both — strictly ordered subtasks AND a parent that waits on the whole sequence.
`task:<id>` is the extension seam for Alex's kind 3 ("a task blocked by a task
in another list") — designed into the property now so kind 3 later needs **no
storage migration**, only a new predicate disjunct.

## Semantics

```
next(parent)   = the first my-order task among parent's children that is
                 uncompleted (recursive subtree or direct children — O1)

childBlocked(task)  = !task.completed
                     && parent(task) has rule `sequential`
                     && next(parent(task)) != task      // only `next` is live

parentBlocked(task) = !task.completed
                     && task has rule `children`
                     && anyUncompletedChild(task)       // subtree per O1

crossBlocked(task)  = any rule `task:<id>` where task(<id>) is incomplete
                     (kind 3 — deferred; predicate slot only)

isBlocked(task)     = childBlocked(task) || parentBlocked(task) || crossBlocked(task)
```

`sequential` acts on the *children* (their order/visibility); `children` acts on
*the parent itself* (hidden while open children exist). A `dependent`/`children`
parent whose children are *not* `sequential` has all open children live at once.

### Full `isHidden` (Alex: "it's an OR statement")

```
task is hidden ⇔ (hideUntil > now)  OR  isBlocked(task)
```

i.e. "if it's not started OR if it's blocked, it's isHidden". Every existing
consumption of `isHidden` inherits blocked tasks automatically:

- Task list greys them (title `outline` colour + start-date chip slot — O2)
- "Unstarted" filter sees them (`HIDE_UNTIL > now` SQL path needs a blocked
  analogue — O3)
- Overdue: a blocked task does not nag (no due-date escalation) — confirm with
  Alex whether overdue simply disappears or shows muted (O3)

### Completion guard (Alex: "not possible to mark complete with incomplete children")

- Choke point: `taskCompleter.setComplete` (kmp common). Every surface
  (task-row tap, edit pane, drag-complete, MCP `complete_tasks`) funnels there.
- Refuse `completed = true` when `parentBlocked(task)` — i.e. the task carries
  the `children` rule with any open child in its gated subtree (O11: a
  `sequential`-only parent — no `children` rule — leans to NOT refuse; the
  refusal lives on `children`).
- Refusal behaviour: no-op + surface a short explanation (toast/snackbar;
  MCP returns an error naming the open children — O4). Recurring open children
  are named like any other (O15: no special case — the app already makes them
  un-completable; the refusal just makes that visible instead of silently
  rolling the parent's completion back).
- **Child completion is never refused** (completing a child is what unblocks
  the next one). Re-parenting: moving the last child off a gated parent is
  legal and unblocks the parent; moving children between two `sequential`
  parents re-sorts them into the new sequence (O8).

## Storage — ONE new property, one new column (v5)

### The property: **`X-TASKS-PROJECT-RULES`** (name — see O12)

A single task-level property whose value is a **token list** (space- or
semicolon-separated; tokens have no internal separators):

```
X-TASKS-PROJECT-RULES: sequential;children
X-TASKS-PROJECT-RULES: children
X-TASKS-PROJECT-RULES: sequential;task:7f3c2a10-…      // kind 3, future
```

- **Tokens:** `sequential`, `children`, `task:<id>` (kind 3, reserved).
  Unknown tokens are **ignored** (forward-compat: older clients read newer
  rule sets without erroring).
- **`<id>`:** for `task:<id>`, prefer the CalDAV **remoteId/UID** (globally
  visible on every server) with a fallback to local `_id` while unsynced —
  resolve by remoteId when present, else `_id` (O13).
- **Why one property, not two booleans (v3/v4 design, withdrawn 00:47):**
  kind 3's `task:<id>` needs the same surface; one rule-list surface now means
  kind 3 later adds a *token*, not a column, not a property. The predicate
  layer (`isBlocked`) iterates the parsed token set, so adding `crossBlocked`
  touches no storage.
- **Why not a `hideUntil` sentinel (1–6 precedent):** sentinels encode *derived
  start dates*, not independent booleans; a 7th sentinel would make
  "unstarted" and "blocked" indistinguishable in the DB and break
  `HIDE_UNTIL > now` filter logic. (Rechecked 2026-11-30 against `Task.kt` +
  `TaskExtensions.kt`.)

### Sync (CalDAV)

- Read + write in `kmp/.../caldav/iCalendar.kt`, both directions, same
  treatment as the existing foreign-vendor props `X-OC-HIDESUBTASKS`,
  `X-APPLE-SORT-ORDER`. Absent = empty rule set = plain task.
- ToDoWorld & co ignore unknown props — that's the interop we want.
- **Google Tasks:** no slot exists → rules are best-effort local, reset on
  server-authoritative sync. Documented limitation, no shadow channel.

### Local column

- `tasks.projectRules TEXT NOT NULL DEFAULT ''` — the token list verbatim
  (canonical form: `sequential;children`, sorted by a fixed token order so
  equality checks are trivial). Column name is **`projectRules`** (camelCase)
  to match the newest Room3 columns in this file (`status`,
  `reminderDismissed`); the migration is `MIGRATION_99_100` (DB 99 → 100).
  One column ⇔ one property, 1:1 representation;
  no dual-boolean invariant to police.
- SQLDelight migration up/down; `Task` entity gains `projectRules: String`
  (empty = none); the *parsed* set lives in the predicate layer
  (`Task.projectRuleSet()`), not in the entity.
- **API/MCP:** `create_tasks` / `update_tasks` accept `project_rules`
  (token-list string, or structured `{sequential: bool, dependent: bool}` — O14)
  and return it; `get_filter_tasks` / `list_tasks` return it.

## Implementation surface (rough order)

1. **Schema + entity + migrations** (one `tasks.project_rules` column) +
   CalDAV property (read/write/round-trip).
2. **Predicate layer** (kmp common, next to `isHidden`): parse
   `projectRules`; `next(parent)` from my-order siblings;
   `childBlocked` / `parentBlocked` per above.
3. **`isHidden` → OR** (`TaskExtensions.kt`). List rows already carry
   `uncompletedChildren`; `sequential` additionally needs the ordered sibling
   set — the same recursive query already selects `sequence`/my-order, so no
   new query is needed (verify: the `children`/`uncompleted_children`
   aggregates are parent-scoped, the sibling ORDER needs the parent's child
   list ordered by my-order — O9).
4. **Completion guard** in `taskCompleter.setComplete` (refuses only on the
   `children` rule, per O11).
5. **UI:** the per-task rule editor — row action vs edit pane (O6), offering
   `sequential` and `children` as independent toggles (checkable together).
   TaskRow chip: show what for blocked rows (O2).
6. **Filters:** "Unstarted" filter's SQL (`HIDE_UNTIL > now`) gets the blocked
   analogue (O3).
7. **API/MCP** surface + tests.
8. **Bench + MCP live test:** battery/clock project demo (`children`), a 3-step
   `sequential` project demo, a both-rules demo, completion-refusal test.

## Test plan

- Unit (jvmTest): token-parse round-trip (order, dedup, unknown-token
  tolerance); `isBlocked` matrix — no rules / `children`+0,1,n open children /
  `sequential`+0,1,n open children (only `next` unblocked) / both rules /
  OR with future start date / completion guard (`children`-only refusal per O11).
- Completion guard: setComplete refusal, MCP error payload.
- `DatabaseApiTaskFactoryTest` style: schema migration up/down.
- Desktop UI: TaskRow greying for a gated parent + a sequential child
  (extends the clamp-colour regression coverage from `3a8a036349`).
- CalDAV round-trip: `X-TASKS-PROJECT-RULES` preserved through a sync pass
  (existing iCalendar fixtures).

## Open questions

- ~~**O1:** `children` rule — direct children only, or recursive subtree?~~ **Resolved 00:56 (Alex):** direct children only — "if a task has any incomplete children it's blocked… but I don't think we have to do anything special in terms of recursion." Blocks cascade through levels naturally (a child that is itself an open project keeps its parent open). **Context found 00:56:** the current app never refuses completion — `TaskCompleter.setComplete(item, includeChildren = true)` CASCades (parent tap completes the whole subtree; un-completing a child un-completes the parent). So the `children` rule is new refusal behaviour, and for a `children`-gated parent the completion must additionally NOT cascade-complete its subtasks — it refuses until they are complete or deleted (Alex 00:56). **Recurring corner case (Alex 01:00, no neat handling — don't over-engineer):** a recurring task is never truly completed in place — the repeat path reschedules the next instance (the completion broadcast is even skipped for recurring), so the "no completed task with open children" invariant is a *completed-task* invariant, not a reschedule invariant. The guard still fires at the single `setComplete` choke point, so a recurring `children` parent with open subtasks also blocks the **reschedule** — uniform, costs nothing, acceptable; **no special recurring path** is carved out to "fix" it. Documented as a known edge, full stop.
- ~~**O2:** blocked-row chip.~~ **LOCKED 01:39:** show the start-date chip if one
  exists; otherwise a muted "Blocked" hint in the same chip slot.
- ~~**O3:** overdue treatment for blocked tasks.~~ **LOCKED 01:39:** mute
  (grey), don't hide — still a real due date, just not actionable.
- ~~**O4:** MCP refusal payload.~~ **LOCKED 01:39:** error with the
  `open_children` ids in the body — agents need the ids to act.
- ~~**O6:** where the user sets the rules.~~ **LOCKED 01:39:** edit pane, next
  to the start-date field (rules are scheduling attributes; row menu is for
  actions).
- **O7:** confirm no weird interaction between blocked tasks and the
  "completedAtBottom" sort. Verify while implementing.
- ~~**O8:** re-parenting a child into a `sequential` parent.~~ **LOCKED 01:39:**
  lands at the **bottom** of the sequence — new work joins the end of the
  queue.
- **O15 (resolved 01:19, Alex — supersedes the 01:04 "count only non-recurring" reading, withdrawn):**
  a `children`-flagged parent with a **recurring** child — **no recurring
  special case at all.** The naive rule stands: the parent is blocked while any
  direct child is incomplete, recurring children included. Rationale: the current
  app *already* makes a parent with a recurring child un-completable. Completing
  the recurring child runs `repeatTaskHelper.handleRepeat` and then
  `setComplete(task, false)` (reschedule path in `TaskCompleter.setComplete`),
  and the un-complete branch adds `taskDao.getParents(id)` to the write set — so
  the reschedule **un-completes the parent back**. Net effect (observed live on
  the selected test task 1182): tapping complete on the parent just reschedules
  the child; the parent never sticks. A `children` parent with a recurring child
  is therefore permanently blocked until the child is un-repeated or deleted —
  *derived from existing mechanics*, no second ad-hoc rule. Bonus: the guard
  turns today's **invisible** completion-rollback (parent briefly checks, silently
  un-checks) into an explicit refusal naming the open child — strictly better UX,
  zero new machinery. The earlier "completing the parent stops the child's
  recurrence" side-effect is **moot**: that state is unreachable.
  (A completed `children` parent can still carry a running recurring child —
  already a supported state: children can exist under a completed parent; this is
  unaffected since the guard only fires at completion time.)
- **O9:** verify the list query already exposes per-parent ordered children for
  the `sequential` `next(parent)` computation (else add a small query). Verify
  while implementing.
- ~~**O11:** does a `sequential`-only parent (no `children` rule) also refuse
  completion while children are open?~~ **Resolved 00:56 (Alex):** the completion
  refusal lives on the `children` rule ONLY. `sequential` controls how subtasks
  are *displayed/ordered* but never stops the user ticking them off: "If subtasks
  are strictly ordered that's going to control how they're displayed but we're
  not actually going to stop you ticking them off, whereas for the 'children' type
  you'd need to complete or delete all subtasks before being allowed to mark it
  as completed."
- ~~**O12:** property name.~~ **Resolved 00:56 (Alex):** `X-TASKS-PROJECT-RULES` —
  "I like 'rules'". Namespaced `X-TASKS-*` is ours, distinct from vendor
  `X-OC-*` / `X-APPLE-*` props already in the file.
- **O13:** `task:<id>` resolution — remoteId/UID first, `_id` fallback, or
  local `_id` only (kind 3 is deferred, so a stub is fine for now).
- ~~**O14:** MCP representation of the rules.~~ **LOCKED 01:39:** structured
  `{sequential: bool, dependent: bool}` for agents; the token string stays the
  wire/CalDAV form.

## Future (out of scope, Alex's kind 3)

Cross-project blocking = arbitrary edges between tasks. v5's design makes this
a **token**, not a migration: `task:<id>` in `X-TASKS-PROJECT-RULES` plus a
`crossBlocked(task)` disjunct in `isBlocked`. No new column, no new property,
no schema change. The only real new work is `<id>` resolution across lists
(O13) and surfacing it in the UI. When kind 3 becomes serious, also consider
whether edges should be *stored* (a relation table) for performance at scale —
but that's a kind-3 decision, not a v5 one.

## Implementation status (2026-11-30)

- [x] Step 1 storage + CalDAV property (`2077cb3ae0`)
- [x] Step 2 predicate layer: query scalars + `TaskContainer.isBlocked` (`ce9aa0c225`)
- [x] Step 3 completion guard + sequential reorder/append enforcement (`ce9aa0c225`)
- [x] Step 4 UI: grey-out, Blocked hint chip, edit-pane rule switches, refusal snackbar (`77d2b3da1f`)
- [ ] Step 5: MCP structured representation (O14), blocked filter criteria, demo build

Adaptation note: `isBlocked` lives on `TaskContainer` (row scalars from the
list query), not on `Task` — the entity has no child counts; the completion
guard checks blockers via `TaskDao.getIncompleteChildrenIds` at completion
time. SQL uses a cheap `instr(projectRules, …)` substring guard; all Kotlin
decisions use exact-token `ProjectRules.parse`.

## Amendment v9 (2026-11-30): blocked propagates down the tree

Found in bench use: with 1132 `A/ Inferencing Server` sequential, child 1133
blocked by an earlier sibling, its child `P/ ROMED8-2T motherboard is bought`
was NOT blocked — yet it is un-doable work. Blocked-ness is therefore
transitive downward:

  blocked(X) = sequence-blocked(X)                       (direct: later open
             ∨ (X incomplete ∧ non-deleted                sibling ahead under
             ∧ parent is blocked)                         ORDER_BY_MANUAL)

- The closure is ONE shared SQL fragment (data module,
  `BLOCKED_TREE_PROBE_SQL`) used as a per-row list scalar AND the single-task
  completion-guard probe (`TaskDao.isSequenceBlocked`) — the grey-out and the
  guard can never disagree. Per-row recursive EXISTS probe; fine at personal
  DB scale.
- The `children` (dependent-project) block NEVER propagates down: it exists to
  gate the project's own completion; its direct children are precisely the
  live work. Propagating it would grey the entire project — deadlock.
- Completion guard refuses `BlockedBySequence` for gated tasks and their
  descendants (UI snackbar, API IllegalArgumentException — same surfaces as
  the children-rule refusal; string generalized to "Blocked by unfinished
  tasks").

## Amendment v10 (2026-12-09): guard/display split — subtasks of gated projects are completable

Found in live use (Alex, 2026-12-09): `A/ Major Functional Omissions` is
`sequential`; `P/ Tasks can block start of other tasks` sits behind the open
gate `A/ Inbox processing workflow` — correct — but its subtasks
`Check why sync is not working` / `Option to hide blocked tasks` were also
refused at completion, with a misleading "Blocked by unfinished tasks" toast
on tasks that have no subtasks at all.

Ruling (Alex 15:05 GMT): the v9 downward closure is CORRECT for *display* —
grey-out and the blocked filter answer "what is workable now?", and work
inside a gated branch is not the work of the day. But it is WRONG for the
*completion guard*: completing a subtask of a gated project violates no
ordering rule. The `sequential` rule orders a project's direct children;
a subtask is work *inside* a step, not a later step. Checking off subtasks
of a gated project must be permitted; completing the gated project itself
must stay refused until its turn.

Split (one shared base case, two probes):

```
DISPLAY (unchanged, full v9 closure):
  blocked_display(X) = sequence_blocked_direct(X)
                     ∨ (X incomplete ∧ non-deleted descendant of blocked_display)
  → grey-out, blocked filter, hidden counts, MCP `blocked` field

GUARD (v10: base case only):
  blocked_complete(X) = sequence_blocked_direct(X)
                      = X incomplete ∧ parent has `sequential`
                        ∧ an incomplete sibling sorts strictly ahead
  → TaskDao.isSequenceBlocked → TaskCompleter refusal
```

- `BLOCKED_TREE_PROBE_SQL` stays as-is for all display/API surfaces; a new
  `SEQUENCE_GUARD_PROBE_SQL` (same builder, recursive arm removed) feeds only
  the completion guard. The two can never disagree on the part they share.
- Recovers the O11 ruling that v9 silently over-extended: `sequential` never
  stops you ticking subtasks off — v9 generalised the grey-out and took the
  guard down with it.
- Nested `sequential` still orders at each level: a subtask that is itself a
  direct child of another `sequential` project is guarded by the base case at
  its own level.
- `children` rule and its refusal are untouched.
- Companion UX fix (this is what made the bug confusing): the refusal
  snackbar must name the actual blocker and distinguish the two refusal
  types — `BlockedBySubtasks` ("Waiting on: <open children>") vs
  `BlockedBySequence` ("Waiting on: <earlier sibling>"), whose fixes are
  different. The `CompletionResult` already carries the blocker ids; the UI
  throws the detail away.
- Implementation status: IMPLEMENTED (2026-12-09, commit 33ddfd23ec) —
  guard split + blocker-naming snackbar landed; full jvmTest green
  (2376 cases; one unrelated cross-test flake re-verified passing in
  isolation). The DISPLAY half of this amendment is superseded by v11 the
  same day; the guard split stands.

## Amendment v11 (2026-12-09): no downward inheritance; blocked parents with active subtasks stay visible

Found in live use (Alex, 2026-12-09): with *show blocked = off*, the
`Weekly Review` project vanished from the list. It is blocked, and the v10
display closure marked its subtasks blocked too — so a blocked project with
live subtasks disappeared wholesale, taking its (workable, completable,
v10-blessed) children with it.

Ruling (Alex 17:20 GMT): even with *show blocked* off, a blocked project
that has active subtasks stays displayed — dimmed, with its children
rendered **as normal** (undimmed, never hidden). The children of a gated
project are work *inside* the step; they were never "queued behind the
gate", so they never had anything to inherit.

This retires the v10 display/guard split by moving DISPLAY down to the
guard's base case — ONE probe for every surface again (grey-out, blocked
filter, hidden counts, API `blocked` field, completion guard), the v9
shared-fragment design restored but base-only:

```
blocked(X) = sequence_blocked_direct(X)
           = X incomplete ∧ non-deleted ∧ parent has `sequential`
             ∧ an incomplete non-deleted sibling sorts strictly ahead
```

- `BLOCKED_TREE_PROBE_SQL`'s recursive arm is DELETED; descendants no
  longer inherit the block on any surface. A gated project dims; its
  children render as ordinary rows and the API reports them
  `blocked=false`. (Supersedes v10's "API `blocked` keeps the closure"
  deviation: the field mirrors the screen, and the screen now says the
  children are fine.)
- The `children` rule is unchanged — it never propagated down either.
- **Blocked-filter exemption** (*show blocked* = off): a blocked row is
  hidden only when it has no active subtasks. A blocked row with ≥1
  incomplete, non-deleted child stays visible and dimmed — its subtree is
  the live work and must stay reachable:

```
hide(X) = blocked(X) ∧ ¬∃ child (incomplete ∧ non-deleted)
```

  For the `children` rule the block condition *is* "has incomplete
  children", so such projects are never hidden by the filter — they show
  dimmed with their children. ("This project is waiting on its own open
  subtasks" is information about live work, not a reason to hide it.)
- Hidden-count surfaces count only rows the exemption does not rescue.
- The completion guard is untouched from v10 — base case, now
  definitionally the same probe.
- Tests: descendant-blocked *display/grey-out/API* assertions flip to
  not-blocked; the filter gains the exemption cases (blocked project with
  active subtask: visible + dimmed; blocked leaf: hidden; children-rule
  project: never hidden). Completion assertions keep v10 values.
- Implementation status: NOT YET IMPLEMENTED — spec only (2026-12-09).

