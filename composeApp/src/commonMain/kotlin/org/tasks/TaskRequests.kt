package org.tasks

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.withTimeoutOrNull

class TaskRequests {
    class OpenRequest internal constructor(
        val destination: TaskEditDestination,
        private val opened: CompletableDeferred<Boolean>,
    ) {
        fun complete(accepted: Boolean) {
            opened.complete(accepted)
        }
    }

    private val _openRequests = MutableSharedFlow<OpenRequest>(extraBufferCapacity = 1)
    val openRequests: SharedFlow<OpenRequest> = _openRequests

    private val accepting = MutableStateFlow(true)

    fun acceptOpenRequests(enabled: Boolean) {
        accepting.value = enabled
    }

    private val _snoozeRequests = Channel<Long>(Channel.BUFFERED)
    val snoozeRequests: Flow<Long> = _snoozeRequests.receiveAsFlow()

    // MCP set_current_view (SPEC-mcp-settings-sync D-M7): show a filter in the task list.
    // Same request-channel shape as open requests — the tool writes the recorded selection
    // itself and uses this only for the live navigation, so it works headless too.
    private val _filterRequests = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val filterRequests: SharedFlow<String> = _filterRequests

    /** True when a UI is collecting and the request was queued; false when nothing is listening. */
    fun showFilter(encodedFilter: String): Boolean =
        _filterRequests.subscriptionCount.value > 0 && _filterRequests.tryEmit(encodedFilter)

    suspend fun open(destination: TaskEditDestination): Boolean {
        if (!accepting.value) {
            return false
        }

        if (_openRequests.subscriptionCount.value == 0) {
            return false
        }
        val opened = CompletableDeferred<Boolean>()
        if (!_openRequests.tryEmit(OpenRequest(destination, opened))) {
            return false
        }
        return withTimeoutOrNull(OPEN_TIMEOUT_MS) { opened.await() } ?: false
    }

    fun snooze(taskId: Long) {
        _snoozeRequests.trySend(taskId)
    }

    companion object {
        private const val OPEN_TIMEOUT_MS = 5_000L
    }
}

/**
 * The existing task picked as a move destination by the edit pane's
 * "move into another task" panel: id plus the title the panel displays in
 * its field. Row ids are stable enough that the title is display-only.
 */
data class PickedTask(
    val id: Long,
    val title: String,
)
