package org.tasks.data

import co.touchlab.kermit.Logger
import kotlin.jvm.JvmStatic
import org.tasks.data.TaskListQueryNonRecursive.getNonRecursiveQuery
import org.tasks.data.TaskListQueryRecursive.getRecursiveQuery
import org.tasks.data.dao.APPLE_EPOCH
import org.tasks.data.entity.CaldavAccount
import org.tasks.data.entity.CaldavCalendar
import org.tasks.data.entity.CaldavTask
import org.tasks.data.entity.Geofence
import org.tasks.data.entity.Place
import org.tasks.data.entity.Task
import org.tasks.data.sql.Criterion
import org.tasks.data.sql.Field.Companion.field
import org.tasks.data.sql.Join
import org.tasks.filters.AstridOrderingFilter
import org.tasks.filters.Filter
import org.tasks.preferences.QueryPreferences
import org.tasks.time.DateTimeUtils2.currentTimeMillis

object TaskListQuery {
    private const val CALDAV_METADATA_JOIN = "for_caldav"
    private val JOIN_CALDAV = Criterion.and(
            Task.ID.eq(field("$CALDAV_METADATA_JOIN.cd_task")),
            field("$CALDAV_METADATA_JOIN.cd_deleted").eq(0))
    val JOINS = """
        ${Join.left(CaldavTask.TABLE.`as`(CALDAV_METADATA_JOIN), JOIN_CALDAV)}
        ${Join.left(CaldavCalendar.TABLE, field("$CALDAV_METADATA_JOIN.cd_calendar").eq(CaldavCalendar.UUID))}
        ${Join.left(CaldavAccount.TABLE, CaldavCalendar.ACCOUNT.eq(CaldavAccount.UUID))}
        ${Join.left(Geofence.TABLE, Geofence.TASK.eq(Task.ID))}
        ${Join.left(Place.TABLE, Place.UID.eq(Geofence.PLACE))}
    """.trimIndent()
    val FIELDS = listOf(
            field("tasks.*"),
            field("$CALDAV_METADATA_JOIN.*"),
            field("${CaldavAccount.ACCOUNT_TYPE}").`as`("accountType"),
            field("geofences.*"),
            field("places.*"))

    /**
     * Direct incomplete children, counted only for rows carrying the `children`
     * (dependent-project) rule. The instr() guard keeps the scalar subquery off
     * every ordinary row; TaskContainer.isBlocked re-checks the exact token.
     */
    val DIRECT_INCOMPLETE_CHILDREN_SQL = """
        (CASE WHEN instr(tasks.projectRules, 'children') > 0 THEN
            (SELECT COUNT(*) FROM tasks AS direct_children
             WHERE direct_children.parent = tasks._id
               AND direct_children.completed = 0
               AND direct_children.deleted = 0)
         ELSE 0 END)
    """.trimIndent()

    /**
     * Sequence-block flag per row; see BLOCKED_TREE_PROBE_SQL (data module)
     * for the base-case definition — a blocked row is greyed like an unstarted
     * task, and the same probe gates completion attempts (TaskCompleter).
     * v11: no downward inheritance; descendants of a gated row are ordinary.
     */
    val BLOCKED_BY_SEQUENCE_SQL =
        "(CASE WHEN EXISTS ($BLOCKED_TREE_PROBE_SQL tasks._id) THEN 1 ELSE 0 END)"

    /**
     * Full per-row blocked predicate: sequence-blocked (the base case shared
     * with the completion guard), or the `children` (dependent-project) rule
     * with incomplete direct children. Same definition as the projected scalars
     * above and TaskContainer.isBlocked — this is what the grey-out marks.
     */
    val BLOCKED_CONDITION_SQL =
        "(EXISTS ($BLOCKED_TREE_PROBE_SQL tasks._id)" +
            " OR (instr(tasks.projectRules, 'children') > 0" +
            "     AND (SELECT COUNT(*) FROM tasks AS blocked_children" +
            "          WHERE blocked_children.parent = tasks._id" +
            "            AND blocked_children.completed = 0" +
            "            AND blocked_children.deleted = 0) > 0))"

    /**
     * What the "show blocked = off" filter actually hides (v11,
     * SPEC-sequential-projects.md): blocked rows WITHOUT live subtasks.
     * A blocked row with an incomplete, non-deleted child stays visible and
     * dimmed — its subtree is the live work and must stay reachable (Alex:
     * the `Weekly Review` project vanishing under the filter was the bug).
     * For the `children` rule the block condition IS "has incomplete
     * children", so such projects are never hidden.
     */
    val BLOCKED_HIDE_SQL =
        "($BLOCKED_CONDITION_SQL" +
            " AND NOT EXISTS (SELECT 1 FROM tasks AS exempt_child" +
            "                  WHERE exempt_child.parent = tasks._id" +
            "                    AND exempt_child.completed = 0" +
            "                    AND exempt_child.deleted = 0))"

    @JvmStatic
    fun getQuery(
        preferences: QueryPreferences,
        filter: Filter,
        limit: Int? = null,
        showCollapsed: Boolean = false,
    ): String {
        val start = currentTimeMillis()
        // The ordering strategy follows the list's sort identity (see
        // Filter.sortIdentity), not the concrete filter: pick-mode wrappers
        // narrow the WHERE clause but must not change how the pane orders.
        val sortIdentity = filter.sortIdentity
        return when {
            sortIdentity.supportsManualSort() && preferences.isManualSort ->
                getRecursiveQuery(filter, preferences, limit, showCollapsed)

            sortIdentity is AstridOrderingFilter && preferences.isAstridSort ->
                getNonRecursiveQuery(filter, preferences, limit)

            sortIdentity.supportsSorting() ->
                getRecursiveQuery(filter, preferences, limit, showCollapsed)

            else -> getNonRecursiveQuery(filter, preferences, limit)
        }.also { Logger.v("TaskListQuery") { "Building query took ${currentTimeMillis() - start}ms" } }
    }
}
