package org.tasks.compose.widget

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.todoroo.astrid.core.SortHelper
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.tasks.compose.PlatformBackHandler
import org.tasks.compose.components.SymbolIcon
import org.tasks.compose.drawer.DrawerItem
import org.tasks.compose.settings.PreferenceRow
import org.tasks.compose.settings.SectionHeader
import org.tasks.compose.settings.SettingsItemCard
import org.tasks.compose.settings.SliderPreferenceRow
import org.tasks.compose.sort.SortOption
import org.tasks.compose.sort.SortPicker
import org.tasks.compose.sort.groupOptions
import org.tasks.compose.sort.modeString
import org.tasks.compose.sort.sortOptions
import org.tasks.compose.sort.subtaskOptions
import org.tasks.filters.FilterPreferenceCodec
import org.tasks.filters.key
import org.tasks.preferences.QueryPreferences
import org.tasks.preferences.TasksPreferences
import org.tasks.themes.TasksIcons
import org.tasks.viewmodel.DrawerViewModel
import org.tasks.widget.WidgetPreferences
import tasks.kmp.generated.resources.Res
import tasks.kmp.generated.resources.SSD_sort_my_order
import tasks.kmp.generated.resources.back
import tasks.kmp.generated.resources.lists
import tasks.kmp.generated.resources.none
import tasks.kmp.generated.resources.places
import tasks.kmp.generated.resources.sort_ascending
import tasks.kmp.generated.resources.sort_descending
import tasks.kmp.generated.resources.sort_grouping
import tasks.kmp.generated.resources.sort_sorting
import tasks.kmp.generated.resources.start_date
import tasks.kmp.generated.resources.subtasks
import tasks.kmp.generated.resources.tags
import tasks.kmp.generated.resources.completed_tasks_at_bottom
import tasks.kmp.generated.resources.show_blocked
import tasks.kmp.generated.resources.show_completed
import tasks.kmp.generated.resources.show_completed_subtasks
import tasks.kmp.generated.resources.show_unstarted
import tasks.kmp.generated.resources.widget_settings
import tasks.kmp.generated.resources.font_size
import tasks.kmp.generated.resources.ws_list
import tasks.kmp.generated.resources.ws_appearance
import tasks.kmp.generated.resources.ws_change_list
import tasks.kmp.generated.resources.ws_checkboxes
import tasks.kmp.generated.resources.ws_completion_guard
import tasks.kmp.generated.resources.ws_completion_guard_summary
import tasks.kmp.generated.resources.ws_descriptions
import tasks.kmp.generated.resources.ws_dividers
import tasks.kmp.generated.resources.ws_follow_app
import tasks.kmp.generated.resources.ws_follow_app_summary
import tasks.kmp.generated.resources.ws_footer_opacity
import tasks.kmp.generated.resources.ws_header_opacity
import tasks.kmp.generated.resources.ws_list_chips
import tasks.kmp.generated.resources.ws_menu_button
import tasks.kmp.generated.resources.ws_row_opacity
import tasks.kmp.generated.resources.ws_row_spacing
import tasks.kmp.generated.resources.ws_settings_button
import tasks.kmp.generated.resources.ws_sorting
import tasks.kmp.generated.resources.ws_spacing_compact
import tasks.kmp.generated.resources.ws_spacing_none
import tasks.kmp.generated.resources.ws_spacing_normal
import tasks.kmp.generated.resources.ws_tag_chips
import tasks.kmp.generated.resources.ws_title

