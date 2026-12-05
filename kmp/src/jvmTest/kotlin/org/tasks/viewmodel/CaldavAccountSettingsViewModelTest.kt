package org.tasks.viewmodel

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.mockito.kotlin.mock
import org.tasks.DatabaseTest
import org.tasks.InMemoryDataStore
import org.tasks.MainDispatcherRule
import org.tasks.caldav.settings.LaneDesignations
import org.tasks.caldav.settings.LaneWire
import org.tasks.compose.settings.LaneSummary
import org.tasks.data.entity.CaldavAccount
import org.tasks.preferences.TasksPreferences

class CaldavAccountSettingsViewModelTest : DatabaseTest() {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val caldavDao = db.caldavDao()
    private val deletionDao = db.deletionDao()
    private val laneDesignations = LaneDesignations(TasksPreferences(InMemoryDataStore()))
    private val viewModels = mutableListOf<CaldavAccountSettingsViewModel>()

    @After
    fun cancelViewModels() = viewModels.forEach { it.viewModelScope.cancel() }

    @Test
    fun `editor reads the account from the database`() = runBlocking {
        val account = insertAccount()
        caldavDao.update(account.copy(name = "renamed", username = "renamed@example.com"))

        val viewModel = viewModel()
        viewModel.setAccountId(account.id)
        viewModel.awaitAccount()

        assertEquals("renamed", viewModel.state.value.displayName)
        assertEquals("renamed@example.com", viewModel.state.value.username)
    }

    @Test
    fun `a rename while editing does not discard what was typed`() = runBlocking {
        val account = insertAccount()
        val viewModel = viewModel()
        viewModel.setAccountId(account.id)
        viewModel.awaitAccount()

        viewModel.setDisplayName("typed")
        caldavDao.update(account.copy(name = "renamed"))
        withTimeout(TIMEOUT) { viewModel.state.first { it.account?.name == "renamed" } }

        assertEquals("typed", viewModel.state.value.displayName)
    }

    @Test
    fun `saving an account that was deleted does not add a new one`() = runBlocking {
        val account = insertAccount()
        val viewModel = viewModel()
        viewModel.setAccountId(account.id)
        viewModel.awaitAccount()

        deletionDao.delete(account) { }
        withTimeout(TIMEOUT) { viewModel.state.first { it.account == null } }

        val saved = CompletableDeferred<Unit>()
        viewModel.save { saved.complete(Unit) }
        withTimeout(TIMEOUT) { saved.await() }

        assertEquals(emptyList<CaldavAccount>(), caldavDao.getAccounts(CaldavAccount.TYPE_CALDAV))
    }

    private fun viewModel() = createViewModel().also { viewModels.add(it) }

    @Test
    fun `lanes render with only implemented lanes switchable`() = runBlocking {
        val account = insertAccount()
        val viewModel = viewModel()
        viewModel.setAccountId(account.id)
        viewModel.awaitAccount()
        withTimeout(TIMEOUT) { viewModel.state.first { it.lanes.isNotEmpty() } }

        val rows = viewModel.state.value.lanes
        assertEquals(6, rows.size)
        val filter = rows.first { it.wireName == LaneWire.FILTER_SETTINGS }
        assertEquals(true, filter.enabled)
        assertEquals(false, filter.checked)
        assertEquals(LaneSummary.None, filter.summary)
        rows.first { it.wireName == LaneWire.LIST_VIEW_SETTINGS }.let {
            assertEquals(true, it.enabled)
            assertEquals(false, it.checked)
            assertEquals(LaneSummary.None, it.summary)
        }
        rows.first { it.wireName == LaneWire.LIST_ORDERING }.let {
            assertEquals(false, it.enabled)
            assertEquals(false, it.checked)
            assertEquals(LaneSummary.ComingSoon, it.summary)
        }
    }

    @Test
    fun `designating this account checks the lane switch`() = runBlocking {
        val account = insertAccount()
        val viewModel = viewModel()
        viewModel.setAccountId(account.id)
        viewModel.awaitAccount()
        withTimeout(TIMEOUT) { viewModel.state.first { it.lanes.isNotEmpty() } }

        viewModel.onLaneToggle(LaneWire.FILTER_SETTINGS, true)
        withTimeout(TIMEOUT) {
            viewModel.state.first {
                it.lanes.firstOrNull { row -> row.wireName == LaneWire.FILTER_SETTINGS }?.checked == true
            }
        }
        assertEquals(account.id, laneDesignations.storeAccountId(LaneWire.FILTER_SETTINGS))
    }

