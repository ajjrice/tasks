package org.tasks.compose.split

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import org.koin.compose.viewmodel.koinViewModel
import org.tasks.NewListDialogHost
import org.tasks.TaskEditDestination
import org.tasks.TaskEditScreen
import org.tasks.filters.Filter
import org.tasks.themes.isDarkTheme
import org.tasks.viewmodel.FilterPickerViewModel
import org.tasks.viewmodel.TaskEditViewModel

/**
 * Split-screen dual lists (SPEC-split-screen-lists.md). The state transitions live here as
 * pure functions so the drawer's ctrl-click contract is testable without a Compose tree:
 * P1 caps the UI at two panes (primary + one secondary), but the transitions are already
 * written so a future N-pane list only changes the container, not the rules.
 */
object SplitTransitions {

    /**
     * Ctrl/Cmd-click on a drawer row while split is available:
     * - clicking the primary list is inert (it is already fully on screen);
     * - clicking the current secondary removes it (exits split);
     * - anything else becomes the new secondary (added, or replacing the old one under the
     *   two-pane cap).
     */
    fun afterCtrlClick(primary: Filter?, secondary: Filter?, clicked: Filter?): Filter? = when {
        clicked == null -> secondary
        primary != null && clicked.areItemsTheSame(primary) -> secondary
        secondary != null && clicked.areItemsTheSame(secondary) -> null
        else -> clicked
    }

    /**
     * A plain drawer tap switches the primary list. If the tapped entry is the split
     * secondary, the split exits (the tap promoted that list to primary anyway).
     */
    fun afterPrimaryTap(secondary: Filter?, clicked: Filter?): Filter? =
        if (secondary != null && clicked != null && clicked.areItemsTheSame(secondary)) null
        else secondary
}

/** Which role a task list renders in. [Secondary] swaps the top bar for a slim header with a
 * remove affordance, hides the search affordances, and trims the floating toolbar. */
sealed interface TaskPaneRole {
    data object Primary : TaskPaneRole
    data class Secondary(val onRemove: () -> Unit) : TaskPaneRole
}

/**
 * The in-pane editor for a split pane: the full [TaskEditScreen] rendered *in place of the
 * pane's list*, deliberately bypassing NavDisplay (spec §"in-pane editors"). Each pane gets
 * its own [TaskEditViewModel] via a unique Koin [editorKey] - without the key both panes
 * would share one instance and one would clobber the other's edits (the `list_picker`
 * keyed-instance precedent; gotcha #6).
 *
 * NavDisplay bypass consequences accepted for P1: the screen's own back handler is armed via
 * [backHandlerEnabled] (the caller gives it to at most one pane at a time - the one opened
 * last), and the make-parent pick panel degrades (its list-pane wiring targets the primary
 * view model). Deep-link/MCP routing into a specific pane is P3.
 *
 * The editor's view models live in a store scoped to *this editor session*, not to the
 * ambient owner: without it the account-scoped store would keep the keyed task view model
 * (and the close event queued in its replay buffer) alive after the pane closes, and
 * reopening the same task would collect that stale close and dismiss the editor the moment
 * it appears. The session store restores the single-pane lifecycle: closing the editor
 * clears the store, running the view model's teardown save and discarding the replay.
 */