/**
 * W2 widget settings screen (SPEC-android-widgets.md), legacy-style: the widget
 * gear opens it in its own task (WidgetSettingsActivity), scoped to one placed
 * widget. Edits that widget's WidgetPreferences and re-renders the widget after
 * every change, so the live widget updates behind the pane as it is edited.
 * Two widgets can show different lists with different styles; closing the pane
 * returns to wherever the user was, exactly like the legacy config activity.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WidgetSettingsScreen(
    widgetId: String,
    onWriteScheduled: (kotlinx.coroutines.Job) -> Unit = {},
    onDismiss: () -> Unit,
) {
    val tasksPreferences = koinInject<TasksPreferences>()
    val filterCodec = koinInject<FilterPreferenceCodec>()
    val appSortPreferences = koinInject<QueryPreferences>()
    val prefs = remember(widgetId) {
        WidgetPreferences(tasksPreferences, widgetId.toIntOrNull() ?: -1)
    }
    val scope = rememberCoroutineScope()

    val drawerViewModel = koinViewModel<DrawerViewModel>()
    val drawerState by drawerViewModel.state.collectAsState()

    var state by remember(widgetId) {
        mutableStateOf<WidgetPreferences.WidgetSettingsState?>(null)
    }
    var showPicker by remember { mutableStateOf(false) }
    var sortPicker by remember { mutableStateOf<SortPickerKind?>(null) }
    // Decoded once per change (decode is suspend): drives the "change list" summary and
    // the picker's selected radio without calling suspend code from remember{}. →
    var currentFilter by remember(widgetId) {
        mutableStateOf<org.tasks.filters.Filter?>(null)
    }

    LaunchedEffect(widgetId) {
        // Follow-mode wiring must precede the first load so the greyed rows show the
        // app's effective values instead of the widget's own keys.
        prefs.attachAppSort(
            global = appSortPreferences,
            perListSortEnabled = tasksPreferences.get(TasksPreferences.taskListPerListSort, false),
        )
        state = prefs.loadSettingsState()
    }
    LaunchedEffect(state?.filterEncoded) {
        val encoded = state?.filterEncoded ?: return@LaunchedEffect
        val filter = filterCodec.decode(encoded)
        prefs.attachFilter(filter?.key())
        currentFilter = filter
        // Re-pointing the follow source can change the effective sort values the
        // pane displays (per-list sort is keyed by filter).
        state = prefs.loadSettingsState()
    }

    // The widget is hidden behind this full-screen pane, so there is nothing to
    // update live; the activity re-renders the widget once on pause, after these
    // writes have settled. Per-edit refresh raced the async DataStore write (the
    // render saw the *previous* value), which read as settings lagging one edit.
    fun persist(next: WidgetPreferences.WidgetSettingsState) {
        state = next
        val job = scope.launch {
            prefs.saveSettingsState(next)
        }
        onWriteScheduled(job)
    }

    PlatformBackHandler(enabled = true, onBack = onDismiss)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(Res.string.widget_settings)) },
                navigationIcon = {
                    IconButton(onClick = onDismiss) {
                        SymbolIcon(
                            name = TasksIcons.ARROW_BACK,
                            contentDescription = stringResource(Res.string.back),
                        )
                    }
                },
            )
        },
    ) { padding ->
        val snapshot = state
        if (snapshot != null) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                item { SectionHeader(stringResource(Res.string.ws_list)) }
                item {
                    SettingsItemCard {
                        PreferenceRow(
                            title = stringResource(Res.string.ws_change_list),
                            summary = run {
                                val noneLabel = stringResource(Res.string.none)
                                remember(currentFilter, drawerState.drawerItems, noneLabel) {
                                    drawerState.drawerItems
                                        .filterIsInstance<DrawerItem.Filter>()
                                        .firstOrNull { it.filter.key() == currentFilter?.key() }
                                        ?.title
                                        ?: currentFilter?.title
                                        ?: noneLabel
                                }
                            },
                            onClick = { showPicker = true },
                        )
                    }
                }

                item { SectionHeader(stringResource(Res.string.ws_sorting)) }
                item {
                    SettingsItemCard {
                        PreferenceRow(
                            title = stringResource(Res.string.ws_follow_app),
                            summary = stringResource(Res.string.ws_follow_app_summary),
                            trailing = {
                                Checkbox(
                                    checked = snapshot.followAppSort,
                                    onCheckedChange = {
                                        persist(snapshot.copy(followAppSort = it))
                                    },
                                )
                            },
                            onClick = {
                                persist(snapshot.copy(followAppSort = !snapshot.followAppSort))
                            },
                        )
                    }
                }
                item {
                    val editable = !snapshot.followAppSort
                    SettingsItemCard {
                        SortModeRow(
                            title = stringResource(Res.string.sort_grouping),
                            mode = snapshot.groupMode,
                            modeLabel = stringResource(snapshot.groupMode.modeString),
                            ascending = snapshot.groupAscending,
                            showAscending = snapshot.groupMode != SortHelper.GROUP_NONE,
                            editable = editable,
                            onClick = { sortPicker = SortPickerKind.GROUP },
                            onToggleAscending = {
                                persist(snapshot.copy(groupAscending = !snapshot.groupAscending))
                            },
                        )
                        HorizontalDivider()
                        SortModeRow(
                            title = stringResource(Res.string.sort_sorting),
                            mode = snapshot.sortMode,
                            modeLabel = stringResource(
                                if (snapshot.manualSort) {
                                    Res.string.SSD_sort_my_order
                                } else {
                                    snapshot.sortMode.modeString
                                },
                            ),
                            ascending = snapshot.sortAscending,
                            showAscending = !snapshot.manualSort,
                            editable = editable,
                            onClick = { sortPicker = SortPickerKind.SORT },
                            onToggleAscending = {
                                persist(snapshot.copy(sortAscending = !snapshot.sortAscending))
                            },
                        )
                        HorizontalDivider()
                        SortModeRow(
                            title = stringResource(Res.string.subtasks),
                            mode = snapshot.subtaskMode,
                            modeLabel = stringResource(snapshot.subtaskMode.modeString),
                            ascending = snapshot.subtaskAscending,
                            showAscending = snapshot.subtaskMode != SortHelper.SORT_MANUAL,
                            editable = editable,
                            onClick = { sortPicker = SortPickerKind.SUBTASK },
                            onToggleAscending = {
                                persist(snapshot.copy(subtaskAscending = !snapshot.subtaskAscending))
                            },
                        )
                        HorizontalDivider()
                        SwitchRow(
                            stringResource(Res.string.show_unstarted),
                            snapshot.showHidden,
                            enabled = editable,
                        ) { persist(snapshot.copy(showHidden = it)) }
                        SwitchRow(
                            stringResource(Res.string.show_completed),
                            snapshot.showCompleted,
                            enabled = editable,
                        ) { persist(snapshot.copy(showCompleted = it)) }
                        SwitchRow(
                            stringResource(Res.string.show_completed_subtasks),
                            snapshot.showCompletedSubtasks,
                            enabled = editable,
                        ) { persist(snapshot.copy(showCompletedSubtasks = it)) }
                        SwitchRow(
                            stringResource(Res.string.show_blocked),
                            snapshot.showBlocked,
                            enabled = editable,
                        ) { persist(snapshot.copy(showBlocked = it)) }
                        SwitchRow(
                            stringResource(Res.string.completed_tasks_at_bottom),
                            snapshot.completedAtBottom,
                            enabled = editable,
                        ) { persist(snapshot.copy(completedAtBottom = it)) }
                    }
                }

                item { SectionHeader(stringResource(Res.string.ws_appearance)) }
                item {
                    SettingsItemCard {
                        SwitchRow(
                            stringResource(Res.string.ws_title),
                            snapshot.showTitle,
                        ) { persist(snapshot.copy(showTitle = it)) }
                        SwitchRow(
                            stringResource(Res.string.ws_menu_button),
                            snapshot.showMenu,
                        ) { persist(snapshot.copy(showMenu = it)) }
                        SwitchRow(
                            stringResource(Res.string.ws_settings_button),
                            snapshot.showSettings,
                        ) { persist(snapshot.copy(showSettings = it)) }
                    }
                }
                item {
                    SettingsItemCard {
                        SwitchRow(
                            stringResource(Res.string.ws_checkboxes),
                            snapshot.showCheckboxes,
                        ) { persist(snapshot.copy(showCheckboxes = it)) }
                        SwitchRow(
                            stringResource(Res.string.ws_descriptions),
                            snapshot.showDescription,
                        ) { persist(snapshot.copy(showDescription = it)) }
                        SwitchRow(
                            stringResource(Res.string.ws_dividers),
                            snapshot.showDividers,
                        ) { persist(snapshot.copy(showDividers = it)) }
                        SwitchRow(
                            stringResource(Res.string.subtasks),
                            snapshot.showSubtasks,
                        ) { persist(snapshot.copy(showSubtasks = it)) }
                        SwitchRow(
                            stringResource(Res.string.start_date),
                            snapshot.showStartDates,
                        ) { persist(snapshot.copy(showStartDates = it)) }
                        SwitchRow(
                            stringResource(Res.string.places),
                            snapshot.showPlaces,
                        ) { persist(snapshot.copy(showPlaces = it)) }
                        SwitchRow(
                            stringResource(Res.string.ws_list_chips),
                            snapshot.showLists,
                        ) { persist(snapshot.copy(showLists = it)) }
                        SwitchRow(
                            stringResource(Res.string.ws_tag_chips),
                            snapshot.showTags,
                        ) { persist(snapshot.copy(showTags = it)) }
                    }
                }
                item {
                    SettingsItemCard {
                        PreferenceRow(
                            title = stringResource(Res.string.ws_completion_guard),
                            summary = stringResource(Res.string.ws_completion_guard_summary),
                            trailing = {
                                Checkbox(
                                    checked = snapshot.completionGuard,
                                    onCheckedChange = {
                                        persist(snapshot.copy(completionGuard = it))
                                    },
                                )
                            },
                            onClick = {
                                persist(snapshot.copy(completionGuard = !snapshot.completionGuard))
                            },
                        )
                    }
                }
                item {
                    SettingsItemCard {
                        SliderPreferenceRow(
                            title = stringResource(Res.string.font_size),
                            value = snapshot.textSizeSp.toInt(),
                            min = 10,
                            max = 24,
                        ) { persist(snapshot.copy(textSizeSp = it.toFloat())) }
                        HorizontalDivider()
                        PreferenceRow(
                            title = stringResource(Res.string.ws_row_spacing),
                            summary = when (snapshot.spacingMode) {
                                1 -> stringResource(Res.string.ws_spacing_compact)
                                2 -> stringResource(Res.string.ws_spacing_none)
                                else -> stringResource(Res.string.ws_spacing_normal)
                            },
                            onClick = {
                                persist(
                                    snapshot.copy(spacingMode = (snapshot.spacingMode + 1) % 3),
                                )
                            },
                        )
                        HorizontalDivider()
                        SliderPreferenceRow(
                            title = stringResource(Res.string.ws_header_opacity),
                            value = snapshot.headerOpacity,
                            min = 0,
                            max = 100,
                        ) { persist(snapshot.copy(headerOpacity = it)) }
                        HorizontalDivider()
                        SliderPreferenceRow(
                            title = stringResource(Res.string.ws_row_opacity),
                            value = snapshot.rowOpacity,
                            min = 0,
                            max = 100,
                        ) { persist(snapshot.copy(rowOpacity = it)) }
                        HorizontalDivider()
                        SliderPreferenceRow(
                            title = stringResource(Res.string.ws_footer_opacity),
                            value = snapshot.footerOpacity,
                            min = 0,
                            max = 100,
                        ) { persist(snapshot.copy(footerOpacity = it)) }
                    }
                }
            }
        }
    }

    if (showPicker) {
        val filterItems = drawerState.drawerItems.filterIsInstance<DrawerItem.Filter>()
        Dialog(onDismissRequest = { showPicker = false }) {
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth(),
            ) {
                PlatformBackHandler(enabled = true, onBack = { showPicker = false })
                Column(modifier = Modifier.padding(vertical = 16.dp)) {
                    Text(
                        text = stringResource(Res.string.lists),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                    )
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, false),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(filterItems, key = { it.key() }) { item ->
                            val selected = currentFilter?.key() == item.filter.key()
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        showPicker = false
                                        val encoded = filterCodec.encode(item.filter)
                                        if (encoded != null) {
                                            val job = scope.launch {
                                                prefs.setFilterEncoded(encoded)
                                                state = state?.copy(filterEncoded = encoded)
                                            }
                                            onWriteScheduled(job)
                                        }
                                    }
                                    .padding(horizontal = 12.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(selected = selected, onClick = null)
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier.padding(start = 12.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    sortPicker?.let { kind ->
        val current = state
        if (current != null) {
            SortModePickerDialog(
                kind = kind,
                state = current,
                manualSortAvailable = currentFilter?.supportsManualSort() == true,
                onDismiss = { sortPicker = null },
                onSelect = { next ->
                    sortPicker = null
                    persist(next)
                },
            )
        }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    checked: Boolean,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    PreferenceRow(
        title = title,
        enabled = enabled,
        trailing = {
            Checkbox(checked = checked, onCheckedChange = onChange, enabled = enabled)
        },
        onClick = if (enabled) {{ onChange(!checked) }} else null,
    )
}

private enum class SortPickerKind { GROUP, SORT, SUBTASK }

/** Mode + direction row: tapping opens the picker, the trailing arrow flips direction. */
@Composable
private fun SortModeRow(
    title: String,
    mode: Int,
    modeLabel: String,
    ascending: Boolean,
    showAscending: Boolean,
    editable: Boolean,
    onClick: () -> Unit,
    onToggleAscending: () -> Unit,
) {
    PreferenceRow(
        title = title,
        summary = modeLabel,
        enabled = editable,
        onClick = if (editable) onClick else null,
        trailing = {
            if (showAscending) {
                IconButton(onClick = onToggleAscending, enabled = editable) {
                    SymbolIcon(
                        name = if (ascending) TasksIcons.ARROW_UPWARD else TasksIcons.ARROW_DOWNWARD,
                        contentDescription = stringResource(
                            if (ascending) Res.string.sort_ascending else Res.string.sort_descending,
                        ),
                    )
                }
            }
        },
    )
}

