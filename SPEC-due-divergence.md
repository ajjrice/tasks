# SPEC: Due-date divergence — canonical merge guards + conflict visibility

Status: DRAFT v1 (2026-12-09) — awaiting Alex ratification of F1–F4
Line: mcp-settings-sync
Related: SPEC-caldav-conflict.md (L1/L2 built on the same sync path)

## Incident (evidence, 2026-12-09)

- FP5 rolled "P/ PM Self Care Checklist" to **Dec 10** tonight; pushed 19:34:27Z.
- Mac synced at 19:38:23: fetched the new VTODO (cache on disk shows
  `DTSTAMP:20261209T193427Z` + `DUE;TZID=Europe/London:20261210T000000`),
  **adopted the etag and marked the row synced — but kept due Nov 29.**
- Result: silent, permanent, per-field split-brain that erased its own
  evidence (markSynced deletes the divergence's paper trail). Title renames
  synced fine, which is why this hid for weeks.

## Root cause: write→parse round-trip asymmetry + exact-equality guard

Three date conventions collide in `iCalendarMerge.applyDue`'s guard
("did the user change due locally? if no, adopt remote"):

| Stage | Representation for a date-only due |
|---|---|
| Row (`createDueDate(SPECIFIC_DAY)`) | local **noon**, seconds==0 |
| Writer (`applyLocal`) | `allDay = !hasDueTime() && !hasStartTime()`; any row with a *timed* start/hide is **not** all-day → `DUE;TZID=…:T000000` (midnight) |
| Reader (`toDueMillis`, DateTime branch) | `createDueDate(SPECIFIC_DAY_TIME, …)` → **bumps seconds to :01** |

`matchesDue` (DateTime branch) demanded **exact millis**: cached VTODO parses
to `00:00:01`, row says `12:00:00` → guard permanently FALSE → every remote
due change on rows with date-only due + timed hideUntil (i.e. **every rolling
recurring checklist with alarms**) is silently rejected, then the row is
marked synced. `matchesStart` has the same defect one representation skew
away from firing (rows storing hideUntil at midnight/noon while cached copies
carry `:01`).

`hasDueTime` convention: `millis % 60000 > 0` (sub-minute precision ⇒ row
times always carry seconds `:01`; date-only values are minute-aligned).

## Audit of all 14 merge guards (the "wider issue" answer)

- **dueDate** — broken, always, on the affected row shape (this incident).
- **hideUntil** — same guard shape; accidentally self-consistent for our own
  writes (`:01` bump is symmetric), but any `:00`-seconds base (alternate
  write path / other client) permanently rejects remote DTSTART.
- completedAt / createdAt / modifiedAt — guarded at `startOfSecond`, UTC-exact. Safe.
- status — normalized (null↔NEEDS_ACTION). Safe.
- title / notes — byte identity through escape/unescape. Safe.
- priority — 0↔NONE stable mapping. Safe.
- rrule — `matchesStored` tolerates unknownParts. Safe for our writes.
- order / collapsed / parent / projectRules / repeatFrom — identity with
  absent-vs-default normalization (the Dec-1 projectRules and Dec-8
  repeatFrom fixes were the same bug class, already patched).
- reminders — separate three-way `mergeReminders`; by design.
- tags — push is wholesale local overwrite; last editor wins server-wide. By design.

## Fixes

### F1 — Canonical guards and canonical adoption
`matchesDue`/`matchesStart` never compare raw millis. New canonical adoption
functions define what "adopt the remote value" means **for this row**:

- `toAdoptedDue(task)`: DateTime onto a date-only row ⇒ re-create as
  `URGENCY_SPECIFIC_DAY` (keeps the noon convention; stops pulls from
  silently converting date-only dues into 00:00 timed dues).
- `toAdoptedStart(task)`: same for hideUntil via `HIDE_UNTIL_SPECIFIC_DAY`.

Guard semantics after F1:
- row has a due/start **time** → compare at **minute** precision.
- row is **date-only** → compare at **local-day** precision.
- Date-branch (VALUE=DATE) unchanged.

Merge adopts via the same canonical function it guards with, so
guard-pass ⇒ adoption is representation-preserving. First download
(`local == null`) keeps upstream behavior (`toDueMillis` as-is).

### F2 — Rejected remote changes keep the row dirty (no more silent loss)
In `fromVtodo`: if the remote moved due/dtstart (vs the cached base) and the
merge declined to adopt it (true local-vs-remote conflict), the row must NOT
be marked synced. Mark it dirty (`dirtyDao.setDirty` — `taskSaver.save`
cannot: `suppressSync()` is set) and leave the caldav row un-marked-synced.
The next push resolves the conflict deterministically (local content wins,
pushed conditionally per SPEC-caldav-conflict L1).

### F3 — FP5 dirty-flag loss (tracked, separate)
Tonight's rollover at 15:21 was never marked dirty at all (zero dirty rows
at 19:20; a manual task-open at 19:33 pushed at 19:34). `RepeatTaskHelper`
looks correct on paper; needs a logged repro on the debug build now installed
on FP5. Out of scope for this commit; F2 is the safety net — any divergence
F2 can observe becomes visible.

### F4 — Repair of currently-diverged checklists
After F1+F2 deploy, first sync: the side holding the stale due marks dirty
and pushes; both devices converge to one due within one sync cycle, and the
next completion-rollover corrects it. No manual DB surgery. (Server copy for
PM is currently Nov 29 — Mac's value — so convergence target is Nov 29, then
natural rollover.)

## Test plan

1. **Round-trip matrix** (commonTest, run under ≥9 time zones): for the
   due × hideUntil representation matrix (date-only/timed × none/date/timed),
   a row's own tasksCopy used as base must **adopt** a remote due/dtstart
   change; a genuine local edit must still **keep** local; adoption must
   preserve the row's date-only/timed semantics.
2. **Integration** (ResetSyncTest harness, real DAOs + MockWebServer):
   - remote due change on a PM-shaped row is adopted and pushed nothing;
   - true conflict (row diverged without dirty + remote changed) → row stays
     dirty after the pull and the next PUT carries the local due.
3. Full `:kmp:jvmTest` + `:composeApp:desktopTest` green.

## Non-goals
- Changing first-download due representation (upstream parity).
- Reminder/tag semantics.
- Radicale ctag churn (harmless; forensics-only annoyance).

## Found while testing (2026-12-09, pre-existing, NOT fixed here)
JVM parser (ical4j TimeZoneRegistry) mis-resolves half-hour-offset DST zones:
`DUE;TZID=Australia/Lord_Howe:20261202T000000` serializes correctly but parses
back 30 minutes off (STANDARD +10:30 applied instead of DST +11:00). Same
shape expected for Pacific/Chatham. Affects any due/dtstart round-trip for
users in those zones on stock builds; orthogonal to merge guards. Excluded
from the zone matrix with a comment in DueDivergenceTimeZoneTest. Candidate
for a follow-up ticket (parser-side, or serialize full VTIMEZONE DST rules).
