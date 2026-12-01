package org.tasks.data

import org.tasks.data.dao.APPLE_EPOCH

/**
 * Shared SQL fragment implementing the sequence-block closure, used both as a
 * per-row list-query scalar (TaskListQuery.BLOCKED_BY_SEQUENCE_SQL) and as the
 * single-task guard probe (TaskDao.isBlockedInTree) — one definition, so the
 * grey-out in the list can never disagree with the completion guard.
 *
 * The fragment is the prefix of a `SELECT 1` statement; the caller supplies the
 * task anchor as the final operand (e.g. `... WHERE blocked_tree.id = <id>`).
 *
 * Base case: rows sequence-blocked in their parent — incomplete, not deleted,
 * child of a `sequential` project, with an incomplete non-deleted sibling
 * sorting strictly ahead under ORDER_BY_MANUAL (IFNULL(created-epoch) fallback,
 * id tie-break for equal orders). Recursive case: incomplete non-deleted
 * descendants of blocked rows — work queued behind a gate cannot be done
 * before the gate opens.
 *
 * The `children` (dependent-project) block deliberately does NOT join the
 * closure: it would grey out the project's own direct children — the only
 * tasks that are live — and nothing could ever be done.
 *
 * Note the backticks around `order`: SQLite 3.52 made it a reserved word.
 */
const val BLOCKED_TREE_PROBE_SQL: String =
    "WITH RECURSIVE blocked_tree(id) AS (" +
        " SELECT seq_blocked._id FROM tasks AS seq_blocked" +
        " WHERE seq_blocked.completed = 0" +
        "   AND seq_blocked.deleted = 0" +
        "   AND seq_blocked.parent > 0" +
        "   AND EXISTS (SELECT 1 FROM tasks AS seq_parent" +
        "               WHERE seq_parent._id = seq_blocked.parent" +
        "                 AND instr(seq_parent.projectRules, 'sequential') > 0)" +
        "   AND EXISTS (SELECT 1 FROM tasks AS earlier_sibling" +
        "               WHERE earlier_sibling.parent = seq_blocked.parent" +
        "                 AND earlier_sibling.completed = 0" +
        "                 AND earlier_sibling.deleted = 0" +
        "                 AND (IFNULL(earlier_sibling.`order`, (earlier_sibling.created - $APPLE_EPOCH) / 1000)" +
        "                      < IFNULL(seq_blocked.`order`, (seq_blocked.created - $APPLE_EPOCH) / 1000)" +
        "                      OR (IFNULL(earlier_sibling.`order`, (earlier_sibling.created - $APPLE_EPOCH) / 1000)" +
        "                          = IFNULL(seq_blocked.`order`, (seq_blocked.created - $APPLE_EPOCH) / 1000)" +
        "                          AND earlier_sibling._id < seq_blocked._id)))" +
        " UNION" +
        " SELECT descendant._id FROM tasks AS descendant" +
        " JOIN blocked_tree ON descendant.parent = blocked_tree.id" +
        " WHERE descendant.completed = 0 AND descendant.deleted = 0)" +
        " SELECT 1 FROM blocked_tree WHERE blocked_tree.id ="
