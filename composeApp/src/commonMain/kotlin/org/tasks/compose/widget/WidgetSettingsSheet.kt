package org.tasks.compose.widget

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import org.tasks.WidgetRefreshRequests
import org.tasks.compose.PlatformBackHandler
import org.tasks.compose.drawer.DrawerItem
import org.tasks.compose.settings.PreferenceRow
import org.tasks.compose.settings.SectionHeader
import org.tasks.compose.settings.SettingsItemCard
import org.tasks.compose.settings.SliderPreferenceRow
import org.tasks.compose.components.SymbolIcon
import org.tasks.filters.FilterPreferenceCodec
import org.tasks.preferences.TasksPreferences
import org.tasks.themes.TasksIcons
import org.tasks.widget.WidgetPreferences
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource
import tasks.kmp.generated.resources.Res
import tasks.kmp.generated.resources.back
import tasks.kmp.generated.resources.done
import tasks.kmp.generated.resources.lists
import tasks.kmp.generated.resources.none
import tasks.kmp.generated.resources.places
import tasks.kmp.generated.resources.start_date
import tasks.kmp.generated.resources.subtasks
import tasks.kmp.generated.resources.tags
import tasks.kmp.generated.resources.widget_settings
import tasks.kmp.generated.resources.font_size
import tasks.kmp.generated.resources.ws_appearance
import tasks.kmp.generated.resources.ws_change_list
import tasks.kmp.generated.resources.ws_checkboxes
import tasks.kmp.generated.resources.ws_completion_guard
import tasks.kmp.generated.resources.ws_completion_guard_summary
import tasks.kmp.generated.resources.ws_descriptions
import tasks.kmp.generated.resources.ws_dividers
import tasks.kmp.generated.resources.ws_footer_opacity
import tasks.kmp.generated.resources.ws_header_opacity
import tasks.kmp.generated.resources.ws_list
import tasks.kmp.generated.resources.ws_list_chips
import tasks.kmp.generated.resources.ws_menu_button
import tasks.kmp.generated.resources.ws_row_opacity
import tasks.kmp.generated.resources.ws_row_spacing
import tasks.kmp.generated.resources.ws_settings_button
import tasks.kmp.generated.resources.ws_spacing_compact
import tasks.kmp.generated.resources.ws_spacing_none
import tasks.kmp.generated.resources.ws_spacing_normal
import tasks.kmp.generated.resources.ws_tag_chips
import tasks.kmp.generated.resources.ws_title

/**
 * W2 widget settings pane (SPEC-android-widgets.md): a full-screen dialog scoped
 * to one placed home-screen widget. Edits the widget's own WidgetPreferences and
 * asks the Android-side coordinator to re-render after every change, so the live
 * widget updates behind the pane as it is edited. Stock M3 throughout; rows reuse
 * the shared settings primitives.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WidgetSettingsSheet(
    widgetId: String,
    filters: List<DrawerItem>,
    onDismiss: () -> Unit,
) {
    val tasksPreferences = koinInject<TasksPreferences>()
    val refreshRequests = koinInject<WidgetRefreshRequests>()
    val filterCodec = koinInject<FilterPreferenceCodec>()
    val prefs = remember(widgetId) {
        WidgetPreferences(tasksPreferences, widgetId.toIntOrNull() ?: -1)
    }
    val scope = rememberCoroutineScope()

    var state by remember(widgetId) {
        mutableStateOf<WidgetPreferences.WidgetSettingsState?>(null)
    }
    var currentListTitle by remember(widgetId) { mutableStateOf<String?>(null) }
    var showPicker by remember { mutableStateOf(false) }

    LaunchedEffect(widgetId, state?.filterEncoded) {
        val snapshot = state ?: return@LaunchedEffect
        currentListTitle = filterCodec.decode(snapshot.filterEncoded)?.title
    }

    fun persist(next: WidgetPreferences.WidgetSettingsState) {
        state = next
        scope.launch {
            prefs.saveSettingsState(next)
            refreshRequests.requestRefresh(widgetId)
        }
    }

    PlatformBackHandler(enabled = true, onBack = onDismiss)

    Dialog(onDismissRequest = onDismiss) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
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
                                    summary = currentListTitle ?: stringResource(Res.string.none),
                                    onClick = { showPicker = true },
                                )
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
        }
    }

    if (showPicker) {
        val filterItems = filters.filterIsInstance<DrawerItem.Filter>()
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
                        modifier = Modifier.fillMaxWidth().weight(1f, false),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(filterItems, key = { it.key() }) { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        showPicker = false
                                        val encoded = filterCodec.encode(item.filter)
                                        if (encoded != null) {
                                            scope.launch {
                                                prefs.setFilterEncoded(encoded)
                                                state = state?.copy(filterEncoded = encoded)
                                                refreshRequests.requestRefresh(widgetId)
                                            }
                                        }
                                    }
                                    .padding(horizontal = 12.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(
                                    selected = state?.filterEncoded ==
                                            filterCodec.encode(item.filter),
                                    onClick = null,
                                )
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
}

@Composable
private fun SwitchRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    PreferenceRow(
        title = title,
        trailing = {
            Checkbox(checked = checked, onCheckedChange = onChange)
        },
        onClick = { onChange(!checked) },
    )
}
