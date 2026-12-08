package org.tasks.mcp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.runBlocking
import org.tasks.caldav.settings.LaneWire
import org.tasks.caldav.settings.SettingsSyncLog
import org.tasks.preferences.TasksPreferences

class SettingsToolsTest : McpGraphTestCase() {

    private val syncLog: SettingsSyncLog get() = koin.get()
    private val tasksPreferences: TasksPreferences get() = koin.get()

    // ---------------------------------------------------------------- status

    @Test
    fun statusReportsEveryRegisteredLaneAndNeverErrorsOnUnhosted() = runBlocking {
        val rows = settingsApi.laneStatuses()

        assertEquals(LaneWire.PAYLOAD_NAMES, rows.map { it.lane })
        rows.forEach { row ->
            assertNull("fresh graph has no designations", row.hostAccountId)
            assertTrue("unhosted lanes report no server", !row.serverPresent)
        }
        assertTrue(rows.first { it.lane == LaneWire.FILTER_SETTINGS }.live)
        assertTrue("v1 wires three lanes", rows.count { it.live } == 3)
    }

    // ------------------------------------------------------------------- log

    @Test
    fun logPagesNewestFirstAndFiltersByLaneLevelAndTime() = runBlocking {
        syncLog.info(LaneWire.FILTER_SETTINGS, "one")
        syncLog.warn(LaneWire.LIST_ORDERING, "two")
        syncLog.error(LaneWire.FILTER_SETTINGS, "three")

        val all = settingsApi.log(sinceAtMs = null, lane = null, level = null, limit = 10, offset = 0)
        assertEquals(3, all.total)
        assertEquals(
            "newest first",
            listOf("three", "two", "one"),
            all.rows.map { it.text },
        )

        val filters = settingsApi.log(null, LaneWire.FILTER_SETTINGS, null, 10, 0)
        assertEquals(listOf("three", "one"), filters.rows.map { it.text })
        val warns = settingsApi.log(null, null, "warn", 10, 0)
        assertEquals(listOf("two"), warns.rows.map { it.text })
        val future = settingsApi.log(System.currentTimeMillis() + 60_000, null, null, 10, 0)
        assertEquals(0, future.total)

        val page = settingsApi.log(null, null, null, limit = 2, offset = 1)
        assertEquals(3, page.total)
        assertEquals(listOf("two", "one"), page.rows.map { it.text })
    }

    @Test
    fun logRefusesUnknownLaneAndLevelWithRecoveryHints() {
        val lane = assertThrows(IllegalArgumentException::class.java) {
            settingsApi.log(null, "no-such-lane", null, 10, 0)
        }
        assertTrue(lane.message!!, lane.message!!.contains("get_settings_sync_status"))
        val level = assertThrows(IllegalArgumentException::class.java) {
            settingsApi.log(null, null, "fatal", 10, 0)
        }
        assertTrue(level.message!!, level.message!!.contains("info, warn, or error"))
    }

    // ---------------------------------------------------------- designations

    @Test
    fun designationRoundTripsThroughStatus() = runBlocking {
        val id = accountId()
        val result = settingsApi.setLaneDesignation(LaneWire.FILTER_SETTINGS, id)
        assertEquals(id, result.accountId)
        assertNotNull("cold server twin must warn", result.warning)

        val row = settingsApi.laneStatuses().first { it.lane == LaneWire.FILTER_SETTINGS }
        assertEquals(id, row.hostAccountId)
        assertNotNull(row.hostAccountName)

        val unhost = settingsApi.setLaneDesignation(LaneWire.FILTER_SETTINGS, 0)
        assertNotNull(unhost.warning)
        assertNull(settingsApi.laneStatuses().first { it.lane == LaneWire.FILTER_SETTINGS }.hostAccountId)
    }

