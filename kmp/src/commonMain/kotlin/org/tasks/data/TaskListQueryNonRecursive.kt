package org.tasks.data

import com.todoroo.astrid.api.PermaSql
import com.todoroo.astrid.core.SortHelper
import org.tasks.data.entity.Tag
import org.tasks.data.entity.Task
import org.tasks.data.sql.Field.Companion.field
import org.tasks.data.sql.Join
import org.tasks.data.sql.Query
import org.tasks.filters.AstridOrderingFilter
import org.tasks.filters.Filter
import org.tasks.filters.RecentlyModifiedFilter
import org.tasks.preferences.QueryPreferences

internal object TaskListQueryNonRecursive {
    private const val TAGS_METADATA_JOIN = "for_tags"

    private val JOIN_TAGS = Task.ID.eq(field("$TAGS_METADATA_JOIN.task"))
    private val JOINS = """
        ${Join.left(Tag.TABLE.`as`(TAGS_METADATA_JOIN), JOIN_TAGS)}
        ${TaskListQuery.JOINS}
    """.trimIndent()
    private val TAGS =
            field("group_concat(distinct($TAGS_METADATA_JOIN.tag_uid))")
                    .`as`("tags")
    private val FIELDS =
        TaskListQuery.FIELDS.plus(listOf(
            TAGS,
            field("tasks.completed > 0").`as`("parent_complete"),
            field(TaskListQuery.DIRECT_INCOMPLETE_CHILDREN_SQL).`as`("direct_incomplete_children"),
            field(TaskListQuery.BLOCKED_BY_SEQUENCE_SQL).`as`("blocked_by_sequence")
        )).toTypedArray()

    fun getNonRecursiveQuery(filter: Filter, preferences: QueryPreferences, limit: Int? = null): String {
        val joinedQuery = JOINS + if (filter is AstridOrderingFilter) filter.getSqlQuery() else filter.sql!!
        // "Show blocked" off: prepend the blocked condition to the filter's WHERE clause.
        // Filter SQL is QueryTemplate output — the outer WHERE is the first one; subquery
        // WHEREs only follow within its conjunctions. v11: BLOCKED_HIDE_SQL exempts
        // blocked rows with live subtasks (visible + dimmed, children as normal).
        val scopedQuery = if (preferences.showBlocked) {
            joinedQuery
        } else {
            joinedQuery.replaceFirst(
                Regex("(?i)\\bWHERE\\b"),
                "WHERE NOT ${TaskListQuery.BLOCKED_HIDE_SQL} AND",
            )
        }
        val sortMode = preferences.sortMode
        val groupMode = preferences.groupMode
        val sortGroup = field(SortHelper.getSortGroup(groupMode) ?: "NULL").`as`("sortGroup")
        val query = SortHelper.adjustQueryForFlagsAndSort(preferences, scopedQuery, sortMode)
        val completeAtBottom = if (preferences.completedTasksAtBottom) "parent_complete ASC," else ""
        val completionSort = if (preferences.completedTasksAtBottom) {
                "tasks.completed DESC,"
            } else {
                ""
            }
        val orderBy = "$completeAtBottom $completionSort"
        val groupedQuery = when {
            filter is RecentlyModifiedFilter ->
                query.replace("ORDER BY", "GROUP BY ${Task.ID} ORDER BY")
            query.contains("ORDER BY") ->
                query.replace("ORDER BY", "GROUP BY ${Task.ID} ORDER BY $orderBy")
            preferences.completedTasksAtBottom ->
                "$query GROUP BY ${Task.ID} ORDER BY $orderBy"
            else ->
                "$query GROUP BY ${Task.ID}"
        }
        val result = Query.select(*FIELDS.plus(sortGroup))
            .withQueryTemplate(PermaSql.replacePlaceholdersForQuery(groupedQuery))
            .from(Task.TABLE)
            .toString()
        return if (limit != null) "$result LIMIT $limit" else result
    }
}
