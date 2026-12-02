package org.tasks

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow

/**
 * Requests coming from home-screen widgets (and later shortcuts/tiles) that
 * need the live UI to react: the Android hosts (MainActivity trampolines)
 * publish, App.kt collects. Same shape as [TaskRequests.open]: an emit is
 * only accepted while a collector is subscribed, so hosts retry until the UI
 * is ready to honour the request.
 */
class WidgetRequests {
    private val _newTask = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val newTask: SharedFlow<String> = _newTask

    private val _settings = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val settings: SharedFlow<String> = _settings

    /** @param encodedFilter [org.tasks.filters.FilterPreferenceCodec]-encoded list to preselect */
    fun requestNewTask(encodedFilter: String): Boolean {
        if (_newTask.subscriptionCount.value == 0) {
            return false
        }
        return _newTask.tryEmit(encodedFilter)
    }

    /** Widget gear tap: open the settings pane for this widget id (App.kt collects). */
    fun requestSettings(widgetId: String): Boolean {
        if (_settings.subscriptionCount.value == 0) {
            return false
        }
        return _settings.tryEmit(widgetId)
    }
}

/**
 * Live re-render requests from in-process UI (the W2 settings pane) keyed by
 * widget id. The Android-side WidgetRefreshCoordinator collects; other
 * platforms have no widgets, so an uncollected emit is simply dropped.
 */
class WidgetRefreshRequests {
    private val _refreshes = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val refreshes: SharedFlow<String> = _refreshes

    fun requestRefresh(widgetId: String) {
        _refreshes.tryEmit(widgetId)
    }
}
