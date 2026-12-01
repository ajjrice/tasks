package org.tasks.viewmodel

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.wheneverBlocking
import org.tasks.InMemoryDataStore
import org.tasks.broadcast.RefreshBroadcaster
import org.tasks.preferences.DrawerSettings
import org.tasks.preferences.AppPreferences
import org.tasks.preferences.TasksPreferences

@OptIn(ExperimentalCoroutinesApi::class)
class NavigationDrawerViewModelTest {

    private val tasksPreferences = TasksPreferences(InMemoryDataStore())
    private val appPreferences: AppPreferences = mock()
    private val refreshBroadcaster: RefreshBroadcaster = mock()

    @Before
    fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        wheneverBlocking { appPreferences.drawerSettings() }
            .thenReturn(DrawerSettings())
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun viewModel() = NavigationDrawerViewModel(
        appPreferences = appPreferences,
        refreshBroadcaster = refreshBroadcaster,
        tasksPreferences = tasksPreferences,
        persistenceScope = CoroutineScope(Dispatchers.Unconfined),
    )

    @Test
    fun appearanceDefaultsMatchTheHistoricMetrics() = runBlocking {
        val vm = viewModel()
        withTimeout(5_000) {
            while (!vm.loaded) { /* wait for the initial reload */ }
        }
        assertEquals(16, vm.fontSize)
        assertEquals(16, vm.rowSpacing)
    }

    @Test
    fun sliderUpdatesPersist() = runBlocking {
        val vm = viewModel()
        withTimeout(5_000) {
            while (!vm.loaded) { /* wait for the initial reload */ }
        }
        vm.updateFontSize(22)
        vm.updateRowSpacing(4)
        assertEquals(22, vm.fontSize)
        assertEquals(4, vm.rowSpacing)
        withTimeout(5_000) {
            while (tasksPreferences.get(TasksPreferences.drawerFontSize, 0) != 22) {
            }
        }
        assertEquals(4, tasksPreferences.get(TasksPreferences.drawerRowSpacing, 0))
    }
}
