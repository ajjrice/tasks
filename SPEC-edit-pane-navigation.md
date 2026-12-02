# SPEC — Edit-pane Navigation section (arrow-walking the task tree)

Status: **ACTIVE** — GO given (spec gate passed 2026-12-02 22:36).
Branch: `edit-pane-navigation` (stacked on `recurring-checklists` so the FP5 build keeps everything under test).

## 1. Request (Alex, 2026-12-02 22:31)

A new **"Navigation"** section in the edit pane: a separate card with **↑ ↓ ← →** buttons.

- **↑ / ↓** — jump to the previous / next subtask **at the same level** (siblings under the same parent)
- **←** — jump to the **parent** task
- **→** — jump to the **first child** task
- A direction that isn't possible is **greyed out** (disabled), not hidden.
- Motivation: rapid-fire checking of recurrence settings across a checklist's rows.

## 2. Design

### 2.1 Section identity
- New `EditScreenSection.NAVIGATION` — a full citizen of the customize-edit-screen list (reorderable, toggleable, persisted like every other section; `merge()` picks it up without migration).
- Default position: **last** (after SUBTASKS). Default enabled.
- Renders on **both** surfaces for free: the section lives in the shared kmp `TaskEditCard` family used by desktop edit pane *and* the Android editor.

### 2.2 Layout
One `TaskEditCard` containing `TaskEditSectionLabel("Navigation")` + a row of four icon buttons (arrow Material Symbols: `arrow_upward`, `arrow_downward`, `arrow_back`, `arrow_forward`), stock M3 `IconButton`s, evenly spaced. Disabled buttons use `onSurface` at disabled alpha (stock M3 `enabled=false` treatment). Tooltip/contentDescription per button: "Previous subtask / Next subtask / Parent task / First subtask" (string resources).

### 2.3 Semantics (oracle table)

Let `self` = task in the pane, `P = self.parent`.

| Button | Target | Enabled when |
|---|---|---|
| ↑ | sibling immediately **above** `self` | `P > 0` and a previous sibling exists |
| ↓ | sibling immediately **below** `self` | `P > 0` and a next sibling exists |
| ← | `P` | `P > 0` |
| → | **first child** of `self` | `self` has ≥ 1 non-deleted child |

- **Top-level tasks** (`P == 0`): ↑/↓ greyed (walking the whole list at top level is list-sort-dependent and not the use case). ← also greyed. Only → can fire.
- **Draft/new task**: whole section renders greyed (no row identity yet).
- **Sibling order** = the *same* order the parent's own subtasks section shows (the `order`-column tree order), so ↑/↓ follow what Alex sees when he opens the parent. Completed children are included (they exist in the tree; recurrence-checking wants them visible).

### 2.4 Jump mechanics
- Reuse the existing in-pane navigation: `onOpenSubtask(task.id, task.uuid, false)` — the exact call the parent breadcrumb uses today. Back-stack behaviour unchanged (same shallow-replace semantics as breadcrumb jumps).
- After a jump, the section recomputes from the newly-opened task's state (siblings recomputed lazily on task change).

### 2.5 Data
- Siblings + prev/next resolution: `TaskDao.getChildren(parent)` (child ids in tree order) → fetch → position of `self` in the id list. Runs in the edit flow on task-id change; cheap (one list per parent).
- First child: head of `state.subtasks` (already in the edit VM state) when non-empty.
- Child existence for → : same source, no extra query.

## 3. Tests
- Pure-logic `NavigationTargets` helper (jvmTest, real DB): given a tree, assert prev/next/parent/first-child and every greyed-out condition: first sibling (↑ off), last sibling (↓ off), only child (both off), no parent (← off), leaf (→ off), draft (all off), deleted children excluded.
- One desktop UI test: buttons render disabled/enabled per state; clicking ↓ opens the next sibling in the pane (assert destination task id).

## 4. Non-goals (V1)
- Keyboard shortcuts for arrows (natural V2: `Alt+↑…` on desktop).
- Sibling walk at top level within a list.
- Circular wrap-around (deliberate: greyed = end of run).
- Nested-tree jump indicators ("3 of 11") — could add later if useful.

## 5. Decisions needing Alex — RESOLVED (2026-12-02 22:36)
- **D1**: ✅ **bottom** (default last section; reorderable anyway).
- **D2**: ✅ **top-level tasks DO walk top-level siblings** — "top level siblings in my order, sort list order I think". ↑/↓ at `P == 0` traverse top-level tasks of the current list in the list's sort order (at minimum the user's "my order"/custom tree order; resolve against the list sort plumbing during implementation). Non-goal #2 is superseded by this ruling.