@Composable
fun SplitPaneEditor(
    destination: TaskEditDestination,
    editorKey: String,
    filterPickerViewModel: FilterPickerViewModel,
    filterTint: Int,
    backHandlerEnabled: Boolean,
    onAddAccount: () -> Unit,
    onSubscribe: (String) -> Unit,
    onListsChanged: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sessionOwner = rememberSplitEditorStoreOwner(editorKey)
    val isDark = isDarkTheme()
    var newListAccountId by rememberSaveable { mutableStateOf<Long?>(null) }

    val taskEditViewModel = koinViewModel<TaskEditViewModel>(
        viewModelStoreOwner = sessionOwner,
        key = editorKey,
    ) {
        org.koin.core.parameter.parametersOf(destination)
    }

    TaskEditScreen(
        viewModel = taskEditViewModel,
        filterPickerViewModel = filterPickerViewModel,
        onCreateList = { accountId -> newListAccountId = accountId },
        onSignIn = onAddAccount,
        backHandlerEnabled = backHandlerEnabled,
        filterTint = filterTint,
        onClose = onDismiss,
    )

    NewListDialogHost(
        accountId = newListAccountId,
        isDark = isDark,
        onDismiss = { created ->
            newListAccountId = null
            onListsChanged()
            created?.let { taskEditViewModel.setList(it) }
        },
        onSubscribe = onSubscribe,
        onAddAccount = onAddAccount,
    )
}

/**
 * A [ViewModelStoreOwner] that lives exactly as long as one editor session in one pane:
 * [editorKey] changes (task swapped in the same pane) or the editor leaves composition
 * (closed) dispose the store - running every held view model's onCleared, which for the
 * task editor is the teardown save - and the next session starts from a fresh store.
 */
@Composable
internal fun rememberSplitEditorStoreOwner(editorKey: String): ViewModelStoreOwner {
    val owner = remember(editorKey) {
        val store = ViewModelStore()
        object : ViewModelStoreOwner {
            override val viewModelStore: ViewModelStore = store
        }
    }
    DisposableEffect(editorKey) {
        onDispose { owner.viewModelStore.clear() }
    }
    return owner
}

/**
 * Split-mode editor state for one pane: the task whose in-pane editor replaces the list,
 * or null while the pane shows its list. Owned above the panes so both survive pane
 * recomposition; deliberately plain `remember` state (not persisted, spec P3).
 */
@Composable
fun rememberSplitEditorState(): SplitEditorState {
    val state = remember { SplitEditorState() }
    return state
}

class SplitEditorState {
    var editTask by mutableStateOf<TaskEditDestination?>(null)
        private set

    fun open(destination: TaskEditDestination) {
        editTask = destination
    }

    fun close() {
        editTask = null
    }

    /** Also used when the pane's filter changes: an open editor belongs to the previous view. */
    internal fun clear() = close()
}

/**
 * Pane-split layout math (Alex divider tweak 2026-11-29): the split divider is
 * draggable within a clamped band so neither pane can be starved to zero. The
 * fraction (primary pane share, 0..1) is persisted; the pure functions here keep
 * the clamp/drag math testable without a Compose tree.
 */
object SplitLayout {
    const val DEFAULT_FRACTION = 0.5f
    const val MIN_FRACTION = 0.2f
    const val MAX_FRACTION = 0.8f

    fun clamp(fraction: Float): Float = fraction.coerceIn(MIN_FRACTION, MAX_FRACTION)

    /** Apply a horizontal divider drag of [dragAmountPx] inside a container [widthPx] wide. */
    fun dragFraction(fraction: Float, dragAmountPx: Float, widthPx: Float): Float =
        if (widthPx <= 0f) fraction else clamp(fraction + dragAmountPx / widthPx)
}

/**
 * The draggable divider between split panes: a wide invisible hit area with a
 * hairline in the middle that thickens/highlights while dragging. Drag deltas
 * convert to a pane fraction through [SplitLayout.dragFraction] using the
 * container width measured by the caller.
 */
@Composable
fun SplitDivider(
    onDrag: (dragAmountPx: Float) -> Unit,
    onDragEnd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var dragging by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .width(16.dp)
            .fillMaxHeight()
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { dragging = true },
                    onDragEnd = {
                        dragging = false
                        onDragEnd()
                    },
                    onDragCancel = {
                        dragging = false
                        onDragEnd()
                    },
                ) { change, dragAmount ->
                    change.consume()
                    onDrag(dragAmount.x)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .width(if (dragging) 3.dp else 1.dp)
                .fillMaxHeight()
                .background(
                    if (dragging) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    }
                ),
        )
    }
}