@Composable
private fun SortModePickerDialog(
    kind: SortPickerKind,
    state: WidgetPreferences.WidgetSettingsState,
    manualSortAvailable: Boolean,
    onDismiss: () -> Unit,
    onSelect: (WidgetPreferences.WidgetSettingsState) -> Unit,
) {
    val picker: Pair<String, Map<StringResource, Int>> = when (kind) {
        SortPickerKind.GROUP ->
            stringResource(Res.string.sort_grouping) to groupOptions
        SortPickerKind.SORT ->
            stringResource(Res.string.sort_sorting) to sortOptions
        SortPickerKind.SUBTASK ->
            stringResource(Res.string.subtasks) to subtaskOptions
    }
    val title = picker.first
    val options = picker.second
    val selected = when (kind) {
        SortPickerKind.GROUP -> state.groupMode
        SortPickerKind.SORT -> if (state.manualSort) -1 else state.sortMode
        SortPickerKind.SUBTASK -> state.subtaskMode
    }
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth(),
        ) {
            PlatformBackHandler(enabled = true, onBack = onDismiss)
            Column(modifier = Modifier.padding(vertical = 16.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                )
                LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f, false)) {
                    item {
                        SortPicker(selected = selected, options = options) { mode ->
                            onSelect(
                                when (kind) {
                                    SortPickerKind.GROUP -> state.copy(
                                        groupMode = mode,
                                        groupAscending = state.groupAscending,
                                    )
                                    SortPickerKind.SORT -> state.copy(
                                        sortMode = mode,
                                        manualSort = false,
                                    )
                                    SortPickerKind.SUBTASK -> state.copy(subtaskMode = mode)
                                },
                            )
                        }
                    }
                    if (kind == SortPickerKind.SORT && manualSortAvailable) {
                        item {
                            SortOption(
                                label = Res.string.SSD_sort_my_order,
                                selected = state.manualSort,
                                onClick = { onSelect(state.copy(manualSort = true)) },
                            )
                        }
                    }
                }
            }
        }
    }
}