    @Test
    fun `toggling off unhost without a prompt`() = runBlocking {
        val account = insertAccount()
        laneDesignations.setStoreAccountId(LaneWire.FILTER_SETTINGS, account.id)
        val viewModel = viewModel()
        viewModel.setAccountId(account.id)
        viewModel.awaitAccount()
        withTimeout(TIMEOUT) {
            viewModel.state.first {
                it.lanes.firstOrNull { row -> row.wireName == LaneWire.FILTER_SETTINGS }?.checked == true
            }
        }

        viewModel.onLaneToggle(LaneWire.FILTER_SETTINGS, false)
        withTimeout(TIMEOUT) {
            viewModel.state.first {
                it.lanes.firstOrNull { row -> row.wireName == LaneWire.FILTER_SETTINGS }?.checked == false
            }
        }
        assertEquals(0L, laneDesignations.storeAccountId(LaneWire.FILTER_SETTINGS))
        assertEquals(null, viewModel.state.value.laneSwitch)
    }

    @Test
    fun `hosting a lane stored on another local account asks before moving`() = runBlocking {
        val account = insertAccount()
        val other = caldavDao.getAccount(caldavDao.insert(
            CaldavAccount(
                uuid = "other-uuid",
                name = "Other",
                url = "https://example.com/dav/",
                username = "other@example.com",
                password = "encrypted",
                accountType = CaldavAccount.TYPE_CALDAV,
            )
        ))!!
        laneDesignations.setStoreAccountId(LaneWire.FILTER_SETTINGS, other.id)

        val viewModel = viewModel()
        viewModel.setAccountId(account.id)
        viewModel.awaitAccount()
        withTimeout(TIMEOUT) {
            viewModel.state.first {
                it.lanes.firstOrNull { row -> row.wireName == LaneWire.FILTER_SETTINGS }?.summary is LaneSummary.StoredOn
            }
        }

        viewModel.onLaneToggle(LaneWire.FILTER_SETTINGS, true)
        withTimeout(TIMEOUT) { viewModel.state.first { it.laneSwitch != null } }
        val prompt = viewModel.state.value.laneSwitch!!
        assertEquals("Other", prompt.fromAccount)
        // still on the other account until confirmed
        assertEquals(other.id, laneDesignations.storeAccountId(LaneWire.FILTER_SETTINGS))

        viewModel.confirmLaneSwitch()
        withTimeout(TIMEOUT) {
            viewModel.state.first {
                it.lanes.firstOrNull { row -> row.wireName == LaneWire.FILTER_SETTINGS }?.checked == true
            }
        }
        assertEquals(account.id, laneDesignations.storeAccountId(LaneWire.FILTER_SETTINGS))
    }

    @Test
    fun `cancelling the move prompt leaves the designation untouched`() = runBlocking {
        val account = insertAccount()
        val other = caldavDao.getAccount(caldavDao.insert(
            CaldavAccount(
                uuid = "other-uuid",
                name = "Other",
                url = "https://example.com/dav/",
                username = "other@example.com",
                password = "encrypted",
                accountType = CaldavAccount.TYPE_CALDAV,
            )
        ))!!
        laneDesignations.setStoreAccountId(LaneWire.FILTER_SETTINGS, other.id)

        val viewModel = viewModel()
        viewModel.setAccountId(account.id)
        viewModel.awaitAccount()
        withTimeout(TIMEOUT) {
            viewModel.state.first {
                it.lanes.firstOrNull { row -> row.wireName == LaneWire.FILTER_SETTINGS }?.summary is LaneSummary.StoredOn
            }
        }

        viewModel.onLaneToggle(LaneWire.FILTER_SETTINGS, true)
        withTimeout(TIMEOUT) { viewModel.state.first { it.laneSwitch != null } }
        viewModel.cancelLaneSwitch()

        assertEquals(other.id, laneDesignations.storeAccountId(LaneWire.FILTER_SETTINGS))
        assertEquals(null, viewModel.state.value.laneSwitch)
    }

    private fun createViewModel() = CaldavAccountSettingsViewModel(
        caldavDao = caldavDao,
        caldavClientProvider = mock(),
        encryption = mock(),
        taskDeleter = mock(),
        reporting = mock(),
        tagMetadataSync = mock(),
        tagMetadataActivation = mock(),
        laneDesignations = laneDesignations,
    )

    private suspend fun insertAccount(): CaldavAccount {
        val account = CaldavAccount(
            uuid = "account-uuid",
            name = "CalDAV",
            url = "https://example.com/dav/",
            username = "user@example.com",
            password = "encrypted",
            accountType = CaldavAccount.TYPE_CALDAV,
        )
        return caldavDao.getAccount(caldavDao.insert(account))!!
    }

    private suspend fun CaldavAccountSettingsViewModel.awaitAccount() {
        withTimeout(TIMEOUT) { state.first { it.account != null } }
    }

    companion object {
        private const val TIMEOUT = 5_000L
    }
}
