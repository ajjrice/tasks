package org.tasks.data

import org.tasks.data.dao.APPLE_EPOCH

/**
 * Sequence-block predicates, v10 (SPEC-sequential-projects.md): ONE shared base
 * case, TWO probes, because the grey-out and the completion guard answer
 * different questions.
 *
 * Base case (`sequence-blocked directly`): incomplete, not deleted, child of a
 * `sequential` project, with an incomplete non-deleted sibling sorting strictly
 * ahead under ORDER_BY_MANUAL (IFNULL(created-epoch) fallback, id tie-break for
 * equal orders).
 *
 * [BLOCKED_TREE_PROBE_SQL] — DISPLAY closure: base case plus descendants of
 * blocked rows. Used by the per-row list scalar (TaskListQuery), the blocked
 * filter, and the API `blocked` field. It answers "what is workable now?":
 * work queued behind a gate — including work inside a gated branch — is not the
 * work of the day, so the whole gated branch dims and hides together.
 *
 * [SEQUENCE_GUARD_PROBE_SQL] — COMPLETION GUARD: base case only, no recursive
 * arm. Used by TaskDao.isSequenceBlocked / TaskCompleter. It answers "does
 * completing this violate a stated ordering rule?": `sequential` orders a
 * project's DIRECT children; a subtask is work *inside* a step, not a later
 * step, so completing it off-turn violates nothing. (v9 shipped the closure to
 * both surfaces and silently over-extended O11 — subtasks of a gated project
 * became un-completable behind a sibling gate. v10 restores the split.)
 *
 * Both fragments are the prefix of a `SELECT 1` statement; the caller supplies
 * the task anchor as the final operand (e.g. `... WHERE blocked_tree.id = <id>`
 * / `... AND seq_blocked._id = <id>`).
 *
 * The `children` (dependent-project) block deliberately joins NEITHER: it
 * exists to gate the project's own completion; its direct children are
 * precisely the live work.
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

/** Display closure: direct sequence-blocked rows plus their incomplete descendants. */
const val BLOCKED_TREE_PROBE_SQL: String =
    "WITH RECURSIVE blocked_tree(id) AS (" +
        " SELECT seq_blocked._id FROM tasks AS seq_blocked WHERE" +
        SEQUENCE_BLOCK_CONDITIONS_BODY +
        " UNION" +
        " SELECT descendant._id FROM tasks AS descendant" +
        " JOIN blocked_tree ON descendant.parent = blocked_tree.id" +
        " WHERE descendant.completed = 0 AND descendant.deleted = 0)" +
        " SELECT 1 FROM blocked_tree WHERE blocked_tree.id ="

/** Completion guard: directly sequence-blocked rows only — descendants are free. */
const val SEQUENCE_GUARD_PROBE_SQL: String =
    " SELECT seq_blocked._id FROM tasks AS seq_blocked WHERE" +
        SEQUENCE_BLOCK_CONDITIONS_BODY +
        " AND seq_blocked._id ="
