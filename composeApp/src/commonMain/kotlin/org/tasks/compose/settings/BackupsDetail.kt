package org.tasks.compose.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.tasks.filters.CaldavFilter
import org.tasks.service.TrashService
import tasks.kmp.generated.resources.Res
import tasks.kmp.generated.resources.back
import tasks.kmp.generated.resources.cancel
import tasks.kmp.generated.resources.name
import tasks.kmp.generated.resources.ok
import tasks.kmp.generated.resources.trash_days
import tasks.kmp.generated.resources.trash_enable_summary
import tasks.kmp.generated.resources.trash_enable_title
import tasks.kmp.generated.resources.trash_list_name_summary
import tasks.kmp.generated.resources.trash_list_name_title
import tasks.kmp.generated.resources.trash_open_summary
import tasks.kmp.generated.resources.trash_purge_confirm_message
import tasks.kmp.generated.resources.trash_purge_empty_message
import tasks.kmp.generated.resources.trash_purge_summary
import tasks.kmp.generated.resources.trash_purge_title
import tasks.kmp.generated.resources.trash_section
import org.tasks.compose.components.SymbolIcon
import org.tasks.themes.TasksIcons

private val PURGE_DAY_CHOICES = listOf(14, 30, 90)

private data class BackupsState(
    val enabled: Boolean,
    val listName: String,
    val purgeDays: Int,
    val entries: List<TrashService.Entry>,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupsDetail(
    onNavigateBack: () -> Unit,
    onOpenTrashList: (CaldavFilter) -> Unit,
) {
    val trashService = koinInject<TrashService>()
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<BackupsState?>(null) }
    var reload by remember { mutableStateOf(0) }
    var showRename by remember { mutableStateOf(false) }
    var showPurge by remember { mutableStateOf(false) }
    var purgeDays by remember { mutableStateOf(30) }
    var purgeCount by remember { mutableStateOf(0) }

    LaunchedEffect(reload) {
        state = BackupsState(
            enabled = trashService.isEnabled(),
            listName = trashService.listName(),
            purgeDays = trashService.purgeDays(),
            entries = trashService.entries(),
        )
        purgeDays = trashService.purgeDays()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(Res.string.trash_section)) },
                navigationIcon = {
                    androidx.compose.material3.IconButton(onClick = onNavigateBack) {
                        SymbolIcon(
                            name = TasksIcons.ARROW_BACK,
                            contentDescription = stringResource(Res.string.back),
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surface)
                .padding(padding)
                .verticalScroll(rememberScrollState()),
        ) {
            Spacer(modifier = Modifier.height(SettingsContentPadding))
            Column(modifier = Modifier.padding(horizontal = SettingsContentPadding)) {
                SettingsItemCard(position = CardPosition.Only) {
                    SwitchPreferenceRow(
                        title = stringResource(Res.string.trash_enable_title),
                        summary = stringResource(Res.string.trash_enable_summary),
                        checked = state?.enabled ?: true,
                        onCheckedChange = { enabled ->
                            scope.launch {
                                trashService.setEnabled(enabled)
                                reload++
                            }
                        },
                    )
                }
            }

            Spacer(modifier = Modifier.height(SettingsContentPadding))

            SectionHeader(
                title = stringResource(Res.string.trash_list_name_title),
                modifier = Modifier.padding(horizontal = SettingsContentPadding),
            )
            Caption(stringResource(Res.string.trash_list_name_summary))
            Spacer(modifier = Modifier.height(SettingsSectionGap))
            Column(modifier = Modifier.padding(horizontal = SettingsContentPadding)) {
                SettingsItemCard(position = CardPosition.Only) {
                    PreferenceRow(
                        title = state?.listName ?: TrashService.DEFAULT_LIST_NAME,
                        summaryMaxLines = Int.MAX_VALUE,
                        showChevron = true,
                        onClick = { showRename = true },
                    )
                }
            }

            val entries = state?.entries.orEmpty()
            if (entries.isNotEmpty()) {
                Spacer(modifier = Modifier.height(SettingsContentPadding))
                SectionHeader(
                    title = stringResource(Res.string.trash_section),
                    modifier = Modifier.padding(horizontal = SettingsContentPadding),
                )
                Spacer(modifier = Modifier.height(SettingsSectionGap))
                Column(
                    modifier = Modifier.padding(horizontal = SettingsContentPadding),
                    verticalArrangement = Arrangement.spacedBy(SettingsCardGap),
                ) {
                    entries.forEachIndexed { index, entry ->
                        SettingsItemCard(
                            position = CardPosition.forIndex(index, entries.size),
                        ) {
                            PreferenceRow(
                                title = entry.calendar.name
                                    ?: TrashService.DEFAULT_LIST_NAME,
                                summary = stringResource(
                                    Res.string.trash_open_summary,
                                    entry.tasks.size,
                                    entry.account.name ?: "",
                                ),
                                summaryMaxLines = Int.MAX_VALUE,
                                showChevron = true,
                                onClick = {
                                    onOpenTrashList(CaldavFilter(entry.calendar, entry.account))
                                },
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(SettingsContentPadding))

            Column(modifier = Modifier.padding(horizontal = SettingsContentPadding)) {
                SettingsItemCard(position = CardPosition.Only) {
                    PreferenceRow(
                        title = stringResource(Res.string.trash_purge_title),
                        summary = stringResource(
                            Res.string.trash_purge_summary,
                            state?.purgeDays ?: 30,
                        ),
                        summaryMaxLines = Int.MAX_VALUE,
                        onClick = {
                            scope.launch {
                                purgeDays = trashService.purgeDays()
                                purgeCount = trashService.purgeCount(purgeDays)
                                showPurge = true
                            }
                        },
                    )
                }
            }

            Spacer(modifier = Modifier.height(SettingsContentPadding))
        }
    }

    if (showRename) {
        RenameDialog(
            initial = state?.listName ?: TrashService.DEFAULT_LIST_NAME,
            onDismiss = { showRename = false },
            onConfirm = { name ->
                showRename = false
                scope.launch {
                    trashService.rename(name)
                    reload++
                }
            },
        )
    }

    if (showPurge) {
        if (purgeCount == 0) {
            ConfirmDialog(
                text = stringResource(Res.string.trash_purge_empty_message, purgeDays),
                confirmText = stringResource(Res.string.ok),
                dismissText = stringResource(Res.string.cancel),
                onConfirm = { showPurge = false },
                onDismiss = { showPurge = false },
            )
        } else {
            PurgeDialog(
                count = purgeCount,
                days = purgeDays,
                onDaysChange = { purgeDays = it },
                onConfirm = {
                    showPurge = false
                    scope.launch {
                        trashService.purge(purgeDays)
                        reload++
                    }
                },
                onDismiss = { showPurge = false },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RenameDialog(
    initial: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    BasicAlertDialog(onDismissRequest = onDismiss) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            tonalElevation = 6.dp,
        ) {
            Column(modifier = Modifier.padding(24.dp)) {
                Text(
                    text = stringResource(Res.string.trash_list_name_title),
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(modifier = Modifier.height(16.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text(stringResource(Res.string.name)) },
                    singleLine = true,
                )
                Spacer(modifier = Modifier.height(24.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(Res.string.cancel))
                    }
                    TextButton(onClick = { onConfirm(text) }) {
                        Text(stringResource(Res.string.ok))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PurgeDialog(
    count: Int,
    days: Int,
    onDaysChange: (Int) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    BasicAlertDialog(onDismissRequest = onDismiss) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            tonalElevation = 6.dp,
        ) {
            Column(modifier = Modifier.padding(24.dp)) {
                Text(
                    text = stringResource(Res.string.trash_purge_title),
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(modifier = Modifier.height(16.dp))
                PURGE_DAY_CHOICES.forEach { choice ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onDaysChange(choice) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = choice == days,
                            onClick = { onDaysChange(choice) },
                        )
                        Text(stringResource(Res.string.trash_days, choice))
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = stringResource(Res.string.trash_purge_confirm_message, count, days),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(modifier = Modifier.height(24.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(Res.string.cancel))
                    }
                    TextButton(onClick = onConfirm) {
                        Text(stringResource(Res.string.ok))
                    }
                }
            }
        }
    }
}

@Composable
private fun Caption(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = SettingsContentPadding),
    )
}
