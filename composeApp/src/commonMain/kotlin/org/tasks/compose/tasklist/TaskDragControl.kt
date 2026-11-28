package org.tasks.compose.tasklist

import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Escape-cancel channel shared between a task list mid-drag and the app chrome's
 * back handlers (manual-sort drag cancel, requested 2026-11-28).
 *
 * The reorderable library's gesture loop has no key binding, and desktop Escape is
 * resolved through the [org.tasks.compose.PlatformBackHandler] registry, which
 * resolves to the most recently registered enabled handler. The chrome registers
 * its handlers after every pane - so a pane-registered handler could never win -
 * and therefore the drag-cancel decision is hoisted here: the dragging [TaskList]
 * claims the channel for the duration of its drag, and the chrome invokes
 * [cancelDrag] while a drag is in flight (guarding its own sidebar-collapse
 * handler for the same window, so Escape cancels the drag instead of collapsing
 * the nav sidebar).
 *
 * One drag at a time is the model: only one pointer can hold a drag handle, so a
 * second [begin] before [end] cannot happen in practice; the ownership check in
 * [end] keeps a late stop from clearing a newer drag's claim.
 */
class TaskDragControl {
    /** Whether some pane currently owns a drag. Observable, so `enabled` flips live. */
    var activeDrag by mutableStateOf(false)
        private set

    private var cancel: (() -> Unit)? = null

    /** Claim the channel for one drag; [cancel] is invoked by [cancelDrag]. */
    fun begin(cancel: () -> Unit) {
        this.cancel = cancel
        activeDrag = true
    }

    /** Release the channel; only the owner of [owner] can clear its claim. */
    fun end(owner: () -> Unit) {
        if (cancel === owner) {
            cancel = null
            activeDrag = false
        }
    }

    /** Cancel the in-flight drag. No-op while nobody owns the channel. */
    fun cancelDrag() {
        cancel?.invoke()
    }
}

/**
 * The app chrome's drag-control channel, provided around the task-list panes;
 * null (the default) leaves Escape-cancel inactive for lists composed outside
 * that provider (tests compose their own).
 */
val LocalTaskDragControl: ProvidableCompositionLocal<TaskDragControl?> =
    compositionLocalOf { null }
