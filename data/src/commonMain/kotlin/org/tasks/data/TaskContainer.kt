package org.tasks.data

import androidx.room3.ColumnInfo
import androidx.room3.Embedded
import org.tasks.data.entity.CaldavAccount
import org.tasks.data.entity.CaldavAccount.Companion.TYPE_GOOGLE_TASKS
import org.tasks.data.entity.CaldavAccount.Companion.TYPE_MICROSOFT
import org.tasks.data.entity.CaldavTask
import org.tasks.data.entity.Task

data class TaskContainer(
    @Embedded val task: Task,
    @Embedded val caldavTask: CaldavTask? = null,
    @Embedded val location: Location? = null,
    val accountType: Int = CaldavAccount.TYPE_LOCAL,
    @ColumnInfo(name = "parent_complete") val parentComplete: Boolean = false,
    @ColumnInfo(name = "tags") val tagsString: String? = null,
    val children: Int = 0,
    @ColumnInfo(name = "uncompleted_children") val uncompletedChildren: Int = 0,
    /**
     * Direct children with `completed = 0`, counted only when the row carries the `children`
     * (dependent) rule — see [ProjectRules]. Always 0 otherwise, so the subquery cost is paid
     * only for project rows.
     */
    @ColumnInfo(name = "direct_incomplete_children") val directIncompleteChildren: Int = 0,
    /**
     * True for an incomplete child of a `sequential` parent that is not yet the
     * first open child in my-order — a later sibling waits (dimmed) until every
     * child ahead of it completes.
     */
    @ColumnInfo(name = "blocked_by_sequence") val blockedBySequence: Boolean = false,
    @ColumnInfo(name = "sort_group") val sortGroup: Long? = null,
    @ColumnInfo(name = "primary_sort") val primarySort: Long = 0,
    @ColumnInfo(name = "secondary_sort") val secondarySort: Long = 0,
    var indent: Int = 0,
){
    /**
     * Where a drag would drop this row. Written on every bind and while dragging, never
     * selected by the query, so it is kept off the primary constructor to stay out of
     * [equals]: a bound row and a freshly queried one must still compare equal.
     */
    var targetIndent: Int = 0

    val isGoogleTask: Boolean
        get() = accountType == TYPE_GOOGLE_TASKS

    val isSingleLevelSubtask: Boolean
        get() = when (accountType) {
            TYPE_GOOGLE_TASKS, TYPE_MICROSOFT -> true
            else -> false
        }

    val caldav: String?
        get() = caldavTask?.calendar

    fun isCaldavTask(): Boolean = caldavTask != null

    val notes: String?
        get() = task.notes

    val title: String?
        get() = task.title
    val isCompleted: Boolean
        get() = task.isCompleted

    fun hasDueDate(): Boolean {
        return task.hasDueDate()
    }

    fun hasDueTime(): Boolean {
        return task.hasDueTime()
    }

    val dueDate: Long
        get() = task.dueDate
    val id: Long
        get() = task.id

    val creationDate: Long
        get() = task.creationDate

    val uuid: String
        get() = task.uuid
    var parent: Long
        get() = task.parent
        set(parent) {
            task.parent = parent
        }

    fun hasParent(): Boolean = parent > 0

    fun hasChildren(): Boolean = children > 0

    /**
     * The `children` rule gates this task's completion on its direct subtasks: while any of
     * them is incomplete the task is blocked (shown dimmed, cannot be completed — see
     * TaskCompleter). Direct children only; grandchildren never block (spec O1/O15).
     * The `sequential` rule gates the other side: a child waiting behind an open earlier
     * sibling in a sequential project (spec childBlocked).
     */
    val isBlocked: Boolean
        get() = blockedBySequence ||
                (task.projectRules.hasRule(ProjectRules.CHILDREN) && directIncompleteChildren > 0)

    val chipCount: Int
        get() = if (isCompleted) children else uncompletedChildren

    fun hasLocation(): Boolean = location != null

    val isCollapsed: Boolean
        get() = task.isCollapsed
    val caldavSortOrder: Long
        get() = if (indent == 0) primarySort else secondarySort
    val priority: Int
        get() = task.priority

    val isReadOnly: Boolean
        get() = task.readOnly
}