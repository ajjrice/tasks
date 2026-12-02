package org.tasks.widget

import android.content.Context
import co.touchlab.kermit.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.sync.withLock
import org.tasks.broadcast.ComposeRefreshBroadcaster

/**
 * Keeps placed widgets in step with in-app changes. The Compose app refreshes
 * through the in-memory ComposeRefreshBroadcaster (no Android broadcasts), so
 * widgets subscribe here instead of the legacy RefreshReceiver. While the app
 * process is alive, every task-list refresh re-renders all widgets; changes
 * made *from* a widget re-render their own widget directly (WidgetClickActivity).
 */
class WidgetRefreshCoordinator(
    private val context: Context,
    private val refreshBroadcaster: ComposeRefreshBroadcaster,
    private val scope: CoroutineScope,
    private val widgetRefreshRequests: org.tasks.WidgetRefreshRequests,
) {
    @OptIn(FlowPreview::class)
    fun start() {
        refreshBroadcaster.refreshes
            .debounce(REFRESH_DEBOUNCE_MS)
            .onEach {
                val ids = TasksWidget.boundWidgetIds(context)
                if (ids.isNotEmpty()) {
                    Logger.d(tag = TAG) { "refresh -> re-render ${ids.size} widget(s)" }
                    withRefreshLock {
                        ids.forEach { id -> TasksWidget.renderAndUpdate(context, id) }
                    }
                }
            }
            .launchIn(scope)

        // W2: the settings pane writes a preference and asks for its widget by id;
        // re-render that widget only (no debounce — each edit is deliberate).
        widgetRefreshRequests.refreshes
            .onEach { id ->
                id.toIntOrNull()?.let { withRefreshLock { TasksWidget.renderAndUpdate(context, it) } }
            }
            .launchIn(scope)
    }

    companion object {
        private const val TAG = "WidgetRefresh"
        private const val REFRESH_DEBOUNCE_MS = 250L

        // Shared with nothing today, but keeps a burst (sync + tag refresh) from
        // interleaving two full re-render passes on the parcel-bound adapter.
        private val refreshMutex = kotlinx.coroutines.sync.Mutex()
        internal suspend fun <T> withRefreshLock(block: suspend () -> T): T =
            refreshMutex.withLock { block() }
    }
}
