package org.tasks.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Sticky slot of the most recent blocked-completion refusal (a dependent
 * project refusing completion while subtasks are open, or a task queued
 * behind an incomplete sibling in a sequential project). UI surfaces report a
 * snackbar by waiting for a non-null refusal, mirroring PendingTaskSaves'
 * save-failure pattern: a refusal survives the moment nobody is on screen to
 * observe the event.
 *
 * The slot carries the refusal kind and the blocker titles so the snackbar can
 * name what the task is waiting on — the two refusal kinds have different
 * fixes and a generic "blocked" toast sent users hunting for open subtasks a
 * level below the real blocker (SPEC-sequential-projects.md v10).
 */
class CompletionRefusals {

    enum class Kind { SUBTASKS, SEQUENCE }

    data class Refusal(val kind: Kind, val blockerTitles: List<String>)

    private val _pending = MutableStateFlow<Refusal?>(null)
    val pending: StateFlow<Refusal?> = _pending.asStateFlow()

    fun report(kind: Kind, blockerTitles: List<String>) {
        _pending.value = Refusal(kind, blockerTitles)
    }

    fun acknowledge() {
        _pending.value = null
    }
}
