package org.tasks.compose.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.stringResource
import tasks.kmp.generated.resources.Res
import tasks.kmp.generated.resources.always_display_full_date
import tasks.kmp.generated.resources.always_display_full_date_summary
import tasks.kmp.generated.resources.time_blind_labels
import tasks.kmp.generated.resources.time_blind_labels_summary

@Composable
fun DateAndTimeScreen(
    alwaysDisplayFullDate: Boolean,
    timeBlindLabels: Boolean,
    onAlwaysDisplayFullDate: (Boolean) -> Unit,
    onTimeBlindLabels: (Boolean) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .verticalScroll(rememberScrollState()),
    ) {
        Spacer(modifier = Modifier.height(SettingsContentPadding))

        Column(
            modifier = Modifier.padding(horizontal = SettingsContentPadding),
            verticalArrangement = Arrangement.spacedBy(SettingsCardGap),
        ) {
            SwitchPreferenceRow(
                title = stringResource(Res.string.always_display_full_date),
                summary = stringResource(Res.string.always_display_full_date_summary),
                checked = alwaysDisplayFullDate,
                onCheckedChange = onAlwaysDisplayFullDate,
            )
            SwitchPreferenceRow(
                title = stringResource(Res.string.time_blind_labels),
                summary = stringResource(Res.string.time_blind_labels_summary),
                checked = timeBlindLabels,
                onCheckedChange = onTimeBlindLabels,
            )
        }

        Spacer(modifier = Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
    }
}
