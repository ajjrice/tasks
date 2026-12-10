package org.tasks.compose.edit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.tasks.compose.components.SymbolIcon
import org.tasks.data.dao.CaldavDao
import org.tasks.data.dao.TaskDao
import org.tasks.data.entity.Task
import org.tasks.themes.TasksIcons
import tasks.kmp.generated.resources.Res
import tasks.kmp.generated.resources.EPr_edit_section_navigation
import tasks.kmp.generated.resources.nav_first_subtask
import tasks.kmp.generated.resources.nav_next_subtask
import tasks.kmp.generated.resources.nav_parent_task
import tasks.kmp.generated.resources.nav_previous_subtask

/**
 * Where the edit-pane navigation arrows can take you from one task, or null
 * per direction when that direction is greyed out. Pure result of the tree
 * walk - see SPEC-edit-pane-navigation.md section 2.3.
 */
internal data class NavigationTargets(
    val previousSibling: Task? = null,
    val nextSibling: Task? = null,
    val parent: Task? = null,
    val firstChild: Task? = null,
) {
    val isEmpty: Boolean
        get() = previousSibling == null && nextSibling == null && parent == null && firstChild == null
}

/**
 * Resolve the four arrow targets from an ordered sibling id list (the walk
 * row `selfId` sits in; empty when there is no walk) plus the ordered child
 * ids of the task itself. Rows are fetched by [fetch] so the result carries
 * the uuid the pane needs to open the destination; a row that fails to fetch
 * greys its direction instead of stranding the pane.
 *
 * Sibling order is exactly the order [siblings] arrives in - the parent's
 * subtask-list order, or the top-level list order for parentless tasks
 * (D2 ruling). No wrap-around: ends of the run grey out.
 */
internal suspend fun navigationTargets(
    siblings: List<Long>,
    selfId: Long,
    parent: Long,
    children: List<Long>,
    fetch: suspend (Long) -> Task?,
): NavigationTargets {
    suspend fun row(id: Long?): Task? = id?.let { fetch(it) }
    val index = siblings.indexOf(selfId)
    return NavigationTargets(
        previousSibling = if (index > 0) row(siblings[index - 1]) else null,
        nextSibling = if (index in 0 until siblings.lastIndex) row(siblings[index + 1]) else null,
        parent = if (parent > 0) row(parent) else null,
        firstChild = row(children.firstOrNull()),
    )
}

private data class NavigationState(
    val targets: NavigationTargets = NavigationTargets(),
)

/**
 * "Navigation" edit-screen section: up/down walk the task's siblings (the
 * parent's subtask order, or the list's top-level order at the root), left
 * opens the parent, right the first child. Greyed = not possible. Built for
 * rapid-fire checking down a recurring checklist (SPEC-edit-pane-navigation.md).
 *
 * Jumps reuse the pane's existing in-place navigation ([onOpenTask] is the
 * parent breadcrumb's `onOpenSubtask`), so the back stack keeps the same
 * shallow-replace semantics as every other in-pane jump.
 */
@Composable
fun NavigationSection(
    task: Task,
    listUuid: String?,
    onOpenTask: (taskId: Long, remoteId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val taskDao = koinInject<TaskDao>()
    val caldavDao = koinInject<CaldavDao>()
    val state by produceState(
        initialValue = NavigationState(),
        key1 = task.id,
        key2 = task.parent,
        key3 = listUuid,
    ) {
        // Recompute for the current row; drafts have no tree position at all.
        value = if (task.id <= 0) {
            NavigationState()
        } else {
            val siblings = when {
                task.parent > 0 -> taskDao.getOrderedChildIds(task.parent)
                listUuid != null -> caldavDao.getTopLevelTaskIdsInOrder(listUuid)
                else -> emptyList()
            }
            val children = taskDao.getOrderedChildIds(task.id)
            NavigationState(
                targets = navigationTargets(
                    siblings = siblings,
                    selfId = task.id,
                    parent = task.parent,
                    children = children,
                    fetch = taskDao::fetch,
                ),
            )
        }
    }
    val targets = state.targets
    val rowStyle = LocalEditRowStyle.current
    TaskEditCard(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = rowStyle.rowSpacing),
        ) {
            TaskEditSectionLabel(stringResource(Res.string.EPr_edit_section_navigation))
            Spacer(modifier = Modifier.height(rowStyle.innerCardSpacing))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ArrowButton(
                    icon = TasksIcons.ARROW_UPWARD,
                    description = stringResource(Res.string.nav_previous_subtask),
                    enabled = targets.previousSibling != null,
                    onClick = { targets.previousSibling?.let { onOpenTask(it.id, it.uuid) } },
                )
                ArrowButton(
                    icon = TasksIcons.ARROW_DOWNWARD,
                    description = stringResource(Res.string.nav_next_subtask),
                    enabled = targets.nextSibling != null,
                    onClick = { targets.nextSibling?.let { onOpenTask(it.id, it.uuid) } },
                )
                ArrowButton(
                    icon = TasksIcons.ARROW_BACK,
                    description = stringResource(Res.string.nav_parent_task),
                    enabled = targets.parent != null,
                    onClick = { targets.parent?.let { onOpenTask(it.id, it.uuid) } },
                )
                ArrowButton(
                    icon = TasksIcons.ARROW_FORWARD,
                    description = stringResource(Res.string.nav_first_subtask),
                    enabled = targets.firstChild != null,
                    onClick = { targets.firstChild?.let { onOpenTask(it.id, it.uuid) } },
                )
            }
        }
    }
}

@Composable
private fun ArrowButton(
    icon: String,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    IconButton(enabled = enabled, onClick = onClick) {
        // Default tint (LocalContentColor): IconButton publishes the disabled
        // content alpha, so a greyed direction dims its arrow automatically.
        SymbolIcon(
            name = icon,
            contentDescription = description,
            modifier = Modifier.size(24.dp),
        )
    }
}
