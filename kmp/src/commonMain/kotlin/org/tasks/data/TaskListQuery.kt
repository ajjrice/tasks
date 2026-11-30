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
     * `sequential` gating of the children: in a sequential project only the first
     * incomplete child (my-order) is live; every later open sibling is blocked
     * until the ones ahead of it complete. The EXISTS probe asks whether any
     * incomplete sibling sorts strictly ahead of this row under ORDER_BY_MANUAL
     * (id tie-break for equal orders).
     */
    val BLOCKED_BY_SEQUENCE_SQL = """
        (CASE WHEN tasks.completed = 0 AND tasks.parent > 0
              AND EXISTS (SELECT 1 FROM tasks AS seq_parent
                          WHERE seq_parent._id = tasks.parent
                            AND instr(seq_parent.projectRules, 'sequential') > 0)
              AND EXISTS (SELECT 1 FROM tasks AS earlier_sibling
                          WHERE earlier_sibling.parent = tasks.parent
                            AND earlier_sibling.completed = 0
                            AND earlier_sibling.deleted = 0
                            AND (IFNULL(earlier_sibling.`order`, (earlier_sibling.created - $APPLE_EPOCH) / 1000)
                                 < IFNULL(tasks.`order`, (tasks.created - $APPLE_EPOCH) / 1000)
                                 OR (IFNULL(earlier_sibling.`order`, (earlier_sibling.created - $APPLE_EPOCH) / 1000)
                                     = IFNULL(tasks.`order`, (tasks.created - $APPLE_EPOCH) / 1000)
                                     AND earlier_sibling._id < tasks._id)))
         THEN 1 ELSE 0 END)
    """.trimIndent()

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
