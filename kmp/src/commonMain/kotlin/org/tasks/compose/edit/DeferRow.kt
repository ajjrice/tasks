package org.tasks.compose.edit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource
import org.tasks.compose.pickers.DEFER_DURATIONS_MIN
import tasks.kmp.generated.resources.Res
import tasks.kmp.generated.resources.defer_15_min
import tasks.kmp.generated.resources.defer_1_hour
import tasks.kmp.generated.resources.defer_2_hours
import tasks.kmp.generated.resources.defer_30_min
import tasks.kmp.generated.resources.defer_4_hours
import tasks.kmp.generated.resources.defer_8_hours

/**
 * One-tap deferral shortcuts shown under the start-date row: each chip hides
 * the task ("unstarted") until now + duration, without requiring a due date
 * or a clock time.
 */
@Composable
fun DeferRow(
    onSelect: (minutes: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val labels = listOf(
        stringResource(Res.string.defer_15_min),
        stringResource(Res.string.defer_30_min),
        stringResource(Res.string.defer_1_hour),
        stringResource(Res.string.defer_2_hours),
        stringResource(Res.string.defer_4_hours),
        stringResource(Res.string.defer_8_hours),
    )
    TaskEditCard(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            labels.forEachIndexed { index, label ->
                FilterChip(
                    selected = false,
                    onClick = { onSelect(DEFER_DURATIONS_MIN[index]) },
                    label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                    shape = MaterialTheme.shapes.small,
                )
            }
        }
    }
}
