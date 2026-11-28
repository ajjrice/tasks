package org.tasks.compose.split

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStoreOwner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * Regression for the split-pane editor flash (found in the bench build, 2026-11-28): the
 * keyed TaskEditViewModel resolved through the ambient account-scope owner survived the
 * editor closing, and its replay-1 closeEvents buffer re-delivered the old close the
 * instant the same task was reopened - the editor appeared for a frame and vanished.
 * The fix scopes the editor's view models to a per-session store; these tests pin that
 * lifecycle: close clears, reopen starts fresh, a swap inside one pane clears the old.
 */
@OptIn(ExperimentalTestApi::class)
class SplitEditorSessionStoreTest {

    private class Probe : ViewModel() {
        var cleared = 0
        override fun onCleared() {
            cleared++
        }
    }

    @Test
    fun closingTheEditorClearsTheSessionStoreSoTeardownRuns() = runComposeUiTest {
        val owners = mutableListOf<ViewModelStoreOwner>()
        var show by mutableStateOf(true)
        setContent {
            if (show) {
                owners += rememberSplitEditorStoreOwner("split_edit_A_1_uuid-1")
            }
        }

        val probe = Probe()
        owners.single().viewModelStore.put("probe", probe)

        show = false
        waitForIdle()

        assertEquals("closing the editor must clear its view models", 1, probe.cleared)
    }

    @Test
    fun reopeningTheSameTaskGetsAFreshStore() = runComposeUiTest {
        val owners = mutableListOf<ViewModelStoreOwner>()
        var show by mutableStateOf(true)
        setContent {
            if (show) {
                owners += rememberSplitEditorStoreOwner("split_edit_A_1_uuid-1")
            }
        }
        val firstProbe = Probe()
        owners.single().viewModelStore.put("probe", firstProbe)

        show = false
        waitForIdle()
        show = true
        waitForIdle()

        assertEquals(2, owners.size)
        assertNotSame(
            "the reopened editor must not share the closed editor's store",
            owners[0].viewModelStore,
            owners[1].viewModelStore,
        )
        // The stale close lived in the old store's view model; the new store is empty.
        assertEquals(null, owners[1].viewModelStore.get("probe"))
    }

    @Test
    fun swappingTheTaskInsideOnePaneClearsThePreviousEditor() = runComposeUiTest {
        val owners = mutableListOf<ViewModelStoreOwner>()
        var taskId by mutableStateOf(1L)
        setContent {
            owners += rememberSplitEditorStoreOwner("split_edit_A_${taskId}_uuid-1")
        }
        val firstProbe = Probe()
        owners.single().viewModelStore.put("probe", firstProbe)

        taskId = 2L
        waitForIdle()

        assertEquals(2, owners.size)
        assertEquals("the swapped-out editor's view models must be cleared", 1, firstProbe.cleared)
        assertNotSame(owners[0].viewModelStore, owners[1].viewModelStore)
    }

    @Test
    fun recompositionAloneKeepsTheSameStore() = runComposeUiTest {
        val owners = mutableListOf<ViewModelStoreOwner>()
        var tick by mutableStateOf(0)
        setContent {
            @Suppress("UNUSED_EXPRESSION")
            tick
            owners += rememberSplitEditorStoreOwner("split_edit_A_1_uuid-1")
        }

        tick = 1
        waitForIdle()
        tick = 2
        waitForIdle()

        assertEquals(3, owners.size)
        assertSame(owners[0].viewModelStore, owners[2].viewModelStore)
    }
}
