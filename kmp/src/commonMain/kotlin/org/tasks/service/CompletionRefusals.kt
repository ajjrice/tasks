package org.tasks.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Sticky counter of blocked-completion refusals (dependent projects refusing
 * completion while subtasks are open). UI surfaces report a snackbar by waiting
 * for the count to rise, mirroring PendingTaskSaves' save-failure pattern: a
 * count survives the moment nobody is on screen to observe the event.
 */
class CompletionRefusals {
    private val _pending = MutableStateFlow(0)
    val pending: StateFlow<Int> = _pending.asStateFlow()

    fun report() {
        _pending.update { it + 1 }
    }

    fun acknowledge() {
        _pending.update { (it - 1).coerceAtLeast(0) }
    }
}
