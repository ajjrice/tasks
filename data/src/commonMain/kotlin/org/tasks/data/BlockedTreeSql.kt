package org.tasks.data

import org.tasks.data.dao.APPLE_EPOCH

/**
 * Sequence-block predicate, v11 (SPEC-sequential-projects.md): ONE probe for
 * every surface — grey-out, blocked filter, hidden counts, API `blocked` field,
 * and the completion guard. v10's display closure ("the whole gated branch
 * dims and hides together") cost a blocked project with live subtasks its
 * entire visibility under *show blocked = off*, and greyed children that v10
 * itself declared completable. v11 (Alex's ruling) removes the downward
 * inheritance: a gated project dims; its children are ordinary rows — work
 * *inside* a step, not a later step, on every surface.
 *
 * Base case (`sequence-blocked directly`) — the whole definition now:
 * incomplete, not deleted, child of a `sequential` project, with an incomplete
 * non-deleted sibling sorting strictly ahead under ORDER_BY_MANUAL
 * (IFNULL(created-epoch) fallback, id tie-break for equal orders).
 *
 * The two constants are the same SQL today, kept under both names because the
 * surfaces read them independently and the API/guard anchors differ only in
 * call-site wording; a future divergence must be a spec amendment, not an
 * edit.
 *
 * Both fragments are the prefix of a `SELECT 1` statement; the caller supplies
 * the task anchor as the final operand (e.g. `... AND seq_blocked._id = <id>`).
 *
 * The `children` (dependent-project) block deliberately joins NEITHER: it
 * exists to gate the project's own completion; its direct children are
 * precisely the live work. Its own visibility exemption lives with the
 * blocked filter (TaskListQuery), v11.
 *
 * Note the backticks around `order`: SQLite 3.52 made it a reserved word.
 */
internal const val SEQUENCE_BLOCK_CONDITIONS_BODY: String =
    " seq_blocked.completed = 0" +
        " AND seq_blocked.deleted = 0" +
        " AND seq_blocked.parent > 0" +
        " AND EXISTS (SELECT 1 FROM tasks AS seq_parent" +
        "               WHERE seq_parent._id = seq_blocked.parent" +
        "                 AND instr(seq_parent.projectRules, 'sequential') > 0)" +
        " AND EXISTS (SELECT 1 FROM tasks AS earlier_sibling" +
        "               WHERE earlier_sibling.parent = seq_blocked.parent" +
        "                 AND earlier_sibling.completed = 0" +
        "                 AND earlier_sibling.deleted = 0" +
        "                 AND (IFNULL(earlier_sibling.`order`, (earlier_sibling.created - $APPLE_EPOCH) / 1000)" +
        "                      < IFNULL(seq_blocked.`order`, (seq_blocked.created - $APPLE_EPOCH) / 1000)" +
        "                      OR (IFNULL(earlier_sibling.`order`, (earlier_sibling.created - $APPLE_EPOCH) / 1000)" +
        "                          = IFNULL(seq_blocked.`order`, (seq_blocked.created - $APPLE_EPOCH) / 1000)" +
        "                          AND earlier_sibling._id < seq_blocked._id)))"

/** Display probe, v11: directly sequence-blocked rows only — descendants are free. */
const val BLOCKED_TREE_PROBE_SQL: String =
    " SELECT seq_blocked._id FROM tasks AS seq_blocked WHERE" +
        SEQUENCE_BLOCK_CONDITIONS_BODY +
        " AND seq_blocked._id ="

/** Completion guard: the same base case (v11 unified display and guard). */
const val SEQUENCE_GUARD_PROBE_SQL: String = BLOCKED_TREE_PROBE_SQL