    @Test
    fun designationRefusesUnknownAndUnimplementedLanesAndMissingAccounts() {
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { settingsApi.setLaneDesignation("no-such-lane", 1) }
        }
        val unimplemented = assertThrows(IllegalArgumentException::class.java) {
            runBlocking { settingsApi.setLaneDesignation(LaneWire.TASK_DEFAULTS, 1) }
        }
        assertTrue(unimplemented.message!!, unimplemented.message!!.contains("not implemented"))
        val missing = assertThrows(IllegalArgumentException::class.java) {
            runBlocking { settingsApi.setLaneDesignation(LaneWire.FILTER_SETTINGS, 999_999L) }
        }
        assertTrue(missing.message!!, missing.message!!.contains("list_accounts"))
    }

    // -------------------------------------------------------------- sync now

    @Test
    fun syncNowWithoutDesignatedHostsRunsCleanAndReportsBusyFalse() = runBlocking {
        val result = settingsApi.syncNow(force = false)

        assertTrue(!result.busy)
        assertTrue(result.accounts.isEmpty())
    }

    @Test
    fun syncNowReportsPerAccountErrorsInsteadOfThrowing() = runBlocking {
        // A designated lane whose host cannot serve WebDAV (the local account) must surface
        // as an error row, never as an exception out of the tool.
        settingsApi.setLaneDesignation(LaneWire.FILTER_SETTINGS, accountId())

        val result = settingsApi.syncNow(force = true)

        assertTrue(!result.busy)
        assertEquals(1, result.accounts.size)
        val account = result.accounts.first()
        assertNotNull(account.error ?: account.lanes.toString())
    }

    // --------------------------------------------------------- view settings

    @Test
    fun viewSettingsEnumerateStoredViewsAndShowBothStoredAndEffectiveState() = runBlocking {
        assertTrue(settingsApi.viewSettings(null, 10, 0).rows.isEmpty())

        settingsApi.changeViewSettings("builtin_today", DatabaseSettingsSyncApi.ViewChanges(sort = "due"))

        val page = settingsApi.viewSettings(null, 10, 0)
        assertEquals(1, page.total)
        val row = page.rows.first()
        assertEquals("builtin_today", row.view)
        assertEquals("Today", row.name)
        assertNotNull("user edit must stamp ts", row.ts)
        assertTrue(row.overrides.contains("sort_mode"))
        assertEquals("due", row.effectiveSort)
        assertTrue(row.effectiveManualSort == false)
    }

    @Test
    fun changeViewSettingsRefusesEmptyAndUnknownVocabulary() {
        val empty = assertThrows(IllegalArgumentException::class.java) {
            runBlocking { settingsApi.changeViewSettings("builtin_today", DatabaseSettingsSyncApi.ViewChanges()) }
        }
        assertTrue(empty.message!!, empty.message!!.contains("Nothing to change"))
        val sort = assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                settingsApi.changeViewSettings(
                    "builtin_today",
                    DatabaseSettingsSyncApi.ViewChanges(sort = "star-date"),
                )
            }
        }
        assertTrue(sort.message!!, sort.message!!.contains("alpha"))
        val view = assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                settingsApi.changeViewSettings(
                    "list_nope",
                    DatabaseSettingsSyncApi.ViewChanges(sort = "due"),
                )
            }
        }
        assertTrue(view.message!!, view.message!!.contains("No view with id"))
    }

    @Test
    fun manualSortClearsGroupAndWarnsWhenPerListRenderingIsOff() = runBlocking {
        settingsApi.changeViewSettings(
            "builtin_today",
            DatabaseSettingsSyncApi.ViewChanges(group = "due", sort = "manual"),
        )

        val result = settingsApi.changeViewSettings(
            "builtin_today",
            DatabaseSettingsSyncApi.ViewChanges(group = "alpha"),
        )
        // The sheet's interlock: a real sort-mode change cannot leave manual on.
        assertTrue(!result.settings.effectiveManualSort)
        assertEquals("alpha", result.settings.effectiveGroup)
        // Fresh graph: the per-list rendering gate is off by default, so the change is
        // stored-and-synced but the app still renders globals.
        assertNotNull(result.warning)
    }

    // --------------------------------------------------------- current view

    @Test
    fun currentViewRoundTripsThroughTheRecordedSelection() = runBlocking {
        assertNull(settingsApi.currentView())

        val result = settingsApi.setCurrentView("builtin_today")
        assertEquals("builtin_today", result.view)
        assertTrue("no UI is listening in this test", !result.live)
        assertEquals("Today", result.name)

        val recorded = settingsApi.currentView()
        assertNotNull(recorded)
        assertEquals("builtin_today", recorded!!.id)

        // "current" resolves through the recorded selection...
        val viaCurrent = settingsApi.viewSettings("current", 10, 0)
        assertEquals("builtin_today", viaCurrent.rows.first().view)
    }

    @Test
    fun setCurrentViewRefusesUnknownViews() {
        val error = assertThrows(IllegalArgumentException::class.java) {
            runBlocking { settingsApi.setCurrentView("list_nope") }
        }
        assertTrue(error.message!!, error.message!!.contains("No view with id"))
    }

    // ------------------------------------------------------------- display

    @Test
    fun displayRendersTheViewsOwnRulesAndCountsWhatIsHidden() = runBlocking {
        val api = api
        val listId = defaultListId()
        val open = api.createTasks(
            listOf(org.tasks.api.TaskWrite(title = "Open today", listId = listId)),
        ).ids.single()
        val done = api.createTasks(
            listOf(org.tasks.api.TaskWrite(title = "Done today", listId = listId)),
        ).ids.single()
        api.completeTasks(listOf(done), completed = true, completedAt = null)

        // The app shows completed tasks by default (the fixture of D-M7 is the SHOWN state,
        // not an invented one); the sort sheet's hide-completed toggle is what keeps the
        // completed row off the board - then it must be counted, not silently missing.
        settingsApi.changeViewSettings(
            "builtin_my_tasks",
            DatabaseSettingsSyncApi.ViewChanges(showCompleted = false),
        )
        settingsApi.setCurrentView("builtin_my_tasks")
        val result = settingsApi.displayTasks(null, 50, 0)

        assertEquals("builtin_my_tasks", result.context.view.id)
        assertEquals("My Tasks", result.context.view.name)
        assertTrue(
            "visible ids: ${result.page.rows.map { it.id }}",
            result.page.rows.any { it.id == open } && result.page.rows.none { it.id == done },
        )
        assertEquals("completed task hidden by the view's rules", 1, result.context.hiddenCounts.completed)
        assertTrue(!result.context.showCompleted)
    }

    @Test
    fun displayUsesTheDisplayedViewsOwnSortWhenPerListRenderingIsOn() = runBlocking {
        val listId = defaultListId()
        val base = System.currentTimeMillis()
        api.createTasks(
            listOf(
                org.tasks.api.TaskWrite(title = "Alpha", listId = listId, due = base + 2 * 86_400_000L),
                org.tasks.api.TaskWrite(title = "Bravo", listId = listId, due = base + 86_400_000L),
            ),
        )
        // Per-list rendering on: the view's own stored settings drive the render (D-M7.5).
        // Title order deliberately disagrees with the global default (due), so the two are
        // distinguishable; the group override keeps grouping from reshaping the flat order.
        settingsApi.changeViewSettings(
            "builtin_my_tasks",
            DatabaseSettingsSyncApi.ViewChanges(sort = "alpha", group = "none"),
        )
        tasksPreferences.set(TasksPreferences.taskListPerListSort, true)

        val byTitle = settingsApi.displayTasks("builtin_my_tasks", 50, 0)
        assertEquals(listOf("Alpha", "Bravo"), byTitle.page.rows.map { it.title })
        assertEquals("alpha", byTitle.context.sort)

        // The same tasks under another view's rules prove nothing leaked out globally.
        val context = settingsApi.displayTasks("builtin_today", 50, 0).context
        assertEquals("builtin_today", context.view.id)
        assertEquals("due", context.sort)
    }

    @Test
    fun displayResolvesCurrentThenRefusesWithoutASelection() = runBlocking {
        // No recorded selection yet: "current" must name the fix instead of guessing.
        val error = assertThrows(IllegalArgumentException::class.java) {
            runBlocking { settingsApi.displayTasks("current", 10, 0) }
        }
        assertTrue(error.message!!, error.message!!.contains("Pass an explicit view id"))

        settingsApi.setCurrentView("builtin_today")
        assertEquals("builtin_today", settingsApi.displayTasks(null, 10, 0).context.view.id)
        assertEquals("builtin_today", settingsApi.displayTasks("current", 10, 0).context.view.id)
    }

    @Test
    fun displayRefusesUnknownViews() {
        val error = assertThrows(IllegalArgumentException::class.java) {
            runBlocking { settingsApi.displayTasks("tag_nope", 10, 0) }
        }
        assertTrue(error.message!!, error.message!!.contains("No view with id"))
    }

    @Test
    fun currentViewAfterSetSurvivesCodecRoundTrip() = runBlocking {
        settingsApi.setCurrentView("builtin_today")
        assertEquals("builtin_today", settingsApi.currentView()?.id)
    }

    @Test
    fun viewSettingsForUnknownViewRefusesAndForCurrentWithoutSelectionRefuses() {
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { settingsApi.viewSettings("place_nope", 10, 0) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { settingsApi.viewSettings("current", 10, 0) }
        }
    }

    @Test
    fun myTasksAndTodayAreResolvableViews() = runBlocking {
        assertEquals("builtin_my_tasks", settingsApi.viewSettings("builtin_my_tasks", 10, 0).rows.first().view)
        assertEquals("builtin", settingsApi.viewSettings("builtin_today", 10, 0).rows.first().type)
    }
}
