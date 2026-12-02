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

    /** @param encodedFilter [org.tasks.filters.FilterPreferenceCodec]-encoded list to preselect */
    fun requestNewTask(encodedFilter: String): Boolean {
        if (_newTask.subscriptionCount.value == 0) {
            return false
        }
        return _newTask.tryEmit(encodedFilter)
    }
}
