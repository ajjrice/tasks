package org.tasks.viewmodel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import co.touchlab.kermit.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.tasks.broadcast.RefreshBroadcaster
import org.tasks.preferences.AppPreferences
import org.tasks.preferences.DrawerSettings
import org.tasks.preferences.TasksPreferences

open class NavigationDrawerViewModel(
    private val appPreferences: AppPreferences,
    private val refreshBroadcaster: RefreshBroadcaster,
    private val tasksPreferences: TasksPreferences,
    persistenceScope: CoroutineScope,
) : ViewModel() {

    var settings by mutableStateOf(DrawerSettings())
        private set

    var loaded by mutableStateOf(false)
        private set

    // Drawer appearance (the "Navigation drawer" settings pane sliders). The
    // drawer itself observes the DataStore flows directly, so writes here
    // restyle the live drawer without any plumbing through the app state.
    var fontSize by mutableStateOf(DEFAULT_FONT_SIZE)
        private set

    var rowSpacing by mutableStateOf(DEFAULT_ROW_SPACING)
        private set

    private val writes = PreferenceWriteQueue(
        viewModelScope = viewModelScope,
        persistenceScope = persistenceScope,
        tag = TAG,
        reload = { reloadSafely() },
    )

    init {
        viewModelScope.launch {
            reloadSafely()
        }
        // Observe the appearance values rather than only reading them on
        // reload: several screens host their own view model instance (the
        // settings pane writes through one, the drawer reads through
        // another), and the flow keeps every instance in sync live.
        viewModelScope.launch {
            tasksPreferences
                .flow(TasksPreferences.drawerFontSize, DEFAULT_FONT_SIZE)
                .collect { fontSize = it }
        }
        viewModelScope.launch {
            tasksPreferences
                .flow(TasksPreferences.drawerRowSpacing, DEFAULT_ROW_SPACING)
                .collect { rowSpacing = it }
        }
    }

    private suspend fun reload() {
        settings = appPreferences.drawerSettings()
        loaded = true
    }

    private suspend fun reloadSafely() {
        try {
            reload()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logger.e(e, tag = TAG) { "Failed to reload navigation drawer settings" }
        }
    }

    open fun refreshState() = writes.refresh()

    private fun persist(block: suspend () -> Unit) = writes.write {
        block()
        refreshBroadcaster.broadcastRefresh()
    }

    fun updateFiltersEnabled(enabled: Boolean) {
        settings = settings.copy(filtersEnabled = enabled)
        persist { appPreferences.setFiltersEnabled(enabled) }
    }

    fun updateShowToday(enabled: Boolean) {
        settings = settings.copy(todayFilter = enabled)
        persist { appPreferences.setTodayFilter(enabled) }
    }

    fun updateShowRecentlyModified(enabled: Boolean) {
        settings = settings.copy(recentlyModifiedFilter = enabled)
        persist { appPreferences.setRecentlyModifiedFilter(enabled) }
    }

    fun updateTagsEnabled(enabled: Boolean) {
        settings = settings.copy(tagsEnabled = enabled)
        persist { appPreferences.setTagsEnabled(enabled) }
    }

    fun updateHideUnusedTags(enabled: Boolean) {
        settings = settings.copy(hideUnusedTags = enabled)
        persist { appPreferences.setHideUnusedTags(enabled) }
    }

    fun updatePlacesEnabled(enabled: Boolean) {
        settings = settings.copy(placesEnabled = enabled)
        persist { appPreferences.setPlacesEnabled(enabled) }
    }

    fun updateHideUnusedPlaces(enabled: Boolean) {
        settings = settings.copy(hideUnusedPlaces = enabled)
        persist { appPreferences.setHideUnusedPlaces(enabled) }
    }

    fun updateFontSize(value: Int) {
        fontSize = value
        // Quiet write (no refresh broadcast): the drawer rows observe the
        // DataStore flow themselves, and a broadcast on every slider tick
        // would churn the whole task list mid-drag.
        writes.write { tasksPreferences.set(TasksPreferences.drawerFontSize, value) }
    }

    fun updateRowSpacing(value: Int) {
        rowSpacing = value
        writes.write { tasksPreferences.set(TasksPreferences.drawerRowSpacing, value) }
    }

    companion object {
        const val DEFAULT_FONT_SIZE = 16
        const val DEFAULT_ROW_SPACING = 16
    }
}

private const val TAG = "NavigationDrawerViewModel"
