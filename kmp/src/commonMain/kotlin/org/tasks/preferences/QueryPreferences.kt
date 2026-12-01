package org.tasks.preferences

interface QueryPreferences {
    var sortMode: Int

    var groupMode: Int

    var completedMode: Int

    var subtaskMode: Int

    var isManualSort: Boolean

    var isAstridSort: Boolean

    var sortAscending: Boolean

    var groupAscending: Boolean

    var completedAscending: Boolean

    var subtaskAscending: Boolean

    var showHidden: Boolean

    var showCompleted: Boolean

    var showCompletedSubtasks: Boolean

    /**
     * When false, rows the sequence/dependency rules mark as blocked are omitted
     * from list queries (see TaskListQuery.BLOCKED_CONDITION_SQL). Default true:
     * blocked rows are shown dimmed rather than hidden.
     */
    var showBlocked: Boolean

    val alwaysDisplayFullDate: Boolean

    var completedTasksAtBottom: Boolean
}
